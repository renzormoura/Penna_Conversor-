"""Indicadores dos dashboards (do setor e geral da Secretaria), prontos para desenhar. Sem Tk.

Entram os resumos agregados (contrato, seção 3.1) ou o painel publicado (seção 3.2); saem totais, variação
sobre o mês anterior, séries mensais e as distribuições por procedimento, faixa etária, sexo e município.
"""
from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any, Dict, Iterable, List, Mapping, Optional, Sequence, Tuple

from penna import reference
from penna.resumo import (
    NAO_DETALHADO,
    por_faixa,
    por_municipio,
    por_procedimento,
    por_sexo,
    totais_do_resumo,
    variacao_percentual,
)

MESES = ("jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez")
MESES_LONGOS = ("janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro",
                "novembro", "dezembro")
MAX_MESES_NA_SERIE = 12
TOP_PROCEDIMENTOS = 8

Chave = Tuple[str, str]  # (setor, competência)


@dataclass(frozen=True)
class Kpi:
    rotulo: str
    valor: str
    variacao: Optional[float] = None   # % sobre o mês anterior
    detalhe: str = ""


@dataclass(frozen=True)
class Barra:
    rotulo: str
    valor: float
    detalhe: str = ""
    destaque: bool = False


@dataclass(frozen=True)
class PontoSerie:
    cmpt: str
    apacs: int
    qtde: int


@dataclass(frozen=True)
class PontoSetor:
    setor: str
    apacs: int
    qtde: int


@dataclass(frozen=True)
class Indicadores:
    titulo: str
    subtitulo: str
    cmpt: str
    kpis: List[Kpi]
    serie: List[PontoSerie]
    procedimentos: List[Barra]
    faixas: List[Barra]
    sexos: List[Barra]
    municipios: List[Barra]
    setores: List[PontoSetor] = field(default_factory=list)   # só no painel geral
    pendentes: List[str] = field(default_factory=list)        # setores que ainda não enviaram a competência
    avisos: List[str] = field(default_factory=list)


# --- Formatação (pt-BR) --------------------------------------------------------

def formatar_inteiro(n: float) -> str:
    return f"{int(round(n)):,}".replace(",", ".")


def formatar_decimal(n: float, casas: int = 1) -> str:
    return f"{n:,.{casas}f}".replace(",", "#").replace(".", ",").replace("#", ".")


def formatar_variacao(v: Optional[float]) -> str:
    if v is None:
        return ""
    return f"{'▲' if v > 0 else '▼' if v < 0 else '='} {formatar_decimal(abs(v))}%"


def rotulo_competencia(cmpt: str, longo: bool = False) -> str:
    """``202606`` -> ``jun/26`` (ou ``junho de 2026``)."""
    if len(cmpt) < 6 or not cmpt[:6].isdigit() or not 1 <= int(cmpt[4:6]) <= 12:
        return cmpt
    mes = int(cmpt[4:6]) - 1
    return f"{MESES_LONGOS[mes]} de {cmpt[:4]}" if longo else f"{MESES[mes]}/{cmpt[2:4]}"


def codigo_formatado(codigo: str) -> str:
    """``0905010035`` -> ``09.05.01.003-5``."""
    if len(codigo) == 10 and codigo.isdigit():
        return f"{codigo[0:2]}.{codigo[2:4]}.{codigo[4:6]}.{codigo[6:9]}-{codigo[9]}"
    return codigo


# --- Nomes dos procedimentos (SIGTAP/SIA, quando a base existe) -------------------

_nomes: Optional[Dict[str, str]] = None


def nomes_de_procedimentos() -> Dict[str, str]:
    """``{9 primeiros dígitos: nome}`` da tabela S_PA; vazio quando a base não existe."""
    global _nomes
    if _nomes is None:
        nomes: Dict[str, str] = {}
        for registro in reference.carregar_tabela("S_PA") or []:
            chave = str(registro.get("PA_ID") or "").strip()
            descricao = str(registro.get("PA_DC") or "").strip()
            if chave and descricao and chave not in nomes:
                nomes[chave] = descricao[:1].upper() + descricao[1:].lower()
        _nomes = nomes
    return _nomes


def _rotulo_procedimento(codigo: str, nomes: Mapping[str, str]) -> str:
    nome = nomes.get(codigo[:9], "")
    return f"{codigo_formatado(codigo)} · {nome}" if nome else codigo_formatado(codigo)


# --- Construção dos indicadores --------------------------------------------------

def _barras(pares: Iterable[Tuple[str, int]]) -> List[Barra]:
    return [Barra(rotulo, valor) for rotulo, valor in pares]


def _barras_de_faixas(pares: Iterable[Tuple[str, int]]) -> List[Barra]:
    """No eixo do gráfico cabe só "N/D"; a dica ao passar o mouse também usa esse rótulo curto."""
    return [Barra("N/D" if rotulo == NAO_DETALHADO else rotulo, valor) for rotulo, valor in pares]


def _barras_de_municipios(pares: Iterable[Tuple[str, int]]) -> List[Barra]:
    """Código IBGE de 6 dígitos vira ``IBGE 330280``; "Outros" e "Não detalhado" ficam como estão."""
    return [Barra(f"IBGE {rotulo}" if rotulo.isdigit() else rotulo, valor) for rotulo, valor in pares]


def _procedimentos(linhas: Sequence[Mapping[str, Any]], nomes: Mapping[str, str]) -> List[Barra]:
    return [
        Barra(_rotulo_procedimento(codigo, nomes), qtde, f"{formatar_inteiro(apacs)} APAC(s)")
        for codigo, apacs, qtde in por_procedimento(linhas)[:TOP_PROCEDIMENTOS]
    ]


def _anterior(serie: Sequence[PontoSerie], cmpt: str) -> Optional[PontoSerie]:
    """Último ponto da série estritamente anterior à competência."""
    antes = [p for p in serie if p.cmpt < cmpt]
    return max(antes, key=lambda p: p.cmpt) if antes else None


def _kpis(apacs: int, qtde: int, distintos: int, serie: Sequence[PontoSerie], cmpt: str) -> List[Kpi]:
    anterior = _anterior(serie, cmpt)
    contra = f"vs {rotulo_competencia(anterior.cmpt)}" if anterior else ""
    return [
        Kpi("APACs", formatar_inteiro(apacs), variacao_percentual(apacs, anterior.apacs) if anterior else None, contra),
        Kpi("Procedimentos", formatar_inteiro(qtde), variacao_percentual(qtde, anterior.qtde) if anterior else None, contra),
        Kpi("Procedimentos distintos", formatar_inteiro(distintos)),
        Kpi("Média por APAC", formatar_decimal(qtde / apacs) if apacs else "—", detalhe="procedimentos"),
    ]


def indicadores_do_setor(painel: Mapping[str, Any], nomes: Optional[Mapping[str, str]] = None) -> Indicadores:
    """Dashboard de um setor a partir do painel que a Secretaria publicou (seção 3.2 do contrato)."""
    nomes = nomes if nomes is not None else nomes_de_procedimentos()
    resumo = painel["resumo"]
    cmpt = str(painel["cmpt"])
    linhas = resumo.get("linhas", [])
    serie = [PontoSerie(str(p["cmpt"]), int(p.get("apacs") or 0), int(p.get("qtde") or 0)) for p in painel.get("serie", [])]
    apacs, qtde = totais_do_resumo(resumo)
    publicado = str(painel.get("publicado_em", ""))[:10]
    data = f"{publicado[8:10]}/{publicado[5:7]}/{publicado[:4]}" if len(publicado) == 10 else ""
    return Indicadores(
        titulo=f"Painel de {painel.get('setor', '')}",
        subtitulo=rotulo_competencia(cmpt, longo=True) + (f" · publicado em {data}" if data else ""),
        cmpt=cmpt,
        kpis=_kpis(apacs, qtde, len({l.get("proc") for l in linhas}), serie, cmpt),
        serie=serie[-MAX_MESES_NA_SERIE:],
        procedimentos=_procedimentos(linhas, nomes),
        faixas=_barras_de_faixas(por_faixa(linhas)),
        sexos=_barras(por_sexo(linhas)),
        municipios=_barras_de_municipios(por_municipio(linhas)),
    )


def meses_disponiveis(resumos: Mapping[Chave, Any]) -> List[str]:
    """Competências com algum resumo, da mais recente para a mais antiga."""
    return sorted({cmpt for _, cmpt in resumos}, reverse=True)


def indicadores_geral(
    resumos: Mapping[Chave, Mapping[str, Any]], cmpt: str, setores: Sequence[str],
    nomes: Optional[Mapping[str, str]] = None, avisos: Optional[Sequence[str]] = None,
) -> Indicadores:
    """Dashboard da Secretaria na competência ``cmpt``, somando todos os setores que enviaram."""
    nomes = nomes if nomes is not None else nomes_de_procedimentos()
    meses = sorted({c for _, c in resumos})

    def total_do_mes(mes: str) -> PontoSerie:
        apacs = qtde = 0
        for (_, c), resumo in resumos.items():
            if c == mes:
                a, q = totais_do_resumo(resumo)
                apacs, qtde = apacs + a, qtde + q
        return PontoSerie(mes, apacs, qtde)

    serie = [total_do_mes(m) for m in meses if m <= cmpt][-MAX_MESES_NA_SERIE:]
    atuais = {s: r for (s, c), r in resumos.items() if c == cmpt}
    linhas = [linha for resumo in atuais.values() for linha in resumo.get("linhas", [])]
    atual = total_do_mes(cmpt)
    pendentes = [s for s in setores if s not in atuais]
    por_setor = sorted((PontoSetor(s, *totais_do_resumo(r)) for s, r in atuais.items()), key=lambda p: (-p.qtde, p.setor))
    kpis = _kpis(atual.apacs, atual.qtde, len({l.get("proc") for l in linhas}), serie, cmpt)
    kpis[2] = Kpi("Setores que enviaram", f"{len(atuais)} de {max(len(setores), len(atuais))}",
                  detalhe=("faltam: " + ", ".join(pendentes)) if pendentes else "todos enviaram")
    return Indicadores(
        titulo="Painel geral da Secretaria",
        subtitulo=rotulo_competencia(cmpt, longo=True),
        cmpt=cmpt, kpis=kpis, serie=serie, procedimentos=_procedimentos(linhas, nomes),
        faixas=_barras_de_faixas(por_faixa(linhas)), sexos=_barras(por_sexo(linhas)), municipios=_barras_de_municipios(por_municipio(linhas)),
        setores=por_setor, pendentes=pendentes, avisos=list(avisos or ()),
    )


# --- Visão do mês (tela principal do Master) --------------------------------------

AGUARDANDO = "pendente"   # o setor ainda não enviou a competência
_PARA_CONFERIR = ("enviada", "retificada")
_TEXTO_ATIVIDADE = {
    "enviada": "enviou {c}", "retificada": "reenviou {c} (retificação)", "em_conferencia": "{c} em conferência",
    "fechada": "{c} fechada", "reaberta": "{c} reaberta",
}


@dataclass(frozen=True)
class LinhaSetor:
    setor: str
    estado: str                 # estado do relé, ou AGUARDANDO quando não há envio
    apacs: int
    anterior: Optional[int]     # APACs do mês anterior, quando o resumo dele está disponível
    ver: int
    recebido_em: str
    publicado: bool

    @property
    def variacao(self) -> Optional[float]:
        return variacao_percentual(self.apacs, self.anterior) if self.anterior and self.apacs else None


@dataclass(frozen=True)
class VisaoMes:
    cmpt: str
    anterior: str
    linhas: List[LinhaSetor]
    fechados: int
    em_conferencia: int
    para_conferir: int
    aguardando: int


def meses_com_dados(entradas: Iterable[Any], resumos: Mapping[Chave, Any]) -> List[str]:
    """Competências que têm envio ou resumo, da mais recente para a mais antiga."""
    return sorted({e.cmpt for e in entradas} | {c for _, c in resumos}, reverse=True)


def visao_do_mes(entradas: Sequence[Any], resumos: Mapping[Chave, Mapping[str, Any]], setores: Sequence[str], cmpt: str) -> VisaoMes:
    """Uma linha por setor na competência (inclusive quem ainda não enviou) e a contagem por situação."""
    meses = meses_com_dados(entradas, resumos)
    anterior = next((m for m in meses if m < cmpt), "")
    por_chave = {(e.setor, e.cmpt): e for e in entradas}
    nomes = sorted(set(setores) | {e.setor for e in entradas if e.cmpt == cmpt})
    linhas: List[LinhaSetor] = []
    for setor in nomes:
        envio = por_chave.get((setor, cmpt))
        resumo = resumos.get((setor, cmpt))
        antes = resumos.get((setor, anterior)) if anterior else None
        linhas.append(LinhaSetor(
            setor, envio.estado if envio else AGUARDANDO, totais_do_resumo(resumo)[0] if resumo else 0,
            totais_do_resumo(antes)[0] if antes else None, envio.ver if envio else 0,
            envio.recebido_em if envio else "", bool(envio and envio.publicado),
        ))
    estados = [linha.estado for linha in linhas]
    return VisaoMes(
        cmpt, anterior, linhas, estados.count("fechada"), estados.count("em_conferencia"),
        sum(estados.count(e) for e in _PARA_CONFERIR), len(estados) - estados.count("fechada") - estados.count("em_conferencia")
        - sum(estados.count(e) for e in _PARA_CONFERIR),
    )


def atividades(entradas: Sequence[Any], limite: int = 4) -> List[Tuple[str, str, str]]:
    """Últimos movimentos (quando, setor, o que aconteceu), do mais recente para o mais antigo."""
    recentes = sorted(entradas, key=lambda e: e.recebido_em, reverse=True)[:limite]
    saida = []
    for e in recentes:
        quando = e.recebido_em
        mostra = f"{quando[8:10]}/{quando[5:7]} {quando[11:16]}" if len(quando) >= 16 else ""
        saida.append((mostra, e.setor, _TEXTO_ATIVIDADE.get(e.estado, "{c}").format(c=rotulo_competencia(e.cmpt))))
    return saida
