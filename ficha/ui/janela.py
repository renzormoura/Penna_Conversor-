"""Janela da ficha digital (pywebview + WebView2).

A ficha roda em **outro processo**: o Conversor usa Tkinter na thread principal e a janela HTML também precisa dela.
Do lado do Conversor, :func:`abrir` só inicia o processo (``<exe> --ficha``); do lado da ficha, :func:`executar` abre a janela
e só volta quando ela é fechada. A página é carregada como texto, sem servidor local.
"""
from __future__ import annotations

import logging
import os
import subprocess
import sys
from pathlib import Path
from tkinter import messagebox
from typing import Any, Optional

log = logging.getLogger("penna.ficha")

TITULO = "Penna Ficha"
LARGURA, ALTURA = 1200, 700
LARGURA_MINIMA, ALTURA_MINIMA = 320, 360       # a página se adapta a qualquer tamanho acima disso
LINK_WEBVIEW2 = "https://go.microsoft.com/fwlink/p/?LinkId=2124703"
ARGUMENTO = "--ficha"

_processo: Optional[subprocess.Popen] = None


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


def _comando() -> tuple:
    """(comando, pasta de trabalho, ambiente) para iniciar a ficha, no executável ou no código-fonte."""
    if getattr(sys, "frozen", False):
        return [sys.executable, ARGUMENTO], None, None
    raiz = Path(__file__).resolve().parents[2]
    ambiente = dict(os.environ)
    ambiente["PYTHONPATH"] = os.pathsep.join([str(raiz / "src"), str(raiz), ambiente.get("PYTHONPATH", "")]).strip(os.pathsep)
    return [sys.executable, "-m", "ficha.beta_main", ARGUMENTO], str(raiz), ambiente


def abrir(app: Any) -> None:
    """Chamado pelo Conversor: inicia a janela da ficha (uma só de cada vez)."""
    global _processo
    if _processo is not None and _processo.poll() is None:
        messagebox.showinfo("Ficha digital", "A ficha já está aberta. Procure a janela “Penna Ficha” na barra de tarefas.")
        return
    if not webview2_disponivel():
        messagebox.showwarning(
            "Ficha digital",
            "A ficha precisa do Microsoft Edge WebView2, que não foi encontrado neste computador.\n\n"
            f"Instale em: {LINK_WEBVIEW2}")
        return
    comando, pasta, ambiente = _comando()
    flags = getattr(subprocess, "CREATE_NO_WINDOW", 0)
    _processo = subprocess.Popen(comando, cwd=pasta, env=ambiente, creationflags=flags)


def _escolher(janela: Any, modo: str, sugestao: str, tipo: str, extensao: str) -> Any:
    import webview

    dialogo = getattr(webview, "FileDialog", None)
    if modo == "pasta":
        alvo = dialogo.FOLDER if dialogo is not None else webview.FOLDER_DIALOG
        escolhido = janela.create_file_dialog(alvo)
        return str(escolhido[0]) if escolhido else None
    tipos = (f"{tipo} ({';'.join('*.' + e for e in extensao.split(';') if e)})", "Todos os arquivos (*.*)")
    abrir_arquivo = modo == "abrir"
    alvo = (dialogo.OPEN if abrir_arquivo else dialogo.SAVE) if dialogo is not None else (
        webview.OPEN_DIALOG if abrir_arquivo else webview.SAVE_DIALOG)
    escolhido = janela.create_file_dialog(alvo, save_filename=sugestao, file_types=tipos)
    if not escolhido:
        return None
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
