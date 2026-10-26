"""Monta a página do Penna Master numa única string: estilo e script entram dentro do HTML.

Assim a janela carrega a página sem servidor local (nenhuma porta aberta no computador) e a política de
segurança da página pode proibir qualquer carga externa.
"""
from __future__ import annotations

import base64
from pathlib import Path

from penna import paths

ARQUIVOS = ("pagina.html", "estilo.css", "app.js")
ARQUIVO_LOGO = "penna_header.png"


def pasta_web() -> Path:
    """Pasta dos arquivos da página: ao lado deste módulo, ou dentro do pacote do executável."""
    local = Path(__file__).resolve().parent
    if (local / "pagina.html").is_file():
        return local
    return paths.project_root() / "penna" / "ui" / "master" / "web"


def _ler(nome: str) -> str:
    return (pasta_web() / nome).read_text(encoding="utf-8")


def logo_em_texto() -> str:
    """A pena do Penna como imagem embutida (a página não carrega nada de fora). Vazia se o arquivo faltar."""
    try:
        dados = (paths.project_root() / ARQUIVO_LOGO).read_bytes()
    except OSError:
        return "data:image/gif;base64,R0lGODlhAQABAAAAACH5BAEKAAEALAAAAAABAAEAAAICTAEAOw=="
    return "data:image/png;base64," + base64.b64encode(dados).decode("ascii")


def montar() -> str:
    pagina = _ler("pagina.html").replace("/*LOGO*/", logo_em_texto())
    # o script e o estilo vão como texto: nada deles pode conter a sequência que fecha a marca que os envolve
    return pagina.replace("/*ESTILO*/", _ler("estilo.css").replace("</style", "<\\/style")).replace(
        "/*SCRIPT*/", _ler("app.js").replace("</script", "<\\/script"))
