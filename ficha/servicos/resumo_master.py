"""Resumo para o master (D-35): só totais. O analista monta e envia; o master lê o último envio de cada competência.

O resumo nunca leva nome, CPF, CNS, número de APAC nem qualquer dado de paciente.
"""
from __future__ import annotations

import json
import sqlite3
from collections import Counter
from typing import Any, Dict, List, Optional

from ..dados import transacao
from . import auditoria, numeracao, painel
from .usuarios import AcessoRecusado, Usuario

LIMITE_PROCEDIMENTOS = 30
_TODOS = Usuario(0, "resumo", "Resumo", "analista", "")     # só para reaproveitar as consultas do painel (todos os setores)


def montar(con: sqlite3.Connection, competencia: str, nomes: Optional[Dict[str, str]] = None) -> Dict[str, Any]:
    """Totais da competência, ao vivo (é o que seria enviado agora)."""
    nomes = nomes or {}
    contagem = {r["estado"]: r["n"] for r in con.execute(
        "SELECT estado, COUNT(*) n FROM ficha WHERE competencia = ? AND estado != 'descartada' GROUP BY estado", (competencia,))}
    por_setor = [{"setor": r["setor"], "total": r["n"]} for r in con.execute(
        "SELECT setor, COUNT(*) n FROM ficha WHERE competencia = ? AND estado != 'descartada' GROUP BY setor ORDER BY setor", (competencia,))]
    quantidades: Counter = Counter()
    for linha in con.execute("SELECT dados FROM ficha WHERE competencia = ? AND estado != 'descartada'", (competencia,)):
        entrada = json.loads(linha["dados"]).get("entrada", {})
        if entrada.get("procedimento"):
            quantidades[entrada["procedimento"]] += 1
        for sec in entrada.get("secundarios") or []:
            if sec.get("marcado") and sec.get("codigo"):
                quantidades[sec["codigo"]] += int(sec.get("quantidade") or 1)
    ativas = [f for f in numeracao.situacao(con) if f["ativa"]]
    return {
        "competencia": competencia, "rotulo": painel.rotulo_do_mes(competencia),
        "total_fichas": sum(contagem.values()), "total_procedimentos": sum(quantidades.values()),
        "estados": [{"estado": e, "rotulo": r, "valor": contagem.get(e, 0)} for e, r in painel.ROTULOS_ESTADO],
        "setores": por_setor,
        "procedimentos": [{"codigo": c, "nome": nomes.get(c, ""), "total": n} for c, n in
                          sorted(quantidades.items(), key=lambda par: (-par[1], par[0]))[:LIMITE_PROCEDIMENTOS]],
        "serie": painel._serie(con, _TODOS, competencia),
        "numeros_restantes": sum(f["restantes"] for f in ativas), "numeros_total": sum(f["total"] for f in ativas),
    }


def enviar(con: sqlite3.Connection, usuario: Usuario, competencia: str, nomes: Optional[Dict[str, str]] = None) -> Dict[str, Any]:
    """Guarda uma foto dos totais para o master. Só analista ou administrador."""
    if not usuario.reabre_fichas:
        raise AcessoRecusado("Só o analista ou o administrador envia o resumo ao master.")
    resumo = montar(con, competencia, nomes)
    with transacao(con):
        cursor = con.execute("INSERT INTO resumo_master (competencia, dados, enviado_por, enviado_em) VALUES (?, ?, ?, ?)",
                             (competencia, json.dumps(resumo, ensure_ascii=False), usuario.login, auditoria.agora()))
        auditoria.registrar(con, usuario.login, "resumo", cursor.lastrowid, "enviar", depois={"competencia": competencia,
                            "fichas": resumo["total_fichas"], "procedimentos": resumo["total_procedimentos"]})
    return resumo


def _enviado(linha: sqlite3.Row) -> Dict[str, Any]:
    return {**json.loads(linha["dados"]), "enviado_por": linha["enviado_por"], "enviado_em": linha["enviado_em"]}


def ultimo(con: sqlite3.Connection, competencia: str) -> Optional[Dict[str, Any]]:
    linha = con.execute("SELECT * FROM resumo_master WHERE competencia = ? ORDER BY id DESC LIMIT 1", (competencia,)).fetchone()
    return _enviado(linha) if linha else None


def competencias_enviadas(con: sqlite3.Connection) -> List[str]:
    """Competências que já têm resumo, da mais recente para a mais antiga."""
    return [r[0] for r in con.execute("SELECT DISTINCT competencia FROM resumo_master ORDER BY competencia DESC")]


def envios(con: sqlite3.Connection, limite: int = 20) -> List[Dict[str, Any]]:
    return [{"competencia": r["competencia"], "rotulo": painel.rotulo_do_mes(r["competencia"]), "enviado_por": r["enviado_por"], "enviado_em": r["enviado_em"]}
            for r in con.execute("SELECT * FROM resumo_master ORDER BY id DESC LIMIT ?", (limite,))]
