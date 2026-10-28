"""Trilha de auditoria: quem fez o quê e quando. Só recebe acréscimos (o banco impede alterar e apagar)."""
from __future__ import annotations

import json
import sqlite3
from datetime import datetime
from typing import Any, Dict, List, Optional


def agora() -> str:
    return datetime.now().strftime("%Y-%m-%dT%H:%M:%S")


def _texto(valor: Any) -> str:
    if valor is None or valor == "":
        return ""
    return valor if isinstance(valor, str) else json.dumps(valor, ensure_ascii=False, sort_keys=True, default=str)


def registrar(
    con: sqlite3.Connection, usuario: str, entidade: str, entidade_id: Any, acao: str,
    antes: Any = None, depois: Any = None,
) -> None:
    """Grava um fato. ``antes``/``depois`` aceitam texto ou dicionário (guardado como JSON)."""
    con.execute(
        "INSERT INTO auditoria (quando, usuario, entidade, entidade_id, acao, antes, depois) VALUES (?, ?, ?, ?, ?, ?, ?)",
        (agora(), usuario or "", entidade, str(entidade_id), acao, _texto(antes), _texto(depois)),
    )


def diferencas(antes: Dict[str, Any], depois: Dict[str, Any]) -> Dict[str, Dict[str, Any]]:
    """Só os campos que mudaram: ``{campo: {"de": ..., "para": ...}}``."""
    return {
        campo: {"de": antes.get(campo, ""), "para": depois.get(campo, "")}
        for campo in sorted(set(antes) | set(depois)) if antes.get(campo, "") != depois.get(campo, "")
    }


def historico(con: sqlite3.Connection, entidade: str, entidade_id: Any, limite: int = 200) -> List[Dict[str, str]]:
    linhas = con.execute(
        "SELECT quando, usuario, acao, antes, depois FROM auditoria WHERE entidade = ? AND entidade_id = ? "
        "ORDER BY id DESC LIMIT ?", (entidade, str(entidade_id), limite)).fetchall()
    return [dict(linha) for linha in linhas]


def ultimos(con: sqlite3.Connection, limite: int = 100, entidade: Optional[str] = None) -> List[Dict[str, str]]:
    if entidade:
        linhas = con.execute("SELECT * FROM auditoria WHERE entidade = ? ORDER BY id DESC LIMIT ?", (entidade, limite))
    else:
        linhas = con.execute("SELECT * FROM auditoria ORDER BY id DESC LIMIT ?", (limite,))
    return [dict(linha) for linha in linhas.fetchall()]
