"""Cabeçalho da janela: marca à esquerda e competência detectada à direita."""
from __future__ import annotations

import tkinter as tk

from .. import theme
from ..assets import carregar_icone_foto, desenhar_pena_vetorial
from ..metrics import px
from .adaptavel import EmpilharSeEstreito
from .primitives import Chip


class Header(tk.Frame):
    """Faixa branca com o ícone, o nome do produto e, quando conhecida, a competência."""

    def __init__(self, master, marca: str = theme.APP_BRAND, subtitulo: str = theme.APP_SUBTITLE) -> None:
        super().__init__(master, bg=theme.COR_BRANCO)
        interno = tk.Frame(self, bg=theme.COR_BRANCO)
        interno.pack(fill="x", padx=px(theme.ESP_XL), pady=px(14))

        marca_linha = tk.Frame(interno, bg=theme.COR_BRANCO)
        marca_linha.pack(side="left")
        self._icone = carregar_icone_foto(altura_alvo=px(34))
        if self._icone is not None:
            tk.Label(marca_linha, image=self._icone, bg=theme.COR_BRANCO, bd=0).pack(side="left", padx=(0, px(12)))
        else:
            vetor = tk.Canvas(marca_linha, width=px(34), height=px(40), bg=theme.COR_BRANCO, highlightthickness=0, bd=0)
            vetor.pack(side="left", padx=(0, px(12)))
            desenhar_pena_vetorial(vetor, px(2), px(2), escala=0.5 * px(1))

        bloco = tk.Frame(marca_linha, bg=theme.COR_BRANCO)
        bloco.pack(side="left")
        tk.Label(bloco, text=marca, bg=theme.COR_BRANCO, fg=theme.COR_TEXTO_TITULO,
                 font=(theme.FONTE_SEMIBOLD, theme.TAM_TITULO), anchor="w").pack(anchor="w")
        self._subtitulo = tk.Label(bloco, text=subtitulo, bg=theme.COR_BRANCO, fg=theme.COR_TEXTO_MEDIO,
                                   font=(theme.FONTE, theme.TAM_PEQUENO), anchor="w")
        self._subtitulo.pack(anchor="w")

        self._lado_direito = tk.Frame(interno, bg=theme.COR_BRANCO)
        self._lado_direito.pack(side="right")
        EmpilharSeEstreito(interno, 560)   # em janela estreita a marca fica em cima e o lado direito embaixo
        self._chip: Chip | None = None

        tk.Frame(self, bg=theme.COR_BORDA, height=1).pack(side="bottom", fill="x")

    def definir_subtitulo(self, texto: str) -> None:
        """Troca a linha de baixo da marca (o Master mostra aqui a saudação ao master logado)."""
        self._subtitulo.configure(text=texto)

    def set_competencia(self, texto: str) -> None:
        """Mostra o mês analisado (ex.: ``COMPETÊNCIA 2026/06 • JUN``); texto vazio limpa."""
        if self._chip is not None:
            self._chip.destroy()
            self._chip = None
        if texto:
            self._chip = Chip(self._lado_direito, texto.capitalize() if texto.isupper() else texto,
                              "accent", ponto=True, fundo=theme.COR_BRANCO)
            self._chip.pack()


# Nome anterior, mantido para código externo.
HeaderCanvas = Header
