"""Janela principal do Penna: monta a tela e conduz o fluxo do usuário.

A regra de negócio fica em ``penna.services`` (validação, exportação e textos) e a
execução em segundo plano em :mod:`penna.ui.tasks`; aqui só há tela e diálogos.

Fluxo: carregar a planilha -> conferência automática -> escolher o que exportar ->
gerar (TXT, remessa e fichas). Pendências aparecem num painel abaixo da ação principal.
"""
from __future__ import annotations

import logging
import os
import sys
import tkinter as tk
from dataclasses import dataclass
from pathlib import Path
from tkinter import BooleanVar, Frame, Label, StringVar, filedialog, messagebox
from typing import Optional

try:
    from tkinterdnd2 import DND_FILES, TkinterDnD
except ImportError:
    DND_FILES = None   # type: ignore[assignment]
    TkinterDnD = None  # type: ignore[assignment]

from penna import __version__, paths
from penna.config import ConfigInvalidaError, verificar_configuracao
from penna.layout import extensao_mes_competencia, nome_saida_sugerido
from penna.services import dashboard as indicadores_painel
from penna.services import export as exportacao
from penna.services import secretaria as envio_secretaria
from penna.services import validation as validacao
from penna.services.export import PlanoExportacao, ResultadoExportacao
from penna.services.files import eh_planilha_excel, formatar_tamanho_bytes, parse_dropped_path, parse_dropped_paths
from penna.services.messages import mensagem_exportacao, status_exportacao
from penna.services.secretaria import CredencialSetor, ErroEnvio, ResultadoEnvio
from penna.services.validation import PlanilhaValidada, texto_regras_desativadas
from penna.validation import resumo as resumo_ocorrencias

from . import dashboard as painel_ui
from . import dialogos, metrics, styles, theme
from .metrics import px
from .tasks import ERROS_TK, TaskRunner
from .theme import (
    COR_AZUL_PRINCIPAL,
    COR_BORDA,
    COR_BRANCO,
    COR_ERRO,
    COR_FUNDO,
    COR_SUCESSO,
    COR_TEXTO_CORPO,
    COR_TEXTO_HINT,
    COR_TEXTO_MEDIO,
    DROP_HINT,
    FONTE,
    FONTE_SEMIBOLD,
    MSG_AVISOS,
    MSG_BLOQUEIO,
    WINDOW_TITLE,
)
from penna.numeracao import Controle, ler_arquivo
from penna.numeracao.arquivos import salvar_lista, salvar_planilha_numerada
from penna.prontuarios import eh_arquivo_de_prontuario, exportar_prontuarios, ler_listagem, nome_arquivo_prontuarios
from .numeracao_ui import PainelNumeracao, mostrar_distribuicao
from .widgets.adaptavel import AreaRolavel, EmpilharSeEstreito, GradeDeUmaOuDuas
from .widgets.dropzone import DropZone
from .widgets.error_panel import PainelErros
from .widgets.header import Header
from .widgets.option_tile import OptionTile
from .widgets.primitives import RoundedButton
from .widgets.sigtap_selector import SigtapSelector

log = logging.getLogger("penna.ui")

STATUS_PRONTO = "Pronto. Selecione ou arraste a planilha Excel."
LARGURA_INICIAL, ALTURA_INICIAL = 900, 720
LARGURA_MINIMA, ALTURA_MINIMA = 300, 280      # abaixo do tamanho dos blocos a janela rola e empilha
LIMITE_PRONTUARIOS = 200                      # acima disso o filtro da LISTAGEM provavelmente não foi aplicado: pergunta antes


@dataclass
class _Execucao:
    """Estado de uma execução (validação -> destinos -> exportação)."""

    excel_path: Path
    df: object
    competencia: str
    extensao: str
    n_avs: int
    aviso_desativadas: str
    plano: PlanoExportacao
    distribuicao: object = None


def _texto_faltas(distribuicao) -> str:
    from penna.numeracao import ROTULOS

    linhas = [f"• {ROTULOS.get(t, t)}: faltam números para {len(ls)} linha(s)" for t, ls in distribuicao.faltaram.items()]
    return "A lista de numerações não tem números suficientes:\n\n" + "\n".join(linhas) + "\n\nCarregue um TXT com mais números."


class PennaApp:
    """Aplicação Penna.

    ``root``: widget raiz do tkinter (``Tk`` ou ``Frame``). ``embed``: ``True`` quando
    montada dentro de um shell externo (sem cabeçalho nem janela própria).
    """

    def __init__(self, root, embed: bool = False) -> None:
        self.embed = embed
        self.root = root
        self.drop_label: DropZone | None = None
        self._conversao_ativa = False
        self._painel_erros: PainelErros | None = None
        self._validada: PlanilhaValidada | None = None   # planilha atual, só se estiver sem erros bloqueantes
        self._lista_numeros = None                       # lista de números APAC (TXT) recebida, ou None
        self._distribuicao = None                        # distribuição feita para a planilha atual
        self._controle = Controle()                      # números já usados (arquivo do usuário)
        self._modo_prontuario = False                    # o Excel carregado é de prontuário (aba LISTAGEM), não de TXT e ficha
        self._listagem = None                            # pacientes visíveis da LISTAGEM
        self._credencial: CredencialSetor | None = None  # acesso do setor, liberado pela senha nesta sessão
        self._tasks = TaskRunner(root, lambda msg: self._set_status(msg, tipo="erro"))

        metrics.iniciar(root)
        styles.aplicar(root)
        self._configurar_janela()
        self.file_var = StringVar(value="")
        self.status_var = StringVar(value=STATUS_PRONTO)

        if not embed:
            self.header = Header(root)
            self.header.pack(fill="x")
        self._construir_barra_de_status()
        self._rolagem = AreaRolavel(root, COR_FUNDO)
        self._rolagem.pack(fill="both", expand=True)
        corpo = Frame(self._rolagem.interno, bg=COR_FUNDO)
        corpo.pack(fill="both", expand=True, padx=px(theme.ESP_XL), pady=(px(theme.ESP_L), px(theme.ESP_M)))
        self._construir_planilha(corpo)
        self._construir_exportacao(corpo)
        self._construir_acao(corpo)
        self._construir_secretaria(corpo)
        self._container_rodape = Frame(corpo, bg=COR_FUNDO)
        self._container_rodape.pack(fill="both", expand=True, pady=(px(theme.ESP_M), 0))
        self._registrar_atalhos()

        if not embed:
            self.root.after(150, self.try_load_argument_file)
        self.root.after(400, self._avisar_pendencias)

    # ------------------------------------------------------------------ tela

    def _configurar_janela(self) -> None:
        self.root.configure(bg=COR_FUNDO)
        if self.embed:
            return
        self.root.title(WINDOW_TITLE)
        # Cabe em telas pequenas (ex.: 1366x768): a altura respeita a barra de tarefas.
        largura = min(px(LARGURA_INICIAL), self.root.winfo_screenwidth() - px(60))
        altura = min(px(ALTURA_INICIAL), self.root.winfo_screenheight() - px(96))
        self.root.geometry(f"{largura}x{altura}")
        self.root.minsize(min(px(LARGURA_MINIMA), largura), min(px(ALTURA_MINIMA), altura))
        self._aplicar_icone_janela()

    def _aplicar_icone_janela(self) -> None:
        raiz = paths.project_root()
        for nome in ("penna.ico", "apac_icon.ico"):
            if (raiz / nome).exists():
                try:
                    self.root.iconbitmap(default=str(raiz / nome))
                    break
                except ERROS_TK:
                    pass
        for nome in ("penna.png", "penna_header.png", "penna.icon.png", "apac_icon_header.png", "apac_icon.png"):
            if (raiz / nome).exists():
                try:
                    self._window_icon_photo = tk.PhotoImage(file=str(raiz / nome))
                    self.root.iconphoto(True, self._window_icon_photo)
                    return
                except ERROS_TK:
                    pass

    @staticmethod
    def _secao(pai, titulo: str, primeiro: bool = False) -> None:
        """Rótulo de seção: versalete discreto acima de cada bloco."""
        Label(pai, text=titulo.upper(), bg=COR_FUNDO, fg=COR_TEXTO_HINT, anchor="w",
              font=(FONTE_SEMIBOLD, theme.TAM_MINUSCULO)).pack(
            fill="x", pady=(0 if primeiro else px(theme.ESP_L), px(theme.ESP_S)))

    def _construir_barra_de_status(self) -> None:
        self.status_bar = Frame(self.root, bg=COR_BRANCO)
        self.status_bar.pack(side="bottom", fill="x")
        Frame(self.status_bar, bg=COR_BORDA, height=1).pack(fill="x")
        interno = Frame(self.status_bar, bg=COR_BRANCO)
        interno.pack(fill="x", padx=px(theme.ESP_XL), pady=px(9))
        self.status_dot = tk.Canvas(interno, width=px(10), height=px(10), bg=COR_BRANCO, highlightthickness=0, bd=0)
        self.status_dot.pack(side="left", padx=(0, px(8)))
        self._dot_item = self.status_dot.create_oval(1, 1, px(9), px(9), fill=COR_AZUL_PRINCIPAL, outline="")
        self.status_label = Label(interno, textvariable=self.status_var, bg=COR_BRANCO, fg=COR_TEXTO_CORPO,
                                  font=(FONTE, theme.TAM_PEQUENO), anchor="w")
        self.status_label.pack(side="left", fill="x", expand=True)
        Label(interno, text=f"Layout APAC-MAG · SIA/SUS · v{__version__}", bg=COR_BRANCO, fg=COR_TEXTO_HINT,
              font=(FONTE, theme.TAM_MINUSCULO)).pack(side="right")

    def _construir_planilha(self, corpo: Frame) -> None:
        self._secao(corpo, "Planilha", primeiro=True)
        texto = DROP_HINT if DND_FILES is not None else "Escolha a planilha Excel"
        self.drop_label = DropZone(corpo, texto, on_click_callback=self.open_file_dialog,
                                   on_paste_callback=self.paste_path_from_clipboard)
        self.drop_label.pack(fill="x")
        self._painel_numeracao = PainelNumeracao(corpo, {
            "escolher": self.escolher_numeros, "distribuir": self.ver_distribuicao, "excel": self.baixar_excel_numerado,
            "sobras": self.baixar_sobras, "usados": self.baixar_usados, "remover": self.remover_numeros})
        self._painel_numeracao.pack(fill="x", pady=(px(theme.ESP_M), 0))
        self._registrar_dnd()

    def _construir_exportacao(self, corpo: Frame) -> None:
        """O usuário escolhe o que gerar: só TXT, só fichas (PDF) ou ambos."""
        self._bloco_exportacao = Frame(corpo, bg=COR_FUNDO)
        self._bloco_exportacao.pack(fill="x")
        self._secao(self._bloco_exportacao, "O que gerar")
        linha = Frame(self._bloco_exportacao, bg=COR_FUNDO)
        linha.pack(fill="x")
        linha.columnconfigure((0, 1), weight=1, uniform="opcoes")
        GradeDeUmaOuDuas(linha, 560, theme.ESP_S * 2)
        self.var_exportar_txt = BooleanVar(value=True)
        self.var_exportar_fichas = BooleanVar(value=True)
        OptionTile(linha, "TXT fiscal", "Arquivo APAC-MAG para envio ao DATASUS.",
                   self.var_exportar_txt).grid(row=0, column=0, sticky="nsew", padx=(0, px(theme.ESP_S)))
        OptionTile(linha, "Fichas em PDF", "Uma ficha A4 por paciente (modelo OCI).",
                   self.var_exportar_fichas).grid(row=0, column=1, sticky="nsew", padx=(px(theme.ESP_S), 0))

    def _construir_acao(self, corpo: Frame) -> None:
        """Base SIGTAP à esquerda (discreta) e a ação principal à direita."""
        linha = Frame(corpo, bg=COR_FUNDO)
        linha.pack(fill="x", pady=(px(theme.ESP_L), 0))
        self._bloco_acao = linha
        regras = Frame(linha, bg=COR_FUNDO)
        regras.pack(side="left", anchor="w")
        self._regras_sigtap = regras
        Label(regras, text="Base SIGTAP das regras", bg=COR_FUNDO, fg=COR_TEXTO_MEDIO,
              font=(FONTE_SEMIBOLD, theme.TAM_PEQUENO), anchor="w").pack(side="left", padx=(0, px(theme.ESP_M)))
        self.sigtap_sel = SigtapSelector(regras, on_change=self._on_sigtap_change, fundo=COR_FUNDO)
        self.sigtap_sel.pack(side="left")
        self.btn_executar = RoundedButton(linha, "Gerar arquivos", self.run_conversion, largura=210, altura=46,
                                          tamanho_fonte=11, fundo=COR_FUNDO)
        self.btn_executar.pack(side="right")
        EmpilharSeEstreito(linha, 640)
        self.btn_executar.habilitar(False)  # habilita quando houver planilha sem erros bloqueantes

    def _construir_secretaria(self, corpo: Frame) -> None:
        """Envio do resumo agregado (sem dados de paciente) à Secretaria."""
        bloco = Frame(corpo, bg=COR_FUNDO)
        bloco.pack(fill="x", pady=(px(theme.ESP_L), 0))
        Frame(bloco, bg=COR_BORDA, height=1).pack(fill="x", pady=(0, px(theme.ESP_M)))
        linha = Frame(bloco, bg=COR_FUNDO)
        linha.pack(fill="x")
        textos = Frame(linha, bg=COR_FUNDO)
        textos.pack(side="left", fill="x", expand=True)
        Label(textos, text="Secretaria de Saúde", bg=COR_FUNDO, fg=theme.COR_TEXTO_TITULO, anchor="w",
              font=(FONTE_SEMIBOLD, theme.TAM_CORPO)).pack(anchor="w")
        Label(textos, text="Só totais, cifrados. Nenhum dado de paciente sai deste computador.",
              bg=COR_FUNDO, fg=COR_TEXTO_MEDIO, anchor="w", font=(FONTE, theme.TAM_PEQUENO)).pack(anchor="w")
        self.btn_enviar = RoundedButton(linha, "Enviar à Secretaria", self.enviar_para_secretaria, estilo="secondary",
                                        largura=200, altura=44, tamanho_fonte=10, fundo=COR_FUNDO)
        self.btn_enviar.pack(side="right")
        self.btn_enviar.habilitar(False)  # como o "Gerar arquivos": só com planilha sem erros bloqueantes
        self.btn_status = RoundedButton(linha, "Status", self.ver_status_secretaria, estilo="ghost",
                                        largura=80, altura=44, tamanho_fonte=10, fundo=COR_FUNDO)
        self.btn_status.pack(side="right", padx=(0, px(theme.ESP_S)))
        self.btn_painel = RoundedButton(linha, "Painel", self.ver_painel, estilo="ghost",
                                        largura=80, altura=44, tamanho_fonte=10, fundo=COR_FUNDO)
        self.btn_painel.pack(side="right", padx=(0, px(theme.ESP_XS)))
        EmpilharSeEstreito(linha, 620)

    def _registrar_atalhos(self) -> None:
        alvo = self.root.winfo_toplevel() if self.embed else self.root

        def ctrl_o(_=None):
            if self.embed and not self.root.winfo_ismapped():
                return None
            self.open_file_dialog()
            return "break"

        alvo.bind("<Control-o>", ctrl_o)
        alvo.bind("<Control-Return>", lambda _e: self.run_conversion())

    def _registrar_dnd(self) -> None:
        if DND_FILES is None or self.drop_label is None:
            if self.drop_label is not None:
                self.drop_label.configure(text="Use o botão abaixo · .xlsx, .xlsm ou .xls")
            return
        if self.embed:
            try:
                TkinterDnD._require(self.root.winfo_toplevel())
            except (*ERROS_TK, AttributeError):
                pass
        for alvo in (self.root, self.drop_label, self._painel_numeracao):
            try:
                alvo.drop_target_register(DND_FILES)
                alvo.dnd_bind("<<Drop>>", self.on_drop)
                if alvo is self._painel_numeracao:
                    alvo.dnd_bind("<<DragEnter>>", self.on_drag_enter_numeros)
                    alvo.dnd_bind("<<DragLeave>>", self.on_drag_leave_numeros)
                else:
                    alvo.dnd_bind("<<DragEnter>>", self.on_drag_enter)
                    alvo.dnd_bind("<<DragLeave>>", self.on_drag_leave)
            except (*ERROS_TK, AttributeError):
                pass

    # ------------------------------------------------------- painel de pendências

    def _ocultar_painel_erros(self) -> None:
        if self._painel_erros is not None:
            try:
                self._painel_erros.destroy()
            except ERROS_TK:
                pass
        self._painel_erros = None

    def _mostrar_painel_erros(self, ocorrencias) -> None:
        self._ocultar_painel_erros()
        # as linhas visíveis acompanham o espaço que sobrou na janela (telas pequenas)
        self.root.update_idletasks()
        livre = self._container_rodape.winfo_height()
        linhas = max(3, min(12, (livre - px(88)) // px(21)))
        self._painel_erros = PainelErros(self._container_rodape, ocorrencias, ao_fechar=self._ocultar_painel_erros,
                                         linhas_visiveis=linhas)
        self._painel_erros.pack(fill="x")

    def _marcar_validacao(self, n_err: int, n_avs: int) -> None:
        """Resultado da conferência no cartão do arquivo."""
        if self.drop_label is None:
            return
        if n_err:
            texto = f"{n_err} erro{'s' if n_err != 1 else ''} a corrigir"
            if n_avs:
                texto += f" · {n_avs} aviso{'s' if n_avs != 1 else ''}"
            self.drop_label.set_validacao(texto, "error")
        elif n_avs:
            self.drop_label.set_validacao(f"Pronta · {n_avs} aviso{'s' if n_avs != 1 else ''}", "warning")
        else:
            self.drop_label.set_validacao("Pronta para exportar", "success")

    def _set_status(self, mensagem: str, tipo: str = "info") -> None:
        cor_ponto, cor_texto = {
            "sucesso": (COR_SUCESSO, COR_SUCESSO),
            "erro": (COR_ERRO, COR_ERRO),
        }.get(tipo, (COR_AZUL_PRINCIPAL, COR_TEXTO_CORPO))
        self.status_var.set(mensagem)
        self.status_dot.itemconfig(self._dot_item, fill=cor_ponto)
        self.status_label.configure(fg=cor_texto)

    def _anunciar_competencia(self, competencia: str) -> None:
        """Mostra no cabeçalho da janela o mês analisado nos formulários."""
        header = getattr(self, "header", None)
        if header is None or not competencia:
            return
        texto = f"Competência {competencia[:4]}/{competencia[4:6]}"
        extensao = extensao_mes_competencia(competencia)
        if extensao:
            texto += f" · {extensao[1:]}"
        try:
            header.set_competencia(texto)
        except ERROS_TK:
            pass

    # --------------------------------------------------------------- SIGTAP

    def _sincronizar_sigtap_planilha(self, competencia: str) -> None:
        """Automático: o seletor foca e baixa a base do mês da planilha.

        Sem isto, planilha de um mês diferente seguiria validada nas bases locais
        de outro mês, e ninguém baixaria o mês correspondente. Erros do seletor
        nunca derrubam a validação nem a exportação.
        """
        seletor = getattr(self, "sigtap_sel", None)
        if seletor is None or not competencia:
            return
        try:
            seletor.sincronizar_com_planilha(competencia)
        except Exception:  # noqa: BLE001  fronteira: o seletor nunca derruba o fluxo
            log.exception("falha ao sincronizar o seletor SIGTAP com a planilha")

    def _on_sigtap_change(self, competencia: str) -> None:
        """O seletor mudou a competência (ou o download concluiu): revalida a planilha carregada."""
        caminho = self.file_var.get().strip()
        # nunca no meio de uma conversão, para não abortar o TXT
        if caminho and Path(caminho).exists() and not self._conversao_ativa:
            self.test_load()

    def _escolha_sigtap_manual(self) -> str:
        """Competência escolhida no combobox (somente na thread principal)."""
        try:
            return self.sigtap_sel.get_competencia()
        except (*ERROS_TK, AttributeError):
            return ""

    def _opcoes_exportacao(self) -> tuple:
        """``(TXT, Fichas PDF)`` marcados; objetos sem as variáveis caem em só TXT."""
        try:
            return bool(self.var_exportar_txt.get()), bool(self.var_exportar_fichas.get())
        except (*ERROS_TK, AttributeError):
            return True, False

    # ------------------------------------------------------ eventos de arquivo

    def try_load_argument_file(self) -> None:
        if len(sys.argv) > 1:
            self.set_file(" ".join(sys.argv[1:]))
            if self.file_var.get():
                self._set_status("Arquivo carregado por argumento do sistema.", tipo="sucesso")

    def on_drag_enter(self, _event) -> str:
        if self.drop_label is not None:
            self.drop_label.set_state_dragover()
        self._set_status("Solte o arquivo Excel para carregá-lo.")
        return "break"

    def on_drag_enter_numeros(self, _event) -> str:
        self._painel_numeracao.destacar(True)
        self._set_status("Solte os TXT das numerações APAC.")
        return "break"

    def on_drag_leave_numeros(self, _event) -> str:
        self._painel_numeracao.destacar(False)
        self._set_status(STATUS_PRONTO)
        return "break"

    def on_drag_leave(self, _event) -> str:
        if self.drop_label is not None:
            atual = self.file_var.get()
            if atual:
                self.drop_label.set_state_loaded(Path(atual).name)
            else:
                self.drop_label.set_state_idle()
        self._set_status(STATUS_PRONTO)
        return "break"

    def set_file(self, file_path: str) -> None:
        file_path = parse_dropped_path(file_path)
        if not file_path:
            return
        if not os.path.exists(file_path):
            messagebox.showerror("Arquivo inválido", "Selecione um arquivo Excel válido.")
            return
        self.file_var.set(file_path)
        header = getattr(self, "header", None)
        if header is not None:  # nova planilha: o mês anunciado será o dela
            try:
                header.set_competencia("")
            except ERROS_TK:
                pass
        nome = Path(file_path).name
        try:
            tamanho = formatar_tamanho_bytes(os.path.getsize(file_path))
        except OSError:
            tamanho = ""
        # Relatório anterior descartado; o sistema valida sozinho e só abre painel em erro bloqueante.
        self._ocultar_painel_erros()
        self._validada = None
        self.btn_executar.habilitar(False)
        self.btn_enviar.habilitar(False)
        self._set_status(f"Arquivo carregado: {nome}", tipo="sucesso")
        if self.drop_label is not None:
            try:
                self.drop_label.set_state_loaded(nome, tamanho)
            except ERROS_TK:
                pass
        if eh_arquivo_de_prontuario(Path(file_path)):
            self._entrar_no_modo_prontuario(Path(file_path))
            return
        self._sair_do_modo_prontuario()
        self.test_load()

    def paste_path_from_clipboard(self) -> None:
        try:
            self.set_file(self.root.clipboard_get())
            if self.file_var.get():
                self._set_status("Caminho colado com sucesso.", tipo="sucesso")
        except Exception:  # noqa: BLE001  fronteira: qualquer falha vira aviso ao usuário
            log.exception("falha ao colar o caminho da area de transferencia")
            messagebox.showwarning("Sem caminho", "Nenhum caminho válido na área de transferência.")

    def on_drop(self, event) -> str:
        self._painel_numeracao.destacar(False)
        try:
            bruto = getattr(event, "data", "")
            widget = getattr(event, "widget", None)
            if not bruto and widget is not None and hasattr(widget, "selection_get"):
                try:
                    bruto = widget.selection_get()
                except ERROS_TK:
                    pass
            if not bruto and len(sys.argv) > 1:
                bruto = " ".join(sys.argv[1:])
            if isinstance(bruto, (list, tuple)):
                bruto = " ".join(str(p) for p in bruto)
            if not bruto:
                self._set_status("Nenhum arquivo recebido no arraste.", tipo="erro")
                return "break"
            caminhos = parse_dropped_paths(bruto)
            txts = [c for c in caminhos if Path(c).suffix.lower() == ".txt"]
            outros = [c for c in caminhos if c not in txts]
            if txts:
                self.adicionar_numeros(txts)
                if outros:
                    self.set_file(outros[0])
                return "break"
            caminho = parse_dropped_path(bruto)
            if not caminho:
                limpo = bruto.strip().strip("{}\"'").replace("/", "\\").replace("\\\\", "\\")
                if os.path.exists(limpo):
                    caminho = limpo
            if caminho:
                self.set_file(caminho)
                return "break"
        except Exception:  # noqa: BLE001  fronteira de evento de arrastar-e-soltar
            log.exception("falha ao tratar o arquivo solto na janela")
        messagebox.showwarning("Arquivo não aceito", "Arraste um arquivo real do Explorer ou use Selecionar.")
        return "break"

    def open_file_dialog(self) -> None:
        escolhido = filedialog.askopenfilename(
            title="Selecione o Arquivo Excel",
            filetypes=[("Arquivos Excel", "*.xlsx *.xlsm *.xls")],
        )
        if escolhido:
            self.set_file(escolhido)

    # ---------------------------------------------------------------- tarefas

    def _iniciar_tarefa(self, titulo: str, detalhe: str, funcao, ao_concluir) -> None:
        """Executa ``funcao(progresso)`` em thread com tela de carregamento (ver ``TaskRunner``)."""
        self._tasks.iniciar(titulo, detalhe, funcao, ao_concluir)

    def test_load(self) -> None:
        """Pré-validação da planilha carregada, sem gerar arquivo: painel só para erro bloqueante."""
        caminho = self.file_var.get().strip()
        if not caminho or self._modo_prontuario:
            return
        excel_path = Path(caminho)
        if not eh_planilha_excel(excel_path):
            return
        escolha = self._escolha_sigtap_manual()
        lista = self._lista_numeros

        def ao_concluir(res: dict) -> None:
            if res.get("cancelada"):
                return
            if not res.get("ok"):
                self._set_status(f"Erro ao ler a planilha: {res.get('erro')}", tipo="erro")
                return
            validada: PlanilhaValidada = res["valor"]
            n_err, n_avs = resumo_ocorrencias(validada.ocorrencias)
            self._distribuicao = validada.distribuicao
            self._atualizar_painel_numeracao()
            self._ocultar_painel_erros()  # descarta qualquer relatório anterior
            self._marcar_validacao(n_err, n_avs)
            self.btn_executar.habilitar(n_err == 0)
            self.btn_enviar.habilitar(n_err == 0)
            self._validada = validada if n_err == 0 else None
            self._anunciar_competencia(validada.competencia)
            self._sincronizar_sigtap_planilha(validada.competencia_planilha or validada.competencia)
            if n_err:
                self._mostrar_painel_erros(validada.ocorrencias)
                extra = f" {validada.distribuicao.frase()}" if validada.distribuicao is not None else ""
                self._set_status(f"{n_err} erro(s) bloqueante(s): corrija antes de gerar os arquivos.{extra}", tipo="erro")
            elif n_avs:
                self._set_status(f"Planilha pronta: {n_avs} aviso(s), nenhum erro bloqueante.")
            else:
                self._set_status("Planilha pronta: consistência sem erros.", tipo="sucesso")

        self._iniciar_tarefa(
            "Verificando a planilha…", excel_path.name,
            lambda progresso: validacao.validar_arquivo(excel_path, escolha, progresso, lista),
            ao_concluir,
        )

    # ------------------------------------------------------------ NUMERAÇÃO

    def escolher_numeros(self) -> None:
        escolhidos = filedialog.askopenfilenames(title="Selecione os TXT com as numerações de APAC (pode escolher vários)",
                                                 filetypes=[("Arquivo TXT", "*.txt"), ("Todos os arquivos", "*.*")])
        if escolhidos:
            self.adicionar_numeros(list(escolhidos))

    def adicionar_numeros(self, caminhos: list) -> None:
        """Junta os TXT à lista que já está carregada (um arquivo por tipo; o mesmo número nunca entra duas vezes)."""
        if self._modo_prontuario:
            self._set_status("O Excel carregado é de prontuário: as numerações de APAC não se aplicam a ele.", tipo="erro")
            return
        lista = self._lista_numeros
        for caminho in caminhos:
            try:
                nova = ler_arquivo(Path(caminho))
            except OSError as exc:
                messagebox.showerror("Numerações APAC", f"Não foi possível ler o arquivo:\n{exc}")
                continue
            lista = nova if lista is None else lista.juntar(nova)
        if lista is None:
            return
        self._lista_numeros = lista
        self._distribuicao = None
        self._controle = Controle()
        self._atualizar_painel_numeracao()
        self._set_status(f"Lista de numerações carregada: {len(lista)} número(s).", tipo="sucesso" if len(lista) else "erro")
        if len(lista) and self.file_var.get().strip() and Path(self.file_var.get().strip()).exists():
            self.test_load()

    def remover_numeros(self) -> None:
        self._lista_numeros = None
        self._distribuicao = None
        self._atualizar_painel_numeracao()
        self._set_status("Lista de numerações removida.")
        if self.file_var.get().strip() and Path(self.file_var.get().strip()).exists():
            self.test_load()

    def _atualizar_painel_numeracao(self) -> None:
        d = self._distribuicao
        resumo = (d.frase() + "".join("\n" + a for a in d.avisos)) if d is not None else ""
        self._painel_numeracao.definir_resumo(self._lista_numeros, resumo, bool(d is not None and d.novos))

    def ver_distribuicao(self) -> None:
        if self._distribuicao is None:
            messagebox.showinfo("Numerações APAC", "Carregue também a planilha Excel para ver a distribuição.")
            return
        mostrar_distribuicao(self.root, self._distribuicao)

    def baixar_excel_numerado(self) -> None:
        d, origem = self._distribuicao, self.file_var.get().strip()
        if d is None or not d.novos or not origem:
            return
        origem_p = Path(origem)
        sufixo = origem_p.suffix if origem_p.suffix.lower() in (".xlsx", ".xlsm") else ".xlsx"
        destino = filedialog.asksaveasfilename(
            title="Salvar a planilha com a numeração", defaultextension=sufixo, filetypes=[("Planilha Excel", "*.xlsx *.xlsm")],
            initialfile=f"{origem_p.stem}_numerado{sufixo}")
        if not destino:
            return
        try:
            gravado = salvar_planilha_numerada(origem_p, d, Path(destino))
        except (OSError, ValueError) as exc:
            messagebox.showerror("Planilha numerada", f"Não foi possível gravar:\n{exc}")
            return
        self._set_status(f"Planilha numerada salva: {gravado.name}", tipo="sucesso")

    def _baixar_lista(self, titulo: str, nome: str, numeros: list) -> None:
        destino = filedialog.asksaveasfilename(title=titulo, defaultextension=".txt", filetypes=[("Arquivo TXT", "*.txt")], initialfile=nome)
        if not destino:
            return
        try:
            n = salvar_lista(numeros, Path(destino))
        except OSError as exc:
            messagebox.showerror("Numerações APAC", f"Não foi possível gravar:\n{exc}")
            return
        self._set_status(f"{n} número(s) salvo(s) em {Path(destino).name}.", tipo="sucesso")

    def _numeros_para_baixar(self) -> tuple:
        """``(sobras, usados)``: pela distribuição da planilha atual ou, sem planilha, só pelo controle."""
        if self._distribuicao is not None:
            return self._distribuicao.sobras, self._distribuicao.usados
        lista = self._lista_numeros
        if lista is None:
            return [], []
        usados = [n for n in lista.numeros if n in self._controle.usados]
        return [n for n in lista.numeros if n not in self._controle.usados], usados

    def baixar_sobras(self) -> None:
        self._baixar_lista("Salvar os números que sobraram", "numeros_que_sobraram.txt", self._numeros_para_baixar()[0])

    def baixar_usados(self) -> None:
        self._baixar_lista("Salvar os números já usados", "numeros_usados.txt", self._numeros_para_baixar()[1])

    # ------------------------------------------------------------ SECRETARIA

    def _avisar_pendencias(self) -> None:
        try:
            n = envio_secretaria.pendentes()
        except OSError:
            return
        if n:
            self._set_status(f"{n} envio(s) à Secretaria aguardando conexão. Use Status para reenviar.")

    def _escolher_credencial(self) -> bool:
        """Instala o ``.cred`` entregue pela Secretaria; ``False`` se o usuário desistiu ou o arquivo não serve."""
        escolhido = filedialog.askopenfilename(
            title="Selecione a credencial do setor",
            filetypes=[("Credencial do setor", "*.cred"), ("Todos os arquivos", "*.*")],
        )
        if not escolhido:
            return False
        try:
            setor = envio_secretaria.instalar_credencial(Path(escolhido))
        except ErroEnvio as exc:
            messagebox.showerror("Credencial inválida", str(exc))
            return False
        self._credencial = None
        self._set_status(f"Credencial do setor {setor} instalada.", tipo="sucesso")
        return True

    def _garantir_acesso(self) -> Optional[CredencialSetor]:
        """Credencial do setor liberada pela senha (pede a credencial e a senha quando preciso)."""
        while self._credencial is None:
            setor = envio_secretaria.setor_instalado()
            if setor is None:
                if not self._escolher_credencial():
                    return None
                continue
            resultado = dialogos.pedir_senha(self.root, setor, envio_secretaria.desbloquear)
            if resultado is None:
                return None
            if resultado is dialogos.TROCAR_CREDENCIAL:
                if not self._escolher_credencial():
                    return None
                continue
            self._credencial = resultado
        return self._credencial

    def enviar_para_secretaria(self) -> None:
        validada = self._validada
        if validada is None:
            messagebox.showwarning("Planilha não pronta", "Carregue uma planilha sem erros bloqueantes antes de enviar.")
            return
        credencial = self._garantir_acesso()
        if credencial is None:
            return
        try:
            resumo = envio_secretaria.preparar_resumo(validada.df, validada.competencia)
        except ErroEnvio as exc:
            messagebox.showwarning("Nada a enviar", str(exc))
            return
        if not dialogos.confirmar_envio(self.root, credencial.setor, resumo):
            return
        self._iniciar_tarefa(
            "Enviando à Secretaria…", f"competência {resumo.cmpt[:4]}/{resumo.cmpt[4:6]}",
            lambda progresso: envio_secretaria.enviar_resumo(credencial, resumo, progresso),
            self._ao_enviar,
        )

    def _ao_enviar(self, res: dict) -> None:
        if res.get("cancelada"):
            return
        if not res.get("ok"):
            erro = res.get("erro")
            mensagem = str(erro) if isinstance(erro, ErroEnvio) else f"Erro inesperado no envio: {erro}"
            self._set_status(mensagem, tipo="erro")
            messagebox.showerror("Envio à Secretaria", mensagem)
            return
        r: ResultadoEnvio = res["valor"]
        competencia = f"{r.cmpt[:4]}/{r.cmpt[4:6]}"
        avisos = ("\n\n" + "\n".join(r.avisos)) if r.avisos else ""
        if r.enviado:
            situacao = envio_secretaria.ESTADOS.get((r.recibo or {}).get("estado", ""), "")
            self._set_status(f"Resumo enviado à Secretaria: competência {competencia}, versão {r.ver}.", tipo="sucesso")
            messagebox.showinfo(
                "Enviado à Secretaria",
                f"O resumo de {competencia} (versão {r.ver}) foi recebido."
                + (f"\nSituação: {situacao}." if situacao else "") + avisos,
            )
        else:
            self._set_status(f"Sem conexão: envio de {competencia} guardado ({r.pendentes} pendente(s)).", tipo="erro")
            messagebox.showwarning("Envio guardado", envio_secretaria.MENSAGEM_OFFLINE + avisos)

    def ver_status_secretaria(self) -> None:
        credencial = self._garantir_acesso()
        if credencial is None:
            return
        self._iniciar_tarefa(
            "Consultando a Secretaria…", f"setor {credencial.setor}",
            lambda progresso: envio_secretaria.sincronizar(credencial, progresso),
            lambda res: self._ao_status(res, credencial),
        )

    def _ao_status(self, res: dict, credencial: CredencialSetor) -> None:
        if res.get("cancelada"):
            return
        if not res.get("ok"):
            erro = res.get("erro")
            mensagem = str(erro) if isinstance(erro, ErroEnvio) else f"Erro inesperado na consulta: {erro}"
            self._set_status(mensagem, tipo="erro")
            messagebox.showerror("Status do envio", mensagem)
            return
        situacao = res["valor"]
        self._set_status("Status da Secretaria atualizado." if situacao.online else "Sem conexão com a Secretaria.",
                         tipo="info" if situacao.online else "erro")
        dialogos.mostrar_status(self.root, credencial.setor, situacao)

    def ver_painel(self) -> None:
        """Dashboard do setor: o painel que a Secretaria publicou para a competência fechada mais recente."""
        credencial = self._garantir_acesso()
        if credencial is None:
            return

        def buscar(progresso):
            progresso("Consultando a Secretaria…", f"setor {credencial.setor}")
            competencias = envio_secretaria.competencias_com_painel(credencial)
            if not competencias:
                return None
            progresso("Baixando o painel…", indicadores_painel.rotulo_competencia(competencias[0], longo=True))
            return competencias, envio_secretaria.baixar_painel(credencial, competencias[0])

        self._iniciar_tarefa("Abrindo o painel…", f"setor {credencial.setor}", buscar,
                             lambda res: self._ao_painel(res, credencial))

    def _ao_painel(self, res: dict, credencial: CredencialSetor) -> None:
        if res.get("cancelada"):
            return
        if not res.get("ok"):
            erro = res.get("erro")
            mensagem = str(erro) if isinstance(erro, ErroEnvio) else f"Erro inesperado ao abrir o painel: {erro}"
            self._set_status(mensagem, tipo="erro")
            messagebox.showerror("Painel da Secretaria", mensagem)
            return
        if res["valor"] is None:
            messagebox.showinfo(
                "Painel da Secretaria",
                "A Secretaria ainda não publicou nenhum painel para o seu setor.\n\n"
                "O painel aparece depois que a Secretaria fecha uma competência enviada por você.",
            )
            return
        competencias, primeiro = res["valor"]
        baixados = {competencias[0]: primeiro}
        janela: dict = {}

        def trocar(cmpt: str):
            if cmpt in baixados:
                return indicadores_painel.indicadores_do_setor(baixados[cmpt])

            def pronto(resposta: dict) -> None:
                if resposta.get("cancelada"):
                    return
                if not resposta.get("ok"):
                    erro = resposta.get("erro")
                    messagebox.showerror("Painel da Secretaria", str(erro) if isinstance(erro, ErroEnvio) else f"Erro inesperado: {erro}")
                    janela["janela"].desfazer_selecao()
                    return
                baixados[cmpt] = resposta["valor"]
                janela["janela"].mostrar(indicadores_painel.indicadores_do_setor(resposta["valor"]))

            self._iniciar_tarefa("Baixando o painel…", indicadores_painel.rotulo_competencia(cmpt, longo=True),
                                 lambda progresso: envio_secretaria.baixar_painel(credencial, cmpt), pronto)
            return None

        janela["janela"] = painel_ui.abrir(self.root, indicadores_painel.indicadores_do_setor(primeiro), competencias, trocar)
        self._set_status("Painel aberto.", tipo="sucesso")

    # ----------------------------------------------------------- GERAR ARQUIVOS

    def _configuracao_ok(self) -> bool:
        """Gate de configuração: sem identidade do estabelecimento nada é gerado."""
        try:
            verificar_configuracao()
        except ConfigInvalidaError as exc:
            self._set_status("Configuração do estabelecimento inválida. Nada foi gerado.", tipo="erro")
            messagebox.showerror(
                "Configuração inválida",
                "O penna_config.json está ausente, corrompido ou ainda com valores de "
                "fábrica. Sem ele o arquivo sairia com a identidade de outro "
                "estabelecimento, então a exportação foi bloqueada.\n\n"
                + "\n".join(f"• {p}" for p in exc.problemas)
                + "\n\nCorrija o arquivo (modelo: penna_config.example.json) e reabra o programa.",
            )
            return False
        return True

    def _planilha_escolhida(self) -> Optional[Path]:
        """Caminho da planilha se estiver tudo certo para gerar; senão avisa e devolve ``None``."""
        caminho = self.file_var.get().strip()
        if not caminho:
            messagebox.showwarning("Arquivo não informado", "Arraste uma planilha Excel ou escolha o arquivo antes de gerar.")
            return None
        excel_path = Path(caminho)
        if not eh_planilha_excel(excel_path):
            messagebox.showerror("Arquivo inválido", "Selecione um arquivo Excel válido (.xlsx, .xlsm ou .xls).")
            return None
        return excel_path

    def run_conversion(self) -> None:
        """Gate de consistência -> exportação -> registro de remessa.

        Validação e exportação rodam em thread com tela de carregamento; os diálogos
        e os retornos de UI acontecem na thread principal.
        """
        if self._conversao_ativa:
            return
        if self._modo_prontuario:
            self._gerar_prontuarios()
            return
        if not self._configuracao_ok():
            return
        excel_path = self._planilha_escolhida()
        if excel_path is None:
            return
        quer_txt, quer_fichas = self._opcoes_exportacao()
        if not (quer_txt or quer_fichas):
            messagebox.showwarning(
                "Nenhuma exportação selecionada",
                "Marque TXT fiscal, Fichas em PDF ou ambos em \"O que gerar\" antes de continuar.",
            )
            return

        self._conversao_ativa = True
        self._set_status("Conferindo a consistência da planilha...")
        escolha = self._escolha_sigtap_manual()
        lista = self._lista_numeros
        self._iniciar_tarefa(
            "Conferindo a consistência…", "validação APAC-MAG da planilha",
            lambda progresso: validacao.validar_arquivo(excel_path, escolha, progresso, lista),
            lambda res: self._ao_validar(res, excel_path, quer_txt, quer_fichas),
        )

    def _ao_validar(self, res: dict, excel_path: Path, quer_txt: bool, quer_fichas: bool) -> None:
        if res.get("cancelada"):
            self._conversao_ativa = False
            return
        if not res.get("ok"):
            self._conversao_ativa = False
            erro = res.get("erro")
            self._set_status(f"Erro ao ler a planilha: {erro}", tipo="erro")
            messagebox.showerror("Erro na leitura", f"Não foi possível ler a planilha:\n{erro}")
            return

        validada: PlanilhaValidada = res["valor"]
        n_err, n_avs = resumo_ocorrencias(validada.ocorrencias)
        self._distribuicao = validada.distribuicao
        self._atualizar_painel_numeracao()
        aviso_desativadas = texto_regras_desativadas(getattr(validada.ocorrencias, "regras_desativadas", ()))

        self._marcar_validacao(n_err, n_avs)
        if n_err > 0:
            self._ocultar_painel_erros()
            self._mostrar_painel_erros(validada.ocorrencias)
            resumo_desativadas = f" {aviso_desativadas.splitlines()[0]}" if aviso_desativadas else ""
            self._set_status(
                f"Consistência reprovada: {n_err} erro(s), {n_avs} aviso(s). Nenhum arquivo gerado.{resumo_desativadas}",
                tipo="erro",
            )
            self._conversao_ativa = False
            if validada.distribuicao is not None and validada.distribuicao.faltaram:
                messagebox.showwarning("Faltam números de APAC", _texto_faltas(validada.distribuicao))
            messagebox.showwarning("Consistência reprovada", MSG_BLOQUEIO.format(n_err=n_err))
            return

        # Avisos não abrem o relatório: o rodapé volta ao fluxo e eles seguem no status e no diálogo final.
        self._ocultar_painel_erros()
        competencia = validada.competencia
        extensao = extensao_mes_competencia(competencia)
        self._anunciar_competencia(competencia)
        # Mesmo ao gerar: se o mês ainda não baixou, o download começa agora (e revalida ao concluir).
        self._sincronizar_sigtap_planilha(validada.competencia_planilha or competencia)

        distribuicao = validada.distribuicao
        if distribuicao is not None and distribuicao.novos:
            messagebox.showinfo(
                "Numeração distribuída",
                f"{distribuicao.frase()}\n\nOs números só ficam marcados como usados quando o TXT for gerado. "
                "Para guardar a planilha numerada, use \"Baixar Excel numerado\".")
        plano = self._perguntar_destinos(excel_path, competencia, extensao, quer_txt, quer_fichas)
        if plano is None:
            return
        self._exportar(_Execucao(excel_path, validada.df, competencia, extensao, n_avs, aviso_desativadas, plano, distribuicao))

    # ------------------------------------------------------------ PRONTUÁRIO

    def _entrar_no_modo_prontuario(self, caminho: Path) -> None:
        """O Excel tem a aba LISTAGEM: só prontuários em PDF; sem validação de APAC, TXT, fichas nem numeração."""
        self._modo_prontuario = True
        self._listagem = None
        self._painel_numeracao.pack_forget()
        self._bloco_exportacao.pack_forget()
        self.btn_executar.texto("Gerar prontuários")
        self.btn_executar.habilitar(False)
        self.btn_enviar.habilitar(False)
        self._regras_sigtap.pack_forget()
        if self.drop_label is not None:
            self.drop_label.set_validacao("Arquivo de prontuário", "neutral")
        self._set_status("Arquivo de prontuário: lendo a aba LISTAGEM…")

        def ao_concluir(res: dict) -> None:
            if res.get("cancelada") or self.file_var.get().strip() != str(caminho) or not self._modo_prontuario:
                return
            if not res.get("ok"):
                self._set_status(f"Erro ao ler a LISTAGEM: {res.get('erro')}", tipo="erro")
                return
            self._listagem = res["valor"]
            n, total = len(self._listagem.pacientes), self._listagem.total
            if self.drop_label is not None:
                self.drop_label.set_validacao(f"Prontuário · {n} paciente{'s' if n != 1 else ''}", "success" if n else "warning")
            if not n:
                self._set_status("Arquivo de prontuário: nenhum paciente visível na LISTAGEM. Aplique o filtro e salve o Excel.", tipo="erro")
                return
            self.btn_executar.habilitar(True)
            self._set_status(f"Arquivo de prontuário: {n} paciente(s) visíveis na LISTAGEM, de {total} (o filtro do Excel esconde {total - n}).",
                             tipo="sucesso")

        self._iniciar_tarefa("Lendo a LISTAGEM…", caminho.name, lambda progresso: ler_listagem(caminho), ao_concluir)

    def _sair_do_modo_prontuario(self) -> None:
        if not self._modo_prontuario:
            return
        self._modo_prontuario = False
        self._listagem = None
        self._painel_numeracao.pack(fill="x", pady=(px(theme.ESP_M), 0), after=self.drop_label)
        self._bloco_exportacao.pack(fill="x", before=self._bloco_acao)
        self._regras_sigtap.pack(side="left", anchor="w")
        self.btn_executar.texto("Gerar arquivos")

    def _gerar_prontuarios(self) -> None:
        listagem = self._listagem
        if listagem is None or not listagem.pacientes:
            return
        n = len(listagem.pacientes)
        if n > LIMITE_PRONTUARIOS and not messagebox.askyesno(
                "Muitos pacientes",
                f"A LISTAGEM tem {n} pacientes visíveis, o que parece a lista inteira.\n\n"
                "Se você queria só alguns, aplique o filtro no Excel, salve e carregue o arquivo de novo.\n\n"
                f"Gerar {n} prontuários mesmo assim?"):
            return
        excel_path = Path(self.file_var.get().strip())
        destino = filedialog.asksaveasfilename(
            title="Salvar os prontuários em PDF", defaultextension=".pdf", filetypes=[("Arquivo PDF", "*.pdf")],
            initialfile=nome_arquivo_prontuarios(excel_path))
        if not destino:
            self._set_status("Nenhum arquivo gerado.")
            return
        self._conversao_ativa = True

        def ao_concluir(res: dict) -> None:
            self._conversao_ativa = False
            if res.get("cancelada"):
                return
            if not res.get("ok"):
                self._set_status(f"Erro ao gerar os prontuários: {res.get('erro')}", tipo="erro")
                messagebox.showerror("Prontuários", f"Não foi possível gerar o PDF:\n{res.get('erro')}")
                return
            caminho, quantidade = res["valor"]
            self._set_status(f"{quantidade} prontuário(s) gerado(s) em {caminho.name}.", tipo="sucesso")
            messagebox.showinfo("Prontuários gerados", f"{quantidade} prontuário(s), duas páginas cada, no arquivo:\n{caminho}")

        self._iniciar_tarefa("Gerando os prontuários em PDF…", f"{n} paciente(s) em um único PDF",
                             lambda progresso: exportar_prontuarios(listagem.pacientes, Path(destino), progresso), ao_concluir)

    def _cancelar_execucao(self, mensagem: str, tipo: str = "info") -> None:
        self._conversao_ativa = False
        self._set_status(mensagem, tipo=tipo)

    def _pedir_destino_txt(self, excel_path: Path, competencia: str, extensao: str) -> str:
        tipos = [("Arquivo TXT", "*.txt"), ("Todos os arquivos", "*.*")]
        if extensao:
            tipos.insert(0, (f"Exportação Penna — extensão do mês {extensao}", f"*{extensao}"))
            titulo = (f"Salvar arquivo TXT — competência {competencia[:4]}/{competencia[4:6]}"
                      f" (extensão {extensao} fixa)")
        else:
            titulo = "Salvar arquivo TXT"
        return filedialog.asksaveasfilename(
            title=titulo, filetypes=tipos, defaultextension=extensao or ".txt",
            initialfile=nome_saida_sugerido(excel_path, competencia),
        )

    def _perguntar_destinos(self, excel_path: Path, competencia: str, extensao: str,
                            quer_txt: bool, quer_fichas: bool) -> Optional[PlanoExportacao]:
        """Diálogos de destino (TXT e pasta das fichas); ``None`` se o usuário cancelar ou falhar."""
        destino_txt: Optional[Path] = None
        if quer_txt:
            try:
                escolhido = self._pedir_destino_txt(excel_path, competencia, extensao)
            except (OSError, *ERROS_TK) as exc:
                self._cancelar_execucao(f"Erro na conversão: {exc}", tipo="erro")
                messagebox.showerror("Erro na conversão", f"Não foi possível gerar o TXT:\n{exc}")
                return None
            if not escolhido:
                self._cancelar_execucao("Conversão cancelada: nenhum arquivo gerado.")
                return None
            destino_txt = Path(escolhido)

        pasta_fichas: Optional[Path] = None
        if quer_fichas:
            try:  # um único PDF com a ficha de cada linha: escolha da pasta destino
                escolhida = filedialog.askdirectory(title="Escolha a pasta para salvar o PDF com todas as fichas")
            except (OSError, *ERROS_TK) as exc:
                self._cancelar_execucao(f"Erro na conversão: {exc}", tipo="erro")
                messagebox.showerror("Erro na conversão", f"Não foi possível gerar as fichas:\n{exc}")
                return None
            if not escolhida:
                self._cancelar_execucao("Conversão cancelada: nenhum arquivo gerado.")
                return None
            pasta_fichas = Path(escolhida)
        return PlanoExportacao(quer_txt, quer_fichas, destino_txt, pasta_fichas)

    def _exportar(self, exe: _Execucao) -> None:
        plano = exe.plano
        if plano.txt and plano.fichas:
            titulo, detalhe = "Gerando TXT e fichas…", "TXT fiscal + fichas em PDF"
        elif plano.fichas:
            titulo, detalhe = "Gerando as fichas em PDF…", f"{len(exe.df)} ficha(s) em um único PDF, na pasta {plano.pasta_fichas.name}"
        else:
            titulo, detalhe = "Gerando o arquivo TXT…", "aguarde a gravação do arquivo"
        self._iniciar_tarefa(
            titulo, detalhe,
            lambda progresso: exportacao.exportar(
                exe.df, exe.excel_path, plano, exe.competencia, exe.extensao, progresso),
            lambda res: self._ao_exportar(res, exe),
        )

    def _ao_exportar(self, res: dict, exe: _Execucao) -> None:
        self._conversao_ativa = False
        if res.get("cancelada"):
            return
        if not res.get("ok"):
            erro = res.get("erro")
            self._set_status(f"Erro na conversão: {erro}", tipo="erro")
            messagebox.showerror("Erro na conversão", f"Não foi possível gerar a exportação:\n{erro}")
            return
        resultado: ResultadoExportacao = res["valor"]
        if exe.distribuicao is not None and exe.plano.txt and exe.distribuicao.chaves:
            try:
                self._controle.registrar(exe.distribuicao.chaves)
            except OSError:
                log.exception("não foi possível gravar o controle de numeração")
                messagebox.showwarning("Controle de numeração", "O TXT foi gerado, mas não consegui gravar o controle dos números usados.")
            self._atualizar_painel_numeracao()
        self._set_status(
            status_exportacao(resultado, exe.n_avs, exe.competencia, exe.extensao, exe.aviso_desativadas),
            tipo="sucesso",
        )
        messagebox.showinfo(
            "Exportação concluída",
            mensagem_exportacao(
                resultado, exe.n_avs, exe.competencia, exe.extensao,
                exe.plano.destino_txt, exe.plano.pasta_fichas, exe.aviso_desativadas, MSG_AVISOS,
            ),
        )

