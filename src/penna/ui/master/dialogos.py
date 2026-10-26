"""Diálogos do Penna Master: primeiro acesso, setores, masters, relé e conferência de um resumo."""
from __future__ import annotations

import tkinter as tk
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path
from tkinter import Frame, Label, filedialog, ttk
from typing import Any, Callable, Dict, List, Optional, Sequence, Tuple

from penna.services import master as servico
from penna.services.master import Conferencia, ErroMaster, SessaoMaster

from .. import theme
from ..dialogos import Modal
from ..metrics import px
from ..tasks import ERROS_TK
from ..widgets.primitives import Chip, RoundedButton

MAX_LINHAS_NA_CONFERENCIA = 200
RESTAURAR_BACKUP = object()  # resultado do primeiro acesso quando o usuário prefere restaurar um backup


@dataclass(frozen=True)
class Campo:
    chave: str
    rotulo: str
    secreto: bool = False
    inicial: str = ""
    dica: str = ""
    marcar: bool = False   # caixa de seleção em vez de texto


def _entrada(pai, secreto: bool = False, somente_leitura: bool = False) -> tk.Entry:
    return tk.Entry(
        pai, show="•" if secreto else "", relief="flat", bd=0, bg=theme.COR_BRANCO, fg=theme.COR_TEXTO_TITULO,
        readonlybackground=theme.COR_BRANCO, insertbackground=theme.COR_TEXTO_TITULO,
        font=(theme.FONTE, theme.TAM_CORPO + 1), highlightthickness=1, highlightbackground=theme.COR_BORDA_FORTE,
        highlightcolor=theme.COR_AZUL_PRINCIPAL, state="readonly" if somente_leitura else "normal",
    )


def _rotulo(pai, texto: str, **opcoes: Any) -> Label:
    padrao = dict(bg=theme.COR_FUNDO, fg=theme.COR_TEXTO_MEDIO, anchor="w", justify="left",
                  font=(theme.FONTE, theme.TAM_PEQUENO))
    padrao.update(opcoes)
    return Label(pai, text=texto, **padrao)


class DialogoFormulario(Modal):
    """Formulário de campos simples. ``executar(valores)`` faz a ação; ErroMaster mantém o diálogo aberto com o motivo."""

    def __init__(
        self, parent, titulo: str, subtitulo: str, campos: Sequence[Campo], acao: str,
        executar: Callable[[Dict[str, Any]], Any], largura: int = 460, extra: Optional[Tuple[str, Any]] = None,
    ) -> None:
        super().__init__(parent, titulo, largura=largura)
        self._executar = executar
        self._campos = list(campos)
        self.entradas: Dict[str, tk.Entry] = {}
        self._marcas: Dict[str, tk.BooleanVar] = {}
        self.titulo(titulo, subtitulo)
        for campo in self._campos:
            if campo.marcar:
                var = tk.BooleanVar(value=bool(campo.inicial))
                self._marcas[campo.chave] = var
                tk.Checkbutton(self.corpo, text=campo.rotulo, variable=var, bg=theme.COR_FUNDO, anchor="w",
                               activebackground=theme.COR_FUNDO, font=(theme.FONTE, theme.TAM_CORPO),
                               fg=theme.COR_TEXTO_CORPO, selectcolor=theme.COR_BRANCO).pack(
                    fill="x", pady=(px(theme.ESP_M), 0))
            else:
                _rotulo(self.corpo, campo.rotulo, font=(theme.FONTE_SEMIBOLD, theme.TAM_PEQUENO)).pack(
                    fill="x", pady=(px(theme.ESP_M), px(theme.ESP_XS)))
                entrada = _entrada(self.corpo, campo.secreto)
                entrada.insert(0, campo.inicial)
                entrada.pack(fill="x", ipady=px(7))
                entrada.bind("<Return>", lambda _e: self.confirmar())
                self.entradas[campo.chave] = entrada
            if campo.dica:
                _rotulo(self.corpo, campo.dica, fg=theme.COR_TEXTO_HINT, wraplength=px(largura - 2 * theme.ESP_XL)).pack(
                    fill="x", pady=(px(2), 0))
        self.erro = _rotulo(self.corpo, "", fg=theme.COR_ERRO, wraplength=px(largura - 2 * theme.ESP_XL))
        self.erro.pack(fill="x", pady=(px(theme.ESP_S), 0))
        self.botoes(
            ("Cancelar", self.cancelar, "secondary"), (acao, self.confirmar, "primary"),
            esquerda=(extra[0], lambda: self.fechar(extra[1]), "ghost") if extra else None,
        )
        primeiro = next(iter(self.entradas.values()), None)
        if primeiro is not None:
            self.after(80, primeiro.focus_set)

    def valores(self) -> Dict[str, Any]:
        valores: Dict[str, Any] = {}
        for campo in self._campos:
            if campo.marcar:
                valores[campo.chave] = bool(self._marcas[campo.chave].get())
            else:
                bruto = self.entradas[campo.chave].get()
                valores[campo.chave] = bruto if campo.secreto else bruto.strip()
        return valores

    def confirmar(self) -> None:
        self.erro.configure(text="")
        try:
            self.configure(cursor="watch")
            self.update_idletasks()
            resultado = self._executar(self.valores())
        except ErroMaster as exc:
            self.erro.configure(text=str(exc))
            return
        finally:
            try:
                self.configure(cursor="")
            except ERROS_TK:
                pass
        self.fechar(True if resultado is None else resultado)


def _conferem(valores: Dict[str, Any]) -> None:
    if valores["senha"] != valores["confirmar"]:
        raise ErroMaster("As senhas não conferem.")


def primeiro_acesso(parent) -> Any:
    """Cria o cofre deste computador. Devolve (sessão, hash do token do master), ``RESTAURAR_BACKUP`` ou None."""

    def executar(v: Dict[str, Any]) -> Tuple[SessaoMaster, str]:
        _conferem(v)
        return servico.criar_cofre(v["nome"], v["senha"], url=v["url"])

    return DialogoFormulario(
        parent, "Primeiro acesso",
        "Crie o cofre deste computador. Ele guarda as chaves dos setores e é aberto pela sua senha.",
        [Campo("nome", "Seu nome"),
         Campo("senha", "Senha", secreto=True, dica="Pelo menos 8 caracteres; quanto mais longa, melhor (uma frase que você lembre)."),
         Campo("confirmar", "Repita a senha", secreto=True),
         Campo("url", "URL do relé", dica="Pode deixar em branco agora e configurar depois, em Relé.")],
        "Criar cofre", executar, extra=("Abrir cofre recebido…", RESTAURAR_BACKUP),
    ).exibir()


def cadastrar_setor(parent, sessao: SessaoMaster) -> Optional[Path]:
    """Cadastra um setor e salva o arquivo de credencial. Devolve o caminho da credencial ou None."""

    def executar(v: Dict[str, Any]) -> Path:
        _conferem(v)
        setor = v["setor"].strip().upper()
        destino = filedialog.asksaveasfilename(
            parent=parent, title="Salvar a credencial do setor", defaultextension=".cred",
            initialfile=f"{setor or 'SETOR'}.cred", filetypes=[("Credencial do setor", "*.cred")],
        )
        if not destino:
            raise ErroMaster("Escolha onde salvar a credencial do setor.")
        return servico.cadastrar_setor(sessao, v["setor"], v["senha"], Path(destino))

    return DialogoFormulario(
        parent, "Cadastrar setor",
        "O setor recebe o arquivo .cred e a senha que você definir aqui (entregue a senha em separado).",
        [Campo("setor", "Código do setor", dica="Letras sem acento, números e _ (ex.: FATURAMENTO, FARMACIA)."),
         Campo("senha", "Senha do setor", secreto=True, dica="Pelo menos 8 caracteres; quanto mais longa, melhor."),
         Campo("confirmar", "Repita a senha", secreto=True)],
        "Cadastrar e salvar", executar,
    ).exibir()


def nova_credencial(parent, sessao: SessaoMaster, setor: str) -> Optional[Path]:
    def executar(v: Dict[str, Any]) -> Path:
        _conferem(v)
        destino = filedialog.asksaveasfilename(
            parent=parent, title="Salvar a nova credencial", defaultextension=".cred",
            initialfile=f"{setor}.cred", filetypes=[("Credencial do setor", "*.cred")],
        )
        if not destino:
            raise ErroMaster("Escolha onde salvar a credencial do setor.")
        return servico.nova_credencial(sessao, setor, v["senha"], Path(destino), girar_chave=v["girar"])

    return DialogoFormulario(
        parent, f"Nova credencial de {setor}",
        "Gera outro arquivo .cred e outra senha e cancela a credencial anterior do setor.",
        [Campo("senha", "Nova senha do setor", secreto=True, dica="Pelo menos 8 caracteres; quanto mais longa, melhor."),
         Campo("confirmar", "Repita a senha", secreto=True),
         Campo("girar", "Trocar também a chave de cifragem (use se a credencial antiga vazou)", marcar=True)],
        "Gerar", executar,
    ).exibir()


class DialogoHash(Modal):
    """Mostra o hash do token do master para colar no relé (HASH_MASTER_INICIAL) e permite copiá-lo."""

    def __init__(self, parent, hash_token: str, inicial: bool = True) -> None:
        super().__init__(parent, "Hash do master", largura=520)
        self.titulo(
            "Cadastre este hash no relé",
            "No Apps Script, cole-o em HASH_MASTER_INICIAL e execute iniciar() uma vez. "
            if inicial else "É o que identifica este master no relé. Não é a senha nem o token.",
        )
        self.campo = _entrada(self.corpo)
        self.campo.insert(0, hash_token)
        self.campo.configure(state="readonly")
        self.campo.pack(fill="x", ipady=px(7), pady=(px(theme.ESP_M), 0))
        self.aviso = _rotulo(self.corpo, "", fg=theme.COR_SUCESSO)
        self.aviso.pack(fill="x", pady=(px(theme.ESP_XS), 0))
        self.botoes(("Fechar", lambda: self.fechar(True), "primary"), esquerda=("Copiar hash", self.copiar, "ghost"))
        self._hash = hash_token

    def copiar(self) -> None:
        try:
            self.clipboard_clear()
            self.clipboard_append(self._hash)
            self.aviso.configure(text="Hash copiado.")
        except ERROS_TK:
            self.aviso.configure(text="Não foi possível copiar; selecione o texto e use Ctrl+C.", fg=theme.COR_ERRO)


class DialogoRele(Modal):
    """URL do relé, teste de conexão e o hash do master logado."""

    def __init__(self, parent, sessao: SessaoMaster) -> None:
        super().__init__(parent, "Relé da Secretaria", largura=520)
        self._sessao = sessao
        self.titulo("Relé da Secretaria", "A URL termina em /exec e aparece ao publicar o app da Web no Apps Script.")
        _rotulo(self.corpo, "URL do relé", font=(theme.FONTE_SEMIBOLD, theme.TAM_PEQUENO)).pack(
            fill="x", pady=(px(theme.ESP_M), px(theme.ESP_XS)))
        self.url = _entrada(self.corpo)
        self.url.insert(0, sessao.cofre.url)
        self.url.pack(fill="x", ipady=px(7))
        self.resultado_teste = _rotulo(self.corpo, "", wraplength=px(460))
        self.resultado_teste.pack(fill="x", pady=(px(theme.ESP_S), 0))
        self.botoes(
            ("Fechar", self.cancelar, "secondary"), ("Salvar e testar", self.salvar_e_testar, "primary"),
            esquerda=("Ver hash do master", lambda: DialogoHash(self, servico.hash_do_master(sessao), False).exibir(), "ghost"),
        )

    def salvar_e_testar(self) -> None:
        try:
            self.configure(cursor="watch")
            self.update_idletasks()
            servico.configurar_url(self._sessao, self.url.get())
            self.resultado_teste.configure(text=servico.testar_rele(self._sessao), fg=theme.COR_SUCESSO)
        except ErroMaster as exc:
            self.resultado_teste.configure(text=str(exc), fg=theme.COR_ERRO)
        finally:
            try:
                self.configure(cursor="")
            except ERROS_TK:
                pass


class DialogoMasters(Modal):
    """Masters do cofre: adicionar, trocar a senha e remover."""

    def __init__(self, parent, sessao: SessaoMaster) -> None:
        super().__init__(parent, "Masters", largura=600 if sessao.analista else 480)
        self._sessao = sessao
        self.titulo("Masters", "Cada master tem a própria senha para abrir o cofre. O analista confere e publica; o final só recebe."
                    if sessao.analista else "Aqui você troca a sua senha de acesso.")
        self.lista = tk.Listbox(self.corpo, height=6, relief="flat", bd=0, activestyle="none",
                                font=(theme.FONTE, theme.TAM_CORPO), bg=theme.COR_BRANCO, fg=theme.COR_TEXTO_CORPO,
                                selectbackground=theme.COR_AZUL_TINT, selectforeground=theme.COR_TEXTO_TITULO,
                                highlightthickness=1, highlightbackground=theme.COR_BORDA, exportselection=False)
        self.lista.pack(fill="x", pady=(px(theme.ESP_M), 0))
        self.aviso = _rotulo(self.corpo, "", fg=theme.COR_ERRO, wraplength=px(420))
        self.aviso.pack(fill="x", pady=(px(theme.ESP_S), 0))
        linha = Frame(self.corpo, bg=theme.COR_FUNDO)
        linha.pack(fill="x", pady=(px(theme.ESP_S), 0))
        acoes = [("Trocar senha…", self.trocar, "secondary")]
        if sessao.analista:
            acoes = [("Adicionar…", self.adicionar, "secondary")] + acoes + [
                ("Remover", self.remover, "secondary"), ("Cofre do final…", self.entregar_final, "secondary")]
        for texto, comando, estilo in acoes:
            RoundedButton(linha, texto, comando, estilo=estilo, largura=130, altura=38).pack(
                side="left", padx=(0, px(theme.ESP_S)))
        self.botoes(("Fechar", lambda: self.fechar(True), "primary"),
                    esquerda=("Backup do cofre…", self.backup, "ghost") if sessao.analista else None)
        self._recarregar()

    def _recarregar(self) -> None:
        self.lista.delete(0, "end")
        cofre = self._sessao.cofre
        for nome in cofre.masters:
            self.lista.insert("end", f"{nome} · {cofre.papel_de(nome)}" + ("  (você)" if nome == self._sessao.nome else ""))
        if self.lista.size():
            self.lista.selection_set(cofre.masters.index(self._sessao.nome) if self._sessao.nome in cofre.masters else 0)

    def _selecionado(self) -> Optional[str]:
        marcado = self.lista.curselection()
        return self._sessao.cofre.masters[marcado[0]] if marcado else None

    def adicionar(self) -> None:
        def executar(v: Dict[str, Any]) -> bool:
            _conferem(v)
            servico.novo_master(self._sessao, v["nome"], v["senha"], papel="final" if v["final"] else "analista")
            return True

        if DialogoFormulario(
            self, "Adicionar master", "A pessoa passa a abrir o cofre com a senha definida aqui.",
            [Campo("nome", "Nome"), Campo("senha", "Senha", secreto=True, dica="Pelo menos 8 caracteres; quanto mais longa, melhor."),
             Campo("confirmar", "Repita a senha", secreto=True),
             Campo("final", "Master final: só recebe o consolidado que o analista publica", marcar=True)], "Adicionar", executar,
        ).exibir():
            self._recarregar()
            self.aviso.configure(text="Se for um master final, use Cofre do final… para gerar o arquivo que ele vai abrir.",
                                 fg=theme.COR_TEXTO_MEDIO)

    def entregar_final(self) -> None:
        destino = filedialog.asksaveasfilename(
            parent=self, title="Salvar o cofre do master final", defaultextension=".json", initialfile="cofre_final_penna.json",
            filetypes=[("Cofre do Penna", "*.json")],
        )
        if not destino:
            return
        try:
            salvo = servico.exportar_cofre_final(self._sessao, Path(destino))
        except ErroMaster as exc:
            self.aviso.configure(text=str(exc), fg=theme.COR_ERRO)
            return
        self.aviso.configure(
            text=f"Salvo em {salvo}. Entregue o arquivo ao master final (ele o abre em Abrir cofre recebido…), sem as chaves dos setores.",
            fg=theme.COR_SUCESSO)

    def trocar(self) -> None:
        nome = self._selecionado()
        if nome is None:
            return

        def executar(v: Dict[str, Any]) -> bool:
            _conferem(v)
            servico.trocar_senha_master(self._sessao, nome, v["senha"])
            return True

        DialogoFormulario(
            self, f"Trocar a senha de {nome}", "Vale na próxima vez que essa pessoa abrir o cofre.",
            [Campo("senha", "Nova senha", secreto=True, dica="Pelo menos 8 caracteres; quanto mais longa, melhor."),
             Campo("confirmar", "Repita a senha", secreto=True)], "Trocar", executar,
        ).exibir()

    def backup(self) -> None:
        sugestao = f"cofre_penna_{datetime.now():%Y%m%d}.json"
        destino = filedialog.asksaveasfilename(
            parent=self, title="Salvar o backup do cofre", defaultextension=".json", initialfile=sugestao,
            filetypes=[("Cofre do Penna", "*.json")],
        )
        if not destino:
            return
        try:
            salvo = servico.copiar_cofre(self._sessao, Path(destino))
        except ErroMaster as exc:
            self.aviso.configure(text=str(exc), fg=theme.COR_ERRO)
            return
        self.aviso.configure(text=f"Backup salvo em {salvo}. Guarde-o fora deste computador; ele só abre com a senha de um master.",
                             fg=theme.COR_SUCESSO)

    def remover(self) -> None:
        nome = self._selecionado()
        if nome is None:
            return
        try:
            servico.remover_master(self._sessao, nome)
        except ErroMaster as exc:
            self.aviso.configure(text=str(exc))
            return
        self.aviso.configure(text="")
        self._recarregar()


_TOM_ESTADO = {"fechada": "success", "enviada": "accent", "em_conferencia": "accent", "retificada": "warning", "reaberta": "warning"}


class DialogoConferencia(Modal):
    """Números de um resumo recebido, para o master conferir antes de fechar."""

    def __init__(self, parent, conferencia: Conferencia, situacao: str = "", tom: str = "accent") -> None:
        super().__init__(parent, "Conferência", largura=720)
        competencia = f"{conferencia.cmpt[:4]}/{conferencia.cmpt[4:6]}"
        self.titulo(f"{conferencia.setor} · {competencia}", f"Versão {conferencia.ver}"
                    + (f" · enviada em {conferencia.gerado_em[:16].replace('T', ' ')}" if conferencia.gerado_em else "")
                    + (f" · responsável: {conferencia.responsavel}" if conferencia.responsavel else ""))
        faixa = Frame(self.corpo, bg=theme.COR_FUNDO)
        faixa.pack(fill="x", pady=(px(theme.ESP_M), 0))
        for rotulo, valor in (("APACs", conferencia.totais.get("apacs", 0)), ("Procedimentos", conferencia.totais.get("qtde", 0)),
                              ("Linhas de totais", len(conferencia.linhas))):
            bloco = Frame(faixa, bg=theme.COR_FUNDO)
            bloco.pack(side="left", padx=(0, px(theme.ESP_XL)))
            Label(bloco, text=str(valor), bg=theme.COR_FUNDO, fg=theme.COR_TEXTO_TITULO,
                  font=(theme.FONTE_SEMIBOLD, theme.TAM_TITULO)).pack(anchor="w")
            _rotulo(bloco, rotulo).pack(anchor="w")
        if situacao:
            Chip(faixa, situacao, tom, ponto=True, fundo=theme.COR_FUNDO).pack(side="right", anchor="n")
        for problema in conferencia.problemas:
            _rotulo(self.corpo, f"Atenção: {problema}", fg=theme.COR_AVISO, wraplength=px(660)).pack(
                fill="x", pady=(px(theme.ESP_S), 0))
        self._tabela(conferencia.linhas)
        _rotulo(self.corpo, "Combinações com menos de 5 APACs chegam agrupadas (*) para não identificar pessoas.",
                fg=theme.COR_TEXTO_HINT).pack(fill="x", pady=(px(theme.ESP_S), 0))
        self.botoes(("Fechar", lambda: self.fechar(True), "primary"))

    def _tabela(self, linhas: List[Dict[str, Any]]) -> None:
        moldura = Frame(self.corpo, bg=theme.COR_BRANCO, highlightthickness=1, highlightbackground=theme.COR_BORDA)
        moldura.pack(fill="x", pady=(px(theme.ESP_M), 0))
        colunas = (("proc", "Procedimento", 120), ("faixa", "Faixa", 70), ("sexo", "Sexo", 60), ("municipio", "Município", 90),
                   ("apacs", "APACs", 70), ("qtde", "Quantidade", 90))
        arvore = ttk.Treeview(moldura, columns=[c[0] for c in colunas], show="headings", height=9, style="Penna.Treeview")
        for chave, titulo, largura in colunas:
            arvore.heading(chave, text=titulo)
            arvore.column(chave, width=px(largura), anchor="w" if chave == "proc" else "center", stretch=True)
        rolagem = ttk.Scrollbar(moldura, orient="vertical", command=arvore.yview, style="Penna.Vertical.TScrollbar")
        arvore.configure(yscrollcommand=rolagem.set)
        arvore.pack(side="left", fill="x", expand=True)
        rolagem.pack(side="right", fill="y")
        for linha in linhas[:MAX_LINHAS_NA_CONFERENCIA]:
            arvore.insert("", "end", values=[linha.get(c[0], "") for c in colunas])
        self.arvore = arvore


def conferir(parent, conferencia: Conferencia, situacao: str = "", tom: str = "accent") -> None:
    DialogoConferencia(parent, conferencia, situacao, tom).exibir()


def mostrar_hash(parent, hash_token: str, inicial: bool = True) -> None:
    DialogoHash(parent, hash_token, inicial).exibir()


def configurar_rele(parent, sessao: SessaoMaster) -> None:
    DialogoRele(parent, sessao).exibir()


def gerenciar_masters(parent, sessao: SessaoMaster) -> None:
    DialogoMasters(parent, sessao).exibir()
