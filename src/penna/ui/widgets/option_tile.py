"""Cartão selecionável (liga/desliga) para as opções de exportação."""
from __future__ import annotations

import tkinter as tk

from .. import theme
from ..metrics import px
from .primitives import Card, desenhar_arredondado


class OptionTile(Card):
    """Opção de exportação como cartão: caixa de seleção, título e descrição.

    Selecionada: borda e fundo na cor da marca. O clique em qualquer ponto alterna ``variavel``.
    """

    def __init__(self, master, titulo: str, descricao: str, variavel: tk.BooleanVar) -> None:
        super().__init__(master, pad=(theme.ESP_M + 4, theme.ESP_M), raio=theme.RAIO_CARD)
        self.variavel = variavel
        self.configure(cursor="hand2")

        linha = tk.Frame(self.body, bg=theme.COR_CARD)
        linha.pack(fill="x")
        self._caixa = tk.Canvas(linha, width=px(22), height=px(22), bg=theme.COR_CARD, highlightthickness=0, bd=0)
        self._caixa.pack(side="left", anchor="n", padx=(0, px(theme.ESP_M)), pady=(px(1), 0))
        textos = tk.Frame(linha, bg=theme.COR_CARD)
        textos.pack(side="left", fill="x", expand=True)
        self._titulo = tk.Label(textos, text=titulo, bg=theme.COR_CARD, fg=theme.COR_TEXTO_TITULO,
                                font=(theme.FONTE_SEMIBOLD, theme.TAM_CORPO), anchor="w")
        self._titulo.pack(fill="x")
        self._descricao = tk.Label(textos, text=descricao, bg=theme.COR_CARD, fg=theme.COR_TEXTO_MEDIO,
                                   font=(theme.FONTE, theme.TAM_PEQUENO), anchor="w", justify="left",
                                   wraplength=px(300))
        self._descricao.pack(fill="x", pady=(px(2), 0))

        for alvo in (self, self.body, linha, textos, self._caixa, self._titulo, self._descricao):
            alvo.bind("<Button-1>", self._alternar)
            alvo.configure(cursor="hand2")
        self.variavel.trace_add("write", lambda *_: self._atualizar())
        self.bind("<Configure>", self._configurar, add="+")
        self._atualizar()

    def _configurar(self, evento) -> None:
        self._descricao.configure(wraplength=max(px(120), evento.width - px(90)))

    def _alternar(self, _evento=None) -> None:
        self.variavel.set(not self.variavel.get())

    def _atualizar(self) -> None:
        ligado = bool(self.variavel.get())
        fill = theme.COR_AZUL_TINT if ligado else theme.COR_CARD
        self.estilo(fill=fill, borda=theme.COR_AZUL_PRINCIPAL if ligado else theme.COR_BORDA,
                    espessura=1)
        for w in (self._titulo, self._descricao, self._caixa, self._caixa.master, self._titulo.master):
            w.configure(bg=fill)
        self._caixa.delete("all")
        lado = px(20)
        desenhar_arredondado(self._caixa, 1, 1, lado, lado, px(6),
                             fill=theme.COR_AZUL_PRINCIPAL if ligado else theme.COR_BRANCO,
                             outline=theme.COR_AZUL_PRINCIPAL if ligado else theme.COR_BORDA_FORTE, width=1.5)
        if ligado:
            self._caixa.create_line(px(6), px(11), px(9), px(14.5), px(15), px(7),
                                    fill=theme.COR_BRANCO, width=px(2), capstyle="round", joinstyle="round")
