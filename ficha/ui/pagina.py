"""Monta a página da ficha numa única string: estilo e script entram dentro do HTML (nenhuma porta aberta, CSP fechada)."""
from __future__ import annotations

import base64
from pathlib import Path

from penna import paths

ARQUIVO_LOGO = "penna_header.png"


def pasta_web() -> Path:
    """Pasta dos arquivos da página: ao lado deste módulo, ou dentro do pacote do executável."""
    local = Path(__file__).resolve().parent / "web"
    if (local / "pagina.html").is_file():
        return local
    return paths.project_root() / "ficha" / "ui" / "web"


def _ler(nome: str) -> str:
    return (pasta_web() / nome).read_text(encoding="utf-8")


def logo_em_texto() -> str:
    try:
        dados = (paths.project_root() / ARQUIVO_LOGO).read_bytes()
    except OSError:
        return "data:image/gif;base64,R0lGODlhAQABAAAAACH5BAEKAAEALAAAAAABAAEAAAICTAEAOw=="
    return "data:image/png;base64," + base64.b64encode(dados).decode("ascii")


def montar() -> str:
    pagina = _ler("pagina.html").replace("/*LOGO*/", logo_em_texto())
    return pagina.replace("/*ESTILO*/", _ler("estilo.css").replace("</style", "<\\/style")).replace(
        "/*SCRIPT*/", _ler("app.js").replace("</script", "<\\/script"))
