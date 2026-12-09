"""Vetor do esquema do banco (F3): o que o PostgreSQL diz do esquema que o Python (``esquema_pg``) cria.

``python -m paridade.gerar_banco`` sobe um PostgreSQL descartável no Docker (``postgres:17-alpine``, já presente na
máquina; nada é baixado), aplica as migrações do Python como o ``ficha.dados.pg._migrar`` faz, roda as consultas de
``CONSULTAS`` e grava ``esperado/vetores/banco/esquema.json`` com as consultas e as linhas que cada uma devolveu. O Java
(Flyway) cria o esquema no seu próprio conteiner, roda as MESMAS consultas e compara: diferença = teste vermelho.

É um gerador à parte do ``gerar_esperado`` porque precisa do Docker; o resultado vai para o repositório.
"""
from __future__ import annotations

import json
import subprocess
import time
from pathlib import Path
from typing import Any, Dict, List

import psycopg

from ficha.dados.esquema_pg import MIGRACOES_PG

IMAGEM = "postgres:17-alpine"
SENHA = "teste"          # do conteiner descartável, que só escuta em 127.0.0.1 e some ao terminar

# Sem a tabela do Flyway (só existe no Java) e com o nome das tabelas qualificado pelo esquema corrente.
CONSULTAS: Dict[str, str] = {
    "tabelas": "SELECT table_name FROM information_schema.tables WHERE table_schema = current_schema() "
               "AND table_name <> 'flyway_schema_history' ORDER BY 1",
    "colunas": "SELECT table_name, column_name, ordinal_position, data_type, is_nullable, column_default, is_identity, "
               "identity_generation FROM information_schema.columns WHERE table_schema = current_schema() "
               "AND table_name <> 'flyway_schema_history' ORDER BY 1, 3",
    "restricoes": "SELECT conrelid::regclass::text, conname, contype::text, pg_get_constraintdef(oid) FROM pg_constraint "
                  "WHERE connamespace = current_schema()::regnamespace "
                  "AND conrelid::regclass::text <> 'flyway_schema_history' ORDER BY 1, 2",
    "indices": "SELECT tablename, indexname, indexdef FROM pg_indexes WHERE schemaname = current_schema() "
               "AND tablename <> 'flyway_schema_history' ORDER BY 1, 2",
    "gatilhos": "SELECT tgrelid::regclass::text, tgname, pg_get_triggerdef(oid) FROM pg_trigger "
                "WHERE NOT tgisinternal AND tgrelid::regclass::text <> 'flyway_schema_history' ORDER BY 1, 2",
    "funcoes": "SELECT proname, prosrc FROM pg_proc WHERE pronamespace = current_schema()::regnamespace ORDER BY 1",
    "versao": "SELECT versao FROM esquema_versao ORDER BY 1",
}


def _docker(*args: str) -> str:
    return subprocess.run(["docker", *args], check=True, capture_output=True, text=True).stdout.strip()


def migrar(url: str) -> None:
    """As migrações do Python, uma por vez, como o ``_migrar`` do ``ficha.dados.pg``."""
    with psycopg.connect(url, autocommit=True) as raw:
        raw.execute("CREATE TABLE IF NOT EXISTS esquema_versao (versao INTEGER NOT NULL)")
        for numero, script in enumerate(MIGRACOES_PG, start=1):
            raw.execute("BEGIN")
            raw.execute(script)
            raw.execute("INSERT INTO esquema_versao (versao) VALUES (%s)", (numero,))
            raw.execute("COMMIT")


def consultar(url: str) -> Dict[str, List[List[Any]]]:
    with psycopg.connect(url, autocommit=True) as raw:
        return {nome: [[None if v is None else str(v) for v in linha] for linha in raw.execute(sql).fetchall()]
                for nome, sql in CONSULTAS.items()}


def gerar(pasta: Path) -> None:
    conteiner = _docker("run", "-d", "--rm", "-p", "127.0.0.1::5432", "-e", f"POSTGRES_PASSWORD={SENHA}", IMAGEM)
    try:
        porta = _docker("port", conteiner, "5432/tcp").splitlines()[0].rsplit(":", 1)[1]
        url = f"postgresql://postgres:{SENHA}@127.0.0.1:{porta}/postgres"
        for _ in range(60):
            try:
                psycopg.connect(url, connect_timeout=2).close()
                break
            except psycopg.OperationalError:
                time.sleep(1)
        migrar(url)
        resultado = consultar(url)
    finally:
        subprocess.run(["docker", "rm", "-f", conteiner], capture_output=True, check=False)
    pasta.mkdir(parents=True, exist_ok=True)
    (pasta / "esquema.json").write_text(
        json.dumps({"imagem": IMAGEM, "consultas": CONSULTAS, "resultado": resultado}, ensure_ascii=False, indent=1)
        + "\n", encoding="utf-8", newline="\n")
