"""Escala de DPI: converte pixels de projeto (96 dpi) em pixels reais da tela."""
from __future__ import annotations

import ctypes

_escala = 1.0


def ativar_dpi_awareness() -> None:
    """Pede ao Windows que não amplie a janela por bitmap (nitidez em telas de alta densidade)."""
    try:
        ctypes.windll.shcore.SetProcessDpiAwareness(1)  # type: ignore[attr-defined]
    except (AttributeError, OSError):
        pass  # fora do Windows ou já configurado


def iniciar(root) -> float:
    """Mede a escala do Tk (pixels por polegada / 96) e a guarda para :func:`px`."""
    global _escala
    try:
        _escala = max(1.0, float(root.winfo_fpixels("1i")) / 96.0)
    except (AttributeError, ValueError, RuntimeError):
        _escala = 1.0
    return _escala


def px(valor: float) -> int:
    """Pixels de projeto -> pixels da tela."""
    return int(round(valor * _escala))
