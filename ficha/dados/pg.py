"""PostgreSQL com a mesma interface mínima do ``sqlite3`` que os serviços da ficha usam.

Os serviços escrevem ``con.execute("... ?", (...))``, leem ``linha["coluna"]`` / ``linha[0]``, pedem ``cursor.lastrowid`` e
abrem transações com ``transacao(con)``. Esta camada traduz isso para o PostgreSQL sem mexer nos serviços:

* ``?`` vira ``%s`` e os números vão como texto sem tipo, que o servidor converte para a coluna (o SQLite era frouxo aqui);
* ``LIKE`` vira ``ILIKE`` (o ``LIKE`` do SQLite ignora maiúsculas), ``rowid`` vira ``ordem`` e ``SUM(coluna = 'x')`` vira uma soma de ``CASE``;
* ``INSERT`` em tabela com ``id`` devolve o ``id`` em ``lastrowid``;
* ``BEGIN IMMEDIATE`` vira ``BEGIN`` mais uma trava de aviso: dois escritores nunca se cruzam (por exemplo, ao reservar número de APAC).
"""
from __future__ import annotations

import re
import uuid
from contextlib import contextmanager
from decimal import Decimal
from typing import Any, Iterator, List, Optional, Sequence

import psycopg
from psycopg import errors, pq
from psycopg.adapt import Loader
from psycopg_pool import ConnectionPool

from .esquema_pg import MIGRACOES_PG

ErroIntegridade = errors.IntegrityError

TRAVA_ESCRITA = 7001          # trava de aviso (advisory lock) da transação de escrita
TRAVA_MIGRACAO = 7002
TABELAS_COM_ID = frozenset({"usuario", "paciente", "faixa", "ficha", "lote", "auditoria", "profissional", "resumo_master",
                            "importacao_numeros"})

_ROWID = re.compile(r"\browid\b", re.IGNORECASE)
_LIKE = re.compile(r"\bLIKE\b", re.IGNORECASE)
_SOMA_DE_COMPARACAO = re.compile(r"SUM\(\s*(\w+\s*=\s*'[^']*')\s*\)", re.IGNORECASE)
_JSON_EXTRACT = re.compile(r"json_extract\(\s*(\w+)\s*,\s*'\$((?:\.\w+)+)'\s*\)", re.IGNORECASE)
_INSERT = re.compile(r"\s*INSERT\s+INTO\s+(\w+)", re.IGNORECASE)
_NUMERO_INTEIRO = re.compile(r"-?\d+")


def _soma_de_case(achado: "re.Match[str]") -> str:
    return f"SUM(CASE WHEN {achado.group(1)} THEN 1 ELSE 0 END)"


def _caminho_json(achado: "re.Match[str]") -> str:
    """``json_extract(dados, '$.a.b')`` -> ``(dados::json->'a'->>'b')`` (texto, como no SQLite)."""
    chaves = achado.group(2).strip(".").split(".")
    meio = "".join(f"->'{chave}'" for chave in chaves[:-1])
    return f"({achado.group(1)}::json{meio}->>'{chaves[-1]}')"


class Linha(tuple):
    """Uma linha do resultado: acessa por posição (``linha[0]``) e por nome (``linha["coluna"]``); ``dict(linha)`` funciona."""

    def __new__(cls, colunas: Sequence[str], valores: Sequence[Any]) -> "Linha":
        linha = super().__new__(cls, valores)
        linha._colunas = tuple(colunas)
        return linha

    def keys(self) -> List[str]:
        return list(self._colunas)

    def __getitem__(self, chave: Any) -> Any:
        if isinstance(chave, str):
            try:
                return super().__getitem__(self._colunas.index(chave))
            except ValueError:
                raise IndexError(f"No item with that key: {chave}") from None
        return super().__getitem__(chave)


def _fabrica_de_linhas(cursor: Any):
    colunas = tuple(c.name for c in (cursor.description or ()))
    return lambda valores: Linha(colunas, valores)


class _NumericoComoNumero(Loader):
    """``SUM`` de inteiro chega como ``numeric``: volta como número comum (a página recebe JSON)."""

    def load(self, data: Any) -> Any:
        texto = bytes(data).decode()
        return int(texto) if _NUMERO_INTEIRO.fullmatch(texto) else float(texto)


def _configurar(raw: Any) -> None:
    raw.adapters.register_loader("numeric", _NumericoComoNumero)
    raw.row_factory = _fabrica_de_linhas


def traduzir(sql: str, parametros: Optional[Sequence[Any]]) -> str:
    """O SQL do SQLite no dialeto do PostgreSQL (``?`` -> ``%s``, ``LIKE`` -> ``ILIKE``, ``rowid`` -> ``ordem``)."""
    sql = _JSON_EXTRACT.sub(_caminho_json, _SOMA_DE_COMPARACAO.sub(_soma_de_case, _LIKE.sub("ILIKE", _ROWID.sub("ordem", sql))))
    com_parametros = parametros is not None
    saida: List[str] = []
    entre_aspas = False
    for letra in sql:
        if letra == "'":
            entre_aspas = not entre_aspas
        if not entre_aspas and letra == "?":
            saida.append("%s")
        elif com_parametros and letra == "%":
            saida.append("%%")
        else:
            saida.append(letra)
    texto = "".join(saida)
    achou = _INSERT.match(texto)
    if achou and achou.group(1).lower() in TABELAS_COM_ID and "returning" not in texto.lower():
        texto = texto.rstrip().rstrip(";") + " RETURNING id"
    return texto


def _valor(v: Any) -> Any:
    """Números e booleanos seguem como texto sem tipo: o PostgreSQL os converte para o tipo da coluna."""
    if isinstance(v, (bool, int, float, Decimal)):
        return str(int(v)) if isinstance(v, bool) else str(v)
    return v


class Cursor:
    def __init__(self, cursor: Any, lastrowid: Optional[int] = None) -> None:
        self._cursor = cursor
        self.lastrowid = lastrowid

    @property
    def rowcount(self) -> int:
        return self._cursor.rowcount

    def fetchone(self) -> Optional[Linha]:
        return self._cursor.fetchone() if self._cursor.description else None

    def fetchall(self) -> List[Linha]:
        return self._cursor.fetchall() if self._cursor.description else []

    def fetchmany(self, n: int = 1) -> List[Linha]:
        return self._cursor.fetchmany(n) if self._cursor.description else []

    def __iter__(self) -> Iterator[Linha]:
        return iter(self.fetchall())

    def close(self) -> None:
        self._cursor.close()


class Conexao:
    """Envolve uma conexão do psycopg (em ``autocommit``; as transações são explícitas, como no SQLite)."""

    def __init__(self, raw: Any, ao_fechar: Any = None) -> None:
        self._raw = raw
        self._ao_fechar = ao_fechar

    @property
    def in_transaction(self) -> bool:
        return self._raw.info.transaction_status != pq.TransactionStatus.IDLE

    def execute(self, sql: str, parametros: Optional[Sequence[Any]] = None) -> Cursor:
        if sql.strip().rstrip(";").upper() == "BEGIN IMMEDIATE":
            self._raw.execute("BEGIN")
            self._raw.execute("SELECT pg_advisory_xact_lock(%s)", (TRAVA_ESCRITA,))
            return Cursor(self._raw.cursor())
        parametros = tuple(_valor(p) for p in parametros) if parametros is not None and len(parametros) else None
        texto = traduzir(sql, parametros)
        cursor = self._raw.execute(texto, parametros)
        lastrowid = None
        if texto.endswith(" RETURNING id") and cursor.description:
            registro = cursor.fetchone()
            lastrowid = registro[0] if registro else None
        return Cursor(cursor, lastrowid)

    def executemany(self, sql: str, lote: Sequence[Sequence[Any]]) -> None:
        texto = traduzir(sql, ())
        with self._raw.cursor() as cursor:
            cursor.executemany(texto, [tuple(_valor(p) for p in linha) for linha in lote])

    def close(self) -> None:
        if self._ao_fechar is not None:
            self._ao_fechar(self)
        self._raw.close()

    def __enter__(self) -> "Conexao":
        return self

    def __exit__(self, *_: Any) -> None:
        return None


def _migrar(con: Conexao) -> int:
    """Aplica as migrações que faltam (uma por vez, inteira ou nenhuma) e devolve a versão final."""
    raw = con._raw
    raw.execute("SELECT pg_advisory_lock(%s)", (TRAVA_MIGRACAO,))
    try:
        raw.execute("CREATE TABLE IF NOT EXISTS esquema_versao (versao INTEGER NOT NULL)")
        versao = raw.execute("SELECT COALESCE(MAX(versao), 0) FROM esquema_versao").fetchone()[0]
        for numero, script in enumerate(MIGRACOES_PG, start=1):
            if numero <= versao:
                continue
            raw.execute("BEGIN")
            try:
                raw.execute(script)
                raw.execute("INSERT INTO esquema_versao (versao) VALUES (%s)", (numero,))
            except BaseException:
                raw.execute("ROLLBACK")
                raise
            raw.execute("COMMIT")
        return int(raw.execute("SELECT COALESCE(MAX(versao), 0) FROM esquema_versao").fetchone()[0])
    finally:
        raw.execute("SELECT pg_advisory_unlock(%s)", (TRAVA_MIGRACAO,))


def _conectar(url: str) -> Any:
    raw = psycopg.connect(url, autocommit=True)
    _configurar(raw)
    return raw


def abrir(url: str, esquema_temporario: bool = False) -> Conexao:
    """Conexão única, com o banco já migrado. ``esquema_temporario`` cria um esquema só dela (testes) e o apaga ao fechar."""
    raw = _conectar(url)
    nome = ""
    if esquema_temporario:
        nome = "t_" + uuid.uuid4().hex[:12]
        raw.execute(f"CREATE SCHEMA {nome}")
        raw.execute(f"SET search_path TO {nome}")

    def apagar(_: Conexao) -> None:
        if nome and not raw.closed:
            raw.execute(f"DROP SCHEMA IF EXISTS {nome} CASCADE")

    con = Conexao(raw, apagar if nome else None)
    _migrar(con)
    return con


class PoolPg:
    """Várias conexões para o servidor web: uma por requisição (``with pool.conexao() as con``)."""

    def __init__(self, url: str, maximo: int = 10) -> None:
        abrir(url).close()                                  # cria/migra o esquema antes de aceitar requisições
        self._pool = ConnectionPool(url, min_size=1, max_size=maximo, kwargs={"autocommit": True}, configure=_configurar,
                                    open=True, name="penna")

    @contextmanager
    def conexao(self) -> Iterator[Conexao]:
        with self._pool.connection() as raw:
            yield Conexao(raw)

    def saudavel(self) -> bool:
        try:
            with self.conexao() as con:
                return con.execute("SELECT 1").fetchone()[0] == 1
        except psycopg.Error:
            return False

    def fechar(self) -> None:
        self._pool.close()
