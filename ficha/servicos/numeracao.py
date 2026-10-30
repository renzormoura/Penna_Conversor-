"""Numeração automática da APAC (D-40 a D-42).

Número de 13 dígitos: **UF** (2) + **ano** (2) + **quinto dígito** (1) + **sequência** (7) + **dígito verificador** (1).
O estado entrega uma faixa por mês; o administrador cadastra a faixa de cada setor (ou de cada PC, na versão instalada)
e o programa entrega o próximo número ao gravar a ficha. O número reservado é gerado **dentro de uma transação** do
banco: duas pessoas ao mesmo tempo nunca recebem o mesmo.

**O dígito verificador ainda não está confirmado** (``docs/ficha_online/PENDENCIAS.md``, P-05): o programa traz várias
fórmulas candidatas (módulo 11) e a função :func:`calibrar` descobre qual delas bate com números **reais** conferidos
pelo SIA. Enquanto nenhuma estiver calibrada, :func:`proximo_numero` se recusa a inventar números.
"""
from __future__ import annotations

import re
import sqlite3
from dataclasses import dataclass
from typing import Callable, Dict, List, Optional

from ..dados import transacao
from . import auditoria

CHAVE_ALGORITMO = "apac_dv_algoritmo"
MINIMO_PARA_CALIBRAR = 5
ALERTA_RESTANTES = 20      # avisa quando restarem poucos números na faixa
_RE_NUMERO = re.compile(r"^\d{13}$")


class ErroNumeracao(Exception):
    """Problema com faixa ou número (mensagem própria para a tela)."""


class DvNaoCalibrado(ErroNumeracao):
    """Nenhuma fórmula de dígito verificador foi confirmada com números reais."""


class FaixaEsgotada(ErroNumeracao):
    """O setor não tem mais números disponíveis."""


# ---- dígito verificador ------------------------------------------------------------------------------------

def _pesos_ciclicos_direita(n: int) -> List[int]:
    return [2 + (i % 8) for i in range(n)]          # 2..9, da direita para a esquerda


def _pesos_2_a_7(n: int) -> List[int]:
    return [2 + (i % 6) for i in range(n)]


def _pesos_1_a_10_esquerda(n: int) -> List[int]:
    return [(i % 10) + 1 for i in range(n)]


def _pesos_crescentes(n: int) -> List[int]:
    return list(range(1, n + 1))


def _pesos_decrescentes(n: int) -> List[int]:
    return list(range(n, 0, -1))


_PESOS: Dict[str, Callable[[int], List[int]]] = {
    "2a9-direita": _pesos_ciclicos_direita,
    "2a7-direita": _pesos_2_a_7,
    "1a10-esquerda": _pesos_1_a_10_esquerda,
    "1a12-direita": _pesos_crescentes,
    "12a1-direita": _pesos_decrescentes,
}
_REGRAS: Dict[str, Callable[[int], int]] = {
    "11-resto(>9=0)": lambda s: (11 - s % 11) if (11 - s % 11) < 10 else 0,
    "resto(10=0)": lambda s: (s % 11) if (s % 11) < 10 else 0,
    "resto(10=1)": lambda s: (s % 11) if (s % 11) < 10 else 1,
    "11-resto(>9=1)": lambda s: (11 - s % 11) if (11 - s % 11) < 10 else 1,
    "10xsoma-resto": lambda s: ((s * 10) % 11) % 10,
}


def _fabrica(pesos: Callable[[int], List[int]], regra: Callable[[int], int]) -> Callable[[str], int]:
    def calcular(base12: str) -> int:
        digitos = [int(c) for c in base12][::-1]
        return regra(sum(d * w for d, w in zip(digitos, pesos(len(digitos)))))
    return calcular


ALGORITMOS: Dict[str, Callable[[str], int]] = {
    f"{p}/{r}": _fabrica(pf, rf) for p, pf in _PESOS.items() for r, rf in _REGRAS.items()
}
# A fórmula que bate com 721 numerações reais da Secretaria (comum, eletiva, OCI e AIH eletiva), sem exceção: os 12 primeiros
# dígitos lidos como um número inteiro, módulo 11, com 10 virando 0. As demais ficam como candidatas.
ALGORITMO_CONFIRMADO = "inteiro/mod11(10=0)"
ALGORITMOS[ALGORITMO_CONFIRMADO] = lambda base12: (int(base12) % 11) % 10


def calibrar(numeros: List[str]) -> List[str]:
    """Nomes das fórmulas que acertam o dígito de **todos** os números dados (13 dígitos, reais e válidos no SIA).

    Com menos de :data:`MINIMO_PARA_CALIBRAR` números levanta erro: poucos exemplos deixam passar fórmula errada por acaso.
    """
    limpos = [re.sub(r"\D", "", n or "") for n in numeros]
    validos = [n for n in limpos if _RE_NUMERO.match(n)]
    if len(validos) < MINIMO_PARA_CALIBRAR:
        raise ErroNumeracao(f"Informe pelo menos {MINIMO_PARA_CALIBRAR} números de APAC com 13 dígitos (recebi {len(validos)}).")
    return [nome for nome, f in ALGORITMOS.items() if all(f(n[:12]) == int(n[12]) for n in validos)]


def algoritmo_ativo(con: sqlite3.Connection) -> Optional[str]:
    linha = con.execute("SELECT valor FROM configuracao WHERE chave = ?", (CHAVE_ALGORITMO,)).fetchone()
    return linha["valor"] if linha and linha["valor"] in ALGORITMOS else None


def definir_algoritmo(con: sqlite3.Connection, nome: str, por: str) -> None:
    if nome not in ALGORITMOS:
        raise ErroNumeracao("Fórmula de dígito verificador desconhecida.")
    with transacao(con):
        con.execute("INSERT INTO configuracao (chave, valor) VALUES (?, ?) ON CONFLICT(chave) DO UPDATE SET valor = excluded.valor",
                    (CHAVE_ALGORITMO, nome))
        auditoria.registrar(con, por, "configuracao", CHAVE_ALGORITMO, "definir", depois=nome)


def numero_completo(uf: str, ano: str, quinto: str, sequencia: int, algoritmo: str) -> str:
    base = f"{uf}{ano}{quinto}{sequencia:07d}"
    if len(base) != 12:
        raise ErroNumeracao("UF, ano, quinto dígito ou sequência com tamanho errado.")
    return base + str(ALGORITMOS[algoritmo](base))


def numero_valido(numero: str, algoritmo: str) -> bool:
    return bool(_RE_NUMERO.match(numero or "")) and ALGORITMOS[algoritmo](numero[:12]) == int(numero[12])


# ---- faixas -------------------------------------------------------------------------------------------------

@dataclass(frozen=True)
class Faixa:
    id: int
    setor: str
    mes_ref: str
    uf: str
    ano: str
    quinto: str
    inicio: int
    fim: int
    proximo: int
    ativa: bool

    @property
    def total(self) -> int:
        return self.fim - self.inicio + 1

    def como_dict(self, restantes: int, livres: int) -> Dict[str, object]:
        return {
            "id": self.id, "setor": self.setor, "mes_ref": self.mes_ref, "uf": self.uf, "ano": self.ano, "quinto": self.quinto,
            "inicio": f"{self.uf}{self.ano}{self.quinto}{self.inicio:07d}", "fim": f"{self.uf}{self.ano}{self.quinto}{self.fim:07d}",
            "total": self.total, "restantes": restantes, "livres": livres, "ativa": self.ativa,
            "alerta": restantes <= ALERTA_RESTANTES,
        }


def _faixa(linha: sqlite3.Row) -> Faixa:
    return Faixa(linha["id"], linha["setor"], linha["mes_ref"], linha["uf"], linha["ano"], linha["quinto"],
                 linha["inicio"], linha["fim"], linha["proximo"], bool(linha["ativa"]))


def _partes(valor: str) -> tuple:
    """Aceita 13 dígitos (``UFAAQSSSSSSSD``) ou 12 (sem o dígito); devolve (uf, ano, quinto, sequência)."""
    d = re.sub(r"\D", "", valor or "")
    if len(d) not in (12, 13):
        raise ErroNumeracao("Informe o número com 13 dígitos (ou 12, sem o dígito verificador).")
    return d[:2], d[2:4], d[4], int(d[5:12])


def cadastrar_faixa(
    con: sqlite3.Connection, setor: str, mes_ref: str, primeiro: str, ultimo: str, por: str,
) -> Faixa:
    """Cadastra uma faixa a partir do primeiro e do último número entregues. Recusa faixas que se sobrepõem."""
    setor = (setor or "").strip().upper()
    if not setor:
        raise ErroNumeracao("Informe o setor da faixa.")
    if not re.fullmatch(r"\d{6}", mes_ref or ""):
        raise ErroNumeracao("Informe o mês de referência como AAAAMM.")
    uf1, ano1, q1, i = _partes(primeiro)
    uf2, ano2, q2, f = _partes(ultimo)
    if (uf1, ano1, q1) != (uf2, ano2, q2):
        raise ErroNumeracao("O primeiro e o último número devem ter o mesmo estado, ano e quinto dígito.")
    if i > f:
        raise ErroNumeracao("O primeiro número é maior que o último.")
    with transacao(con):
        for outra in con.execute("SELECT * FROM faixa WHERE uf = ? AND ano = ? AND quinto = ?", (uf1, ano1, q1)).fetchall():
            if i <= outra["fim"] and f >= outra["inicio"]:
                raise ErroNumeracao(f"A faixa se sobrepõe a outra já cadastrada (setor {outra['setor']}).")
        cursor = con.execute(
            "INSERT INTO faixa (setor, mes_ref, uf, ano, quinto, inicio, fim, proximo, ativa, criado_em, criado_por) "
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?)", (setor, mes_ref, uf1, ano1, q1, i, f, i, auditoria.agora(), por))
        auditoria.registrar(con, por, "faixa", cursor.lastrowid, "cadastrar", depois={"setor": setor, "mes_ref": mes_ref, "total": f - i + 1})
        return _faixa(con.execute("SELECT * FROM faixa WHERE id = ?", (cursor.lastrowid,)).fetchone())


def definir_ativa(con: sqlite3.Connection, faixa_id: int, ativa: bool, por: str) -> None:
    with transacao(con):
        con.execute("UPDATE faixa SET ativa = ? WHERE id = ?", (1 if ativa else 0, faixa_id))
        auditoria.registrar(con, por, "faixa", faixa_id, "ativar" if ativa else "desativar")


def _livres_da_faixa(con: sqlite3.Connection, faixa_id: int) -> int:
    return con.execute("SELECT COUNT(*) FROM numero_apac WHERE faixa_id = ? AND estado = 'livre'", (faixa_id,)).fetchone()[0]


def situacao(con: sqlite3.Connection, setor: Optional[str] = None) -> List[Dict[str, object]]:
    """Cada faixa com quantos números restam (sequência ainda não usada + números devolvidos)."""
    filtro, parametros = ("WHERE setor = ?", (setor.strip().upper(),)) if setor else ("", ())
    saida = []
    for linha in con.execute(f"SELECT * FROM faixa {filtro} ORDER BY mes_ref DESC, id DESC", parametros).fetchall():
        faixa = _faixa(linha)
        livres = _livres_da_faixa(con, faixa.id)
        saida.append(faixa.como_dict(restantes=(faixa.fim - faixa.proximo + 1) + livres, livres=livres))
    return saida


# ---- reserva, devolução e travamento ---------------------------------------------------------------------

def proximo_numero(con: sqlite3.Connection, ficha_id: Optional[int], setor: str, por: str) -> str:
    """Reserva e devolve o próximo número do setor (primeiro os devolvidos, depois a sequência da faixa mais antiga)."""
    algoritmo = algoritmo_ativo(con)
    if algoritmo is None:
        raise DvNaoCalibrado(
            "O dígito verificador da APAC ainda não foi confirmado. O administrador precisa calibrar a fórmula com números reais.")
    setor = (setor or "").strip().upper()
    with transacao(con):
        livre = con.execute(
            "SELECT n.numero FROM numero_apac n JOIN faixa f ON f.id = n.faixa_id "
            "WHERE n.estado = 'livre' AND f.setor = ? AND f.ativa = 1 ORDER BY f.mes_ref, n.numero LIMIT 1", (setor,)).fetchone()
        agora = auditoria.agora()
        if livre:
            numero = livre["numero"]
            con.execute("UPDATE numero_apac SET estado = 'reservado', ficha_id = ?, atualizado_em = ? WHERE numero = ?",
                        (ficha_id, agora, numero))
        else:
            linha = con.execute(
                "SELECT * FROM faixa WHERE setor = ? AND ativa = 1 AND proximo <= fim ORDER BY mes_ref, id LIMIT 1", (setor,)).fetchone()
            if linha is None:
                raise FaixaEsgotada(f"O setor {setor} não tem mais números de APAC. Cadastre uma nova faixa.")
            faixa = _faixa(linha)
            numero = numero_completo(faixa.uf, faixa.ano, faixa.quinto, faixa.proximo, algoritmo)
            con.execute("UPDATE faixa SET proximo = proximo + 1 WHERE id = ?", (faixa.id,))
            con.execute("INSERT INTO numero_apac (numero, faixa_id, ficha_id, estado, atualizado_em) VALUES (?, ?, ?, 'reservado', ?)",
                        (numero, faixa.id, ficha_id, agora))
        auditoria.registrar(con, por, "numero_apac", numero, "reservar", depois={"ficha": ficha_id})
        return numero


def liberar(con: sqlite3.Connection, numero: str, por: str) -> None:
    """Devolve à faixa o número de uma ficha descartada. Número já **enviado** nunca volta (P-13)."""
    with transacao(con):
        linha = con.execute("SELECT estado FROM numero_apac WHERE numero = ?", (numero,)).fetchone()
        if linha is None:
            return
        if linha["estado"] == "enviado":
            raise ErroNumeracao("Esse número já foi enviado e não pode ser reaproveitado.")
        con.execute("UPDATE numero_apac SET estado = 'livre', ficha_id = NULL, atualizado_em = ? WHERE numero = ?", (auditoria.agora(), numero))
        auditoria.registrar(con, por, "numero_apac", numero, "liberar")


def marcar_enviado(con: sqlite3.Connection, numero: str, por: str) -> None:
    """Trava o número para sempre (a ficha foi enviada)."""
    with transacao(con):
        alterados = con.execute("UPDATE numero_apac SET estado = 'enviado', atualizado_em = ? WHERE numero = ? AND estado = 'reservado'",
                                (auditoria.agora(), numero)).rowcount
        if alterados:
            auditoria.registrar(con, por, "numero_apac", numero, "enviar")


def estado_do_numero(con: sqlite3.Connection, numero: str) -> Optional[str]:
    linha = con.execute("SELECT estado FROM numero_apac WHERE numero = ?", (numero,)).fetchone()
    return linha["estado"] if linha else None
