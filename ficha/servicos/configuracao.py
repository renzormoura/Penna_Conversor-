"""Configurações da ficha guardadas no banco (autorizador, validade da APAC, competência de trabalho)."""
from __future__ import annotations

import sqlite3
from datetime import date
from typing import Dict

from ..dados import transacao
from . import auditoria

PADROES: Dict[str, str] = {
    "validade_meses": "3",          # validade normal da APAC: 3 competências (notas do DATASUS, 04/2026) — P-18
    "autorizador_nome": "",
    "autorizador_cns": "",
    "autorizador_cpf": "",
    "tipo_apac": "",                # vazio = o padrão do penna_config.json
    "competencia_trabalho": "",     # vazio = o mês atual
    "tema": "escuro",
}


def obter(con: sqlite3.Connection, chave: str) -> str:
    linha = con.execute("SELECT valor FROM configuracao WHERE chave = ?", (chave,)).fetchone()
    return linha["valor"] if linha else PADROES.get(chave, "")


def todas(con: sqlite3.Connection) -> Dict[str, str]:
    return {chave: obter(con, chave) for chave in PADROES}


def definir(con: sqlite3.Connection, chave: str, valor: str, por: str) -> None:
    if chave not in PADROES:
        raise KeyError(chave)
    antes = obter(con, chave)
    if antes == valor:
        return
    with transacao(con):
        con.execute("INSERT INTO configuracao (chave, valor) VALUES (?, ?) ON CONFLICT(chave) DO UPDATE SET valor = excluded.valor",
                    (chave, valor))
        auditoria.registrar(con, por, "configuracao", chave, "definir", antes=antes, depois=valor)


def competencia_de_trabalho(con: sqlite3.Connection, hoje: date | None = None) -> str:
    """A competência em que a equipe está digitando (``AAAAMM``); sem escolha, o mês atual."""
    escolhida = obter(con, "competencia_trabalho")
    return escolhida or (hoje or date.today()).strftime("%Y%m")
