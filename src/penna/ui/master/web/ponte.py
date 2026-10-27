"""Ponte entre a tela HTML do Penna Master e os serviços em Python.

A tela só chama os métodos públicos desta classe (``window.pywebview.api.<método>``); cada um devolve um dicionário
JSON: ``{"ok": True, ...}`` ou ``{"ok": False, "erro": "texto para o usuário"}``. Nada de regra de negócio aqui:
valida a forma da chamada, aciona ``penna.services`` e traduz o resultado. O estado (sessão, dados lidos) fica em
atributos privados, que o pywebview não expõe à página.
"""
from __future__ import annotations

import functools
import json
import logging
import threading
from pathlib import Path
from typing import Any, Callable, Dict, Optional

from penna import __version__
from penna.services import dados_antigos
from penna.services import master as servico
from penna.services import painel_master as vista
from penna.services import saudacao
from penna.services.master import DadosGerais, ErroMaster, SessaoMaster

log = logging.getLogger("penna.master")

# (modo, nome sugerido, descrição do tipo, extensão) -> caminho escolhido, ou None se o usuário cancelou
Dialogo = Callable[[str, str, str, str], Any]   # "abrir_varios" devolve uma lista de caminhos
TEMAS = ("claro", "escuro")
NOME_PREFERENCIAS = "preferencias.json"
MAX_ARQUIVOS_ANTIGOS = 36   # três anos de um setor


def _nada(*_args: Any) -> None:
    return None


def resposta(funcao: Callable[..., Dict[str, Any]]) -> Callable[..., Dict[str, Any]]:
    """Uma chamada por vez; erro previsto vira mensagem, erro inesperado vira mensagem genérica e vai para o log."""

    @functools.wraps(funcao)
    def interna(self: "Ponte", *args: Any, **kwargs: Any) -> Dict[str, Any]:
        with self._trava:
            try:
                return {"ok": True, **funcao(self, *args, **kwargs)}
            except ErroMaster as erro:
                return {"ok": False, "erro": str(erro)}
            except Exception as erro:  # noqa: BLE001  (a página nunca deve ver um traceback)
                log.exception("falha em %s", funcao.__name__)
                return {"ok": False, "erro": f"Erro inesperado: {erro}"}

    return interna


class Ponte:
    def __init__(
        self, *, pasta: Optional[Path] = None, cliente: Any = None, dialogo: Optional[Dialogo] = None,
    ) -> None:
        self._pasta = Path(pasta) if pasta is not None else None
        self._cliente = cliente           # relé alternativo (testes); None usa o da sessão
        self._dialogo = dialogo
        self._trava = threading.RLock()
        self._sessao: Optional[SessaoMaster] = None
        self._dados: Optional[DadosGerais] = None
        self._proximo = 0
        self._ultima_saudacao: Optional[int] = None
        self._lidos: Dict[str, dados_antigos.ArquivoLido] = {}   # dados antigos já resumidos, à espera do lançamento
        self._online = True               # offline: nada vai ao relé; vale o que já está na tela

    # ------------------------------------------------------------------ apoio

    def _exigir(self) -> SessaoMaster:
        if self._sessao is None:
            raise ErroMaster("Entre com a sua senha primeiro.")
        return self._sessao

    def _analista(self) -> SessaoMaster:
        sessao = self._exigir()
        if not sessao.analista:
            raise ErroMaster("Esta ação é só do master analista.")
        return sessao

    def _rede(self) -> None:
        if not self._online:
            raise ErroMaster("Você está offline. Volte para online para falar com o relé.")

    @staticmethod
    def _senhas_conferem(senha: str, confirmar: str) -> None:
        if senha != confirmar:
            raise ErroMaster("As senhas não conferem.")

    def _escolher(self, modo: str, sugestao: str, tipo: str, extensao: str) -> Any:
        if self._dialogo is None:
            raise ErroMaster("Não foi possível abrir a escolha de arquivo.")
        return self._dialogo(modo, sugestao, tipo, extensao)

    def _usuario(self) -> Dict[str, Any]:
        sessao = self._exigir()
        return {"nome": sessao.nome, "papel": sessao.papel, "analista": sessao.analista, "tem_url": bool(sessao.cofre.url)}

    def _pasta_preferencias(self) -> Path:
        return (self._pasta or servico.pasta_master()) / NOME_PREFERENCIAS

    # ------------------------------------------------------------------ entrada

    @resposta
    def estado(self) -> Dict[str, Any]:
        """O que a tela precisa para decidir a primeira página: já há cofre? já entrou?"""
        return {"tem_cofre": servico.cofre_existe(self._pasta), "versao": __version__, "online": self._online,
                "usuario": self._usuario() if self._sessao is not None else None}

    @resposta
    def criar_cofre(self, nome: str, senha: str, confirmar: str, url: str = "") -> Dict[str, Any]:
        self._senhas_conferem(senha, confirmar)
        sessao, hash_token = servico.criar_cofre(nome, senha, url=url.strip(), pasta=self._pasta)
        self._sessao, self._dados = sessao, None
        return {"hash": hash_token, "usuario": self._usuario()}

    @resposta
    def entrar(self, senha: str) -> Dict[str, Any]:
        self._sessao, self._dados = servico.abrir_cofre(senha, self._pasta), None
        return {"usuario": self._usuario()}

    @resposta
    def escolher_cofre_recebido(self) -> Dict[str, Any]:
        """Escolha do arquivo do cofre (backup ou o que o analista entregou ao master final)."""
        return {"caminho": self._escolher("abrir", "", "Cofre do Penna", "json")}

    @resposta
    def restaurar_cofre(self, caminho: str, senha: str) -> Dict[str, Any]:
        self._sessao, self._dados = servico.restaurar_cofre(Path(caminho), senha, self._pasta), None
        return {"usuario": self._usuario()}

    @resposta
    def sair(self) -> Dict[str, Any]:
        self._sessao, self._dados = None, None
        self._lidos.clear()
        self._online = True
        return {}

    @resposta
    def saudacao(self) -> Dict[str, Any]:
        """Frase de abertura com o primeiro nome do master; nunca repete a anterior."""
        texto, indice = saudacao.sortear(self._exigir().nome, anterior=self._ultima_saudacao)
        self._ultima_saudacao = indice
        return {"texto": texto}

    # ------------------------------------------------------------------ painel

    @resposta
    def painel(self, cmpt: Optional[str] = None, atualizar: bool = True) -> Dict[str, Any]:
        """Dados do mês. ``atualizar=False`` reaproveita a última leitura (troca de competência, sem ir ao relé)."""
        sessao = self._exigir()
        if self._dados is None:
            self._rede()  # sem nada lido ainda, offline não tem o que mostrar
        if (atualizar or self._dados is None) and self._online:
            leitor = servico.dados_gerais if sessao.analista else servico.dados_do_final
            self._dados = leitor(sessao, _nada, cliente=self._cliente)
        dados = self._dados
        setores = sessao.cofre.setores() if sessao.analista else dados.setores
        return {"painel": vista.montar_painel(dados, setores, cmpt, analista=sessao.analista)}

    def _situacao_da_entrada(self, setor: str, cmpt: str) -> str:
        entrada = next((e for e in (self._dados.entradas if self._dados else []) if e.setor == setor and e.cmpt == cmpt), None)
        return entrada.situacao if entrada else ""

    @resposta
    def conferir(self, setor: str, cmpt: str) -> Dict[str, Any]:
        self._rede()
        sessao = self._analista()
        conferencia = servico.conferir(sessao, setor, cmpt, cliente=self._cliente)
        return {"conferencia": vista.conferencia_para_json(conferencia, self._situacao_da_entrada(setor, cmpt))}

    @resposta
    def fechar_e_publicar(self, setor: str, cmpt: str) -> Dict[str, Any]:
        self._rede()
        servico.fechar_e_publicar(self._analista(), setor, cmpt, _nada, cliente=self._cliente)
        return {}

    @resposta
    def reabrir(self, setor: str, cmpt: str) -> Dict[str, Any]:
        self._rede()
        servico.reabrir(self._analista(), setor, cmpt, cliente=self._cliente)
        return {}

    # ------------------------------------------------------------------ dados antigos

    @staticmethod
    def _item_lido(id_: str, arquivo: dados_antigos.ArquivoLido) -> Dict[str, Any]:
        return {"id": id_, "nome": arquivo.nome, "formato": arquivo.formato, "cmpt": arquivo.cmpt,
                "rotulo": vista.rotulo_do_mes(arquivo.cmpt), "apacs": arquivo.apacs, "qtde": arquivo.qtde}

    @resposta
    def ler_dados_antigos(self) -> Dict[str, Any]:
        """Escolhe e resume arquivos (Excel ou TXT APAC) de meses passados. Nada vai ao relé nesta etapa."""
        sessao = self._analista()
        escolhidos = self._escolher("abrir_varios", "", "Excel ou TXT APAC", "xlsx;xlsm;xls;txt") or []
        itens = []
        for caminho in escolhidos[:MAX_ARQUIVOS_ANTIGOS]:
            nome = Path(caminho).name
            try:
                arquivo = dados_antigos.ler_arquivo(Path(caminho), sessao.nome)
            except ErroMaster as erro:
                itens.append({"id": "", "nome": nome, "erro": str(erro)})
                continue
            self._proximo += 1
            id_ = f"a{self._proximo}"
            self._lidos[id_] = arquivo
            itens.append(self._item_lido(id_, arquivo))
        return {"itens": itens, "setores": sessao.cofre.setores(), "cortados": max(0, len(escolhidos) - MAX_ARQUIVOS_ANTIGOS)}

    @resposta
    def lancar_dados_antigos(self, itens: Any) -> Dict[str, Any]:
        """Lança, fecha e publica cada item ``{"id", "setor"}`` já lido; um que falha não impede os demais."""
        sessao = self._analista()
        self._rede()
        if not isinstance(itens, list) or not itens:
            raise ErroMaster("Não há nada para lançar.")
        pares, ids = [], []
        for item in itens:
            id_, setor = (item.get("id"), item.get("setor")) if isinstance(item, dict) else (None, None)
            if id_ not in self._lidos or not isinstance(setor, str):
                raise ErroMaster("Escolha os arquivos de novo: um deles não está mais disponível.")
            pares.append((setor, self._lidos[id_]))
            ids.append(id_)
        resultados = dados_antigos.lancar_varios(sessao, pares, _nada, cliente=self._cliente)
        for id_, r in zip(ids, resultados):
            if r["ok"]:
                self._lidos.pop(id_, None)
            r["id"] = id_
            if r.get("cmpt"):
                r["rotulo"] = vista.rotulo_do_mes(str(r["cmpt"]))
        if any(r["ok"] for r in resultados):
            self._dados = None
        return {"resultados": resultados}

    @resposta
    def descartar_dados_antigos(self) -> Dict[str, Any]:
        self._lidos.clear()
        return {}

    # ------------------------------------------------------------------ setores

    def _salvar_credencial(self, setor: str) -> Path:
        caminho = self._escolher("salvar", f"{setor or 'SETOR'}.cred", "Credencial do setor", "cred")
        if not caminho:
            raise ErroMaster("Escolha onde salvar a credencial do setor.")
        return Path(caminho)

    @resposta
    def cadastrar_setor(self, setor: str, senha: str, confirmar: str) -> Dict[str, Any]:
        self._rede()
        sessao = self._analista()
        self._senhas_conferem(senha, confirmar)
        destino = self._salvar_credencial(setor.strip().upper())
        salvo = servico.cadastrar_setor(sessao, setor, senha, destino, cliente=self._cliente)
        return {"caminho": str(salvo)}

    @resposta
    def nova_credencial(self, setor: str, senha: str, confirmar: str, girar: bool = False) -> Dict[str, Any]:
        self._rede()
        sessao = self._analista()
        self._senhas_conferem(senha, confirmar)
        destino = self._salvar_credencial(setor)
        salvo = servico.nova_credencial(sessao, setor, senha, destino, girar_chave=bool(girar), cliente=self._cliente)
        return {"caminho": str(salvo)}

    # ------------------------------------------------------------------ masters

    @resposta
    def masters(self) -> Dict[str, Any]:
        return {"masters": vista.nomes_dos_masters(self._exigir().cofre)}

    @resposta
    def adicionar_master(self, nome: str, senha: str, confirmar: str, final: bool = False) -> Dict[str, Any]:
        self._rede()
        sessao = self._analista()
        self._senhas_conferem(senha, confirmar)
        servico.novo_master(sessao, nome, senha, papel="final" if final else "analista", cliente=self._cliente)
        return {"masters": vista.nomes_dos_masters(sessao.cofre)}

    @resposta
    def remover_master(self, nome: str) -> Dict[str, Any]:
        self._rede()
        sessao = self._analista()
        servico.remover_master(sessao, nome, cliente=self._cliente)
        return {"masters": vista.nomes_dos_masters(sessao.cofre)}

    @resposta
    def trocar_senha(self, nome: str, senha: str, confirmar: str) -> Dict[str, Any]:
        sessao = self._exigir()
        self._senhas_conferem(senha, confirmar)
        servico.trocar_senha_master(sessao, nome, senha)
        return {}

    @resposta
    def exportar_cofre_final(self) -> Dict[str, Any]:
        sessao = self._analista()
        caminho = self._escolher("salvar", "cofre_final_penna.json", "Cofre do Penna", "json")
        if not caminho:
            raise ErroMaster("Escolha onde salvar o cofre do master final.")
        return {"caminho": str(servico.exportar_cofre_final(sessao, Path(caminho)))}

    @resposta
    def backup_cofre(self) -> Dict[str, Any]:
        sessao = self._analista()
        caminho = self._escolher("salvar", "cofre_penna.json", "Cofre do Penna", "json")
        if not caminho:
            raise ErroMaster("Escolha onde salvar o backup.")
        return {"caminho": str(servico.copiar_cofre(sessao, Path(caminho)))}

    # ------------------------------------------------------------------ relé

    @resposta
    def rele(self) -> Dict[str, Any]:
        sessao = self._exigir()
        return {"url": sessao.cofre.url, "hash": servico.hash_do_master(sessao)}

    @resposta
    def salvar_e_testar_rele(self, url: str) -> Dict[str, Any]:
        self._rede()
        sessao = self._exigir()
        servico.configurar_url(sessao, url)
        return {"mensagem": servico.testar_rele(sessao, cliente=self._cliente), "usuario": self._usuario()}

    # ------------------------------------------------------------------ preferências

    @resposta
    def preferencias(self) -> Dict[str, Any]:
        try:
            lidas = json.loads(self._pasta_preferencias().read_text(encoding="utf-8"))
        except (OSError, ValueError):
            lidas = {}
        tema = lidas.get("tema") if isinstance(lidas, dict) else None
        return {"tema": tema if tema in TEMAS else "escuro"}

    @resposta
    def definir_conexao(self, online: bool) -> Dict[str, Any]:
        """Liga ou desliga o trabalho em rede. Offline, a tela segue com o que já leu e nenhuma ação vai ao relé."""
        self._online = bool(online)
        return {"online": self._online}

    @resposta
    def definir_tema(self, tema: str) -> Dict[str, Any]:
        if tema not in TEMAS:
            raise ErroMaster("Tema desconhecido.")
        arquivo = self._pasta_preferencias()
        try:
            arquivo.parent.mkdir(parents=True, exist_ok=True)
            arquivo.write_text(json.dumps({"tema": tema}), encoding="utf-8")
        except OSError:
            log.warning("não foi possível gravar as preferências")  # só deixa de lembrar o tema
        return {}
