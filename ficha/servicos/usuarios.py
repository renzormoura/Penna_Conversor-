"""Usuários e perfis (login e senha). Senhas guardadas com scrypt (memória-dura) e sal próprio.

Perfis (D-35): ``digitador`` (vê só o próprio setor), ``analista`` (vê todos os setores e reabre fichas) e
``administrador`` (tudo, mais cadastro de usuários, importação de numerações e configuração). O ``master`` só recebe os totais
que o analista envia (D-35): nunca vê ficha, paciente nem setor.
"""
from __future__ import annotations

import hashlib
import hmac
import os
import sqlite3
from dataclasses import dataclass
from typing import Optional

from ..dados import erros_de_integridade, transacao
from . import auditoria

PERFIS = ("digitador", "analista", "administrador", "master")
SENHA_MINIMA = 8
_N, _R, _P = 2 ** 14, 8, 1


class ErroUsuario(Exception):
    """Dado de usuário inválido (mensagem própria para a tela)."""


class AcessoRecusado(Exception):
    """Login ou senha incorretos, ou usuário desativado."""


@dataclass(frozen=True)
class Usuario:
    id: int
    login: str
    nome: str
    perfil: str
    setor: str

    @property
    def ve_todos_os_setores(self) -> bool:
        return self.perfil in ("analista", "administrador")

    @property
    def administra(self) -> bool:
        return self.perfil == "administrador"

    @property
    def reabre_fichas(self) -> bool:
        return self.perfil in ("analista", "administrador")

    @property
    def somente_totais(self) -> bool:
        return self.perfil == "master"


def _hash(senha: str, sal: bytes) -> str:
    return hashlib.scrypt(senha.encode("utf-8"), salt=sal, n=_N, r=_R, p=_P, dklen=32).hex()


def _de_linha(linha: sqlite3.Row) -> Usuario:
    return Usuario(linha["id"], linha["login"], linha["nome"], linha["perfil"], linha["setor"])


def existe_algum(con: sqlite3.Connection) -> bool:
    return con.execute("SELECT 1 FROM usuario LIMIT 1").fetchone() is not None


def criar(
    con: sqlite3.Connection, login: str, nome: str, senha: str, perfil: str, setor: str = "", por: str = "sistema",
) -> Usuario:
    login = (login or "").strip().lower()
    nome = (nome or "").strip()
    setor = (setor or "").strip().upper()
    if not login or not nome:
        raise ErroUsuario("Informe o login e o nome.")
    if perfil not in PERFIS:
        raise ErroUsuario("Perfil inválido.")
    if len(senha or "") < SENHA_MINIMA:
        raise ErroUsuario(f"A senha precisa ter pelo menos {SENHA_MINIMA} caracteres.")
    if perfil == "digitador" and not setor:
        raise ErroUsuario("O digitador precisa de um setor.")
    sal = os.urandom(16)
    with transacao(con):
        try:
            cursor = con.execute(
                "INSERT INTO usuario (login, nome, perfil, setor, sal, hash, criado_em) VALUES (?, ?, ?, ?, ?, ?, ?)",
                (login, nome, perfil, setor, sal.hex(), _hash(senha, sal), auditoria.agora()))
        except erros_de_integridade():
            raise ErroUsuario("Já existe um usuário com esse login.") from None
        auditoria.registrar(con, por, "usuario", cursor.lastrowid, "criar", depois={"login": login, "perfil": perfil, "setor": setor})
    return Usuario(cursor.lastrowid, login, nome, perfil, setor)


def entrar(con: sqlite3.Connection, login: str, senha: str) -> Usuario:
    """Confere login e senha (sempre faz o cálculo, para não revelar se o login existe pelo tempo de resposta)."""
    linha = con.execute("SELECT * FROM usuario WHERE login = ?", ((login or "").strip().lower(),)).fetchone()
    sal = bytes.fromhex(linha["sal"]) if linha else b"\0" * 16
    calculado = _hash(senha or "", sal)
    correto = hmac.compare_digest(calculado, linha["hash"] if linha else "0" * 64)
    if not linha or not correto or not linha["ativo"]:
        raise AcessoRecusado("Login ou senha incorretos.")
    auditoria.registrar(con, linha["login"], "usuario", linha["id"], "entrar")
    return _de_linha(linha)


def trocar_senha(con: sqlite3.Connection, login: str, senha_atual: str, nova: str) -> None:
    entrar(con, login, senha_atual)
    if len(nova or "") < SENHA_MINIMA:
        raise ErroUsuario(f"A senha precisa ter pelo menos {SENHA_MINIMA} caracteres.")
    sal = os.urandom(16)
    with transacao(con):
        con.execute("UPDATE usuario SET sal = ?, hash = ? WHERE login = ?", (sal.hex(), _hash(nova, sal), login.strip().lower()))
        auditoria.registrar(con, login, "usuario", login, "trocar_senha")


def redefinir_senha(con: sqlite3.Connection, login: str, nova: str, por: str) -> None:
    """O administrador define uma senha nova (esquecimento)."""
    if len(nova or "") < SENHA_MINIMA:
        raise ErroUsuario(f"A senha precisa ter pelo menos {SENHA_MINIMA} caracteres.")
    sal = os.urandom(16)
    with transacao(con):
        alterados = con.execute("UPDATE usuario SET sal = ?, hash = ? WHERE login = ?",
                                (sal.hex(), _hash(nova, sal), login.strip().lower())).rowcount
        if not alterados:
            raise ErroUsuario("Usuário não encontrado.")
        auditoria.registrar(con, por, "usuario", login, "redefinir_senha")


def definir_ativo(con: sqlite3.Connection, login: str, ativo: bool, por: str) -> None:
    """Revoga (ou devolve) o acesso. Nunca deixa o sistema sem administrador ativo."""
    with transacao(con):
        linha = con.execute("SELECT * FROM usuario WHERE login = ?", (login.strip().lower(),)).fetchone()
        if not linha:
            raise ErroUsuario("Usuário não encontrado.")
        if not ativo and linha["perfil"] == "administrador":
            restantes = con.execute(
                "SELECT COUNT(*) FROM usuario WHERE perfil = 'administrador' AND ativo = 1 AND id != ?", (linha["id"],)).fetchone()[0]
            if not restantes:
                raise ErroUsuario("Precisa existir pelo menos um administrador ativo.")
        con.execute("UPDATE usuario SET ativo = ? WHERE id = ?", (1 if ativo else 0, linha["id"]))
        auditoria.registrar(con, por, "usuario", linha["id"], "ativar" if ativo else "revogar")


def listar(con: sqlite3.Connection) -> list:
    return [
        {"login": r["login"], "nome": r["nome"], "perfil": r["perfil"], "setor": r["setor"], "ativo": bool(r["ativo"])}
        for r in con.execute("SELECT * FROM usuario ORDER BY nome").fetchall()
    ]


def obter(con: sqlite3.Connection, login: str) -> Optional[Usuario]:
    linha = con.execute("SELECT * FROM usuario WHERE login = ? AND ativo = 1", (login.strip().lower(),)).fetchone()
    return _de_linha(linha) if linha else None
