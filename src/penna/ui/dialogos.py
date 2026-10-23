"""Diálogos do envio à Secretaria no visual do Penna: senha do setor, confirmação e status.

Cada diálogo é uma classe (testável sem laço modal) e uma função ``pedir_*``/``mostrar_*`` que o
exibe e devolve o resultado. A regra de negócio fica em ``penna.services.secretaria``.
"""
from __future__ import annotations

import tkinter as tk
from tkinter import Frame, Label
from typing import Any, Callable, Optional

from penna.services import secretaria as servico
from penna.services.master import AcessoNegadoMaster, ErroMaster
from penna.services.secretaria import AcessoNegado, ErroEnvio, ResumoPronto, SituacaoSecretaria

from . import theme
from .metrics import px
from .tasks import ERROS_TK
from .widgets.primitives import Card, Chip, RoundedButton

TROCAR_CREDENCIAL = object()  # resultado de pedir_senha quando o usuário quer outra credencial
MAX_COMPETENCIAS_NO_STATUS = 12

_TOM_DO_ESTADO = {
    "fechada": "success",
    "enviada": "accent",
    "em_conferencia": "accent",
    "retificada": "warning",
    "reaberta": "warning",
}


def _competencia(cmpt: str) -> str:
    return f"{cmpt[:4]}/{cmpt[4:6]}"


class Modal(tk.Toplevel):
    """Janela modal centralizada sobre a principal, com o fundo e a ordem de foco do Penna."""

    def __init__(self, parent, titulo: str, largura: int = 460) -> None:
        super().__init__(parent)
        self.withdraw()
        self.title(titulo)
        self.configure(bg=theme.COR_FUNDO)
        self.resizable(False, False)
        self.transient(parent.winfo_toplevel())
        self._parent = parent
        self._largura = largura
        self.resultado: Any = None
        self.protocol("WM_DELETE_WINDOW", self.cancelar)
        self.bind("<Escape>", lambda _e: self.cancelar())
        self.corpo = Frame(self, bg=theme.COR_FUNDO)
        self.corpo.pack(fill="both", expand=True, padx=px(theme.ESP_XL), pady=px(theme.ESP_L))
        # Fixa só a largura; a altura segue o conteúdo (os cartões ajustam a altura depois de mapeados).
        Frame(self.corpo, bg=theme.COR_FUNDO, width=px(largura - 2 * theme.ESP_XL), height=0).pack()

    def titulo(self, texto: str, subtexto: str = "") -> None:
        Label(self.corpo, text=texto, bg=theme.COR_FUNDO, fg=theme.COR_TEXTO_TITULO, anchor="w", justify="left",
              font=(theme.FONTE_SEMIBOLD, theme.TAM_TITULO - 3)).pack(fill="x")
        if subtexto:
            Label(self.corpo, text=subtexto, bg=theme.COR_FUNDO, fg=theme.COR_TEXTO_MEDIO, anchor="w",
                  justify="left", wraplength=px(self._largura - 2 * theme.ESP_XL),
                  font=(theme.FONTE, theme.TAM_CORPO)).pack(fill="x", pady=(px(theme.ESP_XS), 0))

    def botoes(self, *itens: tuple, esquerda: Optional[tuple] = None) -> Frame:
        """Linha de botões: ``itens`` = (texto, comando, estilo), alinhados à direita; ``esquerda`` = um botão à esquerda."""
        linha = Frame(self.corpo, bg=theme.COR_FUNDO)
        linha.pack(fill="x", pady=(px(theme.ESP_L), 0))
        if esquerda is not None:
            texto, comando, estilo = esquerda
            RoundedButton(linha, texto, comando, estilo=estilo, largura=150, altura=40).pack(side="left")
        for texto, comando, estilo in reversed(itens):
            RoundedButton(linha, texto, comando, estilo=estilo, largura=120, altura=40).pack(
                side="right", padx=(px(theme.ESP_S), 0))
        return linha

    def fechar(self, resultado: Any = None) -> None:
        self.resultado = resultado
        try:
            self.grab_release()
        except ERROS_TK:
            pass
        self.destroy()

    def cancelar(self) -> None:
        self.fechar(None)

    def exibir(self) -> Any:
        self.update_idletasks()
        try:
            pai = self._parent.winfo_toplevel()
            x = pai.winfo_rootx() + (pai.winfo_width() - self.winfo_reqwidth()) // 2
            y = pai.winfo_rooty() + max(px(40), (pai.winfo_height() - self.winfo_reqheight()) // 3)
            self.geometry(f"+{max(0, x)}+{max(0, y)}")
        except ERROS_TK:
            pass
        self.deiconify()
        try:
            self.grab_set()
        except ERROS_TK:
            pass
        self.focus_force()
        self.wait_window(self)
        return self.resultado


class DialogoSenha(Modal):
    """Senha do setor. ``validar(senha)`` devolve a credencial ou levanta ``AcessoNegado``."""

    def __init__(
        self, parent, setor: str, validar: Callable[[str], Any], *, titulo: Optional[str] = None,
        subtitulo: Optional[str] = None, permite_trocar: bool = True,
    ) -> None:
        super().__init__(parent, "Acesso do setor" if titulo is None else titulo, largura=440)
        self._validar = validar
        self.titulo(titulo or f"Entrar como {setor}",
                    subtitulo or "Digite a senha entregue pela Secretaria. Ela libera o envio neste computador.")
        self.entrada = tk.Entry(self.corpo, show="•", relief="flat", bd=0, bg=theme.COR_BRANCO, fg=theme.COR_TEXTO_TITULO,
                                insertbackground=theme.COR_TEXTO_TITULO, font=(theme.FONTE, theme.TAM_CORPO + 1),
                                highlightthickness=1, highlightbackground=theme.COR_BORDA_FORTE,
                                highlightcolor=theme.COR_AZUL_PRINCIPAL)
        self.entrada.pack(fill="x", ipady=px(8), pady=(px(theme.ESP_M), 0))
        self.entrada.bind("<Return>", lambda _e: self.entrar())
        self.erro = Label(self.corpo, text="", bg=theme.COR_FUNDO, fg=theme.COR_ERRO, anchor="w", justify="left",
                          wraplength=px(380), font=(theme.FONTE, theme.TAM_PEQUENO))
        self.erro.pack(fill="x", pady=(px(theme.ESP_XS), 0))
        self.botoes(
            ("Cancelar", self.cancelar, "secondary"), ("Entrar", self.entrar, "primary"),
            esquerda=("Outra credencial…", self.trocar, "ghost") if permite_trocar else None,
        )
        self.after(80, self.entrada.focus_set)

    def entrar(self) -> None:
        senha = self.entrada.get()
        if not senha:
            self.erro.configure(text="Digite a senha.")
            return
        try:
            credencial = self._validar(senha)
        except (AcessoNegado, AcessoNegadoMaster) as exc:
            self.entrada.delete(0, "end")
            self.erro.configure(text=str(exc))
            return
        except (ErroEnvio, ErroMaster) as exc:
            self.erro.configure(text=str(exc))
            return
        self.fechar(credencial)

    def trocar(self) -> None:
        self.fechar(TROCAR_CREDENCIAL)


class DialogoConfirmacao(Modal):
    """Mostra o que será enviado e deixa claro que não há dado de paciente."""

    def __init__(self, parent, setor: str, resumo: ResumoPronto) -> None:
        super().__init__(parent, "Enviar à Secretaria", largura=480)
        self.titulo(f"Enviar o resumo de {_competencia(resumo.cmpt)}?", f"Setor {setor}")
        cartao = Card(self.corpo, pad=(theme.ESP_M + 4, theme.ESP_M), fundo=theme.COR_FUNDO)
        cartao.pack(fill="x", pady=(px(theme.ESP_M), 0))
        for texto, fonte in (
            (f"{resumo.apacs} APAC(s) · {resumo.qtde} procedimento(s)", (theme.FONTE_SEMIBOLD, theme.TAM_CORPO)),
            (f"{resumo.linhas} linha(s) de totais por procedimento, faixa etária, sexo e município",
             (theme.FONTE, theme.TAM_PEQUENO)),
        ):
            Label(cartao.body, text=texto, bg=theme.COR_CARD, fg=theme.COR_TEXTO_CORPO, anchor="w", justify="left",
                  wraplength=px(380), font=fonte).pack(fill="x")
        Label(self.corpo, text="Nenhum nome, CPF, CNS, endereço ou número de APAC sai deste computador. "
                               "O arquivo segue cifrado.", bg=theme.COR_FUNDO, fg=theme.COR_TEXTO_MEDIO, anchor="w",
              justify="left", wraplength=px(410), font=(theme.FONTE, theme.TAM_PEQUENO)).pack(
            fill="x", pady=(px(theme.ESP_M), 0))
        self.botoes(("Cancelar", self.cancelar, "secondary"), ("Enviar", lambda: self.fechar(True), "primary"))


class DialogoStatus(Modal):
    """Competências conhecidas pela Secretaria e envios pendentes neste computador."""

    def __init__(self, parent, setor: str, situacao: SituacaoSecretaria) -> None:
        super().__init__(parent, "Status do envio", largura=500)
        self.titulo("Status na Secretaria", f"Setor {setor}")
        if not situacao.online:
            self._mensagem("Sem conexão com a Secretaria. Tente de novo quando houver internet.", theme.COR_AVISO)
        elif not situacao.competencias:
            self._mensagem("Nada foi enviado por este setor ainda.", theme.COR_TEXTO_MEDIO)
        else:
            self._lista(situacao)
        if situacao.reenviados:
            self._mensagem(f"{situacao.reenviados} envio(s) pendente(s) foram reenviados agora.", theme.COR_SUCESSO)
        if situacao.pendentes:
            self._mensagem(f"{situacao.pendentes} envio(s) aguardando conexão neste computador.", theme.COR_AVISO)
        for aviso in situacao.avisos:
            self._mensagem(aviso, theme.COR_AVISO)
        self.botoes(("Fechar", lambda: self.fechar(True), "primary"))

    def _mensagem(self, texto: str, cor: str) -> None:
        Label(self.corpo, text=texto, bg=theme.COR_FUNDO, fg=cor, anchor="w", justify="left", wraplength=px(430),
              font=(theme.FONTE, theme.TAM_CORPO)).pack(fill="x", pady=(px(theme.ESP_M), 0))

    def _lista(self, situacao: SituacaoSecretaria) -> None:
        cartao = Card(self.corpo, pad=(theme.ESP_M + 4, theme.ESP_S), fundo=theme.COR_FUNDO)
        cartao.pack(fill="x", pady=(px(theme.ESP_M), 0))
        recentes = sorted(situacao.competencias, key=lambda c: c["cmpt"], reverse=True)[:MAX_COMPETENCIAS_NO_STATUS]
        for item in recentes:
            linha = Frame(cartao.body, bg=theme.COR_CARD)
            linha.pack(fill="x", pady=px(3))
            Label(linha, text=_competencia(item["cmpt"]), bg=theme.COR_CARD, fg=theme.COR_TEXTO_TITULO, width=9,
                  anchor="w", font=(theme.FONTE_SEMIBOLD, theme.TAM_CORPO)).pack(side="left")
            Label(linha, text=f"versão {item.get('ver', '?')}", bg=theme.COR_CARD, fg=theme.COR_TEXTO_MEDIO, width=10,
                  anchor="w", font=(theme.FONTE, theme.TAM_PEQUENO)).pack(side="left")
            estado = item.get("estado", "")
            Chip(linha, servico.ESTADOS.get(estado, estado or "?"), _TOM_DO_ESTADO.get(estado, "neutral")).pack(side="right")


def pedir_senha(parent, setor: str, validar: Callable[[str], Any], **opcoes: Any) -> Any:
    """Credencial desbloqueada, ``TROCAR_CREDENCIAL`` ou ``None`` (cancelado)."""
    return DialogoSenha(parent, setor, validar, **opcoes).exibir()


def confirmar_envio(parent, setor: str, resumo: ResumoPronto) -> bool:
    return bool(DialogoConfirmacao(parent, setor, resumo).exibir())


def mostrar_status(parent, setor: str, situacao: SituacaoSecretaria) -> None:
    DialogoStatus(parent, setor, situacao).exibir()
