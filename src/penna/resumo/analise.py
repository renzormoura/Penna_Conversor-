"""Leitura analítica dos resumos agregados: totais por procedimento, faixa etária, sexo e município.

Funções puras sobre as ``linhas`` do resumo (contrato, seção 3.1). Os valores ``*`` (agrupado por privacidade)
e ``ND`` (não informado) viram "Não detalhado": o gráfico mostra que existe, sem fingir que sabe quem são.
"""
from __future__ import annotations

from collections import defaultdict
from typing import Any, Dict, Iterable, List, Mapping, Optional, Tuple

NAO_DETALHADO = "Não detalhado"
ORDEM_FAIXAS = ("0-4", "5-14", "15-19", "20-39", "40-59", "60+")
ROTULO_SEXO = {"F": "Feminino", "M": "Masculino"}
_SEM_DETALHE = ("*", "ND", "")


def _inteiro(valor: Any) -> int:
    try:
        return int(valor)
    except (TypeError, ValueError):
        return 0


def por_procedimento(linhas: Iterable[Mapping[str, Any]]) -> List[Tuple[str, int, int]]:
    """``(código, apacs, qtde)`` por procedimento, do que mais teve quantidade para o que menos teve."""
    somas: Dict[str, List[int]] = defaultdict(lambda: [0, 0])
    for linha in linhas:
        acumulado = somas[str(linha.get("proc", ""))]
        acumulado[0] += _inteiro(linha.get("apacs"))
        acumulado[1] += _inteiro(linha.get("qtde"))
    ordenado = sorted(somas.items(), key=lambda item: (-item[1][1], -item[1][0], item[0]))
    return [(codigo, apacs, qtde) for codigo, (apacs, qtde) in ordenado if codigo]


def _distribuicao(linhas: Iterable[Mapping[str, Any]], campo: str, rotulo: Mapping[str, str] | None = None) -> Dict[str, int]:
    somas: Dict[str, int] = defaultdict(int)
    for linha in linhas:
        valor = str(linha.get(campo, ""))
        chave = NAO_DETALHADO if valor in _SEM_DETALHE else (rotulo or {}).get(valor, valor)
        somas[chave] += _inteiro(linha.get("apacs"))
    return dict(somas)


def por_faixa(linhas: Iterable[Mapping[str, Any]]) -> List[Tuple[str, int]]:
    """Faixas etárias na ordem natural; "Não detalhado" por último e só se houver."""
    somas = _distribuicao(linhas, "faixa")
    resultado = [(faixa, somas[faixa]) for faixa in ORDEM_FAIXAS if somas.get(faixa)]
    resultado += [(k, v) for k, v in somas.items() if k not in ORDEM_FAIXAS and k != NAO_DETALHADO and v]
    if somas.get(NAO_DETALHADO):
        resultado.append((NAO_DETALHADO, somas[NAO_DETALHADO]))
    return resultado


def por_sexo(linhas: Iterable[Mapping[str, Any]]) -> List[Tuple[str, int]]:
    somas = _distribuicao(linhas, "sexo", ROTULO_SEXO)
    ordem = (ROTULO_SEXO["F"], ROTULO_SEXO["M"], NAO_DETALHADO)
    return [(k, somas[k]) for k in ordem if somas.get(k)]


def por_municipio(linhas: Iterable[Mapping[str, Any]], limite: int = 6) -> List[Tuple[str, int]]:
    """Maiores municípios; o resto e o não informado somam em "Outros"/"Não detalhado"."""
    somas = _distribuicao(linhas, "municipio")
    nao_detalhado = somas.pop(NAO_DETALHADO, 0)
    ordenado = sorted(somas.items(), key=lambda item: (-item[1], item[0]))
    resultado = ordenado[:limite]
    outros = sum(v for _, v in ordenado[limite:])
    if outros:
        resultado.append(("Outros", outros))
    if nao_detalhado:
        resultado.append((NAO_DETALHADO, nao_detalhado))
    return resultado


def variacao_percentual(atual: float, anterior: float) -> Optional[float]:
    """Variação em relação ao período anterior, em %; ``None`` quando não há base de comparação."""
    if not anterior:
        return None
    return (atual - anterior) / anterior * 100.0


def totais_do_resumo(resumo: Mapping[str, Any]) -> Tuple[int, int]:
    """``(apacs, qtde)`` declarados no resumo; se faltarem, somam das linhas."""
    totais = resumo.get("totais") or {}
    apacs = _inteiro(totais.get("apacs"))
    qtde = _inteiro(totais.get("qtde")) or sum(_inteiro(linha.get("qtde")) for linha in resumo.get("linhas", []))
    return apacs, qtde
