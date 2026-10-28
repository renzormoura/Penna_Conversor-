"""Janela da ficha digital (provisória: a tela completa vem nas próximas etapas)."""
from __future__ import annotations

from tkinter import messagebox
from typing import Any


def abrir(app: Any) -> None:
    messagebox.showinfo("Ficha digital", "Acesso liberado. A ficha está em construção.")
