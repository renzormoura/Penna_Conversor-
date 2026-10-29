"""Peças para a janela se adaptar a qualquer largura e altura: área com rolagem e linhas que se empilham."""
from __future__ import annotations

import tkinter as tk
from tkinter import ttk
from typing import Optional

from ..metrics import px

_ROLAM_SOZINHOS = ("Treeview", "Listbox", "Text", "TCombobox", "Scrollbar", "Canvas")


class AreaRolavel(tk.Frame):
    """Contêiner que acompanha a largura da janela e ganha barra de rolagem quando falta altura.

    Os blocos vão dentro de ``interno``. Com espaço sobrando, ``interno`` ocupa a altura toda (os ``expand`` seguem valendo).
    """

    def __init__(self, master, bg: str) -> None:
        super().__init__(master, bg=bg)
        self._tela = tk.Canvas(self, bg=bg, highlightthickness=0, bd=0, width=1, height=1)
        self._barra = ttk.Scrollbar(self, orient="vertical", command=self._tela.yview)
        self._tela.configure(yscrollcommand=self._barra.set)
        self._tela.pack(side="left", fill="both", expand=True)
        self.interno = tk.Frame(self._tela, bg=bg)
        self._janela = self._tela.create_window(0, 0, window=self.interno, anchor="nw")
        self._barra_visivel = False
        self.interno.bind("<Configure>", self._ajustar, add="+")
        self._tela.bind("<Configure>", self._ajustar, add="+")
        self.bind("<Enter>", self._ligar_roda, add="+")
        self.bind("<Leave>", self._desligar_roda, add="+")
        self._ultima_altura = 0
        self.after(200, self._vigiar)

    def _vigiar(self) -> None:
        """O Tk não avisa quando o conteúdo muda de altura sozinho (linhas que empilham, painel que abre): confere de tempos em tempos."""
        try:
            pedida = self.interno.winfo_reqheight()
            if pedida != self._ultima_altura:
                self._ultima_altura = pedida
                self._ajustar()
            self.after(200, self._vigiar)
        except tk.TclError:
            pass

    def _ajustar(self, _evento=None) -> None:
        largura, altura = self._tela.winfo_width(), self._tela.winfo_height()
        if largura < 2 or altura < 2:
            return
        pedida = self.interno.winfo_reqheight()
        self._tela.itemconfigure(self._janela, width=largura, height=max(altura, pedida))
        self._tela.configure(scrollregion=(0, 0, largura, max(altura, pedida)))
        precisa = pedida > altura
        if precisa and not self._barra_visivel:
            self._barra.pack(side="right", fill="y")
            self._barra_visivel = True
        elif not precisa and self._barra_visivel:
            self._barra.pack_forget()
            self._barra_visivel = False
            self._tela.yview_moveto(0)

    def _ligar_roda(self, _evento=None) -> None:
        self.bind_all("<MouseWheel>", self._roda)

    def _desligar_roda(self, evento=None) -> None:
        # o ponteiro só sai de verdade quando não está sobre um filho
        if evento is not None:
            sob = self.winfo_containing(evento.x_root, evento.y_root)
            if sob is not None and str(sob).startswith(str(self)):
                return
        self.unbind_all("<MouseWheel>")

    def _roda(self, evento) -> Optional[str]:
        if not self._barra_visivel:
            return None
        sob = self.winfo_containing(evento.x_root, evento.y_root)
        if sob is not None and sob.winfo_class() in _ROLAM_SOZINHOS:
            return None
        self._tela.yview_scroll(-1 if evento.delta > 0 else 1, "units" if abs(evento.delta) < 120 else "pages")
        return "break"


class EmpilharSeEstreito:
    """Põe os filhos de ``linha`` um embaixo do outro quando ela fica mais estreita que ``limite`` (em px de 96 dpi).

    Os filhos precisam ter sido empacotados antes (``pack``); a configuração original volta quando a largura cresce.
    """

    def __init__(self, linha: tk.Misc, limite: int) -> None:
        self._linha = linha
        self._limite = limite
        self._originais: list = []
        self._estreito = False
        linha.bind("<Configure>", self._ao_mudar, add="+")

    def _guardar(self) -> None:
        if self._originais:
            return
        for filho in self._linha.pack_slaves():
            info = dict(filho.pack_info())
            info.pop("in", None)
            self._originais.append((filho, info))

    def _ao_mudar(self, evento) -> None:
        if evento.widget is not self._linha or evento.width < 2:
            return
        estreito = evento.width < px(self._limite)
        if estreito == self._estreito:
            return
        self._guardar()
        self._estreito = estreito
        for filho, info in self._originais:
            filho.pack_forget()
            if estreito:
                larga = info.get("fill") in ("x", "both")
                filho.pack(side="top", anchor="w", fill="x" if larga else "none", pady=(0, px(4)))
            else:
                filho.pack(**info)


class GradeDeUmaOuDuas:
    """Cartões lado a lado que passam para uma coluna quando a largura de ``linha`` é menor que ``limite``."""

    def __init__(self, linha: tk.Misc, limite: int, espaco: int) -> None:
        self._linha = linha
        self._limite = limite
        self._espaco = espaco
        self._estreito: Optional[bool] = None
        linha.bind("<Configure>", self._ao_mudar, add="+")

    def _ao_mudar(self, evento) -> None:
        if evento.widget is not self._linha or evento.width < 2:
            return
        estreito = evento.width < px(self._limite)
        if estreito == self._estreito:
            return
        self._estreito = estreito
        if estreito:
            self._linha.columnconfigure(0, weight=1, uniform="")
            self._linha.columnconfigure(1, weight=0, uniform="")
        else:
            self._linha.columnconfigure((0, 1), weight=1, uniform="opcoes")
        filhos = sorted(self._linha.grid_slaves(), key=lambda w: int(w.grid_info()["column"]) + 2 * int(w.grid_info()["row"]))
        for i, filho in enumerate(filhos):
            if estreito:
                filho.grid(row=i, column=0, sticky="nsew", padx=0, pady=(0 if i == 0 else px(self._espaco), 0))
            else:
                filho.grid(row=0, column=i, sticky="nsew", padx=(0, px(self._espaco)) if i == 0 else (px(self._espaco), 0), pady=0)
