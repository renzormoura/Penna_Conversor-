"""Resumo agregado da produção (sem dados de pessoas) que cada setor envia à Secretaria."""
from .agregacao import MINIMO_POR_CELULA, agregar, faixa_etaria, para_bytes
from .analise import (
    NAO_DETALHADO,
    por_faixa,
    por_municipio,
    por_procedimento,
    por_sexo,
    totais_do_resumo,
    variacao_percentual,
)

__all__ = [
    "MINIMO_POR_CELULA", "NAO_DETALHADO", "agregar", "faixa_etaria", "para_bytes", "por_faixa", "por_municipio",
    "por_procedimento", "por_sexo", "totais_do_resumo", "variacao_percentual",
]
