"""Numeração das APAC: lista de números recebida, tipo de cada número e distribuição pelas linhas da planilha."""
from __future__ import annotations

from .controle import Controle
from .distribuir import Distribuicao, distribuir
from .lista import ListaNumeros, ler_arquivo, ler_texto
from .tipos import ROTULOS, tipo_da_numeracao, tipo_do_procedimento

__all__ = [
    "Controle", "Distribuicao", "ListaNumeros", "ROTULOS", "distribuir", "ler_arquivo", "ler_texto",
    "tipo_da_numeracao", "tipo_do_procedimento",
]
