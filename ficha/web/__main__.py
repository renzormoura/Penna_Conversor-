"""``python -m ficha.web``: sobe o servidor (HOST e PORT pelas variáveis ``PENNA_HOST`` e ``PENNA_PORT``)."""
from __future__ import annotations

import logging
import os

import uvicorn

from .servidor import Configuracao, criar_app, provedor_do_ambiente


def main() -> None:
    logging.basicConfig(level=os.environ.get("PENNA_LOG", "INFO"), format="%(asctime)s %(levelname)s %(name)s: %(message)s")
    app = criar_app(provedor_do_ambiente(), Configuracao.do_ambiente())
    uvicorn.run(app, host=os.environ.get("PENNA_HOST", "0.0.0.0"), port=int(os.environ.get("PENNA_PORT", "8000")),
                proxy_headers=True, forwarded_allow_ips=os.environ.get("FORWARDED_ALLOW_IPS", "127.0.0.1"), access_log=False)


if __name__ == "__main__":
    main()
