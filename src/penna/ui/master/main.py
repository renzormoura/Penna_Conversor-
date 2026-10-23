"""Ponto de entrada do Penna Master: log em arquivo e janela."""
from __future__ import annotations

import logging
import logging.handlers
from tkinter import Tk

from penna import paths

from .. import metrics
from .app import MasterApp

LOG_FILENAME = "penna_master.log"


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


def main() -> None:
    configurar_logging()
    metrics.ativar_dpi_awareness()
    root = Tk()
    MasterApp(root)
    root.mainloop()


if __name__ == "__main__":
    main()
