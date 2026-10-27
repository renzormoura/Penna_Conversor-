"""Nome seguro do arquivo PDF das fichas."""
from __future__ import annotations

import re
from pathlib import Path
from typing import Any

_RESERVADOS = {"CON", "PRN", "AUX", "NUL", *(f"COM{i}" for i in range(1, 10)),
               *(f"LPT{i}" for i in range(1, 10))}


def _seguro(texto: str) -> str:
    texto = re.sub(r'[\\/:*?"<>|]', " ", texto)
    return re.sub(r"\s+", " ", texto).strip(" .")


def nome_arquivo_fichas(excel_path: Any, competencia: str = "") -> str:
    """Nome do PDF único das fichas: ``Fichas_<planilha>_AAAAMM.pdf`` (seguro para o Windows)."""
    base = _seguro(Path(str(excel_path)).stem)[:80].strip(" ._")
    if not base or base.upper() in _RESERVADOS:
        base = "planilha"
    mes = f"_{competencia}" if len(competencia) == 6 and competencia.isdigit() else ""
    return f"Fichas_{base}{mes}.pdf"
