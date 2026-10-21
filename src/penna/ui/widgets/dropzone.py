"""Área de arraste/clique da planilha, com estados vazio, arrastando e carregado."""
from __future__ import annotations

import tkinter as tk
from tkinter import TclError
from typing import Callable, Optional

from .. import theme
from ..metrics import px
from .primitives import Card, Chip, RoundedButton, desenhar_arredondado


def _truncar_meio(texto: str, limite: int) -> str:
    return texto if len(texto) <= limite else texto[: limite // 2 - 1] + "…" + texto[-(limite // 2 - 1):]


class DropZone(Card):
    """Cartão onde a planilha é solta ou escolhida.

    Estados: ``idle`` (borda tracejada), ``dragover`` (destaque na cor da marca) e ``loaded``
    (arquivo, tamanho e o resultado da conferência, via :meth:`set_validacao`).
    """

    def __init__(self, master, hint_text: str = theme.DROP_HINT,
                 on_click_callback: Optional[Callable[[], None]] = None,
                 on_paste_callback: Optional[Callable[[], None]] = None) -> None:
        super().__init__(master, pad=(theme.ESP_L, theme.ESP_M + 4), tracejado=(7, 5), borda=theme.COR_AZUL_DASH,
                         espessura=1.5)
        self._hint = hint_text
        self._subtexto = "ou clique para escolher · .xlsx, .xlsm ou .xls"
        self._on_click = on_click_callback
        self._on_paste = on_paste_callback
        self._state = "idle"
        self._file_name = ""
        self._file_size = ""
        self._chip: Optional[Chip] = None
        self._montar()

    # ---- estados públicos ----
    def set_state_idle(self, hint_text: str | None = None) -> None:
        self._state = "idle"
        if hint_text:
            self._hint = hint_text
        self._montar()

    def set_state_dragover(self) -> None:
        self._state = "dragover"
        self._montar()

    def set_state_loaded(self, file_name: str, file_size: str = "") -> None:
        self._state = "loaded"
        self._file_name, self._file_size = file_name, file_size
        self._montar()

    def set_validacao(self, texto: str, tom: str = "neutral") -> None:
        """Resultado da conferência no cartão do arquivo (``Validando…``, ``Pronta``, ``3 erros``...)."""
        if self._chip is not None:
            try:
                self._chip.definir(texto, tom)
            except (TclError, RuntimeError):
                pass

    def configure(self, cnf=None, **kw):
        """Compatibilidade: aceita ``text=`` (mensagem do estado vazio) e ignora o resto visual."""
        if cnf:
            kw.update(cnf)
        texto = kw.pop("text", None)
        for ignorado in ("bg", "fg", "relief", "bd"):
            kw.pop(ignorado, None)
        if texto is not None and self._state == "idle":
            self._subtexto = str(texto)
            self._montar()
        if kw:
            try:
                super().configure(**kw)
            except (TclError, RuntimeError):
                pass

    config = configure

    # ---- montagem ----
    def _limpar(self) -> None:
        for filho in self.body.winfo_children():
            filho.destroy()
        self._chip = None

    def _montar(self) -> None:
        self._limpar()
        if self._state == "loaded":
            self.estilo(fill=theme.COR_CARD, borda=theme.COR_BORDA, tracejado=None, espessura=1)
            self._montar_carregado()
        elif self._state == "dragover":
            self.estilo(fill=theme.COR_AZUL_TINT, borda=theme.COR_AZUL_PRINCIPAL, tracejado=None, espessura=2)
            self._montar_vazio(destaque=True)
        else:
            self.estilo(fill=theme.COR_CARD, borda=theme.COR_AZUL_DASH, tracejado=(7, 5), espessura=1.5)
            self._montar_vazio(destaque=False)

    def _montar_vazio(self, destaque: bool) -> None:
        fundo = self.body.cget("bg")
        icone = tk.Canvas(self.body, width=px(56), height=px(56), bg=fundo, highlightthickness=0, bd=0)
        icone.pack(pady=(px(2), px(8)))
        self._desenhar_upload(icone, destaque)
        titulo = "Solte a planilha para carregar" if destaque else self._hint
        tk.Label(self.body, text=titulo, bg=fundo, fg=theme.COR_TEXTO_TITULO,
                 font=(theme.FONTE_SEMIBOLD, 12)).pack()
        tk.Label(self.body, text="" if destaque else self._subtexto, bg=fundo, fg=theme.COR_TEXTO_MEDIO,
                 font=(theme.FONTE, theme.TAM_PEQUENO)).pack(pady=(px(3), px(10)))
        if not destaque:
            botoes = tk.Frame(self.body, bg=fundo)
            botoes.pack(pady=(0, px(4)))
            RoundedButton(botoes, "Escolher arquivo", self._clicar, estilo="primary", largura=150, altura=36,
                          fundo=fundo, tamanho_fonte=theme.TAM_PEQUENO).pack(side="left")
            RoundedButton(botoes, "Colar caminho", self._colar, estilo="ghost", largura=120, altura=36,
                          fundo=fundo, tamanho_fonte=theme.TAM_PEQUENO).pack(side="left", padx=(px(8), 0))
        self._tornar_clicavel(self.body)

    def _montar_carregado(self) -> None:
        fundo = self.body.cget("bg")
        linha = tk.Frame(self.body, bg=fundo)
        linha.pack(fill="x")
        icone = tk.Canvas(linha, width=px(42), height=px(50), bg=fundo, highlightthickness=0, bd=0)
        icone.pack(side="left", padx=(0, px(14)))
        self._desenhar_planilha(icone)

        textos = tk.Frame(linha, bg=fundo)
        textos.pack(side="left", fill="x", expand=True)
        tk.Label(textos, text=_truncar_meio(self._file_name, 56), bg=fundo, fg=theme.COR_TEXTO_TITULO,
                 font=(theme.FONTE_SEMIBOLD, 12), anchor="w").pack(fill="x")
        meta = self._file_size or "planilha Excel"
        tk.Label(textos, text=meta, bg=fundo, fg=theme.COR_TEXTO_MEDIO,
                 font=(theme.FONTE, theme.TAM_PEQUENO), anchor="w").pack(fill="x", pady=(px(1), px(6)))
        self._chip = Chip(textos, "Conferindo a planilha…", "neutral", ponto=True, fundo=fundo)
        self._chip.pack(anchor="w")

        RoundedButton(linha, "Trocar", self._clicar, estilo="secondary", largura=84, altura=34,
                      fundo=fundo, tamanho_fonte=theme.TAM_PEQUENO).pack(side="right", anchor="n")

    def _tornar_clicavel(self, widget) -> None:
        """Clique em qualquer ponto vazio do cartão abre o seletor (botões têm o próprio comando)."""
        for filho in widget.winfo_children():
            if isinstance(filho, RoundedButton):
                continue
            filho.bind("<Button-1>", lambda _e: self._clicar(), add="+")
            self._tornar_clicavel(filho)
        widget.bind("<Button-1>", lambda _e: self._clicar(), add="+")
        self.bind("<Button-1>", lambda _e: self._clicar(), add="+")

    def _clicar(self) -> None:
        if self._on_click is not None:
            self._on_click()

    def _colar(self) -> None:
        if self._on_paste is not None:
            self._on_paste()

    # ---- ícones (desenhados, sem arquivos) ----
    @staticmethod
    def _desenhar_upload(canvas: tk.Canvas, destaque: bool) -> None:
        cor = theme.COR_AZUL_PRINCIPAL
        fundo = theme.COR_BRANCO if destaque else theme.COR_AZUL_TINT
        canvas.create_oval(px(2), px(2), px(54), px(54), fill=fundo, outline="")
        canvas.create_line(px(28), px(36), px(28), px(17), fill=cor, width=px(2.5), capstyle="round")
        canvas.create_line(px(20), px(25), px(28), px(17), px(36), px(25), fill=cor, width=px(2.5),
                           capstyle="round", joinstyle="round")
        canvas.create_line(px(19), px(39), px(37), px(39), fill=cor, width=px(2.5), capstyle="round")

    @staticmethod
    def _desenhar_planilha(canvas: tk.Canvas) -> None:
        canvas.create_polygon(px(4), px(2), px(28), px(2), px(38), px(12), px(38), px(48), px(4), px(48),
                              fill=theme.COR_BRANCO, outline=theme.COR_BORDA_FORTE, width=1.5)
        canvas.create_polygon(px(28), px(2), px(28), px(12), px(38), px(12), fill=theme.COR_BORDA, outline=theme.COR_BORDA_FORTE)
        desenhar_arredondado(canvas, px(4), px(26), px(38), px(40), px(4), fill=theme.COR_SUCESSO, outline="")
        canvas.create_text(px(21), px(33), text="XLSX", fill=theme.COR_BRANCO, font=(theme.FONTE_SEMIBOLD, 7))
