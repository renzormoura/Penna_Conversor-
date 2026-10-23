"""Resumo agregado da produção (sem dados de pessoas) que cada setor envia à Secretaria."""
from .agregacao import MINIMO_POR_CELULA, agregar, faixa_etaria, para_bytes

__all__ = ["MINIMO_POR_CELULA", "agregar", "faixa_etaria", "para_bytes"]
