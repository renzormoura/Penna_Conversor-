"""“Gerar”: das fichas prontas sai o TXT, o Excel atualizado e as fichas em PDF (D-30), com o código do Conversor.

O TXT é gerado por ``penna.services.export.exportar`` (o mesmo caminho do Conversor), a partir das linhas das fichas, de modo
que sai **idêntico** ao de uma planilha equivalente. Só depois de os arquivos estarem gravados é que as fichas passam a
**enviadas** e os números ficam travados.
"""
from __future__ import annotations

import json
import sqlite3
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional

import pandas as pd

from penna import cards
from penna.layout import COLUNAS_PLANILHA, extensao_mes_competencia
from penna.services import export as exportacao_conversor
from penna.services.export import PlanoExportacao

from ..dados import transacao
from . import auditoria, numeracao, validacao
from .fichas import ErroFicha, SemPermissao
from .usuarios import Usuario

Progresso = Callable[[str, str], None]


class LoteComErros(ErroFicha):
    """O conjunto de fichas tem erro bloqueante: nada foi gerado (``ocorrencias`` mostra onde)."""

    def __init__(self, ocorrencias: List[Dict[str, Any]]) -> None:
        super().__init__(["Há erros bloqueantes nas fichas. Corrija antes de gerar os arquivos."])
        self.ocorrencias = ocorrencias


@dataclass(frozen=True)
class ResultadoLote:
    lote_id: int
    total: int
    txt: Optional[Path]
    excel: Path
    fichas_pdf: Optional[Path]
    comprovante: Optional[Path]
    demonstrativo: Optional[Path]
    aviso_remessa: str


def _prontas(con: sqlite3.Connection, setor: str, competencia: str) -> List[sqlite3.Row]:
    return con.execute("SELECT * FROM ficha WHERE setor = ? AND competencia = ? AND estado = 'pronta' ORDER BY id",
                       (setor, competencia)).fetchall()


def _linha(registro: sqlite3.Row) -> Dict[str, str]:
    return json.loads(registro["dados"])["linha"]


def _exigir(usuario: Usuario, setor: str) -> None:
    if not usuario.ve_todos_os_setores and usuario.setor != setor:
        raise SemPermissao("Você só pode gerar os arquivos do seu setor.")


def conferir(con: sqlite3.Connection, usuario: Usuario, setor: str, competencia: str) -> Dict[str, Any]:
    """Confere o conjunto das fichas prontas com as regras do Conversor, sem gerar nada."""
    setor = setor.strip().upper()
    _exigir(usuario, setor)
    prontas = _prontas(con, setor, competencia)
    if not prontas:
        return {"fichas": 0, "ocorrencias": [], "contagem": {"erros": 0, "avisos": 0}}
    ocorrencias = validacao.validar([_linha(p) for p in prontas], competencia)
    return {"fichas": len(prontas), "ocorrencias": validacao.como_dicts(ocorrencias), "contagem": validacao.contagem(ocorrencias)}


def _tabela_do_mes(con: sqlite3.Connection, setor: str, competencia: str) -> pd.DataFrame:
    """Todas as fichas do setor no mês (prontas e já enviadas): o “Excel atualizado”."""
    linhas = con.execute("SELECT dados FROM ficha WHERE setor = ? AND competencia = ? AND estado IN "
                         "('pronta', 'enviada', 'em_conferencia', 'fechada') ORDER BY id", (setor, competencia)).fetchall()
    df = validacao.tabela([json.loads(r["dados"])["linha"] for r in linhas])
    extras = [c for c in df.columns if c not in COLUNAS_PLANILHA]
    return df[[*COLUNAS_PLANILHA, *extras]]


def gerar(
    con: sqlite3.Connection, usuario: Usuario, setor: str, competencia: str, pasta: Path, *, txt: bool = True,
    fichas_pdf: bool = True, destino_txt: Optional[Path] = None, progresso: Optional[Progresso] = None,
) -> ResultadoLote:
    """Gera os arquivos do lote e marca as fichas como enviadas. Nada muda se algo falhar antes de gravar os arquivos."""
    setor = setor.strip().upper()
    _exigir(usuario, setor)
    progresso = progresso or (lambda titulo, detalhe="": None)
    prontas = _prontas(con, setor, competencia)
    if not prontas:
        raise ErroFicha("Não há fichas prontas para gerar neste mês.")
    progresso("Conferindo as fichas…", f"{len(prontas)} ficha(s)")
    ocorrencias = validacao.validar([_linha(p) for p in prontas], competencia)
    if any(o.bloqueia for o in ocorrencias):
        raise LoteComErros(validacao.como_dicts(ocorrencias))

    pasta = Path(pasta)
    pasta.mkdir(parents=True, exist_ok=True)
    excel = pasta / f"Fichas_{setor}_{competencia}.xlsx"
    progresso("Atualizando o Excel…", excel.name)
    _tabela_do_mes(con, setor, competencia).to_excel(excel, index=False)

    df = validacao.tabela([_linha(p) for p in prontas])
    numero_do_lote = con.execute("SELECT COUNT(*) FROM lote WHERE setor = ? AND competencia = ?", (setor, competencia)).fetchone()[0] + 1
    base = f"{setor}_{competencia}_lote{numero_do_lote}"
    if txt and destino_txt is None:
        destino_txt = pasta / f"APAC_{base}.txt"          # a extensão do mês (.OUT, .JUN...) é fixada pelo Conversor
    plano = PlanoExportacao(txt, False, destino_txt, None)
    resultado = exportacao_conversor.exportar(
        df, excel, plano, competencia, extensao_mes_competencia(competencia), progresso)
    pdf: Optional[Path] = None
    if fichas_pdf:
        progresso("Gerando as fichas em PDF…", f"{len(df)} paciente(s)")
        pdf, _ = cards.exportar_fichas(df, pasta / f"Fichas_{base}.pdf", progresso=progresso)

    with transacao(con):
        agora = auditoria.agora()
        arquivos = {"txt": str(resultado.txt or ""), "excel": str(excel), "fichas": str(pdf or "")}
        cursor = con.execute(
            "INSERT INTO lote (setor, competencia, estado, arquivos, total, criado_em, criado_por) VALUES (?, ?, 'enviado', ?, ?, ?, ?)",
            (setor, competencia, json.dumps(arquivos, ensure_ascii=False), len(prontas), agora, usuario.login))
        lote_id = cursor.lastrowid
        for ficha in prontas:
            con.execute("UPDATE ficha SET estado = 'enviada', lote_id = ?, atualizado_em = ?, atualizado_por = ? WHERE id = ?",
                        (lote_id, agora, usuario.login, ficha["id"]))
            numeracao.marcar_enviado(con, ficha["numero_apac"], usuario.login)
            auditoria.registrar(con, usuario.login, "ficha", ficha["id"], "enviar", depois={"lote": lote_id})
        auditoria.registrar(con, usuario.login, "lote", lote_id, "gerar", depois={"total": len(prontas), "setor": setor, "competencia": competencia})
    return ResultadoLote(lote_id, len(prontas), resultado.txt, excel, pdf, resultado.comprovante,
                         resultado.demonstrativo, resultado.aviso_remessa)


def lotes(con: sqlite3.Connection, usuario: Usuario, limite: int = 50) -> List[Dict[str, Any]]:
    filtro, parametros = ("", ()) if usuario.ve_todos_os_setores else ("WHERE setor = ?", (usuario.setor,))
    return [dict(r) for r in con.execute(f"SELECT * FROM lote {filtro} ORDER BY id DESC LIMIT ?", (*parametros, limite)).fetchall()]
