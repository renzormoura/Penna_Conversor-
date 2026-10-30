"""Esquema do banco (SQLite agora; escrito para migrar para PostgreSQL sem mudar o desenho).

A versão do esquema fica em ``PRAGMA user_version``; cada migração só acrescenta. Datas e horas são
texto ISO (``AAAA-MM-DD`` / ``AAAA-MM-DDTHH:MM:SS``); a data de nascimento do paciente é ``AAAAMMDD``,
como no TXT.
"""
from __future__ import annotations

import sqlite3
from typing import List

MIGRACOES: List[str] = [
    # ---- 1: tabelas iniciais
    """
    CREATE TABLE usuario (
        id            INTEGER PRIMARY KEY,
        login         TEXT NOT NULL UNIQUE,
        nome          TEXT NOT NULL,
        perfil        TEXT NOT NULL CHECK (perfil IN ('digitador', 'analista', 'administrador')),
        setor         TEXT NOT NULL DEFAULT '',
        sal           TEXT NOT NULL,
        hash          TEXT NOT NULL,
        ativo         INTEGER NOT NULL DEFAULT 1,
        criado_em     TEXT NOT NULL
    );

    CREATE TABLE paciente (
        id             INTEGER PRIMARY KEY,
        cpf            TEXT UNIQUE,
        cns            TEXT,
        nome           TEXT NOT NULL,
        nome_norm      TEXT NOT NULL,
        mae            TEXT NOT NULL DEFAULT '',
        mae_norm       TEXT NOT NULL DEFAULT '',
        nascimento     TEXT NOT NULL DEFAULT '',
        sexo           TEXT NOT NULL DEFAULT '',
        raca           TEXT NOT NULL DEFAULT '',
        etnia          TEXT NOT NULL DEFAULT '',
        nacionalidade  TEXT NOT NULL DEFAULT '',
        situacao_rua   TEXT NOT NULL DEFAULT '',
        cep            TEXT NOT NULL DEFAULT '',
        logradouro     TEXT NOT NULL DEFAULT '',
        cod_logradouro TEXT NOT NULL DEFAULT '081',
        numero         TEXT NOT NULL DEFAULT '',
        complemento    TEXT NOT NULL DEFAULT '',
        bairro         TEXT NOT NULL DEFAULT '',
        municipio_ibge TEXT NOT NULL DEFAULT '',
        municipio_nome TEXT NOT NULL DEFAULT '',
        telefone       TEXT NOT NULL DEFAULT '',
        email          TEXT NOT NULL DEFAULT '',
        prontuario     TEXT NOT NULL DEFAULT '',
        responsavel    TEXT NOT NULL DEFAULT '',
        origem         TEXT NOT NULL DEFAULT 'ficha',
        criado_em      TEXT NOT NULL,
        atualizado_em  TEXT NOT NULL,
        atualizado_por TEXT NOT NULL DEFAULT ''
    );
    CREATE INDEX paciente_cns ON paciente (cns);
    CREATE INDEX paciente_nome ON paciente (nome_norm);
    CREATE INDEX paciente_mae ON paciente (mae_norm);
    CREATE INDEX paciente_nasc ON paciente (nascimento);

    CREATE TABLE faixa (
        id         INTEGER PRIMARY KEY,
        setor      TEXT NOT NULL,
        mes_ref    TEXT NOT NULL,
        uf         TEXT NOT NULL,
        ano        TEXT NOT NULL,
        quinto     TEXT NOT NULL,
        inicio     INTEGER NOT NULL,
        fim        INTEGER NOT NULL,
        proximo    INTEGER NOT NULL,
        ativa      INTEGER NOT NULL DEFAULT 1,
        criado_em  TEXT NOT NULL,
        criado_por TEXT NOT NULL DEFAULT '',
        CHECK (inicio <= fim)
    );

    CREATE TABLE numero_apac (
        numero    TEXT PRIMARY KEY,
        faixa_id  INTEGER NOT NULL REFERENCES faixa (id),
        ficha_id  INTEGER,
        estado    TEXT NOT NULL CHECK (estado IN ('reservado', 'enviado', 'livre')),
        atualizado_em TEXT NOT NULL
    );

    CREATE TABLE ficha (
        id             INTEGER PRIMARY KEY,
        paciente_id    INTEGER NOT NULL REFERENCES paciente (id),
        setor          TEXT NOT NULL,
        estado         TEXT NOT NULL CHECK (estado IN ('rascunho', 'pronta', 'enviada', 'em_conferencia', 'fechada', 'descartada')),
        numero_apac    TEXT NOT NULL DEFAULT '',
        competencia    TEXT NOT NULL DEFAULT '',
        dados          TEXT NOT NULL,
        lote_id        INTEGER,
        criado_em      TEXT NOT NULL,
        criado_por     TEXT NOT NULL DEFAULT '',
        atualizado_em  TEXT NOT NULL,
        atualizado_por TEXT NOT NULL DEFAULT '',
        segundos_digitacao INTEGER NOT NULL DEFAULT 0
    );
    CREATE INDEX ficha_estado ON ficha (setor, estado, competencia);
    CREATE INDEX ficha_paciente ON ficha (paciente_id);

    CREATE TABLE lote (
        id          INTEGER PRIMARY KEY,
        setor       TEXT NOT NULL,
        competencia TEXT NOT NULL,
        estado      TEXT NOT NULL DEFAULT 'enviado',
        arquivos    TEXT NOT NULL DEFAULT '',
        total       INTEGER NOT NULL DEFAULT 0,
        criado_em   TEXT NOT NULL,
        criado_por  TEXT NOT NULL DEFAULT ''
    );

    CREATE TABLE auditoria (
        id         INTEGER PRIMARY KEY,
        quando     TEXT NOT NULL,
        usuario    TEXT NOT NULL,
        entidade   TEXT NOT NULL,
        entidade_id TEXT NOT NULL,
        acao       TEXT NOT NULL,
        antes      TEXT NOT NULL DEFAULT '',
        depois     TEXT NOT NULL DEFAULT ''
    );
    CREATE INDEX auditoria_entidade ON auditoria (entidade, entidade_id);

    CREATE TABLE configuracao (
        chave TEXT PRIMARY KEY,
        valor TEXT NOT NULL
    );

    CREATE TABLE profissional (
        id     INTEGER PRIMARY KEY,
        nome   TEXT NOT NULL,
        cns    TEXT NOT NULL DEFAULT '',
        cpf    TEXT NOT NULL DEFAULT '',
        cbo    TEXT NOT NULL DEFAULT '',
        cnes   TEXT NOT NULL DEFAULT '',
        equipe TEXT NOT NULL DEFAULT '',
        area   TEXT NOT NULL DEFAULT '',
        ativo  INTEGER NOT NULL DEFAULT 1
    );

    -- só acrescenta: a auditoria nunca é alterada nem apagada
    CREATE TRIGGER auditoria_sem_update BEFORE UPDATE ON auditoria
        BEGIN SELECT RAISE(ABORT, 'a auditoria só recebe acréscimos'); END;
    CREATE TRIGGER auditoria_sem_delete BEFORE DELETE ON auditoria
        BEGIN SELECT RAISE(ABORT, 'a auditoria só recebe acréscimos'); END;
    """,
    # ---- 2: perfil "master" (só recebe totais) e os resumos que o analista envia a ele
    """
    CREATE TABLE usuario_novo (
        id            INTEGER PRIMARY KEY,
        login         TEXT NOT NULL UNIQUE,
        nome          TEXT NOT NULL,
        perfil        TEXT NOT NULL CHECK (perfil IN ('digitador', 'analista', 'administrador', 'master')),
        setor         TEXT NOT NULL DEFAULT '',
        sal           TEXT NOT NULL,
        hash          TEXT NOT NULL,
        ativo         INTEGER NOT NULL DEFAULT 1,
        criado_em     TEXT NOT NULL
    );
    INSERT INTO usuario_novo (id, login, nome, perfil, setor, sal, hash, ativo, criado_em)
        SELECT id, login, nome, perfil, setor, sal, hash, ativo, criado_em FROM usuario;
    DROP TABLE usuario;
    ALTER TABLE usuario_novo RENAME TO usuario;

    -- cada envio guarda uma foto dos totais (sem nenhum dado de paciente); o master só enxerga isto
    CREATE TABLE resumo_master (
        id           INTEGER PRIMARY KEY,
        competencia  TEXT NOT NULL,
        dados        TEXT NOT NULL,
        enviado_por  TEXT NOT NULL,
        enviado_em   TEXT NOT NULL
    );
    CREATE INDEX resumo_master_competencia ON resumo_master (competencia, id);
    """,
    # ---- 3: estoque de números de APAC importados dos TXT da Secretaria, separados por mês
    """
    CREATE TABLE importacao_numeros (
        id          INTEGER PRIMARY KEY,
        arquivo     TEXT NOT NULL,
        titulo      TEXT NOT NULL DEFAULT '',
        competencia TEXT NOT NULL,
        total       INTEGER NOT NULL DEFAULT 0,
        existentes  INTEGER NOT NULL DEFAULT 0,
        ja_utilizado INTEGER NOT NULL DEFAULT 0,
        criado_em   TEXT NOT NULL,
        criado_por  TEXT NOT NULL DEFAULT ''
    );

    CREATE TABLE numero (
        numero        TEXT PRIMARY KEY,
        tipo          TEXT NOT NULL,
        competencia   TEXT NOT NULL,
        importacao_id INTEGER REFERENCES importacao_numeros (id),
        estado        TEXT NOT NULL CHECK (estado IN ('livre', 'reservado', 'enviado', 'usado_fora', 'bloqueado')),
        setor         TEXT NOT NULL DEFAULT '',
        ficha_id      INTEGER,
        atualizado_em TEXT NOT NULL
    );
    CREATE INDEX numero_busca ON numero (competencia, tipo, estado);
    """,
]


def versao_atual(con: sqlite3.Connection) -> int:
    return int(con.execute("PRAGMA user_version").fetchone()[0])


def migrar(con: sqlite3.Connection) -> int:
    """Aplica as migrações que faltam e devolve a versão final. Cada uma roda inteira ou nenhuma."""
    versao = versao_atual(con)
    for numero, script in enumerate(MIGRACOES, start=1):
        if numero <= versao:
            continue
        try:
            con.executescript("BEGIN;\n" + script + f"\nPRAGMA user_version = {numero};\nCOMMIT;")
        except Exception:
            if con.in_transaction:
                con.execute("ROLLBACK")
            raise
    return versao_atual(con)
