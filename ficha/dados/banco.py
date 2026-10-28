"""Conexão com o banco: SQLite com chaves estrangeiras, espera por trava e transações explícitas."""
from __future__ import annotations

import sqlite3
from contextlib import contextmanager
from pathlib import Path
from typing import Iterator, Optional, Union

from .esquema import migrar

ESPERA_MS = 10_000


def abrir_banco(caminho: Optional[Union[str, Path]] = None) -> sqlite3.Connection:
    """Abre (criando e migrando, se preciso) o banco. ``":memory:"`` serve para testes."""
    if caminho is None:
        from ..config import caminho_banco

        caminho = caminho_banco()
    if str(caminho) != ":memory:":
        Path(caminho).parent.mkdir(parents=True, exist_ok=True)
    # check_same_thread=False: a janela chama o Python de várias threads; a ponte serializa as chamadas com uma trava
    con = sqlite3.connect(str(caminho), isolation_level=None, timeout=ESPERA_MS / 1000, check_same_thread=False)
    con.row_factory = sqlite3.Row
    con.execute("PRAGMA foreign_keys = ON")
    con.execute(f"PRAGMA busy_timeout = {ESPERA_MS}")
    if str(caminho) != ":memory:":
        con.execute("PRAGMA journal_mode = WAL")
    migrar(con)
    return con


@contextmanager
def transacao(con: sqlite3.Connection) -> Iterator[sqlite3.Connection]:
    """Transação que **reserva a escrita já no início** (``BEGIN IMMEDIATE``): dois escritores nunca se cruzam.

    Aninhada (já dentro de uma transação), apenas participa dela.
    """
    if con.in_transaction:
        yield con
        return
    con.execute("BEGIN IMMEDIATE")
    try:
        yield con
    except BaseException:
        con.execute("ROLLBACK")
        raise
    else:
        con.execute("COMMIT")
