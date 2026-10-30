"""Estoque de números de APAC do Beta: o analista importa os TXT da Secretaria e os setores recebem os números por demanda.

Os números ficam **separados por mês** (o mês vem do cabeçalho do arquivo). A ficha usa **exclusivamente** um número do mês dela
e do tipo que o procedimento principal pede (OCI usa o quinto dígito 7, comum usa o 2). Os demais tipos (6, 9, AIH...) são
guardados e contados, mas nunca entregues sozinhos. A leitura do TXT é a mesma do Conversor (``penna.numeracao``).

A reserva roda numa transação do banco: duas pessoas nunca recebem o mesmo número. Número **enviado** nunca volta.
"""
from __future__ import annotations

import math
import re
import sqlite3
from pathlib import Path
from typing import Any, Dict, List, Optional, Sequence

from penna.numeracao import ROTULOS, ler_arquivo, tipo_da_numeracao
from penna.numeracao.tipos import AUTOMATICOS

from ..dados import transacao
from . import auditoria

ENTREGAVEIS = AUTOMATICOS + ("cirurgia", "creditos")      # os dois últimos só quando o digitador escolhe o programa de pagamento
ESTADOS = ("livre", "reservado", "enviado", "usado_fora", "bloqueado")
LIMITE_MINIMO = 20          # aviso de estoque baixo: menos de 20 números...
LIMITE_PERCENTUAL = 0.15    # ...ou menos de 15% do que foi importado (vale o maior)
_RE_MES = re.compile(r"^(20\d{2})(0[1-9]|1[0-2])$")


class ErroEstoque(Exception):
    """Problema com a importação ou com o estoque (mensagem própria para a tela)."""


class SemNumero(ErroEstoque):
    """Não há número livre do tipo pedido no mês da ficha."""


def mes_br(competencia: str) -> str:
    return f"{competencia[4:6]}/{competencia[:4]}" if len(competencia) == 6 else competencia


def _tem_mes(competencia: str) -> bool:
    return bool(_RE_MES.match(competencia or ""))


# ---- importação --------------------------------------------------------------------------------------------

def _ler(item: Dict[str, Any]) -> tuple:
    caminho = Path(str(item.get("caminho") or ""))
    if not caminho.is_file():
        raise ErroEstoque(f"Arquivo não encontrado: {caminho.name or item.get('caminho')}")
    return caminho, ler_arquivo(caminho)


def _analisar(con: sqlite3.Connection, item: Dict[str, Any]) -> Dict[str, Any]:
    caminho, lista = _ler(item)
    info = lista.arquivos[0]
    escolhido = re.sub(r"\D", "", str(item.get("mes") or ""))
    mes, origem, motivo = "", "", ""
    if info.competencia and escolhido and escolhido != info.competencia:
        motivo = f"O arquivo é de {mes_br(info.competencia)}, não de {mes_br(escolhido)}. Importe no mês dele."
        mes, origem = info.competencia, "cabecalho"
    elif info.competencia:
        mes, origem = info.competencia, "cabecalho"
    elif escolhido:
        mes, origem = escolhido, "escolhido"
    if mes and not _tem_mes(mes):
        motivo, mes = f"Mês inválido: {mes}.", ""
    if not mes and not motivo:
        motivo = "O arquivo não diz o mês: escolha o mês dos números."
    if not lista.numeros and not motivo:
        motivo = "O arquivo não tem nenhum número válido."
    existentes = {linha["numero"] for linha in con.execute("SELECT numero FROM numero")} if lista.numeros else set()
    aproveitaveis = [n for n in lista.numeros if tipo_da_numeracao(n) != "desconhecido"]
    novos = [n for n in aproveitaveis if n not in existentes]
    avisos = list(lista.avisos)
    if mes and any(n[2:4] != mes[2:4] for n in aproveitaveis):
        avisos.append(f"Há números de ano diferente do mês {mes_br(mes)}.")
    por_tipo: Dict[str, int] = {}
    for n in novos:
        por_tipo[tipo_da_numeracao(n)] = por_tipo.get(tipo_da_numeracao(n), 0) + 1
    return {
        "arquivo": caminho.name, "caminho": str(caminho), "titulo": info.titulo, "mes": mes, "mes_origem": origem,
        "lidos": len(lista.numeros), "novos": len(novos), "existentes": len(aproveitaveis) - len(novos),
        "ja_utilizado": info.ja_utilizado, "por_tipo": [{"tipo": t, "rotulo": ROTULOS.get(t, t), "total": n} for t, n in sorted(por_tipo.items())],
        "avisos": avisos, "importavel": not motivo and bool(novos), "motivo": motivo, "_novos": novos,
    }


def previa(con: sqlite3.Connection, itens: Sequence[Dict[str, Any]]) -> List[Dict[str, Any]]:
    """O que cada arquivo faria, sem gravar nada. ``itens``: ``[{"caminho": ..., "mes": "AAAAMM" (opcional)}]``."""
    saida = []
    for item in itens:
        analise = _analisar(con, item)
        analise.pop("_novos")
        saida.append(analise)
    return saida


def importar(con: sqlite3.Connection, por: str, itens: Sequence[Dict[str, Any]]) -> Dict[str, Any]:
    """Grava os números de cada arquivo importável, no mês dele. Arquivo marcado "JA UTILIZADA" entra como já usado."""
    if not itens:
        raise ErroEstoque("Nenhum arquivo para importar.")
    analises = [_analisar(con, item) for item in itens]
    erros = [f"{a['arquivo']}: {a['motivo']}" for a in analises if a["motivo"]]
    if erros:
        raise ErroEstoque("Nada foi importado. " + " ".join(erros))
    gravados = []
    with transacao(con):
        agora = auditoria.agora()
        for analise in analises:
            if not analise["importavel"]:
                gravados.append({"arquivo": analise["arquivo"], "mes": analise["mes"], "inseridos": 0, "existentes": analise["existentes"]})
                continue
            estado = "usado_fora" if analise["ja_utilizado"] else "livre"
            cursor = con.execute(
                "INSERT INTO importacao_numeros (arquivo, titulo, competencia, total, existentes, ja_utilizado, criado_em, criado_por) "
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                (analise["arquivo"], analise["titulo"], analise["mes"], len(analise["_novos"]), analise["existentes"],
                 1 if analise["ja_utilizado"] else 0, agora, por))
            importacao_id = cursor.lastrowid
            con.executemany(
                "INSERT INTO numero (numero, tipo, competencia, importacao_id, estado, setor, atualizado_em) VALUES (?, ?, ?, ?, ?, '', ?)",
                [(n, tipo_da_numeracao(n), analise["mes"], importacao_id, estado, agora) for n in analise["_novos"]])
            auditoria.registrar(con, por, "numeros", importacao_id, "importar",
                                depois={"arquivo": analise["arquivo"], "mes": analise["mes"], "total": len(analise["_novos"]), "estado": estado})
            gravados.append({"arquivo": analise["arquivo"], "mes": analise["mes"], "inseridos": len(analise["_novos"]),
                             "existentes": analise["existentes"]})
    return {"importacoes": gravados, "total": sum(g["inseridos"] for g in gravados)}


# ---- reserva, devolução e envio ----------------------------------------------------------------------------

def livres(con: sqlite3.Connection, competencia: str, tipo: str) -> int:
    return con.execute("SELECT COUNT(*) FROM numero WHERE competencia = ? AND tipo = ? AND estado = 'livre'", (competencia, tipo)).fetchone()[0]


def reservar(con: sqlite3.Connection, ficha_id: Optional[int], setor: str, competencia: str, tipo: str, por: str) -> str:
    """Reserva o próximo número livre do tipo e do mês da ficha (na ordem em que foi importado)."""
    if tipo not in ENTREGAVEIS:
        raise ErroEstoque("Este tipo de número não é entregue a uma ficha.")
    setor = (setor or "").strip().upper()
    with transacao(con):
        linha = con.execute(
            "SELECT numero FROM numero WHERE competencia = ? AND tipo = ? AND estado = 'livre' ORDER BY rowid LIMIT 1", (competencia, tipo)).fetchone()
        if linha is None:
            raise SemNumero(f"Faltam números de {ROTULOS.get(tipo, tipo)} de {mes_br(competencia)}. Peça ao analista para importar o TXT desse mês.")
        numero = linha["numero"]
        con.execute("UPDATE numero SET estado = 'reservado', setor = ?, ficha_id = ?, atualizado_em = ? WHERE numero = ?",
                    (setor, ficha_id, auditoria.agora(), numero))
        auditoria.registrar(con, por, "numero_apac", numero, "reservar", depois={"ficha": ficha_id, "setor": setor})
    return numero


def _no_estoque(con: sqlite3.Connection, numero: str) -> Optional[sqlite3.Row]:
    return con.execute("SELECT estado FROM numero WHERE numero = ?", (numero,)).fetchone()


def liberar(con: sqlite3.Connection, numero: str, por: str) -> None:
    """Devolve ao estoque o número de uma ficha descartada. Número **enviado** nunca volta."""
    linha = _no_estoque(con, numero)
    if linha is None:
        return                                      # número que não veio do estoque (rascunho antigo): nada a devolver
    if linha["estado"] == "enviado":
        raise ErroEstoque("Esse número já foi enviado e não pode ser reaproveitado.")
    if linha["estado"] != "reservado":
        return
    with transacao(con):
        con.execute("UPDATE numero SET estado = 'livre', setor = '', ficha_id = NULL, atualizado_em = ? WHERE numero = ?", (auditoria.agora(), numero))
        auditoria.registrar(con, por, "numero_apac", numero, "liberar")


def marcar_enviado(con: sqlite3.Connection, numero: str, por: str) -> None:
    """Trava o número para sempre (a ficha foi enviada)."""
    if _no_estoque(con, numero) is None:
        return
    with transacao(con):
        alterados = con.execute("UPDATE numero SET estado = 'enviado', atualizado_em = ? WHERE numero = ? AND estado = 'reservado'",
                                (auditoria.agora(), numero)).rowcount
        if alterados:
            auditoria.registrar(con, por, "numero_apac", numero, "enviar")


def confere(con: sqlite3.Connection, numero: str, competencia: str, tipo: Optional[str]) -> bool:
    """O número reservado ainda serve para a ficha (mesmo mês e mesmo tipo)? Número que não está no estoque conta como certo."""
    linha = con.execute("SELECT competencia, tipo FROM numero WHERE numero = ?", (numero,)).fetchone()
    return linha is None or (linha["competencia"] == competencia and (tipo is None or linha["tipo"] == tipo))


def estado_do_numero(con: sqlite3.Connection, numero: str) -> Optional[str]:
    linha = _no_estoque(con, numero)
    return linha["estado"] if linha else None


# ---- consulta ----------------------------------------------------------------------------------------------

def meses(con: sqlite3.Connection) -> List[Dict[str, Any]]:
    linhas = con.execute(
        "SELECT competencia, COUNT(*) AS total, SUM(estado = 'livre') AS livres FROM numero GROUP BY competencia ORDER BY competencia DESC").fetchall()
    return [{"competencia": r["competencia"], "rotulo": mes_br(r["competencia"]), "total": r["total"], "livres": r["livres"] or 0} for r in linhas]


def _limite(importados: int) -> int:
    return max(LIMITE_MINIMO, math.ceil(importados * LIMITE_PERCENTUAL))


def situacao(con: sqlite3.Connection, competencia: str) -> Dict[str, Any]:
    """Por tipo: livres, reservados, enviados, usados fora; consumo por setor; avisos de estoque baixo."""
    contagem: Dict[str, Dict[str, int]] = {}
    for linha in con.execute("SELECT tipo, estado, COUNT(*) AS n FROM numero WHERE competencia = ? GROUP BY tipo, estado", (competencia,)):
        contagem.setdefault(linha["tipo"], {})[linha["estado"]] = linha["n"]
    tipos = []
    for tipo in sorted(contagem, key=lambda t: (t not in ENTREGAVEIS, t)):
        c = contagem[tipo]
        total = sum(c.values())
        importados = total - c.get("usado_fora", 0)
        limite = _limite(importados)
        entregue = tipo in ENTREGAVEIS
        tipos.append({
            "tipo": tipo, "rotulo": ROTULOS.get(tipo, tipo), "entregue": entregue, "total": total, "importados": importados,
            "livres": c.get("livre", 0), "reservados": c.get("reservado", 0), "enviados": c.get("enviado", 0),
            "usados_fora": c.get("usado_fora", 0), "bloqueados": c.get("bloqueado", 0),
            "limite": limite, "alerta": entregue and importados > 0 and c.get("livre", 0) < limite,
        })
    setores = [{"setor": r["setor"], "reservados": r["reservados"], "enviados": r["enviados"], "total": r["reservados"] + r["enviados"]}
               for r in con.execute(
                   "SELECT setor, SUM(estado = 'reservado') AS reservados, SUM(estado = 'enviado') AS enviados FROM numero "
                   "WHERE competencia = ? AND setor != '' AND estado IN ('reservado', 'enviado') GROUP BY setor ORDER BY setor", (competencia,))]
    return {"competencia": competencia, "rotulo": mes_br(competencia), "tipos": tipos, "setores": setores,
            "mensagens": mensagens(con, competencia, tipos)}


def mensagens(con: sqlite3.Connection, competencia: str, tipos: Optional[List[Dict[str, Any]]] = None) -> List[str]:
    """Mensagens de estoque baixo (e de mês sem nenhum número) para o analista."""
    if tipos is None:
        tipos = situacao(con, competencia)["tipos"]
    saida = []
    if not any(t["entregue"] for t in tipos):
        saida.append(f"Nenhum número de APAC de {mes_br(competencia)} foi importado. As fichas desse mês ficam como rascunho até a importação.")
    for t in tipos:
        if t["alerta"]:
            saida.append(f"Estoque baixo de {t['rotulo']} em {mes_br(competencia)}: restam {t['livres']} (aviso abaixo de {t['limite']}).")
    return saida


def resumo_do_mes(con: sqlite3.Connection, competencia: str, setor: Optional[str] = None) -> Dict[str, int]:
    """``livres`` e ``total`` dos tipos que a ficha entrega, para os painéis."""
    marcas = ",".join("?" * len(ENTREGAVEIS))
    linha = con.execute(
        f"SELECT COUNT(*) AS total, SUM(estado = 'livre') AS livres FROM numero WHERE competencia = ? AND tipo IN ({marcas}) AND estado != 'usado_fora'",
        (competencia, *ENTREGAVEIS)).fetchone()
    return {"livres": linha["livres"] or 0, "total": linha["total"] or 0}


def numeros_para_baixar(con: sqlite3.Connection, competencia: str, quais: str) -> List[str]:
    """``sobras`` (livres) ou ``usados`` (reservados, enviados, usados fora e bloqueados) do mês, na ordem em que entraram."""
    if quais == "sobras":
        estados = ("livre",)
    elif quais == "usados":
        estados = ("reservado", "enviado", "usado_fora", "bloqueado")
    else:
        raise ErroEstoque("Escolha entre as sobras e os usados.")
    marcas = ",".join("?" * len(estados))
    return [r["numero"] for r in con.execute(
        f"SELECT numero FROM numero WHERE competencia = ? AND estado IN ({marcas}) ORDER BY rowid", (competencia, *estados))]
