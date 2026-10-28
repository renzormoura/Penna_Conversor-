"""Profissionais que executam e solicitam os procedimentos (escolhidos numa lista; o último usado vem marcado)."""
from __future__ import annotations

import sqlite3
from typing import Any, Dict, List, Optional

from ..dados import transacao
from . import auditoria
from .normalizacao import cns_valido, cpf_valido, normalizar_cns, normalizar_cpf, so_digitos

CAMPOS = ("nome", "cns", "cpf", "cbo", "cnes", "equipe", "area")


class ErroProfissional(Exception):
    pass


def salvar(con: sqlite3.Connection, dados: Dict[str, Any], por: str, profissional_id: Optional[int] = None) -> int:
    d = {c: str(dados.get(c) or "").strip() for c in CAMPOS}
    d["nome"] = " ".join(d["nome"].split()).upper()
    d["cns"] = normalizar_cns(d["cns"])
    d["cpf"] = normalizar_cpf(d["cpf"])
    d["cbo"] = so_digitos(d["cbo"])
    d["cnes"] = so_digitos(d["cnes"])
    if not d["nome"]:
        raise ErroProfissional("Informe o nome do profissional.")
    if d["cns"] and not cns_valido(d["cns"]):
        raise ErroProfissional("CNS do profissional inválido.")
    if d["cpf"] and not cpf_valido(d["cpf"]):
        raise ErroProfissional("CPF do profissional inválido.")
    if len(d["cbo"]) != 6:
        raise ErroProfissional("O CBO tem 6 dígitos.")
    with transacao(con):
        if profissional_id:
            con.execute(f"UPDATE profissional SET {', '.join(c + ' = ?' for c in CAMPOS)} WHERE id = ?",
                        (*[d[c] for c in CAMPOS], profissional_id))
            auditoria.registrar(con, por, "profissional", profissional_id, "alterar", depois={"nome": d["nome"], "cbo": d["cbo"]})
            return profissional_id
        cursor = con.execute(f"INSERT INTO profissional ({', '.join(CAMPOS)}) VALUES ({', '.join('?' for _ in CAMPOS)})",
                             tuple(d[c] for c in CAMPOS))
        auditoria.registrar(con, por, "profissional", cursor.lastrowid, "criar", depois={"nome": d["nome"], "cbo": d["cbo"]})
        return cursor.lastrowid


def definir_ativo(con: sqlite3.Connection, profissional_id: int, ativo: bool, por: str) -> None:
    with transacao(con):
        con.execute("UPDATE profissional SET ativo = ? WHERE id = ?", (1 if ativo else 0, profissional_id))
        auditoria.registrar(con, por, "profissional", profissional_id, "ativar" if ativo else "desativar")


def obter(con: sqlite3.Connection, profissional_id: int) -> Optional[Dict[str, Any]]:
    linha = con.execute("SELECT * FROM profissional WHERE id = ?", (profissional_id,)).fetchone()
    return dict(linha) if linha else None


def listar(con: sqlite3.Connection, so_ativos: bool = True) -> List[Dict[str, Any]]:
    filtro = "WHERE ativo = 1" if so_ativos else ""
    return [dict(r) for r in con.execute(f"SELECT * FROM profissional {filtro} ORDER BY nome").fetchall()]
