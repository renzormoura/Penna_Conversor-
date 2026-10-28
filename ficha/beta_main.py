"""Ponto de entrada do **Conversor beta** (o Conversor com a ficha digital).

Sem argumento, abre o Conversor de sempre. Com ``--ficha``, abre só a janela da ficha (outro processo, ver ``ui/janela.py``).
O Conversor de produção não usa este arquivo: ele continua com o ``src/penna/__main__.py`` de sempre.
"""
from __future__ import annotations

import sys


def main() -> None:
    from ficha.ui.janela import ARGUMENTO

    if ARGUMENTO in sys.argv:
        _abrir_ficha()
        return
    from penna.ui.main import main as conversor

    conversor()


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
