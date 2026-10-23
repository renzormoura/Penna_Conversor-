"""Primitivas visuais do design system: retângulo arredondado, cartão, botão e chip.

Tudo desenhado em ``Canvas`` (tkinter não tem cantos arredondados nativos). As medidas
passam por :func:`penna.ui.metrics.px` para acompanhar o DPI da tela.
"""
from __future__ import annotations

import tkinter as tk
from tkinter import font as tkfont
from typing import Callable, Optional, Tuple

from .. import theme
from ..metrics import px


def pontos_arredondados(x1: float, y1: float, x2: float, y2: float, r: float) -> list:
    """Vértices de um retângulo com cantos arredondados (para ``create_polygon(smooth=True)``)."""
    return [
        x1 + r, y1, x2 - r, y1, x2, y1, x2, y1 + r,
        x2, y2 - r, x2, y2, x2 - r, y2, x1 + r, y2,
        x1, y2, x1, y2 - r, x1, y1 + r, x1, y1,
    ]


def desenhar_arredondado(canvas: tk.Canvas, x1, y1, x2, y2, raio, **opcoes) -> int:
    """Desenha um retângulo arredondado e devolve o id do item."""
    raio = max(0, min(raio, (x2 - x1) / 2, (y2 - y1) / 2))
    return canvas.create_polygon(
        pontos_arredondados(x1, y1, x2, y2, raio), smooth=True, splinesteps=16, **opcoes
    )


class Card(tk.Canvas):
    """Superfície arredondada com borda fina; o conteúdo vai em :attr:`body`.

    A altura acompanha o conteúdo. ``tracejado`` desenha a borda pontilhada (área de arraste).
    """

    def __init__(
        self,
        master,
        *,
        fill: str = theme.COR_CARD,
        borda: str = theme.COR_BORDA,
        raio: int = theme.RAIO_CARD,
        pad: Tuple[int, int] = (theme.ESP_L, theme.ESP_M + 4),
        fundo: str = theme.COR_FUNDO,
        tracejado: Optional[Tuple[int, int]] = None,
        espessura: float = 1,
    ) -> None:
        self._pad_x, self._pad_y = px(pad[0]), px(pad[1])
        # altura inicial > pad_y: o Tk só mapeia a janela interna se ela estiver dentro da área visível
        super().__init__(master, bg=fundo, highlightthickness=0, bd=0, height=2 * self._pad_y + px(24))
        self._fill, self._borda, self._raio = fill, borda, raio
        self._tracejado, self._espessura = tracejado, espessura
        self.body = tk.Frame(self, bg=fill)
        self._janela = self.create_window(self._pad_x, self._pad_y, anchor="nw", window=self.body)
        self.bind("<Configure>", self._ao_redimensionar)
        self.body.bind("<Configure>", self._ajustar_altura)

    def estilo(self, *, fill: Optional[str] = None, borda: Optional[str] = None,
               tracejado: Optional[Tuple[int, int]] = None, espessura: Optional[float] = None) -> None:
        """Troca cores/borda (estados: normal, destaque, sucesso, erro) e redesenha."""
        if fill is not None:
            self._fill = fill
            self.body.configure(bg=fill)
        if borda is not None:
            self._borda = borda
        self._tracejado = tracejado
        if espessura is not None:
            self._espessura = espessura
        self._desenhar()

    def _ajustar_altura(self, _evento=None) -> None:
        alvo = self.body.winfo_reqheight() + 2 * self._pad_y
        if int(float(self.cget("height"))) != alvo:
            self.configure(height=alvo)

    def _ao_redimensionar(self, evento) -> None:
        self.itemconfigure(self._janela, width=max(1, evento.width - 2 * self._pad_x))
        self._desenhar()

    def _desenhar(self) -> None:
        self.delete("fundo")
        w, h = self.winfo_width(), self.winfo_height()
        if w < 4 or h < 4:
            return
        opcoes = {"fill": self._fill, "outline": self._borda, "width": self._espessura}
        if self._tracejado:
            opcoes["dash"] = tuple(px(d) for d in self._tracejado)
        desenhar_arredondado(self, 1, 1, w - 1, h - 1, px(self._raio), tags="fundo", **opcoes)
        self.tag_lower("fundo")


class RoundedButton(tk.Canvas):
    """Botão arredondado com estados (normal, hover, pressionado, desabilitado) e foco por teclado.

    ``estilo``: ``primary`` (azul cheio), ``secondary`` (branco com borda) ou ``ghost`` (só texto).
    """

    _ESTILOS = {
        #            fundo,                  texto,                  hover,                  pressionado,            borda
        "primary":   (theme.COR_AZUL_PRINCIPAL, theme.COR_BRANCO,     theme.COR_AZUL_HOVER,   theme.COR_AZUL_ACTIVE,  None),
        "secondary": (theme.COR_BRANCO,         theme.COR_TEXTO_CORPO, "#F1F5F9",             "#E2E8F0",              theme.COR_BORDA_FORTE),
        "ghost":     (None,                     theme.COR_AZUL_PRINCIPAL, theme.COR_AZUL_TINT, theme.COR_AZUL_BORDA,   None),
    }

    def __init__(
        self,
        master,
        texto: str,
        comando: Optional[Callable[[], None]] = None,
        *,
        estilo: str = "primary",
        largura: int = 140,
        altura: int = 40,
        tamanho_fonte: int = theme.TAM_CORPO,
        fundo: str = theme.COR_FUNDO,
    ) -> None:
        super().__init__(master, width=px(largura), height=px(altura), bg=fundo,
                         highlightthickness=0, bd=0, cursor="hand2", takefocus=1)
        self._texto, self._comando, self._estilo = texto, comando, estilo
        self._fundo_pai = fundo
        self._fonte = (theme.FONTE_SEMIBOLD, tamanho_fonte)
        self._estado = "normal"   # normal | hover | pressed | disabled
        self._foco = False
        self.bind("<Configure>", lambda _e: self._desenhar())
        self.bind("<Enter>", lambda _e: self._definir("hover"))
        self.bind("<Leave>", lambda _e: self._definir("normal"))
        self.bind("<ButtonPress-1>", lambda _e: self._definir("pressed"))
        self.bind("<ButtonRelease-1>", self._soltar)
        self.bind("<FocusIn>", lambda _e: self._foco_muda(True))
        self.bind("<FocusOut>", lambda _e: self._foco_muda(False))
        self.bind("<Return>", lambda _e: self.invocar())
        self.bind("<space>", lambda _e: self.invocar())
        self._desenhar()

    # ---- API ----
    def texto(self, novo: str) -> None:
        self._texto = novo
        self._desenhar()

    def definir_estilo(self, estilo: str) -> None:
        """Troca entre ``primary``, ``secondary`` e ``ghost`` (ex.: botões que funcionam como seletor)."""
        self._estilo = estilo
        self._desenhar()

    def habilitar(self, ligado: bool) -> None:
        self._estado = "normal" if ligado else "disabled"
        self.configure(cursor="hand2" if ligado else "arrow")
        self._desenhar()

    @property
    def habilitado(self) -> bool:
        return self._estado != "disabled"

    def invocar(self) -> None:
        if self.habilitado and self._comando is not None:
            self._comando()

    # ---- interação ----
    def _definir(self, estado: str) -> None:
        if self._estado != "disabled":
            self._estado = estado
            self._desenhar()

    def _soltar(self, evento) -> None:
        if self._estado == "pressed":
            dentro = 0 <= evento.x <= self.winfo_width() and 0 <= evento.y <= self.winfo_height()
            self._definir("hover" if dentro else "normal")
            if dentro:
                self.invocar()

    def _foco_muda(self, ligado: bool) -> None:
        self._foco = ligado
        self._desenhar()

    # ---- desenho ----
    def _desenhar(self) -> None:
        self.delete("all")
        w, h = self.winfo_width(), self.winfo_height()
        if w < 4:
            w, h = int(self.cget("width")), int(self.cget("height"))
        bg, fg, hover, pressed, borda = self._ESTILOS[self._estilo]
        if self._estado == "hover":
            cor = hover
        elif self._estado == "pressed":
            cor = pressed
        else:
            cor = bg
        if self._estado == "disabled":
            cor = "#E8ECF1" if bg else None
            fg = theme.COR_TEXTO_HINT
            borda = theme.COR_BORDA if borda else None
        raio = px(theme.RAIO_BOTAO)
        if cor is not None:
            desenhar_arredondado(self, 1, 1, w - 1, h - 1, raio, fill=cor,
                                 outline=borda or cor, width=1)
        if self._foco and self._estado != "disabled":
            desenhar_arredondado(self, 1, 1, w - 1, h - 1, raio, fill="",
                                 outline=theme.COR_AZUL_PRINCIPAL, width=2)
        self.create_text(w // 2, h // 2, text=self._texto, font=self._fonte, fill=fg)


class Chip(tk.Canvas):
    """Pílula pequena de estado (``neutral``, ``accent``, ``success``, ``warning``, ``error``)."""

    _TONS = {
        "neutral": ("#EEF2F6", theme.COR_TEXTO_CORPO, "#EEF2F6"),
        "accent":  (theme.COR_AZUL_TINT, theme.COR_AZUL_PRINCIPAL, theme.COR_AZUL_BORDA),
        "success": (theme.COR_SUCESSO_BG, theme.COR_SUCESSO, theme.COR_SUCESSO_BORDA),
        "warning": (theme.COR_AVISO_BG, theme.COR_AVISO, theme.COR_AVISO_BORDA),
        "error":   (theme.COR_ERRO_BG, theme.COR_ERRO, theme.COR_ERRO_BORDA),
    }

    def __init__(self, master, texto: str = "", tom: str = "neutral", *, ponto: bool = False,
                 fundo: str = theme.COR_CARD, tamanho_fonte: int = theme.TAM_PEQUENO) -> None:
        super().__init__(master, bg=fundo, highlightthickness=0, bd=0)
        self._fonte = (theme.FONTE_SEMIBOLD, tamanho_fonte)
        self._medida = tkfont.Font(family=theme.FONTE_SEMIBOLD, size=tamanho_fonte)
        self._ponto = ponto
        self.definir(texto, tom)

    def definir(self, texto: str, tom: str = "neutral") -> None:
        fundo, texto_cor, borda = self._TONS[tom]
        largura_texto = self._medida.measure(texto)
        altura = px(22)
        recuo = px(10) + (px(12) if self._ponto else 0)
        largura = largura_texto + recuo + px(10)
        self.configure(width=largura, height=altura)
        self.delete("all")
        desenhar_arredondado(self, 1, 1, largura - 1, altura - 1, altura // 2, fill=fundo, outline=borda, width=1)
        x_texto = px(10)
        if self._ponto:
            r = px(3)
            self.create_oval(px(10), altura // 2 - r, px(10) + 2 * r, altura // 2 + r, fill=texto_cor, outline="")
            x_texto = px(10) + px(12)
        self.create_text(x_texto, altura // 2, text=texto, anchor="w", font=self._fonte, fill=texto_cor)


__all__ = ["Card", "Chip", "RoundedButton", "desenhar_arredondado", "pontos_arredondados"]
