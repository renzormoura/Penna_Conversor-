"""Onde a ficha guarda seus dados (pasta própria, separada da do Conversor)."""
from __future__ import annotations

import os
from pathlib import Path

from penna import paths

VARIAVEL_PASTA = "PENNA_FICHA_DADOS"
NOME_BANCO = "ficha.db"


def pasta_dados() -> Path:
    r"""``%LOCALAPPDATA%\PennaConversor\ficha`` (ou a pasta da variável ``PENNA_FICHA_DADOS``, usada nos testes)."""
    escolhida = os.environ.get(VARIAVEL_PASTA)
    return Path(escolhida) if escolhida else paths.user_data_dir() / "ficha"


def caminho_banco() -> Path:
    return pasta_dados() / NOME_BANCO
