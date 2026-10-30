"""Ponte entre a tela HTML da ficha e os serviços em Python.

A tela só chama os métodos públicos desta classe (``window.pywebview.api.<método>``); cada um devolve um dicionário JSON:
``{"ok": True, ...}`` ou ``{"ok": False, "erro": "texto para o usuário"}``. Nada de regra de negócio aqui: confere a forma
da chamada, aciona ``ficha.servicos`` e traduz o resultado. A sessão (banco e usuário) fica em atributos privados, que o
pywebview não expõe à página. Uma chamada por vez (trava única), porque o SQLite é compartilhado entre as threads da janela.
"""
from __future__ import annotations

import functools
import logging
import sqlite3
import threading
import time
from datetime import datetime
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional

import pandas as pd

from penna.config import get_defaults
from penna.numeracao.arquivos import salvar_lista

from .. import __version__
from ..dados import abrir_banco
from ..servicos import (
    auditoria,
    catalogo,
    configuracao,
    estoque,
    exportacao,
    fichas,
    importador,
    numeracao,
    pacientes,
    painel,
    profissionais,
    resumo_master,
    usuarios,
)
from ..servicos.normalizacao import data_br

log = logging.getLogger("penna.ficha")

Dialogo = Callable[[str, str, str, str], Any]    # (modo, sugestão, descrição do tipo, extensão) -> caminho ou None
TENTATIVAS_LOGIN = 5
ESPERA_LOGIN = 30
RACAS = [("01", "Branca"), ("02", "Preta"), ("03", "Parda"), ("04", "Amarela"), ("05", "Indígena")]
CHAVE_TEMA = "tema"
# o master só recebe totais: nenhuma outra chamada da tela funciona para ele
MASTER_PODE = frozenset({"estado", "entrar", "sair", "definir_tema", "trocar_minha_senha", "resumo_master"})


def resposta(funcao: Callable[..., Dict[str, Any]]) -> Callable[..., Dict[str, Any]]:
    """Uma chamada por vez; erro previsto vira mensagem, erro inesperado vira mensagem genérica e vai para o log."""

    @functools.wraps(funcao)
    def interna(self: "Ponte", *args: Any, **kwargs: Any) -> Dict[str, Any]:
        with self._trava:
            try:
                if self._usuario is not None and self._usuario.somente_totais and funcao.__name__ not in MASTER_PODE:
                    raise usuarios.AcessoRecusado("O perfil Master só vê o resumo geral.")
                return {"ok": True, **funcao(self, *args, **kwargs)}
            except exportacao.LoteComErros as erro:
                return {"ok": False, "erro": str(erro), "ocorrencias": erro.ocorrencias}
            except pacientes.ErroPaciente as erro:
                return {"ok": False, "erro": str(erro), "problemas": erro.problemas}
            except fichas.ErroFicha as erro:
                return {"ok": False, "erro": str(erro), "problemas": erro.problemas}
            except (usuarios.ErroUsuario, usuarios.AcessoRecusado, numeracao.ErroNumeracao, profissionais.ErroProfissional,
                    catalogo.CatalogoIndisponivel) as erro:
                return {"ok": False, "erro": str(erro)}
            except Exception as erro:  # noqa: BLE001  (a página nunca deve ver um traceback)
                log.exception("falha em %s", funcao.__name__)
                return {"ok": False, "erro": f"Erro inesperado: {erro}"}

    return interna


def _resumo_paciente(p: Dict[str, Any]) -> Dict[str, Any]:
    cpf = p.get("cpf") or ""
    return {
        "id": p["id"], "nome": p["nome"], "mae": p["mae"], "nascimento": p["nascimento"], "nascimento_br": data_br(p["nascimento"]),
        "cpf_final": cpf[-4:] if cpf else "", "achado_por": p.get("achado_por", ""), "atualizado_em": p.get("atualizado_em", ""),
    }


class Ponte:
    def __init__(self, *, banco: Any = None, dialogo: Optional[Dialogo] = None) -> None:
        self._banco = banco                  # caminho do banco ou conexão pronta (testes); None usa o padrão
        self._con: Optional[sqlite3.Connection] = banco if isinstance(banco, sqlite3.Connection) else None
        self._dialogo = dialogo
        self._trava = threading.RLock()
        self._usuario: Optional[usuarios.Usuario] = None
        self._erros_login: Dict[str, List[float]] = {}

    # ------------------------------------------------------------------ apoio

    def _db(self) -> sqlite3.Connection:
        if self._con is None:
            self._con = abrir_banco(self._banco)
        return self._con

    def _eu(self) -> usuarios.Usuario:
        if self._usuario is None:
            raise usuarios.AcessoRecusado("Entre com o seu login primeiro.")
        return self._usuario

    def _admin(self) -> usuarios.Usuario:
        eu = self._eu()
        if not eu.administra:
            raise usuarios.AcessoRecusado("Esta ação é só do administrador.")
        return eu

    def _gestor(self) -> usuarios.Usuario:
        eu = self._eu()
        if not eu.reabre_fichas:
            raise usuarios.AcessoRecusado("Esta ação é só do analista ou do administrador.")
        return eu

    def _escolher(self, modo: str, sugestao: str, tipo: str, extensao: str) -> Any:
        if self._dialogo is None:
            raise usuarios.AcessoRecusado("Não foi possível abrir a escolha de arquivo.")
        return self._dialogo(modo, sugestao, tipo, extensao)

    def _usuario_dict(self) -> Optional[Dict[str, Any]]:
        eu = self._usuario
        if eu is None:
            return None
        return {"login": eu.login, "nome": eu.nome, "perfil": eu.perfil, "setor": eu.setor,
                "ve_todos": eu.ve_todos_os_setores, "administra": eu.administra, "reabre": eu.reabre_fichas, "master": eu.somente_totais}

    def _limite_de_login(self, login: str) -> None:
        agora = time.monotonic()
        recentes = [t for t in self._erros_login.get(login, []) if agora - t < ESPERA_LOGIN]
        self._erros_login[login] = recentes
        if len(recentes) >= TENTATIVAS_LOGIN:
            raise usuarios.AcessoRecusado(f"Muitas tentativas erradas. Aguarde {ESPERA_LOGIN} segundos.")

    # ------------------------------------------------------------------ sessão

    @resposta
    def estado(self) -> Dict[str, Any]:
        con = self._db()
        return {
            "versao": __version__, "tem_usuarios": usuarios.existe_algum(con), "usuario": self._usuario_dict(),
            "competencia": configuracao.competencia_de_trabalho(con), "tema": configuracao.obter(con, CHAVE_TEMA) or "escuro",
            "dv_calibrado": numeracao.algoritmo_ativo(con) is not None, "racas": RACAS,
            "municipio_padrao": (get_defaults().get("Codigo_Municipio") or "")[:6],
        }

    @resposta
    def criar_administrador(self, login: str, nome: str, senha: str, confirmar: str) -> Dict[str, Any]:
        con = self._db()
        if usuarios.existe_algum(con):
            raise usuarios.AcessoRecusado("O sistema já tem usuários. Entre com o seu login.")
        if senha != confirmar:
            raise usuarios.ErroUsuario("As senhas não conferem.")
        usuarios.criar(con, login, nome, senha, "administrador", "", por=login)
        self._usuario = usuarios.entrar(con, login, senha)
        return {"usuario": self._usuario_dict()}

    @resposta
    def entrar(self, login: str, senha: str) -> Dict[str, Any]:
        chave = (login or "").strip().lower()
        self._limite_de_login(chave)
        try:
            self._usuario = usuarios.entrar(self._db(), login, senha)
        except usuarios.AcessoRecusado:
            self._erros_login.setdefault(chave, []).append(time.monotonic())
            raise
        self._erros_login.pop(chave, None)
        return {"usuario": self._usuario_dict()}

    @resposta
    def sair(self) -> Dict[str, Any]:
        self._usuario = None
        return {}

    @resposta
    def definir_tema(self, tema: str) -> Dict[str, Any]:
        if tema in ("claro", "escuro"):
            configuracao.definir(self._db(), CHAVE_TEMA, tema, self._usuario.login if self._usuario else "sistema")
        return {}

    @resposta
    def trocar_minha_senha(self, atual: str, nova: str, confirmar: str) -> Dict[str, Any]:
        eu = self._eu()
        if nova != confirmar:
            raise usuarios.ErroUsuario("As senhas não conferem.")
        usuarios.trocar_senha(self._db(), eu.login, atual, nova)
        return {}

    # ------------------------------------------------------------------ competência e configuração

    @resposta
    def definir_competencia(self, competencia: str) -> Dict[str, Any]:
        eu = self._eu()
        if len(competencia or "") != 6 or not competencia.isdigit() or not 1 <= int(competencia[4:]) <= 12:
            raise usuarios.ErroUsuario("Competência inválida (use AAAAMM).")
        configuracao.definir(self._db(), "competencia_trabalho", competencia, eu.login)
        return {"competencia": competencia}

    @resposta
    def configuracao(self) -> Dict[str, Any]:
        self._admin()
        return {"valores": configuracao.todas(self._db())}

    @resposta
    def salvar_configuracao(self, valores: Dict[str, str]) -> Dict[str, Any]:
        eu = self._admin()
        con = self._db()
        for chave in ("validade_meses", "autorizador_nome", "autorizador_cns", "autorizador_cpf", "tipo_apac"):
            if chave in valores:
                valor = str(valores[chave]).strip()
                if chave == "validade_meses" and (not valor.isdigit() or not 1 <= int(valor) <= 12):
                    raise usuarios.ErroUsuario("A validade deve ser de 1 a 12 competências.")
                configuracao.definir(con, chave, valor, eu.login)
        return {"valores": configuracao.todas(con)}

    # ------------------------------------------------------------------ pacientes

    @resposta
    def buscar_paciente(self, termo: str) -> Dict[str, Any]:
        self._eu()
        achados = pacientes.buscar(self._db(), termo)
        return {"pacientes": [_resumo_paciente(p) for p in achados], "total_base": pacientes.total(self._db())}

    @resposta
    def obter_paciente(self, paciente_id: int) -> Dict[str, Any]:
        eu = self._eu()
        con = self._db()
        paciente = pacientes.obter(con, int(paciente_id))
        if paciente is None:
            raise fichas.ErroFicha("Paciente não encontrado.")
        auditoria.registrar(con, eu.login, "paciente", paciente["id"], "ver")
        return {"paciente": {**paciente, "nascimento_br": data_br(paciente["nascimento"])}}

    @resposta
    def salvar_paciente(self, dados: Dict[str, Any]) -> Dict[str, Any]:
        eu = self._eu()
        con = self._db()
        paciente_id, criado = pacientes.salvar(con, dados, eu.login)
        return {"id": paciente_id, "criado": criado, "paciente": pacientes.obter(con, paciente_id)}

    @resposta
    def confirmar_paciente(self, paciente_id: int) -> Dict[str, Any]:
        eu = self._eu()
        pacientes.confirmar(self._db(), int(paciente_id), eu.login)
        return {}

    @resposta
    def endereco_do_cep(self, cep: str) -> Dict[str, Any]:
        self._eu()
        return {"endereco": pacientes.endereco_do_cep(self._db(), cep)}

    # ------------------------------------------------------------------ procedimentos e profissionais

    @resposta
    def procedimentos(self, termo: str = "") -> Dict[str, Any]:
        self._eu()
        con = self._db()
        cat = catalogo.carregar(configuracao.competencia_de_trabalho(con))
        achados = [p.como_dict() for p in cat.buscar(termo)]
        if not (termo or "").strip():
            recentes = [c for c in fichas.procedimentos_recentes(con, self._eu()) if cat.obter(c) is not None]
            frequentes = [{**cat.obter(c).como_dict(), "recente": True} for c in recentes]
            achados = frequentes + [p for p in achados if p["codigo"] not in recentes]
        return {"procedimentos": achados}

    @resposta
    def pacote(self, codigo: str) -> Dict[str, Any]:
        self._eu()
        cat = catalogo.carregar(configuracao.competencia_de_trabalho(self._db()))
        try:
            return {"pacote": cat.pacote(codigo)}
        except KeyError as erro:
            raise fichas.ErroFicha(str(erro.args[0])) from None

    @resposta
    def profissionais(self, todos: bool = False) -> Dict[str, Any]:
        self._eu()
        return {"profissionais": profissionais.listar(self._db(), so_ativos=not todos)}

    @resposta
    def salvar_profissional(self, dados: Dict[str, Any], profissional_id: Optional[int] = None) -> Dict[str, Any]:
        eu = self._admin()
        return {"id": profissionais.salvar(self._db(), dados, eu.login, profissional_id)}

    @resposta
    def ativar_profissional(self, profissional_id: int, ativo: bool) -> Dict[str, Any]:
        eu = self._admin()
        profissionais.definir_ativo(self._db(), int(profissional_id), bool(ativo), eu.login)
        return {}

    # ------------------------------------------------------------------ fichas

    @resposta
    def conferir_ficha(self, entrada: Dict[str, Any], ficha_id: Optional[int] = None) -> Dict[str, Any]:
        return fichas.conferir_entrada(self._db(), self._eu(), entrada, ficha_id)

    @resposta
    def salvar_ficha(self, entrada: Dict[str, Any], ficha_id: Optional[int] = None, pronta: bool = True) -> Dict[str, Any]:
        return fichas.salvar(self._db(), self._eu(), entrada, ficha_id, pronta)

    @resposta
    def obter_ficha(self, ficha_id: int) -> Dict[str, Any]:
        return {"ficha": fichas.obter(self._db(), self._eu(), int(ficha_id))}

    @resposta
    def listar_fichas(self, estado: str = "", competencia: str = "", setor: str = "", busca: str = "") -> Dict[str, Any]:
        eu = self._eu()
        con = self._db()
        return {"fichas": fichas.listar(con, eu, estado, competencia, setor, busca),
                "contagem": fichas.contagem_por_estado(con, eu, competencia)}

    @resposta
    def descartar_ficha(self, ficha_id: int) -> Dict[str, Any]:
        fichas.descartar(self._db(), self._eu(), int(ficha_id))
        return {}

    @resposta
    def reabrir_ficha(self, ficha_id: int) -> Dict[str, Any]:
        fichas.reabrir(self._db(), self._eu(), int(ficha_id))
        return {}

    @resposta
    def mudar_estado_ficha(self, ficha_id: int, estado: str) -> Dict[str, Any]:
        fichas.mudar_estado(self._db(), self._eu(), int(ficha_id), estado)
        return {}

    @resposta
    def historico_ficha(self, ficha_id: int) -> Dict[str, Any]:
        eu = self._eu()
        con = self._db()
        fichas.obter(con, eu, int(ficha_id))      # confere o acesso
        return {"historico": auditoria.historico(con, "ficha", int(ficha_id))}

    # ------------------------------------------------------------------ gerar

    @resposta
    def setores(self) -> Dict[str, Any]:
        eu = self._eu()
        if not eu.ve_todos_os_setores:
            return {"setores": [eu.setor]}
        linhas = self._db().execute(
            "SELECT setor FROM ficha UNION SELECT setor FROM faixa UNION SELECT setor FROM usuario WHERE setor != '' ORDER BY 1").fetchall()
        return {"setores": [r[0] for r in linhas]}

    @resposta
    def conferir_lote(self, setor: str, competencia: str) -> Dict[str, Any]:
        return exportacao.conferir(self._db(), self._eu(), self._setor(setor), competencia)

    @resposta
    def gerar_arquivos(self, setor: str, competencia: str, txt: bool = True, fichas_pdf: bool = True) -> Dict[str, Any]:
        eu = self._eu()
        setor = self._setor(setor)
        pasta = self._escolher("pasta", "", "Pasta para salvar os arquivos", "")
        if not pasta:
            return {"cancelado": True}
        r = exportacao.gerar(self._db(), eu, setor, competencia, Path(pasta), txt=txt, fichas_pdf=fichas_pdf)
        return {"lote": r.lote_id, "total": r.total, "txt": str(r.txt or ""), "excel": str(r.excel), "fichas_pdf": str(r.fichas_pdf or ""),
                "comprovante": str(r.comprovante or ""), "demonstrativo": str(r.demonstrativo or ""), "aviso_remessa": r.aviso_remessa}

    @resposta
    def lotes(self) -> Dict[str, Any]:
        return {"lotes": exportacao.lotes(self._db(), self._eu())}

    def _setor(self, setor: str) -> str:
        eu = self._eu()
        return (eu.setor if not eu.ve_todos_os_setores else (setor or eu.setor)).strip().upper()

    # ------------------------------------------------------------------ numerações de APAC (estoque por mês)

    @resposta
    def numeros_resumo(self, competencia: str = "") -> Dict[str, Any]:
        eu = self._eu()
        con = self._db()
        escolhido = competencia or configuracao.competencia_de_trabalho(con)
        return {"meses": estoque.meses(con), "competencia": escolhido, "situacao": estoque.situacao(con, escolhido), "pode_importar": eu.reabre_fichas}

    @resposta
    def numeros_escolher(self) -> Dict[str, Any]:
        """Abre a escolha de arquivos (vários) e devolve a prévia de cada um; nada é gravado."""
        self._gestor()
        caminhos = self._escolher("abrir_varios", "", "TXT das numerações de APAC", "txt")
        if not caminhos:
            return {"cancelado": True}
        itens = [{"caminho": c} for c in caminhos]
        return {"itens": itens, "previa": estoque.previa(self._db(), itens)}

    @resposta
    def numeros_previa(self, itens: List[Dict[str, Any]]) -> Dict[str, Any]:
        self._gestor()
        return {"previa": estoque.previa(self._db(), itens)}

    @resposta
    def numeros_importar(self, itens: List[Dict[str, Any]]) -> Dict[str, Any]:
        eu = self._gestor()
        return estoque.importar(self._db(), eu.login, itens)

    @resposta
    def numeros_baixar(self, competencia: str, quais: str) -> Dict[str, Any]:
        """Salva um TXT com os números que sobraram ou que já foram usados no mês (um por linha)."""
        self._gestor()
        numeros = estoque.numeros_para_baixar(self._db(), competencia, quais)
        destino = self._escolher("salvar", f"numeros_{quais}_{competencia}.txt", "Arquivo TXT", "txt")
        if not destino:
            return {"cancelado": True}
        return {"total": salvar_lista(numeros, Path(destino)), "arquivo": Path(destino).name}

    # ------------------------------------------------------------------ faixas e numeração (modelo antigo)

    @resposta
    def faixas(self) -> Dict[str, Any]:
        eu = self._eu()
        con = self._db()
        return {"faixas": numeracao.situacao(con, None if eu.ve_todos_os_setores else eu.setor),
                "dv_calibrado": numeracao.algoritmo_ativo(con) is not None, "algoritmo": numeracao.algoritmo_ativo(con) or ""}

    @resposta
    def cadastrar_faixa(self, setor: str, mes_ref: str, primeiro: str, ultimo: str) -> Dict[str, Any]:
        eu = self._admin()
        faixa = numeracao.cadastrar_faixa(self._db(), setor, mes_ref, primeiro, ultimo, eu.login)
        return {"id": faixa.id, "total": faixa.total}

    @resposta
    def ativar_faixa(self, faixa_id: int, ativa: bool) -> Dict[str, Any]:
        eu = self._admin()
        numeracao.definir_ativa(self._db(), int(faixa_id), bool(ativa), eu.login)
        return {}

    @resposta
    def calibrar_digito(self, numeros: str) -> Dict[str, Any]:
        self._admin()
        lista = [linha for linha in (numeros or "").replace(";", "\n").replace(",", "\n").split() if linha.strip()]
        return {"formulas": numeracao.calibrar(lista), "informados": len(lista)}

    @resposta
    def definir_formula(self, nome: str) -> Dict[str, Any]:
        eu = self._admin()
        numeracao.definir_algoritmo(self._db(), nome, eu.login)
        return {}

    # ------------------------------------------------------------------ usuários, importação, backup, auditoria

    @resposta
    def usuarios(self) -> Dict[str, Any]:
        self._admin()
        return {"usuarios": usuarios.listar(self._db())}

    @resposta
    def criar_usuario(self, login: str, nome: str, senha: str, perfil: str, setor: str) -> Dict[str, Any]:
        eu = self._admin()
        usuarios.criar(self._db(), login, nome, senha, perfil, setor, por=eu.login)
        return {}

    @resposta
    def ativar_usuario(self, login: str, ativo: bool) -> Dict[str, Any]:
        eu = self._admin()
        usuarios.definir_ativo(self._db(), login, bool(ativo), eu.login)
        return {}

    @resposta
    def redefinir_senha(self, login: str, nova: str) -> Dict[str, Any]:
        eu = self._admin()
        usuarios.redefinir_senha(self._db(), login, nova, eu.login)
        return {}

    @resposta
    def importar_excel(self) -> Dict[str, Any]:
        eu = self._admin()
        caminho = self._escolher("abrir", "", "Excel do histórico de pacientes", "xlsx;xlsm;xls")
        if not caminho:
            return {"cancelado": True}
        relatorio = importador.importar(self._db(), Path(caminho), eu.login)
        return {"relatorio": relatorio.como_dict(), "arquivo": Path(caminho).name}

    @resposta
    def exportar_pacientes_excel(self) -> Dict[str, Any]:
        eu = self._admin()
        con = self._db()
        pasta = self._escolher("pasta", "", "Pasta para salvar o Excel de pacientes", "")
        if not pasta:
            return {"cancelado": True}
        df = pd.read_sql_query("SELECT * FROM paciente ORDER BY nome", con).drop(columns=["nome_norm", "mae_norm"])
        destino = Path(pasta) / f"Pacientes_{datetime.now():%Y%m%d_%H%M}.xlsx"
        df.to_excel(destino, index=False)
        auditoria.registrar(con, eu.login, "paciente", "todos", "exportar", depois={"total": len(df)})
        return {"arquivo": str(destino), "total": len(df)}

    @resposta
    def backup(self) -> Dict[str, Any]:
        eu = self._admin()
        con = self._db()
        pasta = self._escolher("pasta", "", "Pasta para salvar a cópia de segurança", "")
        if not pasta:
            return {"cancelado": True}
        destino = Path(pasta) / f"ficha_backup_{datetime.now():%Y%m%d_%H%M}.db"
        copia = sqlite3.connect(str(destino))
        try:
            con.backup(copia)
        finally:
            copia.close()
        auditoria.registrar(con, eu.login, "banco", "ficha", "backup", depois=destino.name)
        return {"arquivo": str(destino)}

    @resposta
    def auditoria(self, limite: int = 200) -> Dict[str, Any]:
        self._gestor()
        return {"eventos": auditoria.ultimos(self._db(), min(int(limite), 1000))}

    @resposta
    def painel(self) -> Dict[str, Any]:
        """Tela inicial: fichas por estado, comparação com o mês anterior, série dos últimos meses, mais usados e atividade."""
        eu = self._eu()
        con = self._db()
        competencia = configuracao.competencia_de_trabalho(con)
        try:
            nomes = catalogo.carregar(competencia).nomes()
        except catalogo.CatalogoIndisponivel:
            nomes = {}
        return painel.montar(con, eu, competencia, nomes)

    @resposta
    def resumo_master(self, competencia: str = "") -> Dict[str, Any]:
        """O que o master enxerga: o último resumo enviado da competência. O analista ainda vê a prévia do que enviaria agora."""
        eu = self._eu()
        con = self._db()
        enviadas = resumo_master.competencias_enviadas(con)
        trabalho = configuracao.competencia_de_trabalho(con)
        escolhida = "".join(c for c in (competencia or "") if c.isdigit())
        if len(escolhida) != 6:
            escolhida = (enviadas[0] if enviadas else trabalho) if eu.somente_totais else trabalho
        saida: Dict[str, Any] = {"competencia": escolhida, "enviado": resumo_master.ultimo(con, escolhida),
                                 "competencias": [{"competencia": c, "rotulo": painel.rotulo_do_mes(c)} for c in enviadas]}
        if not eu.somente_totais:
            try:
                nomes = catalogo.carregar(escolhida).nomes()
            except catalogo.CatalogoIndisponivel:
                nomes = {}
            saida["previa"] = resumo_master.montar(con, escolhida, nomes)
            saida["envios"] = resumo_master.envios(con)
        return saida

    @resposta
    def enviar_resumo_master(self, competencia: str = "") -> Dict[str, Any]:
        eu = self._gestor()
        con = self._db()
        escolhida = "".join(c for c in (competencia or "") if c.isdigit())
        if len(escolhida) != 6:
            escolhida = configuracao.competencia_de_trabalho(con)
        try:
            nomes = catalogo.carregar(escolhida).nomes()
        except catalogo.CatalogoIndisponivel:
            nomes = {}
        return {"resumo": resumo_master.enviar(con, eu, escolhida, nomes)}
