"""Painel de pendências da planilha (relatório RCONSIST), com erros primeiro."""
from __future__ import annotations

import tkinter as tk
from tkinter import ttk
from typing import Callable, Optional

from .. import styles, theme
from ..metrics import px
from .primitives import Card, Chip, RoundedButton

_ROTULOS = {"ERR": "ERRO", "AVS": "AVISO"}


class PainelErros(Card):
    """Lista as ocorrências (``ERR`` bloqueia, ``AVS`` só avisa) num cartão com contagem.

    Fica no rodapé da janela quando a planilha tem pendências. Erros vêm antes de avisos; o
    botão de avisos alterna a visibilidade e A−/A+ ajustam o tamanho da letra.
    """

    TAM_FONTE_INI = 9

    def __init__(self, master, ocorrencias, ao_fechar: Optional[Callable[[], None]] = None,
                 fonte_tamanho: int = 9, linhas_visiveis: int = 7) -> None:
        from penna.validation import resumo as resumo_ocorrencias

        n_err, n_avs = resumo_ocorrencias(ocorrencias)
        super().__init__(master, pad=(theme.ESP_M + 4, theme.ESP_M),
                         borda=theme.COR_ERRO_BORDA if n_err else theme.COR_BORDA)
        styles.aplicar(self)
        self._ao_fechar = ao_fechar
        self._tam_fonte = max(6, int(fonte_tamanho))
        self._ocorrencias = sorted(ocorrencias, key=lambda o: (o.tipo != "ERR",))
        self._avisos_visiveis = True
        self._n_err, self._n_avs = n_err, n_avs

        topo = tk.Frame(self.body, bg=theme.COR_CARD)
        topo.pack(fill="x", pady=(0, px(10)))
        self.lbl_titulo = tk.Label(topo, text="Pendências da planilha", bg=theme.COR_CARD,
                                   fg=theme.COR_TEXTO_TITULO, font=(theme.FONTE_SEMIBOLD, 11))
        self.lbl_titulo.pack(side="left")
        if n_err:
            Chip(topo, f"{n_err} erro" + ("s" if n_err != 1 else ""), "error", ponto=True).pack(side="left", padx=(px(10), 0))
        if n_avs:
            Chip(topo, f"{n_avs} aviso" + ("s" if n_avs != 1 else ""), "warning", ponto=True).pack(side="left", padx=(px(6), 0))

        for texto, comando, largura in (("Fechar", self._fechar, 66), ("A+", lambda: self.alterar_fonte(1), 40),
                                        ("A−", lambda: self.alterar_fonte(-1), 40)):
            RoundedButton(topo, texto, comando, estilo="ghost", largura=largura, altura=28,
                          tamanho_fonte=theme.TAM_PEQUENO, fundo=theme.COR_CARD).pack(side="right")
        self._btn_avisos = None
        if n_avs and n_err:
            self._btn_avisos = RoundedButton(topo, "Ocultar avisos", self._alternar_avisos, estilo="ghost",
                                             largura=110, altura=28, tamanho_fonte=theme.TAM_PEQUENO,
                                             fundo=theme.COR_CARD)
            self._btn_avisos.pack(side="right")

        if n_avs and not n_err:
            nota = tk.Label(self.body, text="Somente avisos: a exportação está liberada.", bg=theme.COR_SUCESSO_BG,
                            fg=theme.COR_SUCESSO, font=(theme.FONTE_SEMIBOLD, theme.TAM_PEQUENO), anchor="w",
                            padx=px(10), pady=px(5))
            nota.pack(fill="x", pady=(0, px(8)))

        corpo = tk.Frame(self.body, bg=theme.COR_CARD)
        corpo.pack(fill="both", expand=True)
        self.texto = tk.Text(corpo, height=linhas_visiveis, wrap="none", bd=0, highlightthickness=0,
                             bg=theme.COR_CARD, fg=theme.COR_TEXTO_CORPO, padx=0, pady=px(2),
                             cursor="arrow", spacing1=px(3), spacing3=px(3), takefocus=0)
        barra = ttk.Scrollbar(corpo, orient="vertical", command=self.texto.yview, style="Penna.Vertical.TScrollbar")
        self.texto.configure(yscrollcommand=barra.set)
        self.texto.pack(side="left", fill="both", expand=True)
        barra.pack(side="right", fill="y")
        self._configurar_tags()
        self._preencher()

    # ---- conteúdo ----
    def _configurar_tags(self) -> None:
        n = self._tam_fonte
        self.texto.configure(font=(theme.FONTE, n), tabs=(px(74), px(190), px(256)))
        self.texto.tag_configure("cabecalho", font=(theme.FONTE_SEMIBOLD, max(6, n - 1)), foreground=theme.COR_TEXTO_HINT)
        self.texto.tag_configure("ERR", font=(theme.FONTE_SEMIBOLD, n - 1), foreground=theme.COR_ERRO,
                                 background=theme.COR_ERRO_BG)
        self.texto.tag_configure("AVS", font=(theme.FONTE_SEMIBOLD, n - 1), foreground=theme.COR_AVISO,
                                 background=theme.COR_AVISO_BG)
        self.texto.tag_configure("apac", font=("Consolas", n), foreground=theme.COR_TEXTO_MEDIO)
        self.texto.tag_configure("codigo", font=("Consolas", n), foreground=theme.COR_TEXTO_MEDIO)
        self.texto.tag_configure("descricao", foreground=theme.COR_TEXTO_CORPO)

    def _preencher(self) -> None:
        self.texto.configure(state="normal")
        self.texto.delete("1.0", "end")
        self.texto.insert("end", "TIPO\tAPAC\tCÓDIGO\tDESCRIÇÃO\n", "cabecalho")
        for o in self._ocorrencias:
            if o.tipo != "ERR" and not self._avisos_visiveis:
                continue
            self.texto.insert("end", f" {_ROTULOS.get(o.tipo, o.tipo)} ", o.tipo)
            self.texto.insert("end", f"\t{o.num_apac or '—'}", "apac")
            self.texto.insert("end", f"\t{o.cod}", "codigo")
            self.texto.insert("end", f"\t{o.descricao}\n", "descricao")
        self.texto.configure(state="disabled")

    # ---- ações ----
    def _alternar_avisos(self) -> None:
        self._avisos_visiveis = not self._avisos_visiveis
        if self._btn_avisos is not None:
            self._btn_avisos.texto("Ocultar avisos" if self._avisos_visiveis else "Mostrar avisos")
        self._preencher()

    def _fechar(self) -> None:
        if self._ao_fechar is not None:
            self._ao_fechar()

    def alterar_fonte(self, delta: int) -> None:
        novo = min(20, max(7, self._tam_fonte + delta))
        if novo != self._tam_fonte:
            self._tam_fonte = novo
            self._configurar_tags()

    def focus_set(self):
        self.texto.focus_set()
        return super().focus_set()
