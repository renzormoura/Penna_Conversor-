"""Números da tela inicial: fichas do mês, comparação com o mês anterior, série dos últimos meses, mais usados e atividade."""
from __future__ import annotations

import sqlite3
from typing import Any, Dict, List

from . import estoque, fichas, pacientes, profissionais, usuarios
from .usuarios import Usuario

MESES = ("jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez")
ROTULOS_ESTADO = (("rascunho", "Rascunhos"), ("pronta", "Prontas"), ("enviada", "Enviadas"), ("em_conferencia", "Em conferência"), ("fechada", "Fechadas"))
TEXTO_DA_ACAO = {
    ("ficha", "criar"): "criou uma ficha", ("ficha", "alterar"): "alterou uma ficha", ("ficha", "descartar"): "descartou uma ficha",
    ("ficha", "reabrir"): "reabriu uma ficha", ("lote", "gerar"): "gerou os arquivos", ("paciente", "criar"): "cadastrou um paciente",
    ("usuario", "entrar"): "entrou no sistema", ("numeros", "importar"): "importou numerações de APAC",
    ("importacao", "importar"): "importou o histórico de pacientes", ("banco", "backup"): "fez a cópia de segurança",
}


def rotulo_do_mes(competencia: str) -> str:
    return f"{MESES[int(competencia[4:6]) - 1]}/{competencia[2:4]}"


def mes_anterior(competencia: str, passos: int = 1) -> str:
    total = int(competencia[:4]) * 12 + int(competencia[4:6]) - 1 - passos
    return f"{total // 12:04d}{total % 12 + 1:02d}"


def _filtro(usuario: Usuario) -> tuple:
    return ("", ()) if usuario.ve_todos_os_setores else (" AND setor = ?", (usuario.setor,))


def _serie(con: sqlite3.Connection, usuario: Usuario, competencia: str, meses: int = 6) -> List[Dict[str, Any]]:
    filtro, parametros = _filtro(usuario)
    contados = {r["competencia"]: r["n"] for r in con.execute(
        f"SELECT competencia, COUNT(*) n FROM ficha WHERE estado != 'descartada'{filtro} GROUP BY competencia", parametros)}
    return [{"competencia": c, "rotulo": rotulo_do_mes(c), "total": contados.get(c, 0)}
            for c in (mes_anterior(competencia, k) for k in range(meses - 1, -1, -1))]


def _mais_usados(con: sqlite3.Connection, usuario: Usuario, competencia: str, nomes: Dict[str, str], limite: int = 5) -> List[Dict[str, Any]]:
    filtro, parametros = _filtro(usuario)
    linhas = con.execute(
        "SELECT codigo, COUNT(*) AS n FROM ("
        f"SELECT json_extract(dados, '$.entrada.procedimento') AS codigo FROM ficha WHERE competencia = ? AND estado != 'descartada'{filtro}) AS f "
        "GROUP BY codigo HAVING codigo IS NOT NULL AND codigo != '' ORDER BY n DESC, codigo LIMIT ?", (competencia, *parametros, limite)).fetchall()
    return [{"codigo": r["codigo"], "nome": nomes.get(r["codigo"], ""), "total": r["n"]} for r in linhas]


def _atividade(con: sqlite3.Connection, usuario: Usuario, limite: int = 8) -> List[Dict[str, Any]]:
    nomes = {u["login"]: u["nome"] for u in usuarios.listar(con)}
    chaves = list(TEXTO_DA_ACAO)
    condicao = " OR ".join("(entidade = ? AND acao = ?)" for _ in chaves)
    parametros: List[Any] = [valor for par in chaves for valor in par]
    restricao = "" if usuario.ve_todos_os_setores else " AND usuario = ?"
    if restricao:
        parametros.append(usuario.login)
    linhas = con.execute(f"SELECT quando, usuario, entidade, acao FROM auditoria WHERE ({condicao}) AND NOT (entidade = 'usuario' AND acao = 'entrar'){restricao} "
                         "ORDER BY id DESC LIMIT ?", (*parametros, limite)).fetchall()
    return [{"quando": f"{r['quando'][8:10]}/{r['quando'][5:7]} {r['quando'][11:16]}", "quem": nomes.get(r["usuario"], r["usuario"]),
             "texto": TEXTO_DA_ACAO[(r["entidade"], r["acao"])]} for r in linhas]


def _para_fazer(con: sqlite3.Connection, competencia: str) -> List[Dict[str, Any]]:
    """O que falta para a ficha funcionar de ponta a ponta (só o administrador vê)."""
    return [
        {"id": "numeros", "rotulo": "Importar as numerações de APAC do mês", "detalhe": "Os TXT que a Secretaria entregou.",
         "feito": estoque.resumo_do_mes(con, competencia)["livres"] > 0, "tela": "numeros"},
        {"id": "profissionais", "rotulo": "Cadastrar os profissionais", "detalhe": "Quem executa e solicita os procedimentos.",
         "feito": bool(profissionais.listar(con)), "tela": "profissionais"},
        {"id": "pacientes", "rotulo": "Importar o histórico de pacientes", "detalhe": "Do Excel, para ninguém digitar de novo.",
         "feito": pacientes.total(con) > 0, "tela": "pacientes"},
        {"id": "usuarios", "rotulo": "Criar os usuários dos digitadores", "detalhe": "Cada um com o seu setor.",
         "feito": any(u["perfil"] == "digitador" and u["ativo"] for u in usuarios.listar(con)), "tela": "usuarios"},
    ]


def montar(con: sqlite3.Connection, usuario: Usuario, competencia: str, nomes_procedimentos: Dict[str, str] | None = None) -> Dict[str, Any]:
    filtro, parametros = _filtro(usuario)
    contagem = fichas.contagem_por_estado(con, usuario, competencia)
    linha = con.execute(
        f"SELECT COUNT(*) n, AVG(NULLIF(segundos_digitacao, 0)) media FROM ficha WHERE competencia = ? AND estado != 'descartada'{filtro}",
        (competencia, *parametros)).fetchone()
    anterior = con.execute(
        f"SELECT COUNT(*) n FROM ficha WHERE competencia = ? AND estado != 'descartada'{filtro}", (mes_anterior(competencia), *parametros)).fetchone()["n"]
    numeros = estoque.resumo_do_mes(con, competencia)
    return {
        "competencia": competencia, "rotulo": rotulo_do_mes(competencia), "contagem": contagem, "total": linha["n"], "anterior": anterior,
        "media_segundos": round(linha["media"]) if linha["media"] else 0,
        "numeros_restantes": numeros["livres"], "numeros_total": numeros["total"],
        "avisos_numeracao": estoque.mensagens(con, competencia) if usuario.reabre_fichas else [],
        "pacientes": pacientes.total(con), "serie": _serie(con, usuario, competencia),
        "estados": [{"estado": e, "rotulo": r, "valor": contagem.get(e, 0)} for e, r in ROTULOS_ESTADO],
        "procedimentos": _mais_usados(con, usuario, competencia, nomes_procedimentos or {}),
        "atividade": _atividade(con, usuario), "para_fazer": _para_fazer(con, competencia) if usuario.administra else [],
    }
