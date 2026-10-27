"""Janela do Penna Master em HTML (pywebview + WebView2 do Windows).

A página é carregada como texto (sem servidor local, nenhuma porta aberta) e conversa com o Python só pela
:class:`~penna.ui.master.web.ponte.Ponte`. Se o WebView2 não estiver instalado, :func:`disponivel` avisa e o
chamador cai na janela antiga (Tkinter), que continua no programa.
"""
from __future__ import annotations

import logging
from pathlib import Path
from typing import Any, Callable, Iterable

from .pagina import montar
from .ponte import Ponte

log = logging.getLogger("penna.master")

TITULO = "Penna Master"
LARGURA, ALTURA = 1280, 800
LARGURA_MINIMA, ALTURA_MINIMA = 1000, 640
LINK_WEBVIEW2 = "https://go.microsoft.com/fwlink/p/?LinkId=2124703"
_CLIENTE_WEBVIEW2 = r"Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}"


def _chaves_do_registro() -> Iterable[Any]:
    import winreg  # só existe no Windows; a importação tardia deixa o módulo carregável em outros testes

    return (
        (winreg.HKEY_LOCAL_MACHINE, r"SOFTWARE\WOW6432Node" + "\\" + _CLIENTE_WEBVIEW2),
        (winreg.HKEY_LOCAL_MACHINE, "SOFTWARE" + "\\" + _CLIENTE_WEBVIEW2),
        (winreg.HKEY_CURRENT_USER, "Software" + "\\" + _CLIENTE_WEBVIEW2),
    )


def ler_versao_webview2() -> str:
    """Versão do runtime do WebView2 instalada ("" se não houver)."""
    try:
        import winreg

        for raiz, chave in _chaves_do_registro():
            try:
                with winreg.OpenKey(raiz, chave) as k:
                    versao = str(winreg.QueryValueEx(k, "pv")[0])
            except OSError:
                continue
            if versao and versao != "0.0.0.0":
                return versao
    except (ImportError, OSError):
        pass
    return ""


def disponivel(ler_versao: Callable[[], str] = ler_versao_webview2) -> bool:
    """Há runtime do WebView2 e a biblioteca de janela está instalada?"""
    try:
        import webview  # noqa: F401
    except ImportError:
        log.warning("pywebview nao instalado")
        return False
    return bool(ler_versao())


def _escolher_arquivo(janela: Any, modo: str, sugestao: str, tipo: str, extensao: str) -> Any:
    import webview

    tipos = (f"{tipo} ({';'.join('*.' + e for e in extensao.split(';'))})", "Todos os arquivos (*.*)")
    abrir = modo in ("abrir", "abrir_varios")
    dialogo = getattr(webview, "FileDialog", None)
    if dialogo is not None:
        alvo = dialogo.OPEN if abrir else dialogo.SAVE
    else:  # versões antigas
        alvo = webview.OPEN_DIALOG if abrir else webview.SAVE_DIALOG
    escolhido = janela.create_file_dialog(alvo, save_filename=sugestao, file_types=tipos, allow_multiple=modo == "abrir_varios")
    if modo == "abrir_varios":
        return [str(c) for c in (escolhido or [])]
    if not escolhido:
        return None
    caminho = escolhido[0] if isinstance(escolhido, (list, tuple)) else escolhido
    if modo == "salvar" and extensao and not Path(str(caminho)).suffix:
        caminho = f"{caminho}.{extensao}"
    return str(caminho)


def abrir() -> None:
    """Abre a janela e só volta quando ela é fechada. Levanta exceção se o WebView2 não puder iniciar."""
    import webview

    ponte = Ponte()
    janela = webview.create_window(
        TITULO, html=montar(), js_api=ponte, width=LARGURA, height=ALTURA, min_size=(LARGURA_MINIMA, ALTURA_MINIMA),
        background_color="#07111F",
    )
    ponte._dialogo = lambda modo, sugestao, tipo, extensao: _escolher_arquivo(janela, modo, sugestao, tipo, extensao)
    webview.start(gui="edgechromium", private_mode=True)
