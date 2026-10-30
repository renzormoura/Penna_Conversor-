"""Janela da ficha digital (pywebview + WebView2).

O Penna Beta abre direto nesta janela (``beta_main``): :func:`executar` mostra a tela de login e só volta quando a janela é
fechada. A página é carregada como texto, sem servidor local.
"""
from __future__ import annotations

import logging
from typing import Any

log = logging.getLogger("penna.ficha")

TITULO = "Penna Ficha"
LARGURA, ALTURA = 1200, 700
LARGURA_MINIMA, ALTURA_MINIMA = 320, 360       # a página se adapta a qualquer tamanho acima disso
LINK_WEBVIEW2 = "https://go.microsoft.com/fwlink/p/?LinkId=2124703"

_CLIENTE_WEBVIEW2 = r"Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}"


def versao_webview2() -> str:
    """Versão do runtime do WebView2 instalada ("" se não houver)."""
    try:
        import winreg

        chaves = (
            (winreg.HKEY_LOCAL_MACHINE, r"SOFTWARE\WOW6432Node" + "\\" + _CLIENTE_WEBVIEW2),
            (winreg.HKEY_LOCAL_MACHINE, "SOFTWARE" + "\\" + _CLIENTE_WEBVIEW2),
            (winreg.HKEY_CURRENT_USER, "Software" + "\\" + _CLIENTE_WEBVIEW2),
        )
        for raiz, chave in chaves:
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


def webview2_disponivel() -> bool:
    try:
        import webview  # noqa: F401
    except ImportError:
        return False
    return bool(versao_webview2())


def _escolher(janela: Any, modo: str, sugestao: str, tipo: str, extensao: str) -> Any:
    import webview

    dialogo = getattr(webview, "FileDialog", None)
    if modo == "pasta":
        alvo = dialogo.FOLDER if dialogo is not None else webview.FOLDER_DIALOG
        escolhido = janela.create_file_dialog(alvo)
        return str(escolhido[0]) if escolhido else None
    tipos = (f"{tipo} ({';'.join('*.' + e for e in extensao.split(';') if e)})", "Todos os arquivos (*.*)")
    abrir_arquivo = modo in ("abrir", "abrir_varios")
    alvo = (dialogo.OPEN if abrir_arquivo else dialogo.SAVE) if dialogo is not None else (
        webview.OPEN_DIALOG if abrir_arquivo else webview.SAVE_DIALOG)
    escolhido = janela.create_file_dialog(alvo, allow_multiple=modo == "abrir_varios", save_filename=sugestao, file_types=tipos)
    if not escolhido:
        return None
    if modo == "abrir_varios":
        return [str(x) for x in escolhido]
    return str(escolhido[0] if isinstance(escolhido, (list, tuple)) else escolhido)


def executar() -> None:
    """Abre a janela da ficha e só volta quando ela é fechada."""
    import webview

    from .pagina import montar
    from .ponte import Ponte

    ponte = Ponte()
    janela = webview.create_window(
        TITULO, html=montar(), js_api=ponte, width=LARGURA, height=ALTURA, min_size=(LARGURA_MINIMA, ALTURA_MINIMA),
        background_color="#F5F7FA")
    ponte._dialogo = lambda modo, sugestao, tipo, extensao: _escolher(janela, modo, sugestao, tipo, extensao)
    webview.start(gui="edgechromium", private_mode=True)
