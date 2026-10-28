"""Ponto de entrada da ficha dentro do Conversor: um bloco novo no fim da janela e o portão de senha.

O Conversor chama :func:`construir_bloco` (acréscimo em ``penna/ui/app.py``). Tudo daqui para
dentro é novo: se algo falhar, o erro fica no bloco e o Conversor segue funcionando.
"""
from __future__ import annotations

import logging
from tkinter import Frame, Label, messagebox
from typing import Any

from penna.services.secretaria import AcessoNegado
from penna.ui import dialogos, theme
from penna.ui.metrics import px
from penna.ui.widgets.primitives import RoundedButton

from . import acesso

log = logging.getLogger("penna.ficha")

PORTAO = acesso.Portao()


def _validar_senha(senha: str) -> bool:
    """Para o diálogo de senha: ``True`` se liberou; levanta ``AcessoNegado`` com a mensagem se não."""
    resultado = PORTAO.tentar(senha)
    if resultado == acesso.LIBERADO:
        return True
    if resultado == acesso.BLOQUEADO:
        raise AcessoNegado(f"Muitas tentativas. Aguarde {PORTAO.segundos_de_espera()} s para tentar de novo.")
    raise AcessoNegado(f"Senha incorreta. Restam {PORTAO.tentativas_restantes} tentativa(s).")


def abrir(app: Any) -> None:
    """Pede a senha (se ainda não liberada) e abre a ficha."""
    try:
        if not PORTAO.liberado:
            if PORTAO.segundos_de_espera() > 0:
                messagebox.showwarning("Ficha digital", f"Aguarde {PORTAO.segundos_de_espera()} s para tentar de novo.")
                return
            liberou = dialogos.pedir_senha(
                app.root, "Ficha digital", _validar_senha, titulo="Ficha digital: acesso restrito",
                subtitulo="Esta função ainda não foi liberada. Digite a senha de acesso.", permite_trocar=False)
            if not liberou:
                return
        from .ui import janela  # só aqui o resto do pacote é carregado
        janela.abrir(app)
    except Exception as erro:  # noqa: BLE001  fronteira: a ficha nunca derruba o Conversor
        log.exception("falha ao abrir a ficha")
        messagebox.showerror("Ficha digital", f"Não foi possível abrir a ficha:\n{erro}")


def construir_bloco(app: Any, corpo: Frame) -> None:
    """Bloco “Ficha digital” no mesmo estilo do bloco “Secretaria de Saúde”."""
    bloco = Frame(corpo, bg=theme.COR_FUNDO)
    bloco.pack(fill="x", pady=(px(theme.ESP_L), 0))
    Frame(bloco, bg=theme.COR_BORDA, height=1).pack(fill="x", pady=(0, px(theme.ESP_M)))
    linha = Frame(bloco, bg=theme.COR_FUNDO)
    linha.pack(fill="x")
    textos = Frame(linha, bg=theme.COR_FUNDO)
    textos.pack(side="left", fill="x", expand=True)
    Label(textos, text="Ficha digital", bg=theme.COR_FUNDO, fg=theme.COR_TEXTO_TITULO, anchor="w",
          font=(theme.FONTE_SEMIBOLD, theme.TAM_CORPO)).pack(anchor="w")
    Label(textos, text="Preencha o paciente aqui, sem Excel. Acesso restrito.",
          bg=theme.COR_FUNDO, fg=theme.COR_TEXTO_MEDIO, anchor="w",
          font=(theme.FONTE, theme.TAM_PEQUENO)).pack(anchor="w")
    app.btn_ficha = RoundedButton(linha, "Abrir a ficha", lambda: abrir(app), estilo="secondary",
                                  largura=200, altura=44, tamanho_fonte=10, fundo=theme.COR_FUNDO)
    app.btn_ficha.pack(side="right")
