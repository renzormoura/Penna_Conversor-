"""Gráficos e cartões de indicador do dashboard, desenhados em ``Canvas`` com o visual do Penna.

Sem bibliotecas de gráfico: o executável fica leve e as cores, a tipografia e os cantos seguem o design system.
Cada gráfico recebe uma lista de :class:`penna.services.dashboard.Barra` e se redesenha ao mudar de tamanho.
"""
from __future__ import annotations

import math
import tkinter as tk
from tkinter import font as tkfont
from tkinter import ttk
from typing import Callable, List, Optional, Sequence, Tuple

from penna.services.dashboard import Barra, Kpi, formatar_inteiro, formatar_variacao

from .. import theme
from ..metrics import px
from .primitives import Card, Chip, desenhar_arredondado

PALETA = (theme.COR_AZUL_PRINCIPAL, "#6FA8E6", "#A9CBF0", "#D3E4F8")
COR_NEUTRA = "#CBD3DE"
COR_BARRA_SUAVE = "#A9CBF0"
COR_GRADE = "#EDF0F4"
COR_TRILHA = "#EEF2F6"
Formato = Callable[[float], str]


def cor_da_categoria(indice: int, rotulo: str = "") -> str:
    """Azuis em degradê para as categorias; cinza para "Não detalhado"."""
    if rotulo == "Não detalhado":
        return COR_NEUTRA
    return PALETA[indice % len(PALETA)]


def teto_do_eixo(maximo: float) -> float:
    """Menor valor 'redondo' (1, 2, 2,5, 5 ou 10 × 10^k) que comporta ``maximo``."""
    if maximo <= 0:
        return 1.0
    base = 10 ** math.floor(math.log10(maximo))
    for passo in (1, 2, 2.5, 5, 10):
        if maximo <= passo * base:
            return passo * base
    return 10 * base  # pragma: no cover  (o laço sempre encerra em 10)


def _cortar(texto: str, largura: int, fonte: tkfont.Font) -> str:
    if fonte.measure(texto) <= largura:
        return texto
    while texto and fonte.measure(texto + "…") > largura:
        texto = texto[:-1]
    return texto.rstrip() + "…"


class _Grafico(tk.Canvas):
    """Base: redesenha ao redimensionar e mostra dica (tooltip) ao passar o mouse nas regiões."""

    def __init__(self, master, altura: int, fundo: str = theme.COR_CARD) -> None:
        super().__init__(master, height=px(altura), bg=fundo, highlightthickness=0, bd=0)
        self._fundo = fundo
        self._regioes: List[Tuple[float, float, float, float, str]] = []
        self._dica: List[int] = []
        self.bind("<Configure>", lambda _e: self.desenhar())
        self.bind("<Motion>", self._mover)
        self.bind("<Leave>", lambda _e: self._esconder_dica())

    def desenhar(self) -> None:  # pragma: no cover  (cada gráfico implementa)
        raise NotImplementedError

    def _vazio(self, texto: str = "Sem dados para mostrar") -> None:
        self.create_text(self.winfo_width() / 2, self.winfo_height() / 2, text=texto, fill=theme.COR_TEXTO_HINT,
                         font=(theme.FONTE, theme.TAM_PEQUENO))

    def _esconder_dica(self) -> None:
        for item in self._dica:
            self.delete(item)
        self._dica = []

    def _mover(self, evento) -> None:
        texto = next((t for x0, y0, x1, y1, t in self._regioes if x0 <= evento.x <= x1 and y0 <= evento.y <= y1), None)
        self._esconder_dica()
        if texto is None:
            return
        fonte = tkfont.Font(family=theme.FONTE_SEMIBOLD, size=theme.TAM_PEQUENO)
        largura, altura = fonte.measure(texto) + px(16), px(26)
        x = min(max(evento.x - largura / 2, px(2)), max(px(2), self.winfo_width() - largura - px(2)))
        y = max(px(2), evento.y - altura - px(10))
        fundo = self.create_polygon(
            *_pontos(x, y, x + largura, y + altura, px(6)), smooth=True, fill=theme.COR_TEXTO_TITULO, outline="")
        escrito = self.create_text(x + largura / 2, y + altura / 2, text=texto, fill=theme.COR_BRANCO,
                                   font=(theme.FONTE_SEMIBOLD, theme.TAM_PEQUENO))
        self._dica = [fundo, escrito]


def _pontos(x1: float, y1: float, x2: float, y2: float, r: float) -> list:
    from .primitives import pontos_arredondados

    return pontos_arredondados(x1, y1, x2, y2, min(r, (x2 - x1) / 2, (y2 - y1) / 2))


class BarrasVerticais(_Grafico):
    """Série mensal: barras com grade, rótulos nos eixos, última barra em destaque e valor ao passar o mouse."""

    def __init__(self, master, altura: int = 230, formato: Formato = formatar_inteiro) -> None:
        super().__init__(master, altura)
        self._dados: List[Barra] = []
        self._formato = formato

    def definir(self, dados: Sequence[Barra]) -> None:
        self._dados = list(dados)
        self.desenhar()

    def desenhar(self) -> None:
        self.delete("all")
        self._regioes = []
        self._dica = []
        largura, altura = self.winfo_width(), self.winfo_height()
        if largura < 20 or altura < 20:
            return
        if not self._dados:
            self._vazio()
            return
        esquerda, direita, topo, base = px(46), px(8), px(18), altura - px(26)
        teto = teto_do_eixo(max(b.valor for b in self._dados))
        fonte_eixo = (theme.FONTE, theme.TAM_MINUSCULO)
        medida_eixo = tkfont.Font(family=theme.FONTE, size=theme.TAM_MINUSCULO)
        for i in range(5):
            y = base - (base - topo) * i / 4
            self.create_line(esquerda, y, largura - direita, y, fill=COR_GRADE)
            self.create_text(esquerda - px(8), y, text=self._formato(teto * i / 4), anchor="e", fill=theme.COR_TEXTO_HINT, font=fonte_eixo)
        slot = (largura - direita - esquerda) / len(self._dados)
        largura_barra = min(px(46), slot * 0.56)
        mostrar_valores = len(self._dados) <= 8 and slot >= px(54)
        for i, barra in enumerate(self._dados):
            centro = esquerda + slot * (i + 0.5)
            alto = (base - topo) * barra.valor / teto
            ultimo = i == len(self._dados) - 1
            cor = theme.COR_AZUL_PRINCIPAL if ultimo or barra.destaque else COR_BARRA_SUAVE
            if alto >= 1:
                desenhar_arredondado(self, centro - largura_barra / 2, base - alto, centro + largura_barra / 2, base,
                                     min(px(5), alto / 2), fill=cor, outline="")
            if mostrar_valores or ultimo:
                self.create_text(centro, base - alto - px(8), text=self._formato(barra.valor), fill=theme.COR_TEXTO_CORPO,
                                 font=(theme.FONTE_SEMIBOLD, theme.TAM_MINUSCULO))
            self.create_text(centro, base + px(13), text=_cortar(barra.rotulo, int(slot) - px(4), medida_eixo),
                             fill=theme.COR_TEXTO_MEDIO, font=fonte_eixo)
            self._regioes.append((centro - slot / 2, topo, centro + slot / 2, base + px(22),
                                  f"{barra.rotulo}: {self._formato(barra.valor)}"))


class BarrasHorizontais(_Grafico):
    """Ranking: um rótulo, a barra proporcional e o valor por linha."""

    ALTURA_LINHA = 42

    def __init__(self, master, formato: Formato = formatar_inteiro, vazio: str = "Sem dados para mostrar") -> None:
        super().__init__(master, altura=60)
        self._dados: List[Barra] = []
        self._formato = formato
        self._texto_vazio = vazio

    def definir(self, dados: Sequence[Barra]) -> None:
        self._dados = list(dados)
        self.configure(height=px(max(60, self.ALTURA_LINHA * len(self._dados) + 6)))
        self.desenhar()

    def desenhar(self) -> None:
        self.delete("all")
        self._regioes = []
        self._dica = []
        largura = self.winfo_width()
        if largura < 40:
            return
        if not self._dados:
            self._vazio(self._texto_vazio)
            return
        maximo = max(b.valor for b in self._dados) or 1
        linha = px(self.ALTURA_LINHA)
        fonte = tkfont.Font(family=theme.FONTE, size=theme.TAM_PEQUENO)
        fonte_valor = tkfont.Font(family=theme.FONTE_SEMIBOLD, size=theme.TAM_PEQUENO)
        fonte_detalhe = tkfont.Font(family=theme.FONTE, size=theme.TAM_MINUSCULO)
        for i, barra in enumerate(self._dados):
            y = i * linha + px(4)
            valor = self._formato(barra.valor)
            x_direita = largura - px(4)
            self.create_text(x_direita, y + px(8), text=valor, anchor="e", fill=theme.COR_TEXTO_TITULO, font=fonte_valor)
            reservado = fonte_valor.measure(valor) + px(12)
            if barra.detalhe:
                self.create_text(x_direita - fonte_valor.measure(valor) - px(8), y + px(8), text=barra.detalhe, anchor="e",
                                 fill=theme.COR_TEXTO_HINT, font=fonte_detalhe)
                reservado += fonte_detalhe.measure(barra.detalhe) + px(8)
            self.create_text(px(4), y + px(8), text=_cortar(barra.rotulo, max(px(40), largura - reservado - px(12)), fonte),
                             anchor="w", fill=theme.COR_TEXTO_CORPO, font=fonte)
            topo, base = y + px(19), y + px(27)
            desenhar_arredondado(self, px(4), topo, largura - px(4), base, px(4), fill=COR_TRILHA, outline="")
            comprimento = (largura - px(8)) * barra.valor / maximo
            if comprimento >= 1:
                desenhar_arredondado(self, px(4), topo, px(4) + max(px(8), comprimento), base, px(4),
                                     fill=theme.COR_AZUL_PRINCIPAL if i == 0 else PALETA[1], outline="")
            self._regioes.append((0, y, largura, y + linha - px(4),
                                  f"{barra.rotulo}: {valor}" + (f" · {barra.detalhe}" if barra.detalhe else "")))


class Rosca(_Grafico):
    """Participação de cada categoria: anel à esquerda e legenda com percentuais à direita."""

    def __init__(self, master, altura: int = 190, centro: str = "") -> None:
        super().__init__(master, altura)
        self._dados: List[Barra] = []
        self._centro = centro

    def definir(self, dados: Sequence[Barra], centro: str = "") -> None:
        self._dados = [b for b in dados if b.valor > 0]
        self._centro = centro
        self.desenhar()

    def desenhar(self) -> None:
        self.delete("all")
        self._regioes = []
        self._dica = []
        largura, altura = self.winfo_width(), self.winfo_height()
        if largura < 40 or altura < 40:
            return
        total = sum(b.valor for b in self._dados)
        if total <= 0:
            self._vazio()
            return
        diametro = min(altura - px(12), largura * 0.42)
        espessura = max(px(14), diametro * 0.2)
        x0, y0 = px(8) + espessura / 2, (altura - diametro) / 2 + espessura / 2
        caixa = (x0, y0, x0 + diametro - espessura, y0 + diametro - espessura)
        inicio = 90.0
        for i, barra in enumerate(self._dados):
            extensao = -360.0 * barra.valor / total
            if len(self._dados) == 1:
                extensao = -359.99
            self.create_arc(*caixa, start=inicio, extent=extensao, style="arc", width=espessura,
                            outline=cor_da_categoria(i, barra.rotulo))
            inicio += extensao
        cx, cy = x0 + (diametro - espessura) / 2, y0 + (diametro - espessura) / 2
        if self._centro:
            self.create_text(cx, cy - px(7), text=self._centro, fill=theme.COR_TEXTO_TITULO, font=(theme.FONTE_SEMIBOLD, theme.TAM_TITULO - 2))
            self.create_text(cx, cy + px(14), text="no total", fill=theme.COR_TEXTO_HINT, font=(theme.FONTE, theme.TAM_MINUSCULO))
        x_legenda = px(8) + diametro + px(24)
        passo = px(26)
        y = (altura - passo * len(self._dados)) / 2 + passo / 2
        fonte = tkfont.Font(family=theme.FONTE, size=theme.TAM_PEQUENO)
        for i, barra in enumerate(self._dados):
            self.create_oval(x_legenda, y - px(5), x_legenda + px(10), y + px(5), fill=cor_da_categoria(i, barra.rotulo), outline="")
            percentual = f"{barra.valor / total * 100:.0f}%".replace(".", ",")
            self.create_text(largura - px(6), y, text=percentual, anchor="e", fill=theme.COR_TEXTO_TITULO,
                             font=(theme.FONTE_SEMIBOLD, theme.TAM_PEQUENO))
            self.create_text(x_legenda + px(18), y, text=_cortar(barra.rotulo, max(px(30), largura - x_legenda - px(58)), fonte),
                             anchor="w", fill=theme.COR_TEXTO_CORPO, font=fonte)
            self._regioes.append((x_legenda, y - passo / 2, largura, y + passo / 2, f"{barra.rotulo}: {formatar_inteiro(barra.valor)} ({percentual})"))
            y += passo


class CartaoKpi(Card):
    """Indicador: rótulo, número grande, variação sobre o mês anterior e uma linha de contexto."""

    def __init__(self, master, kpi: Optional[Kpi] = None) -> None:
        super().__init__(master, pad=(theme.ESP_M + 4, theme.ESP_M))
        self._rotulo = tk.Label(self.body, bg=theme.COR_CARD, fg=theme.COR_TEXTO_MEDIO, anchor="w",
                                font=(theme.FONTE_SEMIBOLD, theme.TAM_PEQUENO))
        self._rotulo.pack(fill="x")
        self._valor = tk.Label(self.body, bg=theme.COR_CARD, fg=theme.COR_TEXTO_TITULO, anchor="w",
                               font=(theme.FONTE_SEMIBOLD, theme.TAM_TITULO + 7))
        self._valor.pack(fill="x", pady=(px(2), 0))
        self._linha = tk.Frame(self.body, bg=theme.COR_CARD)
        self._linha.pack(fill="x", pady=(px(2), 0))
        self._chip: Optional[Chip] = None
        self._detalhe = tk.Label(self._linha, bg=theme.COR_CARD, fg=theme.COR_TEXTO_HINT, anchor="w",
                                 font=(theme.FONTE, theme.TAM_MINUSCULO))
        self._detalhe.pack(side="left")
        if kpi is not None:
            self.definir(kpi)

    def definir(self, kpi: Kpi) -> None:
        self._rotulo.configure(text=kpi.rotulo)
        self._valor.configure(text=kpi.valor)
        if self._chip is not None:
            self._chip.destroy()
            self._chip = None
        if kpi.variacao is not None:
            tom = "accent" if kpi.variacao > 0 else "warning" if kpi.variacao < 0 else "neutral"
            self._chip = Chip(self._linha, formatar_variacao(kpi.variacao), tom)
            self._chip.pack(side="left", padx=(0, px(theme.ESP_S)), before=self._detalhe)
        self._detalhe.configure(text=kpi.detalhe, wraplength=px(190))


class PainelCard(Card):
    """Cartão com título (e subtítulo opcional); o gráfico vai em :attr:`conteudo`."""

    def __init__(self, master, titulo: str, subtitulo: str = "") -> None:
        super().__init__(master, pad=(theme.ESP_M + 4, theme.ESP_M + 2))
        tk.Label(self.body, text=titulo, bg=theme.COR_CARD, fg=theme.COR_TEXTO_TITULO, anchor="w",
                 font=(theme.FONTE_SEMIBOLD, theme.TAM_CORPO)).pack(fill="x")
        if subtitulo:
            tk.Label(self.body, text=subtitulo, bg=theme.COR_CARD, fg=theme.COR_TEXTO_HINT, anchor="w",
                     font=(theme.FONTE, theme.TAM_MINUSCULO)).pack(fill="x")
        self.conteudo = tk.Frame(self.body, bg=theme.COR_CARD)
        self.conteudo.pack(fill="both", expand=True, pady=(px(theme.ESP_S), 0))


class AreaRolavel(tk.Frame):
    """Contêiner com rolagem vertical (roda do mouse incluída); os widgets entram em :attr:`interno`."""

    def __init__(self, master, fundo: str = theme.COR_FUNDO) -> None:
        super().__init__(master, bg=fundo)
        self._tela = tk.Canvas(self, bg=fundo, highlightthickness=0, bd=0)
        barra = ttk.Scrollbar(self, orient="vertical", command=self._tela.yview, style="Penna.Vertical.TScrollbar")
        self._tela.configure(yscrollcommand=barra.set)
        barra.pack(side="right", fill="y")
        self._tela.pack(side="left", fill="both", expand=True)
        self.interno = tk.Frame(self._tela, bg=fundo)
        self._janela = self._tela.create_window(0, 0, anchor="nw", window=self.interno)
        self.interno.bind("<Configure>", lambda _e: self._tela.configure(scrollregion=self._tela.bbox("all")))
        self._tela.bind("<Configure>", lambda e: self._tela.itemconfigure(self._janela, width=e.width))
        self.bind("<Enter>", lambda _e: self._ligar_roda())
        self.bind("<Leave>", lambda _e: self._desligar_roda())

    def _ligar_roda(self) -> None:
        self.bind_all("<MouseWheel>", self._rolar)

    def _desligar_roda(self) -> None:
        self.unbind_all("<MouseWheel>")

    def _rolar(self, evento) -> None:
        if self.interno.winfo_height() > self._tela.winfo_height():
            self._tela.yview_scroll(int(-evento.delta / 120), "units")
