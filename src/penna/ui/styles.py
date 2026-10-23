"""Estilos ttk do Penna (combobox, barra de progresso e rolagem), idempotentes."""
from __future__ import annotations

from tkinter import TclError, ttk

from . import theme
from .metrics import px


def aplicar(root) -> None:
    """Configura o tema ``clam`` e os estilos ``Penna.*``; seguro chamar várias vezes."""
    estilo = ttk.Style(root)
    if getattr(root.winfo_toplevel(), "_penna_estilos", False):
        return  # já aplicado neste interpretador Tcl
    try:
        estilo.theme_use("clam")
    except TclError:  # tema indisponível: segue com o padrão
        pass
    estilo.configure(
        "Penna.TCombobox", fieldbackground=theme.COR_BRANCO, background=theme.COR_BRANCO,
        foreground=theme.COR_TEXTO_CORPO, bordercolor=theme.COR_BORDA_FORTE, lightcolor=theme.COR_BRANCO,
        darkcolor=theme.COR_BRANCO, arrowcolor=theme.COR_TEXTO_MEDIO, padding=4, relief="flat",
    )
    estilo.map(
        "Penna.TCombobox",
        fieldbackground=[("readonly", theme.COR_BRANCO)],
        bordercolor=[("focus", theme.COR_AZUL_PRINCIPAL), ("hover", theme.COR_AZUL_BORDA)],
        arrowcolor=[("hover", theme.COR_AZUL_PRINCIPAL)],
    )
    estilo.configure(
        "Penna.Horizontal.TProgressbar", troughcolor="#E8EDF3", background=theme.COR_AZUL_PRINCIPAL,
        bordercolor="#E8EDF3", lightcolor=theme.COR_AZUL_PRINCIPAL, darkcolor=theme.COR_AZUL_PRINCIPAL,
        thickness=6,
    )
    estilo.configure(
        "Penna.Vertical.TScrollbar", background="#D6DCE4", troughcolor=theme.COR_CARD,
        bordercolor=theme.COR_CARD, lightcolor="#D6DCE4", darkcolor="#D6DCE4", arrowsize=0, relief="flat",
    )
    estilo.map("Penna.Vertical.TScrollbar", background=[("active", "#B7C0CC")])
    estilo.configure(
        "Penna.Treeview", background=theme.COR_BRANCO, fieldbackground=theme.COR_BRANCO,
        foreground=theme.COR_TEXTO_CORPO, borderwidth=0, rowheight=px(32), font=(theme.FONTE, theme.TAM_CORPO),
    )
    estilo.map("Penna.Treeview", background=[("selected", theme.COR_AZUL_TINT)],
               foreground=[("selected", theme.COR_TEXTO_TITULO)])
    estilo.layout("Penna.Treeview", [("Treeview.treearea", {"sticky": "nswe"})])
    estilo.configure(
        "Penna.Treeview.Heading", background=theme.COR_FUNDO, foreground=theme.COR_TEXTO_MEDIO, relief="flat",
        borderwidth=0, padding=(px(8), px(8)), font=(theme.FONTE_SEMIBOLD, theme.TAM_PEQUENO),
    )
    estilo.map("Penna.Treeview.Heading", background=[("active", theme.COR_FUNDO)])
    root.winfo_toplevel()._penna_estilos = True
