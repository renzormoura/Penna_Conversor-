"""Lançamento de dados antigos pelo master analista: Excel da planilha ou TXT APAC-MAG de meses que já passaram.

O arquivo é resumido na própria máquina do analista (só contagens, nenhum dado de pessoa), cifrado com a chave do
setor e entregue ao relé em nome dele; depois segue o fluxo normal: fica fechado e publicado para o setor e para o
master final, e entra no painel, nos gráficos e no acumulado do ano.
"""
from __future__ import annotations

import logging
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path
from typing import Callable, Dict, List, Optional, Sequence, Tuple

from penna import __version__
from penna.layout import carregar_planilha, competencia_da_planilha
from penna.layout.leitura import TxtInvalido, ler_txt_apac
from penna.resumo import agregar, para_bytes
from penna.secretaria import Cabecalho, selar
from penna.secretaria.pacote import RE_CMPT
from penna.secretaria.rele import ClienteRele

from . import master as servico
from .master import ErroMaster, SessaoMaster
from .secretaria import ErroEnvio, preparar_resumo

log = logging.getLogger("penna.master")

EXTENSOES_EXCEL = (".xlsx", ".xlsm", ".xls")
ENCODING_TXT = "cp1252"
Progresso = Callable[[str, str], None]


@dataclass(frozen=True)
class ArquivoLido:
    """O que saiu de um arquivo: o resumo pronto e os números para o analista conferir antes de lançar."""

    nome: str
    formato: str            # "Excel" ou "TXT APAC"
    cmpt: str               # "" quando o arquivo não revela o mês
    apacs: int
    qtde: int
    conteudo: bytes = b""   # resumo em JSON (sem dados de pessoa)


def _do_excel(caminho: Path, responsavel: str) -> Tuple[str, bytes, int, int]:
    try:
        df = carregar_planilha(caminho)
    except Exception as erro:  # noqa: BLE001  (arquivo aberto no Excel, corrompido, sem permissão…)
        raise ErroMaster(f"Não foi possível ler a planilha: {erro}") from None
    cmpt = competencia_da_planilha(df)
    if not cmpt:
        raise ErroMaster("A planilha não informa a competência (mês) das APACs.")
    try:
        pronto = preparar_resumo(df, cmpt, responsavel)
    except ErroEnvio as erro:
        raise ErroMaster(str(erro)) from None
    return pronto.cmpt, pronto.conteudo, pronto.apacs, pronto.qtde


def _do_txt(caminho: Path, responsavel: str) -> Tuple[str, bytes, int, int]:
    try:
        texto = caminho.read_bytes().decode(ENCODING_TXT, "replace")
        cmpt, linhas = ler_txt_apac(texto)
    except OSError as erro:
        raise ErroMaster(f"Não foi possível abrir o arquivo: {erro.strerror or erro}") from None
    except TxtInvalido as erro:
        raise ErroMaster(str(erro)) from None
    if not cmpt:
        raise ErroMaster("O TXT não informa a competência (mês) das APACs.")
    resumo = agregar(linhas, cmpt, responsavel=responsavel, app=f"penna-master {__version__}")
    if not resumo["linhas"]:
        raise ErroMaster("O arquivo não tem procedimentos para resumir.")
    return resumo["cmpt"], para_bytes(resumo), resumo["totais"]["apacs"], resumo["totais"]["qtde"]


def ler_arquivo(caminho: Path, responsavel: str = "") -> ArquivoLido:
    """Resume um arquivo antigo (Excel ou TXT). Não fala com o relé."""
    excel = caminho.suffix.lower() in EXTENSOES_EXCEL
    cmpt, conteudo, apacs, qtde = (_do_excel if excel else _do_txt)(caminho, responsavel)
    return ArquivoLido(caminho.name, "Excel" if excel else "TXT APAC", cmpt, apacs, qtde, conteudo)


def _validar_destino(sessao: SessaoMaster, setor: str, arquivo: ArquivoLido, hoje: datetime) -> None:
    if setor not in sessao.cofre.setores():
        raise ErroMaster("Escolha um setor cadastrado.")
    if not RE_CMPT.match(arquivo.cmpt):
        raise ErroMaster("A competência do arquivo não é válida.")
    if arquivo.cmpt >= hoje.strftime("%Y%m"):
        raise ErroMaster("Dados antigos são de meses que já passaram. O mês atual vem do envio normal do setor.")


def lancar(
    sessao: SessaoMaster, setor: str, arquivo: ArquivoLido, progresso: Progresso, *, cliente: Optional[ClienteRele] = None,
    agora: Optional[datetime] = None,
) -> Dict[str, object]:
    """Entrega o resumo ao relé em nome do setor, fecha a competência e publica para o setor e para o master final."""
    servico._exigir_analista(sessao)
    _validar_destino(sessao, setor, arquivo, agora or datetime.now())
    rele = servico._cliente(sessao, cliente)
    return _lancar(sessao, rele, setor, arquivo, progresso, agora)


@servico.traduz_erros_do_rele
def _lancar(
    sessao: SessaoMaster, rele: ClienteRele, setor: str, arquivo: ArquivoLido, progresso: Progresso, agora: Optional[datetime],
) -> Dict[str, object]:
    atual = next((c for c in rele.listar(arquivo.cmpt) if c["setor"] == setor), None)
    if atual is not None and atual["estado"] == "fechada":
        raise ErroMaster(f"{setor} já tem {arquivo.cmpt[4:6]}/{arquivo.cmpt[:4]} fechada. Reabra a competência para substituir.")
    ver = int(atual.get("ver") or 0) + 1 if atual is not None else 1
    progresso("Enviando os dados antigos…", f"{setor} {arquivo.cmpt[4:6]}/{arquivo.cmpt[:4]}")
    pacote = selar(
        sessao.cofre.chave_do_setor(setor), Cabecalho("resumo", setor, arquivo.cmpt, ver, sessao.cofre.kid_atual(setor)),
        arquivo.conteudo,
    )
    rele.importar(setor, arquivo.cmpt, ver, pacote)
    servico.fechar_e_publicar(sessao, setor, arquivo.cmpt, progresso, cliente=rele, agora=agora)
    return {"setor": setor, "cmpt": arquivo.cmpt, "ver": ver, "apacs": arquivo.apacs}


def lancar_varios(
    sessao: SessaoMaster, itens: Sequence[Tuple[str, ArquivoLido]], progresso: Progresso, *,
    cliente: Optional[ClienteRele] = None, agora: Optional[datetime] = None,
) -> List[Dict[str, object]]:
    """Lança cada (setor, arquivo) por vez; um que falha não impede os outros. Cada resultado traz ``ok`` ou ``erro``."""
    resultados: List[Dict[str, object]] = []
    for setor, arquivo in itens:
        try:
            resultados.append({"ok": True, **lancar(sessao, setor, arquivo, progresso, cliente=cliente, agora=agora)})
        except ErroMaster as erro:
            resultados.append({"ok": False, "setor": setor, "cmpt": arquivo.cmpt, "erro": str(erro)})
    return resultados
