"""Área das numerações APAC na tela do Conversor: receber o TXT, ver a distribuição e baixar os arquivos."""
from __future__ import annotations

import tkinter as tk
from tkinter import ttk
from typing import Callable, Dict, Optional

from penna.numeracao import Distribuicao, ListaNumeros, ROTULOS

from . import theme
from .metrics import px
from .widgets.primitives import Card, RoundedButton

TITULO = "Numerações APAC (TXT)"
DICA = "Solte aqui os TXT com as numerações (um por tipo; pode soltar vários de uma vez). O programa distribui nas linhas sem número."


class PainelNumeracao(Card):
    """Cartão com o resumo da lista de números e os botões de ação; ``acoes`` liga cada botão a uma função do app."""

    def __init__(self, master, acoes: Dict[str, Callable[[], None]]) -> None:
        super().__init__(master, pad=(theme.ESP_L, theme.ESP_M), tracejado=(7, 5), borda=theme.COR_AZUL_DASH, espessura=1.5)
        self._acoes = acoes
        fundo = self.body.cget("bg")
        self._fundo = fundo
        topo = tk.Frame(self.body, bg=fundo)
        topo.pack(fill="x")
        tk.Label(topo, text=TITULO, bg=fundo, fg=theme.COR_TEXTO_TITULO, font=(theme.FONTE_SEMIBOLD, theme.TAM_CORPO),
                 anchor="w").pack(side="left")
        self._texto = tk.Label(self.body, text=DICA, bg=fundo, fg=theme.COR_TEXTO_MEDIO, font=(theme.FONTE, theme.TAM_PEQUENO),
                               anchor="w", justify="left", wraplength=px(600))
        self._texto.pack(fill="x", pady=(px(2), px(8)))
        self._botoes_frame = tk.Frame(self.body, bg=fundo)
        self._botoes_frame.pack(fill="x")
        self._botoes: Dict[str, RoundedButton] = {}
        for chave, rotulo, largura, estilo in (
            ("escolher", "Adicionar TXT", 130, "primary"), ("distribuir", "Ver distribuição", 140, "secondary"),
            ("excel", "Baixar Excel numerado", 190, "secondary"), ("sobras", "Baixar sobras", 120, "secondary"),
            ("usados", "Baixar usados", 120, "secondary"), ("remover", "Remover lista", 120, "ghost"),
        ):
            botao = RoundedButton(self._botoes_frame, rotulo, lambda c=chave: self._acoes[c](), estilo=estilo, largura=largura,
                                  altura=32, fundo=fundo, tamanho_fonte=theme.TAM_PEQUENO)
            self._botoes[chave] = botao
        self._ordenar()
        self._botoes_frame.bind("<Configure>", lambda _e: self._ordenar(), add="+")
        self.body.bind("<Configure>", self._quebrar_texto, add="+")
        self.definir_lista(None)

    def destacar(self, ligado: bool) -> None:
        """Borda azul cheia enquanto um arquivo é arrastado por cima; volta ao tracejado ao sair."""
        if ligado:
            self.estilo(borda=theme.COR_AZUL_PRINCIPAL, tracejado=None, espessura=2)
        else:
            self.estilo(borda=theme.COR_AZUL_DASH, tracejado=(7, 5), espessura=1.5)

    def _quebrar_texto(self, evento) -> None:
        self._texto.configure(wraplength=max(px(160), evento.width - px(8)))

    def _ordenar(self) -> None:
        """Botões em linhas: tantos por linha quanto couberem na largura atual."""
        largura = max(self._botoes_frame.winfo_width(), 1)
        x = linha = coluna = 0
        for botao in self._botoes.values():
            w = botao.winfo_reqwidth() + px(8)
            if coluna and x + w > largura:
                linha, coluna, x = linha + 1, 0, 0
            botao.grid(row=linha, column=coluna, padx=(0, px(8)), pady=(0, px(6)), sticky="w")
            x += w
            coluna += 1

    def definir_lista(self, lista: Optional[ListaNumeros], resumo: str = "") -> None:
        tem = lista is not None and len(lista) > 0
        if not tem:
            self._texto.configure(text=DICA if lista is None else "O arquivo não tem nenhum número de 13 dígitos válido.")
        else:
            texto = "\n".join(_linha_do_arquivo(a) for a in lista.arquivos)
            partes = [f"{n} de {ROTULOS.get(t, t)}" for t, n in sorted(lista.contagem().items())]
            texto += "\nDisponíveis: " + (", ".join(partes) if partes else "nenhum") + "."
            if lista.avisos:
                texto += "\n" + " ".join(lista.avisos)
            if resumo:
                texto += "\n" + resumo
            self._texto.configure(text=texto)
        for chave in ("distribuir", "sobras", "usados", "remover"):
            self._botoes[chave].habilitar(tem if chave != "remover" else lista is not None)
        self._botoes["excel"].habilitar(False)

    def definir_resumo(self, lista: ListaNumeros, resumo: str, pode_baixar_excel: bool) -> None:
        self.definir_lista(lista, resumo)
        self._botoes["excel"].habilitar(pode_baixar_excel)


def _linha_do_arquivo(arquivo) -> str:
    nome = arquivo.titulo or arquivo.nome or "arquivo"
    mes = f" {arquivo.competencia[4:]}/{arquivo.competencia[:4]}" if arquivo.competencia else ""
    sufixo = " · já utilizada, não será distribuída" if arquivo.ja_utilizado else ""
    return f"• {nome}{mes}: {arquivo.lidos} número(s){sufixo}"


def mostrar_distribuicao(pai, distribuicao: Distribuicao) -> None:
    """Tabela com a linha do Excel, o tipo e o número de cada APAC que o programa numerou (sem nome nem documento)."""
    janela = tk.Toplevel(pai)
    janela.title("Distribuição da numeração")
    janela.configure(bg=theme.COR_FUNDO)
    janela.geometry(f"{px(560)}x{px(460)}")
    janela.minsize(px(300), px(240))
    tk.Label(janela, text=distribuicao.frase(), bg=theme.COR_FUNDO, fg=theme.COR_TEXTO_CORPO,
             font=(theme.FONTE, theme.TAM_PEQUENO), justify="left", anchor="w", wraplength=px(520)).pack(fill="x", padx=px(14), pady=(px(12), px(6)))
    for aviso in distribuicao.avisos:
        tk.Label(janela, text="• " + aviso, bg=theme.COR_FUNDO, fg=theme.COR_AVISO, font=(theme.FONTE, theme.TAM_PEQUENO),
                 justify="left", anchor="w", wraplength=px(520)).pack(fill="x", padx=px(14))
    quadro = tk.Frame(janela, bg=theme.COR_FUNDO)
    quadro.pack(fill="both", expand=True, padx=px(14), pady=px(10))
    arvore = ttk.Treeview(quadro, columns=("linha", "tipo", "numero", "origem"), show="headings", height=10)
    for col, titulo, larg in (("linha", "Linha do Excel", 100), ("tipo", "Tipo", 130), ("numero", "Número", 150), ("origem", "Situação", 120)):
        arvore.heading(col, text=titulo)
        arvore.column(col, width=px(larg), anchor="w")
    barra = ttk.Scrollbar(quadro, orient="vertical", command=arvore.yview)
    arvore.configure(yscrollcommand=barra.set)
    barra.pack(side="right", fill="y")
    arvore.pack(side="left", fill="both", expand=True)
    for linha in sorted(set(distribuicao.novos) | set(distribuicao.sem_tipo) | {l for ls in distribuicao.faltaram.values() for l in ls}):
        if linha in distribuicao.novos:
            origem = "mesmo número de antes" if linha in distribuicao.reaproveitados else "novo"
            tipo = ROTULOS.get(distribuicao.tipos_das_linhas.get(linha, ""), "")
            arvore.insert("", "end", values=(linha, tipo, distribuicao.novos[linha], origem))
        elif linha in distribuicao.sem_tipo:
            arvore.insert("", "end", values=(linha, "sem tipo definido", "digite o número", ""))
        else:
            tipo = ROTULOS.get(distribuicao.tipos_das_linhas.get(linha, ""), "")
            arvore.insert("", "end", values=(linha, tipo, "faltou número", ""))
    RoundedButton(janela, "Fechar", janela.destroy, estilo="secondary", largura=100, altura=34, fundo=theme.COR_FUNDO,
                  tamanho_fonte=theme.TAM_PEQUENO).pack(pady=(0, px(12)))
    janela.transient(pai)
