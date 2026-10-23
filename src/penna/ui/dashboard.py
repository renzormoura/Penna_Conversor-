"""Janela de dashboard: indicadores, série mensal e distribuições. Serve ao setor (no Conversor) e à Secretaria (no Master).

Só desenha o que :mod:`penna.services.dashboard` calculou. A troca de competência é decidida por quem abre a janela
(``ao_trocar``): o setor baixa outro painel; o master recalcula a partir dos resumos que já tem.
"""
from __future__ import annotations

import tkinter as tk
from tkinter import ttk
from typing import Callable, Dict, Optional, Sequence

from penna import paths
from penna.services.dashboard import (
    Barra,
    Indicadores,
    formatar_inteiro,
    rotulo_competencia,
)

from . import theme
from .metrics import px
from .tasks import ERROS_TK
from .widgets.charts import AreaRolavel, BarrasHorizontais, BarrasVerticais, CartaoKpi, PainelCard, Rosca
from .widgets.primitives import Card, RoundedButton

LARGURA_INICIAL, ALTURA_INICIAL = 1060, 740
LARGURA_MINIMA, ALTURA_MINIMA = 860, 560
COLUNAS = 12

TrocaDeCompetencia = Callable[[str], Optional[Indicadores]]


class JanelaDashboard(tk.Toplevel):
    def __init__(
        self, parent, indicadores: Indicadores, competencias: Sequence[str] = (),
        ao_trocar: Optional[TrocaDeCompetencia] = None,
    ) -> None:
        super().__init__(parent)
        self.withdraw()
        self.configure(bg=theme.COR_FUNDO)
        self._ao_trocar = ao_trocar
        self._metrica = "apacs"
        self._indicadores = indicadores
        self._competencias = list(competencias) or [indicadores.cmpt]
        self._rotulos: Dict[str, str] = {rotulo_competencia(c, longo=True): c for c in self._competencias}
        self.title(indicadores.titulo)
        self._configurar_janela(parent)
        self._construir_topo()
        self.area = AreaRolavel(self)
        self.area.pack(fill="both", expand=True)
        self._renderizar()
        self.deiconify()

    # ------------------------------------------------------------------ janela

    def _configurar_janela(self, parent) -> None:
        largura = min(px(LARGURA_INICIAL), self.winfo_screenwidth() - px(60))
        altura = min(px(ALTURA_INICIAL), self.winfo_screenheight() - px(96))
        x = max(0, parent.winfo_rootx() + px(30))
        y = max(0, parent.winfo_rooty() + px(20))
        self.geometry(f"{largura}x{altura}+{x}+{y}")
        self.minsize(min(px(LARGURA_MINIMA), largura), min(px(ALTURA_MINIMA), altura))
        raiz = paths.project_root()
        for nome in ("penna.ico", "apac_icon.ico"):
            if (raiz / nome).exists():
                try:
                    self.iconbitmap(str(raiz / nome))
                    break
                except ERROS_TK:
                    pass

    def _construir_topo(self) -> None:
        topo = tk.Frame(self, bg=theme.COR_BRANCO)
        topo.pack(fill="x")
        interno = tk.Frame(topo, bg=theme.COR_BRANCO)
        interno.pack(fill="x", padx=px(theme.ESP_XL), pady=px(14))
        textos = tk.Frame(interno, bg=theme.COR_BRANCO)
        textos.pack(side="left")
        self._titulo = tk.Label(textos, bg=theme.COR_BRANCO, fg=theme.COR_TEXTO_TITULO, anchor="w",
                                font=(theme.FONTE_SEMIBOLD, theme.TAM_TITULO))
        self._titulo.pack(anchor="w")
        self._subtitulo = tk.Label(textos, bg=theme.COR_BRANCO, fg=theme.COR_TEXTO_MEDIO, anchor="w",
                                   font=(theme.FONTE, theme.TAM_PEQUENO))
        self._subtitulo.pack(anchor="w")
        controles = tk.Frame(interno, bg=theme.COR_BRANCO)
        controles.pack(side="right")
        self._botoes_metrica: Dict[str, RoundedButton] = {}
        for chave, texto in (("qtde", "Procedimentos"), ("apacs", "APACs")):
            botao = RoundedButton(controles, texto, lambda c=chave: self._definir_metrica(c), largura=116, altura=34,
                                  tamanho_fonte=9, fundo=theme.COR_BRANCO)
            botao.pack(side="right", padx=(px(theme.ESP_XS), 0))
            self._botoes_metrica[chave] = botao
        self._variavel_competencia = tk.StringVar()
        if len(self._competencias) > 1 or self._ao_trocar is not None:
            self._combo = ttk.Combobox(controles, textvariable=self._variavel_competencia, values=list(self._rotulos),
                                       state="readonly", style="Penna.TCombobox", width=18, font=(theme.FONTE, theme.TAM_CORPO))
            self._combo.pack(side="right", padx=(px(theme.ESP_M), px(theme.ESP_M)))
            self._combo.bind("<<ComboboxSelected>>", self._competencia_escolhida)
        tk.Frame(self, bg=theme.COR_BORDA, height=1).pack(fill="x")

    # ------------------------------------------------------------------ ações

    def _definir_metrica(self, metrica: str) -> None:
        if metrica != self._metrica:
            self._metrica = metrica
            self._renderizar()

    def _competencia_escolhida(self, _evento=None) -> None:
        cmpt = self._rotulos.get(self._variavel_competencia.get())
        if cmpt is None or cmpt == self._indicadores.cmpt or self._ao_trocar is None:
            return
        novos = self._ao_trocar(cmpt)
        if novos is not None:
            self.mostrar(novos)

    def desfazer_selecao(self) -> None:
        """Volta o seletor para a competência mostrada (quando a troca falhou)."""
        self._variavel_competencia.set(rotulo_competencia(self._indicadores.cmpt, longo=True))

    def mostrar(self, indicadores: Indicadores) -> None:
        """Troca o conteúdo (usado quando os dados da nova competência chegam)."""
        self._indicadores = indicadores
        if indicadores.cmpt not in self._competencias:
            self._competencias.append(indicadores.cmpt)
        self._renderizar()

    # ------------------------------------------------------------------ desenho

    def _renderizar(self) -> None:
        ind = self._indicadores
        self.title(ind.titulo)
        self._titulo.configure(text=ind.titulo)
        self._subtitulo.configure(text=ind.subtitulo)
        self._variavel_competencia.set(rotulo_competencia(ind.cmpt, longo=True))
        self._marcar_metrica()
        for filho in self.area.interno.winfo_children():
            filho.destroy()
        corpo = self.area.interno
        for coluna in range(COLUNAS):
            corpo.columnconfigure(coluna, weight=1, uniform="col")
        margem = px(theme.ESP_XL)
        espaco = px(theme.ESP_S)
        linha = 0

        def colocar(widget, coluna: int, largura: int, linha_atual: int) -> None:
            widget.grid(row=linha_atual, column=coluna, columnspan=largura, sticky="nsew",
                        padx=(margem if coluna == 0 else espaco, margem if coluna + largura == COLUNAS else espaco),
                        pady=(px(theme.ESP_L) if linha_atual == 0 else espaco, espaco))

        for i, kpi in enumerate(ind.kpis[:4]):
            colocar(CartaoKpi(corpo, kpi), i * 3, 3, linha)
        linha += 1

        metrica = "qtde" if self._metrica == "qtde" else "apacs"
        nome_metrica = "Procedimentos" if metrica == "qtde" else "APACs"
        serie = PainelCard(corpo, f"Evolução mensal · {nome_metrica}", "últimos 12 meses")
        grafico = BarrasVerticais(serie.conteudo, altura=230)
        grafico.pack(fill="both", expand=True)
        grafico.definir([Barra(rotulo_competencia(p.cmpt), getattr(p, metrica)) for p in ind.serie])
        colocar(serie, 0, 8, linha)

        sexo = PainelCard(corpo, "Por sexo", "participação nas APACs")
        rosca = Rosca(sexo.conteudo, altura=190)
        rosca.pack(fill="both", expand=True)
        rosca.definir(ind.sexos, centro=formatar_inteiro(sum(b.valor for b in ind.sexos)) if ind.sexos else "")
        colocar(sexo, 8, 4, linha)
        linha += 1

        procedimentos = PainelCard(corpo, "Procedimentos mais realizados", "por quantidade")
        ranking = BarrasHorizontais(procedimentos.conteudo, vazio="Nenhum procedimento nesta competência")
        ranking.pack(fill="both", expand=True)
        ranking.definir(ind.procedimentos)
        colocar(procedimentos, 0, 8, linha)

        faixa = PainelCard(corpo, "Faixa etária", "APACs por faixa")
        barras_faixa = BarrasVerticais(faixa.conteudo, altura=230)
        barras_faixa.pack(fill="both", expand=True)
        barras_faixa.definir([Barra(b.rotulo, b.valor) for b in ind.faixas])
        colocar(faixa, 8, 4, linha)
        linha += 1

        if ind.setores:
            setores = PainelCard(corpo, "Setores", f"{nome_metrica} na competência")
            grafico_setores = BarrasHorizontais(setores.conteudo)
            grafico_setores.pack(fill="both", expand=True)
            grafico_setores.definir(sorted(
                (Barra(s.setor, getattr(s, metrica), f"{formatar_inteiro(s.apacs if metrica == 'qtde' else s.qtde)} "
                       f"{'APACs' if metrica == 'qtde' else 'proc.'}") for s in ind.setores), key=lambda b: -b.valor))
            colocar(setores, 0, 6, linha)
            municipios = PainelCard(corpo, "Municípios", "de residência dos pacientes")
            grafico_municipios = BarrasHorizontais(municipios.conteudo)
            grafico_municipios.pack(fill="both", expand=True)
            grafico_municipios.definir(ind.municipios)
            colocar(municipios, 6, 6, linha)
        else:
            municipios = PainelCard(corpo, "Municípios", "de residência dos pacientes")
            grafico_municipios = BarrasHorizontais(municipios.conteudo)
            grafico_municipios.pack(fill="both", expand=True)
            grafico_municipios.definir(ind.municipios)
            colocar(municipios, 0, COLUNAS, linha)
        linha += 1

        if ind.avisos:
            nota = Card(corpo, fill=theme.COR_AVISO_BG, borda=theme.COR_AVISO_BORDA, pad=(theme.ESP_M + 4, theme.ESP_M))
            for aviso in ind.avisos:
                tk.Label(nota.body, text=aviso, bg=theme.COR_AVISO_BG, fg=theme.COR_AVISO, anchor="w", justify="left",
                         wraplength=px(940), font=(theme.FONTE, theme.TAM_PEQUENO)).pack(fill="x")
            colocar(nota, 0, COLUNAS, linha)
            linha += 1
        tk.Frame(corpo, bg=theme.COR_FUNDO, height=px(theme.ESP_L)).grid(row=linha, column=0, columnspan=COLUNAS)

    def _marcar_metrica(self) -> None:
        """Mostra qual métrica está ativa: botão da métrica ativa fica em azul, o outro em branco."""
        for chave, botao in self._botoes_metrica.items():
            botao.definir_estilo("primary" if chave == self._metrica else "secondary")


def abrir(
    parent, indicadores: Indicadores, competencias: Sequence[str] = (), ao_trocar: Optional[TrocaDeCompetencia] = None,
) -> JanelaDashboard:
    return JanelaDashboard(parent, indicadores, competencias, ao_trocar)


__all__ = ["JanelaDashboard", "abrir"]
