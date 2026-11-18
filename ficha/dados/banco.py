"""Conexão com o banco: SQLite com chaves estrangeiras, espera por trava e transações explícitas."""
from __future__ import annotations

import importlib
import os
import sqlite3
from contextlib import contextmanager
from pathlib import Path
from typing import Any, Iterator, Optional, Tuple, Union

from .esquema import migrar

ESPERA_MS = 10_000
VARIAVEL_TESTE_PG = "PENNA_TESTE_PG"


def _pg() -> Any:
    """O módulo do PostgreSQL só é carregado quando preciso (o programa instalado não leva o psycopg)."""
    return importlib.import_module("ficha.dados.pg")


def erros_de_integridade() -> Tuple[type, ...]:
    """Exceções de violação de unicidade/chave, do SQLite e (se estiver instalado) do PostgreSQL."""
    try:
        return (sqlite3.IntegrityError, _pg().ErroIntegridade)
    except ImportError:
        return (sqlite3.IntegrityError,)


def abrir_banco(caminho: Optional[Union[str, Path]] = None) -> Any:
    """Abre (criando e migrando, se preciso) o banco. ``":memory:"`` serve para testes.

    Um endereço ``postgresql://...`` abre o PostgreSQL do servidor (Penna Web). Com a variável ``PENNA_TESTE_PG``, o
    ``":memory:"`` dos testes vira um esquema temporário nesse PostgreSQL (para rodar a mesma bateria nos dois bancos).
    """
    texto = str(caminho) if caminho is not None else ""
    if texto.startswith(("postgresql://", "postgres://")):
        return _pg().abrir(texto)
    if texto == ":memory:" and os.environ.get(VARIAVEL_TESTE_PG):
        return _pg().abrir(os.environ[VARIAVEL_TESTE_PG], esquema_temporario=True)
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
def transacao(con: Any) -> Iterator[Any]:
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
