"""Gera ``esperado/vetores/banco/esquema.json`` (precisa do Docker). Uso: ``python -m paridade.gerar_banco``."""
from __future__ import annotations

from pathlib import Path

from paridade import vetores_banco

if __name__ == "__main__":
    vetores_banco.gerar(Path(__file__).parent / "esperado" / "vetores" / "banco")
