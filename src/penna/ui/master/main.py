"""Ponto de entrada do Penna Master: log em arquivo e janela."""
from __future__ import annotations

import logging
import logging.handlers
import sys
from tkinter import Tk

from penna import paths

from .. import metrics
from .app import MasterApp

LOG_FILENAME = "penna_master.log"
log = logging.getLogger("penna.master")


def configurar_logging() -> None:
    r"""Log em arquivo (o executável não tem console): ``%LOCALAPPDATA%\PennaConversor\penna_master.log``."""
    pasta = paths.user_data_dir()
    try:
        pasta.mkdir(parents=True, exist_ok=True)
        handler = logging.handlers.RotatingFileHandler(
            pasta / LOG_FILENAME, maxBytes=512_000, backupCount=2, encoding="utf-8")
    except OSError:
        return
    handler.setFormatter(logging.Formatter("%(asctime)s %(levelname)s %(name)s: %(message)s"))
    raiz = logging.getLogger("penna")
    raiz.setLevel(logging.INFO)
    if not any(isinstance(h, logging.handlers.RotatingFileHandler) for h in raiz.handlers):
        raiz.addHandler(handler)


def _abrir_janela_html() -> bool:
    """Tenta a janela nova (HTML). ``False`` se o WebView2 faltar ou falhar ao iniciar: aí vale a antiga."""
    try:
        from .web import janela
    except ImportError:
        log.warning("janela HTML indisponivel", exc_info=True)
        return False
    if not janela.disponivel():
        log.warning("WebView2 nao encontrado; usando a janela antiga")
        return False
    try:
        janela.abrir()
    except Exception:  # noqa: BLE001  (qualquer falha ao iniciar a janela nova cai na antiga)
        log.exception("a janela HTML nao iniciou; usando a janela antiga")
        return False
    return True


def _abrir_janela_tk() -> None:
    metrics.ativar_dpi_awareness()
    root = Tk()
    MasterApp(root)
    root.mainloop()


def main() -> None:
    configurar_logging()
    if "--tk" not in sys.argv and _abrir_janela_html():
        return
    _abrir_janela_tk()


if __name__ == "__main__":
    main()
