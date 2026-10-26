"""Janela do Penna Master: o que cada setor enviou, conferência, fechamento e painéis.

Regra de negócio em ``penna.services.master``; aqui só tela, diálogos e tarefas em segundo plano.
Fluxo: entrar com a senha de master -> atualizar -> conferir o resumo -> fechar e publicar o painel.
"""
from __future__ import annotations

import logging
import tkinter as tk
from pathlib import Path
from tkinter import Frame, Label, filedialog, messagebox, ttk
from typing import Any, Callable, Dict, List, Optional

from penna import __version__, paths
from penna.services import dashboard as indicadores
from penna.services import master as servico
from penna.services import saudacao
from penna.services.master import Entrada, ErroMaster, SessaoMaster

from .. import dashboard as painel_ui
from .. import dialogos as dialogos_comuns
from .. import metrics, styles, theme
from ..metrics import px
from ..tasks import ERROS_TK, TaskRunner
from ..widgets.header import Header
from ..widgets.primitives import RoundedButton
from . import dialogos

log = logging.getLogger("penna.master")

WINDOW_TITLE = "Penna Master"
LARGURA_INICIAL, ALTURA_INICIAL = 1040, 700
LARGURA_MINIMA, ALTURA_MINIMA = 900, 560
STATUS_PRONTO = "Pronto."
SUBTITULO = "Secretaria Municipal de Saúde · recebimento e fechamento"
SUBTITULO_FINAL = "Secretaria Municipal de Saúde · consolidado publicado"
ESTADOS_PARA_FECHAR = ("enviada", "em_conferencia", "retificada", "fechada")
# O que está concluído fica discreto; o que pede atenção, em destaque.
_TAGS = {"fechada": theme.COR_TEXTO_MEDIO, "retificada": theme.COR_AVISO, "reaberta": theme.COR_AVISO}


class MasterApp:
    def __init__(self, root) -> None:
        self.root = root
        self.sessao: Optional[SessaoMaster] = None
        self._entradas: List[Entrada] = []
        self._botoes: Dict[str, RoundedButton] = {}
        self._tasks = TaskRunner(root, lambda msg: self._set_status(msg, tipo="erro"))
        metrics.iniciar(root)
        styles.aplicar(root)
        self._configurar_janela()
        self.status_var = tk.StringVar(value=STATUS_PRONTO)
        self.header = Header(root, marca="Penna Master", subtitulo=SUBTITULO)
        self.header.pack(fill="x")
        self._construir_barra_de_status()
        corpo = Frame(root, bg=theme.COR_FUNDO)
        corpo.pack(fill="both", expand=True, padx=px(theme.ESP_XL), pady=(px(theme.ESP_L), px(theme.ESP_M)))
        self._construir_ferramentas(corpo)
        self._construir_tabela(corpo)
        self._construir_acoes(corpo)
        self._atualizar_botoes()
        self.root.bind("<F5>", lambda _e: self.atualizar())
        self.root.after(120, self._entrar)

    # ------------------------------------------------------------------ tela

    def _configurar_janela(self) -> None:
        self.root.configure(bg=theme.COR_FUNDO)
        self.root.title(WINDOW_TITLE)
        largura = min(px(LARGURA_INICIAL), self.root.winfo_screenwidth() - px(60))
        altura = min(px(ALTURA_INICIAL), self.root.winfo_screenheight() - px(96))
        self.root.geometry(f"{largura}x{altura}")
        self.root.minsize(min(px(LARGURA_MINIMA), largura), min(px(ALTURA_MINIMA), altura))
        raiz = paths.project_root()
        for nome in ("penna.ico", "apac_icon.ico"):
            if (raiz / nome).exists():
                try:
                    self.root.iconbitmap(default=str(raiz / nome))
                    break
                except ERROS_TK:
                    pass

    def _construir_barra_de_status(self) -> None:
        barra = Frame(self.root, bg=theme.COR_BRANCO)
        barra.pack(side="bottom", fill="x")
        Frame(barra, bg=theme.COR_BORDA, height=1).pack(fill="x")
        interno = Frame(barra, bg=theme.COR_BRANCO)
        interno.pack(fill="x", padx=px(theme.ESP_XL), pady=px(9))
        self.status_dot = tk.Canvas(interno, width=px(10), height=px(10), bg=theme.COR_BRANCO, highlightthickness=0, bd=0)
        self.status_dot.pack(side="left", padx=(0, px(8)))
        self._dot = self.status_dot.create_oval(1, 1, px(9), px(9), fill=theme.COR_AZUL_PRINCIPAL, outline="")
        self.status_label = Label(interno, textvariable=self.status_var, bg=theme.COR_BRANCO, fg=theme.COR_TEXTO_CORPO,
                                  font=(theme.FONTE, theme.TAM_PEQUENO), anchor="w")
        self.status_label.pack(side="left", fill="x", expand=True)
        Label(interno, text=f"v{__version__}", bg=theme.COR_BRANCO, fg=theme.COR_TEXTO_HINT,
              font=(theme.FONTE, theme.TAM_MINUSCULO)).pack(side="right")

    def _set_status(self, mensagem: str, tipo: str = "info") -> None:
        cor_ponto, cor_texto = {
            "sucesso": (theme.COR_SUCESSO, theme.COR_SUCESSO), "erro": (theme.COR_ERRO, theme.COR_ERRO),
        }.get(tipo, (theme.COR_AZUL_PRINCIPAL, theme.COR_TEXTO_CORPO))
        self.status_var.set(mensagem)
        self.status_dot.itemconfig(self._dot, fill=cor_ponto)
        self.status_label.configure(fg=cor_texto)

    def _construir_ferramentas(self, corpo: Frame) -> None:
        linha = Frame(corpo, bg=theme.COR_FUNDO)
        linha.pack(fill="x")
        self.secao = Label(linha, text="ENVIOS DOS SETORES", bg=theme.COR_FUNDO, fg=theme.COR_TEXTO_HINT,
                           font=(theme.FONTE_SEMIBOLD, theme.TAM_SECAO))
        self.secao.pack(side="left")
        for chave, texto, comando, estilo, largura in (
            ("rele", "Relé", self.configurar_rele, "ghost", 70), ("masters", "Masters", self.gerenciar_masters, "ghost", 90),
            ("credencial", "Nova credencial", self.nova_credencial, "secondary", 140),
            ("setor", "Cadastrar setor", self.cadastrar_setor, "secondary", 140),
            ("atualizar", "Atualizar", self.atualizar, "secondary", 100),
            ("painel", "Painel geral", self.painel_geral, "primary", 130),
        ):
            botao = RoundedButton(linha, texto, comando, estilo=estilo, largura=largura, altura=36, tamanho_fonte=10,
                                  fundo=theme.COR_FUNDO)
            botao.pack(side="right", padx=(px(theme.ESP_S), 0))
            self._botoes[chave] = botao

    def _construir_tabela(self, corpo: Frame) -> None:
        moldura = Frame(corpo, bg=theme.COR_BRANCO, highlightthickness=1, highlightbackground=theme.COR_BORDA)
        moldura.pack(fill="both", expand=True, pady=(px(theme.ESP_S), 0))
        colunas = (("setor", "Setor", 170), ("cmpt", "Competência", 110), ("ver", "Versão", 70),
                   ("situacao", "Situação", 220), ("recebido", "Recebido em", 150), ("painel", "Painel", 100))
        self.tree = ttk.Treeview(moldura, columns=[c[0] for c in colunas], show="headings", style="Penna.Treeview",
                                 selectmode="browse")
        for chave, titulo, largura in colunas:
            self.tree.heading(chave, text=titulo, anchor="w")
            self.tree.column(chave, width=px(largura), anchor="w", stretch=chave == "situacao")
        for estado, cor in _TAGS.items():
            self.tree.tag_configure(estado, foreground=cor)
        rolagem = ttk.Scrollbar(moldura, orient="vertical", command=self.tree.yview, style="Penna.Vertical.TScrollbar")
        self.tree.configure(yscrollcommand=rolagem.set)
        self.tree.pack(side="left", fill="both", expand=True)
        rolagem.pack(side="right", fill="y")
        self.tree.bind("<<TreeviewSelect>>", lambda _e: self._atualizar_botoes())
        self.tree.bind("<Double-1>", lambda _e: self.conferir())
        self.tree.bind("<Return>", lambda _e: self.conferir())
        self.vazio = Label(moldura, text="", bg=theme.COR_BRANCO, fg=theme.COR_TEXTO_MEDIO, font=(theme.FONTE, theme.TAM_CORPO))

    def _construir_acoes(self, corpo: Frame) -> None:
        linha = self._linha_acoes = Frame(corpo, bg=theme.COR_FUNDO)
        linha.pack(fill="x", pady=(px(theme.ESP_M), 0))
        self.selecao = Label(linha, text="Selecione uma competência.", bg=theme.COR_FUNDO, fg=theme.COR_TEXTO_MEDIO,
                             font=(theme.FONTE, theme.TAM_PEQUENO), anchor="w")
        self.selecao.pack(side="left", fill="x", expand=True)
        self.btn_fechar = RoundedButton(linha, "Fechar e publicar", self.fechar_e_publicar, largura=190, altura=44,
                                        tamanho_fonte=10, fundo=theme.COR_FUNDO)
        self.btn_fechar.pack(side="right")
        self.btn_reabrir = RoundedButton(linha, "Reabrir", self.reabrir, estilo="secondary", largura=110, altura=44,
                                         tamanho_fonte=10, fundo=theme.COR_FUNDO)
        self.btn_reabrir.pack(side="right", padx=(0, px(theme.ESP_S)))
        self.btn_conferir = RoundedButton(linha, "Conferir", self.conferir, estilo="secondary", largura=110, altura=44,
                                          tamanho_fonte=10, fundo=theme.COR_FUNDO)
        self.btn_conferir.pack(side="right", padx=(0, px(theme.ESP_S)))

    # ---------------------------------------------------------------- estado

    def _selecionada(self) -> Optional[Entrada]:
        marcado = self.tree.selection()
        return self._entradas[int(marcado[0])] if marcado else None

    def _atualizar_botoes(self) -> None:
        entrada = self._selecionada()
        self.btn_conferir.habilitar(entrada is not None)
        self.btn_fechar.habilitar(entrada is not None and entrada.estado in ESTADOS_PARA_FECHAR)
        self.btn_reabrir.habilitar(entrada is not None and entrada.estado == "fechada")
        if entrada is None:
            self.selecao.configure(text="Selecione uma competência.")
        else:
            self.selecao.configure(text=f"{entrada.setor} · {entrada.cmpt[:4]}/{entrada.cmpt[4:6]} · {entrada.situacao}")

    def _preencher(self, entradas: List[Entrada]) -> None:
        self._entradas = entradas
        self.tree.delete(*self.tree.get_children())
        final = self.sessao is not None and not self.sessao.analista
        for i, e in enumerate(entradas):
            self.tree.insert("", "end", iid=str(i), tags=(e.estado,), values=(
                e.setor, f"{e.cmpt[:4]}/{e.cmpt[4:6]}", f"v{e.ver}", "Publicado" if final else e.situacao,
                e.recebido_em[:16].replace("T", " "), "Disponível" if final else ("Publicado" if e.publicado else "—")))
        if entradas:
            self.vazio.place_forget()
        else:
            self.vazio.configure(text="O analista ainda não publicou nenhuma competência." if final else "Nenhum setor enviou resumo ainda.")
            self.vazio.place(relx=0.5, rely=0.5, anchor="center")
        self._atualizar_botoes()

    # ----------------------------------------------------------------- tarefas

    def _tarefa(self, titulo: str, detalhe: str, funcao: Callable[[Any], Any], ao_ok: Callable[[Any], None]) -> None:
        def concluir(res: dict) -> None:
            if res.get("cancelada"):
                return
            if not res.get("ok"):
                erro = res.get("erro")
                mensagem = str(erro) if isinstance(erro, ErroMaster) else f"Erro inesperado: {erro}"
                self._set_status(mensagem, tipo="erro")
                messagebox.showerror("Penna Master", mensagem)
                return
            ao_ok(res["valor"])

        self._tasks.iniciar(titulo, detalhe, funcao, concluir)

    def _entrar(self) -> None:
        if not servico.cofre_existe():
            criado = dialogos.primeiro_acesso(self.root)
            if criado is dialogos.RESTAURAR_BACKUP:
                self.sessao = self._restaurar_backup()
                if self.sessao is None:
                    self.root.destroy()
                    return
            elif criado is None:
                self.root.destroy()
                return
            else:
                self.sessao, hash_token = criado
                dialogos.mostrar_hash(self.root, hash_token)
        else:
            sessao = dialogos_comuns.pedir_senha(
                self.root, "master", servico.abrir_cofre, titulo="Entrar no Penna Master",
                subtitulo="Digite a sua senha de master para abrir o cofre.", permite_trocar=False,
            )
            if sessao is None:
                self.root.destroy()
                return
            self.sessao = sessao
        self._aplicar_papel()
        if self.sessao.cofre.url:
            self.atualizar()
        else:
            self._set_status("Configure a URL do relé (botão Relé) para receber os dados.")

    def _aplicar_papel(self) -> None:
        """O analista vê tudo; o final só consulta o consolidado publicado."""
        sessao = self.sessao
        analista = sessao.analista
        self.header.set_competencia(f"Master {'analista' if analista else 'final'}: {sessao.nome}")
        self.header.definir_subtitulo(f"{saudacao.saudar(sessao.nome)} · {SUBTITULO if analista else SUBTITULO_FINAL}")
        if analista:
            return
        self.secao.configure(text="CONSOLIDADO PUBLICADO")
        for chave in ("credencial", "setor"):
            self._botoes[chave].pack_forget()
        self._botoes["masters"].texto("Minha senha")
        self._linha_acoes.pack_forget()
        for chave, titulo in (("recebido", "Publicado em"), ("painel", "Dados")):
            self.tree.heading(chave, text=titulo, anchor="w")

    def _restaurar_backup(self) -> Optional[SessaoMaster]:
        """Instala um cofre salvo antes: escolhe o arquivo e pede a senha de um dos masters dele."""
        origem = filedialog.askopenfilename(
            title="Selecione o backup do cofre", filetypes=[("Cofre do Penna", "*.json"), ("Todos os arquivos", "*.*")])
        if not origem:
            return None
        sessao = dialogos_comuns.pedir_senha(
            self.root, "master", lambda senha: servico.restaurar_cofre(Path(origem), senha),
            titulo="Restaurar o cofre", subtitulo="Digite a senha de um dos masters do backup.", permite_trocar=False,
        )
        return sessao if isinstance(sessao, SessaoMaster) else None

    def _exigir_sessao(self) -> Optional[SessaoMaster]:
        if self.sessao is None:
            messagebox.showwarning("Penna Master", "Entre com a sua senha primeiro.")
        return self.sessao

    def atualizar(self) -> None:
        sessao = self._exigir_sessao()
        if sessao is None:
            return

        if not sessao.analista:
            def pronto_final(dados) -> None:
                self._preencher(dados.entradas)
                self._set_status(f"{len(dados.entradas)} publicação(ões) do analista." + (f" {dados.avisos[0]}" if dados.avisos else ""),
                                 tipo="erro" if dados.avisos else "sucesso")

            self._tarefa("Consultando o relé…", "consolidado publicado", lambda progresso: servico.dados_do_final(sessao, progresso),
                         pronto_final)
            return

        def pronto(entradas: List[Entrada]) -> None:
            self._preencher(entradas)
            abertas = sum(1 for e in entradas if e.estado != "fechada")
            self._set_status(f"{len(entradas)} competência(s) recebida(s); {abertas} em aberto.", tipo="sucesso")

        self._tarefa("Consultando o relé…", "envios dos setores", lambda progresso: servico.listar_entradas(sessao), pronto)

    def conferir(self) -> None:
        sessao, entrada = self._exigir_sessao(), self._selecionada()
        if sessao is None or entrada is None or not sessao.analista:
            return

        def pronto(conferencia) -> None:
            tom = {"fechada": "success", "retificada": "warning", "reaberta": "warning"}.get(entrada.estado, "accent")
            dialogos.conferir(self.root, conferencia, entrada.situacao, tom)

        self._tarefa("Abrindo o resumo…", f"{entrada.setor} {entrada.cmpt[:4]}/{entrada.cmpt[4:6]}",
                     lambda progresso: servico.conferir(sessao, entrada.setor, entrada.cmpt), pronto)

    def fechar_e_publicar(self) -> None:
        sessao, entrada = self._exigir_sessao(), self._selecionada()
        if sessao is None or entrada is None:
            return
        competencia = f"{entrada.cmpt[:4]}/{entrada.cmpt[4:6]}"
        if not messagebox.askyesno(
            "Fechar e publicar",
            f"Fechar {entrada.setor} {competencia} e publicar o painel para o setor?\n\n"
            "Depois de fechada, o setor não consegue reenviar esta competência (você pode reabri-la).",
        ):
            return

        def pronto(_resposta: Any) -> None:
            self._set_status(f"{entrada.setor} {competencia} fechada e painel publicado.", tipo="sucesso")
            self.atualizar()

        self._tarefa("Fechando a competência…", f"{entrada.setor} {competencia}",
                     lambda progresso: servico.fechar_e_publicar(sessao, entrada.setor, entrada.cmpt, progresso), pronto)

    def reabrir(self) -> None:
        sessao, entrada = self._exigir_sessao(), self._selecionada()
        if sessao is None or entrada is None:
            return
        competencia = f"{entrada.cmpt[:4]}/{entrada.cmpt[4:6]}"
        if not messagebox.askyesno(
            "Reabrir competência",
            f"Reabrir {entrada.setor} {competencia}?\n\nO painel publicado some e o setor poderá corrigir e reenviar.",
        ):
            return

        def pronto(_resposta: Any) -> None:
            self._set_status(f"{entrada.setor} {competencia} reaberta para correção.", tipo="sucesso")
            self.atualizar()

        self._tarefa("Reabrindo…", f"{entrada.setor} {competencia}",
                     lambda progresso: servico.reabrir(sessao, entrada.setor, entrada.cmpt), pronto)

    def painel_geral(self) -> None:
        """Dashboard da Secretaria com todos os setores (resumos decifrados com as chaves do cofre)."""
        sessao = self._exigir_sessao()
        if sessao is None:
            return

        def pronto(dados) -> None:
            meses = indicadores.meses_disponiveis(dados.resumos)
            if not meses:
                messagebox.showinfo("Painel geral", "Ainda não há resumos para mostrar.")
                return

            def calcular(cmpt: str):
                return indicadores.indicadores_geral(dados.resumos, cmpt, dados.setores, avisos=dados.avisos)

            painel_ui.abrir(self.root, calcular(meses[0]), meses, calcular)
            self._set_status(f"Painel geral aberto ({len(dados.resumos)} resumo(s) lido(s)).", tipo="sucesso")

        origem = servico.dados_gerais if sessao.analista else servico.dados_do_final
        self._tarefa("Montando o painel geral…", "lendo os resumos dos setores", lambda progresso: origem(sessao, progresso), pronto)

    # ----------------------------------------------------------- cadastros

    def cadastrar_setor(self) -> None:
        sessao = self._exigir_sessao()
        if sessao is None:
            return
        destino = dialogos.cadastrar_setor(self.root, sessao)
        if destino is not None:
            self._set_status(f"Setor cadastrado. Entregue {destino.name} e a senha ao setor.", tipo="sucesso")
            messagebox.showinfo(
                "Setor cadastrado",
                f"A credencial foi salva em:\n{destino}\n\nEntregue o arquivo ao setor e, em separado, a senha que você definiu.",
            )

    def nova_credencial(self) -> None:
        sessao = self._exigir_sessao()
        if sessao is None:
            return
        entrada = self._selecionada()
        setores = sessao.cofre.setores()
        setor = entrada.setor if entrada is not None and entrada.setor in setores else (setores[0] if len(setores) == 1 else "")
        if not setor:
            messagebox.showinfo("Nova credencial", "Selecione, na lista, uma competência do setor que vai receber a nova credencial.")
            return
        destino = dialogos.nova_credencial(self.root, sessao, setor)
        if destino is not None:
            self._set_status(f"Nova credencial de {setor} salva. Entregue o arquivo e a senha ao setor.", tipo="sucesso")

    def configurar_rele(self) -> None:
        sessao = self._exigir_sessao()
        if sessao is not None:
            dialogos.configurar_rele(self.root, sessao)
            if sessao.cofre.url:
                self._set_status("Relé configurado.")

    def gerenciar_masters(self) -> None:
        sessao = self._exigir_sessao()
        if sessao is not None:
            dialogos.gerenciar_masters(self.root, sessao)
