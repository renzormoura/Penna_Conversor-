"""Ponto de entrada do **Penna Beta**: abre direto a ficha digital, na tela de login.

O Conversor de produção não usa este arquivo: ele continua com o ``src/penna/__main__.py`` de sempre.
"""
from __future__ import annotations


def main() -> None:
    from ficha.ui import janela

    if not janela.webview2_disponivel():
        _avisar_sem_webview2(janela.LINK_WEBVIEW2)
        return
    _abrir_ficha()


def _avisar_sem_webview2(link: str) -> None:
    import tkinter as tk
    from tkinter import messagebox

    raiz = tk.Tk()
    raiz.withdraw()
    messagebox.showwarning(
        "Penna Beta",
        "O Penna Beta precisa do Microsoft Edge WebView2, que não foi encontrado neste computador.\n\n"
        f"Instale em: {link}")
    raiz.destroy()


def _abrir_ficha() -> None:
    import logging
    import logging.handlers

    from penna import paths

    from ficha.ui import janela

    try:
        pasta = paths.user_data_dir()
        pasta.mkdir(parents=True, exist_ok=True)
        manipulador = logging.handlers.RotatingFileHandler(pasta / "penna_ficha.log", maxBytes=512_000, backupCount=2, encoding="utf-8")
        manipulador.setFormatter(logging.Formatter("%(asctime)s %(levelname)s %(name)s: %(message)s"))
        raiz = logging.getLogger("penna")
        raiz.setLevel(logging.INFO)
        raiz.addHandler(manipulador)
    except OSError:
        pass
    janela.executar()


if __name__ == "__main__":
    main()
