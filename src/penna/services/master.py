"""Casos de uso do Penna Master: cofre e senhas dos masters, setores, conferência, fechamento e painéis.

Sem Tk. Toda comunicação com os setores passa pelo relé; o master só abre pacotes com as chaves do
próprio cofre. Erros previstos viram :class:`ErroMaster`, já em linguagem de usuário.
"""
from __future__ import annotations

import functools
import json
import logging
import os
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional, Tuple

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

from penna import paths
from penna.secretaria import (
    ANALISTA,
    FINAL,
    Cabecalho,
    Cofre,
    CofreErro,
    CofreInvalido,
    PacoteInvalido,
    SenhaFraca,
    abrir,
    hash_do_token,
    ler_cabecalho,
    novo_token,
    selar,
)
from penna.secretaria import credencial as arquivo_credencial
from penna.secretaria.pacote import RE_CMPT, RE_SETOR
from penna.secretaria.rele import ClienteRele, ErroRele
from penna.secretaria.senha import exigir_senha

from .secretaria import ESTADOS

log = logging.getLogger("penna.master")

Progresso = Callable[[str, str], None]

NOME_COFRE = "cofre.json"
MAX_SERIE = 12   # competências fechadas no histórico do painel
_MENSAGENS = {
    "nao_autorizado": "O relé não reconheceu o token deste master. Confira se o hash dele está no relé "
                      "(Codigo.gs, função iniciar) ou peça a outro master para cadastrá-lo.",
    "proibido": "Este token não tem permissão de master.",
    "estado_invalido": "Essa mudança de situação não é permitida agora (só se fecha depois de colocar em conferência).",
    "competencia_nao_fechada": "A competência precisa estar fechada para publicar o painel.",
    "inexistente": "O relé não encontrou esse item (setor, competência ou token).",
    "ja_existe": "O relé já conhece esse token.",
    "sem_conexao": "Sem conexão com o rele. Verifique a internet e a URL configurada.",
    "resposta_invalida": "O relé respondeu algo inesperado. Confira se a implantação permite acesso a "
                         "\"qualquer pessoa\" e se a URL termina em /exec.",
    "ocupado": "O relé está ocupado com outra operação. Tente de novo em instantes.",
    "relogio_fora": "A data e a hora deste computador estão incorretas. Acerte o relógio e tente de novo.",
    "contrato_invalido": "Esta versão do programa não é compatível com o relé publicado. Atualize um dos dois.",
    "operacao_invalida": "Esta versão do programa não é compatível com o relé publicado. Atualize um dos dois.",
    "nao_publicado": "O analista ainda não publicou esta competência.",
    "parametro_invalido": "O relé recusou os dados enviados. Atualize o programa e o relé (versão do contrato).",
}


class ErroMaster(Exception):
    """Problema que o usuário precisa saber, já em linguagem de usuário."""


class AcessoNegadoMaster(ErroMaster):
    """Senha incorreta."""


def _mensagem(erro: ErroRele) -> str:
    return _MENSAGENS.get(erro.codigo) or f"O relé recusou a operação ({erro.codigo})."


def traduz_erros_do_rele(funcao: Callable[..., Any]) -> Callable[..., Any]:
    """Falhas do relé viram ErroMaster com texto de usuário (o original fica encadeado)."""

    @functools.wraps(funcao)
    def interna(*args: Any, **kwargs: Any) -> Any:
        try:
            return funcao(*args, **kwargs)
        except ErroRele as erro:
            raise ErroMaster(_mensagem(erro)) from erro

    return interna


def _exigir_analista(sessao: "SessaoMaster") -> None:
    if not sessao.analista:
        raise ErroMaster("Esta ação é só do master analista.")


def _competencia(cmpt: str) -> str:
    return f"{cmpt[:4]}/{cmpt[4:6]}"


# --- Cofre -------------------------------------------------------------------

@dataclass
class SessaoMaster:
    """Cofre aberto e o arquivo onde ele é gravado."""

    cofre: Cofre
    caminho: Path

    @property
    def nome(self) -> str:
        return self.cofre.aberto_por

    @property
    def papel(self) -> str:
        return self.cofre.papel

    @property
    def analista(self) -> bool:
        return self.cofre.papel == ANALISTA

    def salvar(self) -> None:
        self.caminho.parent.mkdir(parents=True, exist_ok=True)
        temporario = self.caminho.with_name(self.caminho.name + ".tmp")
        temporario.write_bytes(self.cofre.serializar())
        os.replace(temporario, self.caminho)


def pasta_master() -> Path:
    return paths.user_data_dir() / "master"


def caminho_cofre(pasta: Optional[Path] = None) -> Path:
    return (Path(pasta) if pasta is not None else pasta_master()) / NOME_COFRE


def cofre_existe(pasta: Optional[Path] = None) -> bool:
    return caminho_cofre(pasta).is_file()


def criar_cofre(
    nome: str, senha: str, *, url: str = "", pasta: Optional[Path] = None, custo: Optional[Dict[str, int]] = None
) -> Tuple[SessaoMaster, str]:
    """Primeiro acesso: cria o cofre com este master e devolve (sessão, hash do token para cadastrar no rele)."""
    caminho = caminho_cofre(pasta)
    if caminho.exists():
        raise ErroMaster("Já existe um cofre neste computador. Entre com a senha de um master.")
    nome = nome.strip()
    if not nome:
        raise ErroMaster("Informe o nome do master.")
    if url:
        _validar_url(url)
    token = novo_token()
    try:
        cofre = Cofre.criar(nome, senha, url, token, custo=custo)
    except SenhaFraca as erro:
        raise ErroMaster(str(erro)) from None
    sessao = SessaoMaster(cofre, caminho)
    sessao.salvar()
    return sessao, hash_do_token(token)


def abrir_cofre(senha: str, pasta: Optional[Path] = None) -> SessaoMaster:
    caminho = caminho_cofre(pasta)
    try:
        dados = caminho.read_bytes()
    except OSError:
        raise ErroMaster("Nenhum cofre encontrado neste computador.") from None
    try:
        return SessaoMaster(Cofre.abrir(dados, senha), caminho)
    except CofreInvalido:
        raise AcessoNegadoMaster("Senha incorreta.") from None


def copiar_cofre(sessao: SessaoMaster, destino: Path) -> Path:
    """Cópia do cofre (já cifrado) para um pendrive ou pasta segura; sem ela, perder o computador é perder as chaves."""
    destino = Path(destino)
    try:
        destino.parent.mkdir(parents=True, exist_ok=True)
        temporario = destino.with_name(destino.name + ".tmp")
        temporario.write_bytes(sessao.cofre.serializar())
        os.replace(temporario, destino)
    except OSError as erro:
        raise ErroMaster(f"Não foi possível gravar o backup ({erro.strerror or erro}).") from None
    return destino


def restaurar_cofre(origem: Path, senha: str, pasta: Optional[Path] = None) -> SessaoMaster:
    """Instala neste computador um cofre salvo antes (a senha é de um dos masters dele). Não sobrescreve um cofre existente."""
    caminho = caminho_cofre(pasta)
    if caminho.exists():
        raise ErroMaster("Já existe um cofre neste computador. Entre com a senha de um master.")
    try:
        dados = Path(origem).read_bytes()
    except OSError as erro:
        raise ErroMaster(f"Não foi possível ler o backup ({erro.strerror or erro}).") from None
    try:
        cofre = Cofre.abrir(dados, senha)
    except CofreInvalido:
        raise AcessoNegadoMaster("Senha incorreta, ou o arquivo não é um cofre do Penna.") from None
    sessao = SessaoMaster(cofre, caminho)
    sessao.salvar()
    return sessao


def hash_do_master(sessao: SessaoMaster) -> str:
    """Hash do token do master logado: é o que se cadastra no relé (HASH_MASTER_INICIAL)."""
    return hash_do_token(sessao.cofre.token_de(sessao.nome))


def _validar_url(url: str) -> None:
    try:
        ClienteRele(url, "x" * 30)
    except ValueError:
        raise ErroMaster("A URL do relé deve começar com https:// (a que termina em /exec).") from None


def configurar_url(sessao: SessaoMaster, url: str) -> None:
    url = url.strip()
    _validar_url(url)
    sessao.cofre.definir_url(url)
    sessao.salvar()


def _cliente(sessao: SessaoMaster, cliente: Optional[ClienteRele]) -> ClienteRele:
    if cliente is not None:
        return cliente
    if not sessao.cofre.url:
        raise ErroMaster("Configure a URL do relé antes (botão Relé).")
    return ClienteRele(sessao.cofre.url, sessao.cofre.token_de(sessao.nome))


@traduz_erros_do_rele
def testar_rele(sessao: SessaoMaster, *, cliente: Optional[ClienteRele] = None) -> str:
    """Confere URL e token do master no relé; devolve uma frase para mostrar ao usuário."""
    resposta = _cliente(sessao, cliente).ping()
    if resposta.get("perfil") != ("master" if sessao.analista else "final"):
        raise ErroMaster("O relé respondeu, mas este token não é do tipo de master esperado.")
    return "Relé respondeu e reconheceu este master."


# --- Masters -----------------------------------------------------------------

@traduz_erros_do_rele
def novo_master(
    sessao: SessaoMaster, nome: str, senha: str, *, papel: str = ANALISTA, cliente: Optional[ClienteRele] = None,
    custo: Optional[Dict[str, int]] = None,
) -> None:
    """Cadastra outro master (analista ou final): token novo no relé, senha própria no cofre."""
    _exigir_analista(sessao)
    if papel not in (ANALISTA, FINAL):
        raise ErroMaster("Papel desconhecido.")
    nome = nome.strip()
    if not nome:
        raise ErroMaster("Informe o nome do master.")
    if nome in sessao.cofre.masters:
        raise ErroMaster(f"Já existe um master chamado {nome}.")
    _validar_senha(senha)  # valida antes de tocar no relé
    token = novo_token()
    _cliente(sessao, cliente).cadastrar(hash_do_token(token), "master" if papel == ANALISTA else "final", nome=nome)
    sessao.cofre.adicionar_master(nome, senha, token, papel=papel, custo=custo)
    sessao.salvar()


@traduz_erros_do_rele
def remover_master(sessao: SessaoMaster, nome: str, *, cliente: Optional[ClienteRele] = None) -> None:
    """Tira o master do cofre e revoga o token dele no relé (cópias antigas do cofre perdem o acesso ao rele)."""
    _exigir_analista(sessao)
    if nome == sessao.nome:
        raise ErroMaster("Você não pode remover o master com o qual entrou.")
    if nome not in sessao.cofre.masters:
        raise ErroMaster(f"Não existe um master chamado {nome}.")
    try:
        _cliente(sessao, cliente).revogar(hash_do_token(sessao.cofre.token_de(nome)))
    except ErroRele as erro:
        if erro.codigo != "inexistente":  # token que o relé nem conhece: segue com a remoção
            raise
    sessao.cofre.remover_master(nome)
    sessao.salvar()


def trocar_senha_master(
    sessao: SessaoMaster, nome: str, senha_nova: str, *, custo: Optional[Dict[str, int]] = None
) -> None:
    try:
        sessao.cofre.trocar_senha(nome, senha_nova, custo=custo)
    except (SenhaFraca, CofreErro) as erro:
        raise ErroMaster(str(erro)) from None
    sessao.salvar()


# --- Setores -----------------------------------------------------------------

def _gravar_credencial(destino: Path, dados: bytes) -> None:
    destino.parent.mkdir(parents=True, exist_ok=True)
    temporario = destino.with_name(destino.name + ".tmp")
    temporario.write_bytes(dados)
    os.replace(temporario, destino)


def _validar_setor(setor: str) -> str:
    setor = setor.strip().upper()
    if not RE_SETOR.match(setor):
        raise ErroMaster("O código do setor deve ter de 2 a 30 caracteres: letras sem acento, números e _ (ex.: FATURAMENTO).")
    return setor


def _validar_senha(senha: str) -> None:
    try:
        exigir_senha(senha)
    except SenhaFraca as erro:
        raise ErroMaster(str(erro)) from None


def _emitir_credencial(
    sessao: SessaoMaster, setor: str, token: str, senha: str, destino: Path, custo: Optional[Dict[str, int]]
) -> Path:
    cred = sessao.cofre.credencial_do_setor(setor, token)
    dados = arquivo_credencial.criar(cred, senha, custo=custo)
    sessao.salvar()  # o cofre é o que não pode se perder; a credencial se refaz a qualquer momento
    try:
        _gravar_credencial(Path(destino), dados)
    except OSError as erro:
        raise ErroMaster(
            f"O setor foi cadastrado, mas a credencial não pôde ser gravada ({erro.strerror or erro}). "
            "Use Nova credencial para gerá-la de novo."
        ) from None
    return Path(destino)


@traduz_erros_do_rele
def cadastrar_setor(
    sessao: SessaoMaster, setor: str, senha: str, destino: Path, *, cliente: Optional[ClienteRele] = None,
    custo: Optional[Dict[str, int]] = None,
) -> Path:
    """Cadastra o setor no relé e no cofre e grava o ``.cred`` (entregue ao setor junto com a senha)."""
    _exigir_analista(sessao)
    setor = _validar_setor(setor)
    if setor in sessao.cofre.setores():
        raise ErroMaster(f"O setor {setor} já está cadastrado. Use Nova credencial para trocar a senha dele.")
    _validar_senha(senha)
    rele = _cliente(sessao, cliente)
    token = novo_token()
    rele.cadastrar(hash_do_token(token), "setor", setor=setor, nome=setor)
    sessao.cofre.cadastrar_setor(setor)
    sessao.cofre.definir_hash_do_setor(setor, hash_do_token(token))
    return _emitir_credencial(sessao, setor, token, senha, destino, custo)


@traduz_erros_do_rele
def nova_credencial(
    sessao: SessaoMaster, setor: str, senha: str, destino: Path, *, girar_chave: bool = False,
    cliente: Optional[ClienteRele] = None, custo: Optional[Dict[str, int]] = None,
) -> Path:
    """Nova senha e novo token para um setor já cadastrado; ``girar_chave`` também troca a chave de cifragem.

    O token antigo é revogado só depois de o novo estar cadastrado, para o setor não ficar sem acesso no meio.
    """
    _exigir_analista(sessao)
    if setor not in sessao.cofre.setores():
        raise ErroMaster(f"O setor {setor} não está cadastrado.")
    _validar_senha(senha)
    rele = _cliente(sessao, cliente)
    antigo = sessao.cofre.hash_do_setor(setor)
    token = novo_token()
    rele.cadastrar(hash_do_token(token), "setor", setor=setor, nome=setor)
    if antigo:
        try:
            rele.revogar(antigo)
        except ErroRele as erro:
            if erro.codigo != "inexistente":
                raise
    if girar_chave:
        sessao.cofre.rotacionar(setor)
    sessao.cofre.definir_hash_do_setor(setor, hash_do_token(token))
    return _emitir_credencial(sessao, setor, token, senha, destino, custo)


# --- Competências ------------------------------------------------------------

@dataclass(frozen=True)
class Entrada:
    setor: str
    cmpt: str
    estado: str
    ver: int
    recebido_em: str
    publicado: bool

    @property
    def situacao(self) -> str:
        return ESTADOS.get(self.estado, self.estado)


def _entrada_plausivel(item: Any) -> bool:
    """Defesa em profundidade: setor e mês viram nomes de arquivo (cache) e parâmetros; nada fora do formato passa."""
    return (
        isinstance(item, dict) and isinstance(item.get("setor"), str) and bool(RE_SETOR.match(item["setor"]))
        and isinstance(item.get("cmpt"), str) and bool(RE_CMPT.match(item["cmpt"]))
        and isinstance(item.get("estado"), str) and str(item.get("ver") or 0).isdigit()
    )


@traduz_erros_do_rele
def listar_entradas(sessao: SessaoMaster, *, cliente: Optional[ClienteRele] = None) -> List[Entrada]:
    """Tudo o que os setores enviaram, da competência mais recente para a mais antiga."""
    _exigir_analista(sessao)
    itens = []
    for c in _cliente(sessao, cliente).listar():
        if not _entrada_plausivel(c):
            log.warning("entrada ignorada: o rele devolveu um item fora do contrato")
            continue
        itens.append(Entrada(c["setor"], c["cmpt"], str(c["estado"]), int(c.get("ver") or 0), str(c.get("recebido_em", "")),
                             bool(c.get("publicado"))))
    por_setor = sorted(itens, key=lambda e: e.setor)
    return sorted(por_setor, key=lambda e: e.cmpt, reverse=True)  # estável: o setor segue em ordem alfabética


@dataclass(frozen=True)
class Conferencia:
    setor: str
    cmpt: str
    ver: int
    totais: Dict[str, int]
    linhas: List[Dict[str, Any]]
    problemas: Tuple[str, ...]
    gerado_em: str = ""
    responsavel: str = ""


def _abrir_resumo(
    sessao: SessaoMaster, setor: str, cmpt: str, ver: Optional[int], cliente: ClienteRele
) -> Tuple[Cabecalho, Dict[str, Any], int]:
    """Baixa o pacote, decifra com a chave certa do cofre e confere que ele é mesmo do setor e do mês pedidos."""
    baixado = cliente.baixar(setor, cmpt, ver)
    pacote = baixado["dados"]
    try:
        lido = ler_cabecalho(pacote)
        chave = sessao.cofre.chave_do_setor(setor, lido.kid)
        cabecalho, conteudo = abrir(chave, pacote)
    except PacoteInvalido:
        raise ErroMaster(
            f"O pacote de {setor} {_competencia(cmpt)} não pôde ser aberto: foi adulterado ou cifrado com outra chave."
        ) from None
    except CofreErro:
        raise ErroMaster(f"O cofre não tem a chave que {setor} usou para cifrar este pacote.") from None
    if (cabecalho.tipo, cabecalho.setor, cabecalho.cmpt, cabecalho.ver) != ("resumo", setor, cmpt, baixado["ver"]):
        raise ErroMaster("O pacote recebido não corresponde ao setor, mês e versão registrados no rele. Ele foi descartado.")
    try:
        resumo = json.loads(conteudo)
    except ValueError:
        raise ErroMaster("O conteúdo do pacote não pôde ser lido.") from None
    if not isinstance(resumo, dict) or resumo.get("esquema") != 1 or not isinstance(resumo.get("linhas"), list):
        raise ErroMaster("O pacote tem um formato que esta versão do programa não conhece.")
    return cabecalho, resumo, baixado["ver"]


def _problemas(resumo: Dict[str, Any], cmpt: str) -> Tuple[str, ...]:
    achados: List[str] = []
    totais = resumo.get("totais") or {}
    soma = sum(int(linha.get("qtde") or 0) for linha in resumo["linhas"])
    if soma != int(totais.get("qtde") or 0):
        achados.append(f"A soma das quantidades das linhas ({soma}) difere do total informado ({totais.get('qtde')}).")
    if resumo.get("cmpt") != cmpt:
        achados.append(f"O resumo declara a competência {resumo.get('cmpt')}, diferente da registrada ({cmpt}).")
    if not resumo["linhas"]:
        achados.append("O resumo não tem nenhuma linha de procedimento.")
    return tuple(achados)


@traduz_erros_do_rele
def conferir(
    sessao: SessaoMaster, setor: str, cmpt: str, *, ver: Optional[int] = None, cliente: Optional[ClienteRele] = None
) -> Conferencia:
    """Abre o resumo mais recente (ou a ``ver`` pedida) e devolve os números para conferência."""
    _exigir_analista(sessao)
    cabecalho, resumo, numero = _abrir_resumo(sessao, setor, cmpt, ver, _cliente(sessao, cliente))
    return Conferencia(
        setor=setor, cmpt=cmpt, ver=numero, totais=dict(resumo.get("totais") or {}), linhas=resumo["linhas"],
        problemas=_problemas(resumo, cmpt), gerado_em=str(resumo.get("gerado_em", "")),
        responsavel=str(resumo.get("responsavel", "")),
    )


@traduz_erros_do_rele
def colocar_em_conferencia(sessao: SessaoMaster, setor: str, cmpt: str, *, cliente: Optional[ClienteRele] = None) -> None:
    _exigir_analista(sessao)
    _cliente(sessao, cliente).definir_estado(setor, cmpt, "em_conferencia")


@traduz_erros_do_rele
def reabrir(sessao: SessaoMaster, setor: str, cmpt: str, *, cliente: Optional[ClienteRele] = None) -> None:
    """Libera o setor para corrigir e reenviar a competência. O consolidado do final também é retirado."""
    _exigir_analista(sessao)
    _cliente(sessao, cliente).definir_estado(setor, cmpt, "reaberta")


def _serie(sessao: SessaoMaster, setor: str, cmpt: str, cliente: ClienteRele) -> List[Dict[str, Any]]:
    """Totais mensais das competências já fechadas do setor (até ``cmpt``), para o gráfico do painel."""
    fechadas = sorted(
        (c for c in cliente.listar() if c["setor"] == setor and c["estado"] == "fechada" and c["cmpt"] <= cmpt),
        key=lambda c: c["cmpt"],
    )[-MAX_SERIE:]
    serie = []
    for item in fechadas:
        try:
            _, resumo, _ = _abrir_resumo(sessao, setor, item["cmpt"], None, cliente)
        except ErroMaster:
            log.warning("competencia %s de %s ficou fora da serie do painel", item["cmpt"], setor)
            continue
        totais = resumo.get("totais") or {}
        serie.append({"cmpt": item["cmpt"], "apacs": int(totais.get("apacs") or 0), "qtde": int(totais.get("qtde") or 0)})
    return serie


def _json(conteudo: Dict[str, Any]) -> bytes:
    return json.dumps(conteudo, ensure_ascii=False, separators=(",", ":")).encode("utf-8")


@traduz_erros_do_rele
def publicar_painel(
    sessao: SessaoMaster, setor: str, cmpt: str, progresso: Progresso, *, cliente: Optional[ClienteRele] = None,
    agora: Optional[datetime] = None,
) -> Dict[str, Any]:
    """Publica o resumo fechado e a série histórica para o setor (chave dele) e para o master final (chave do final)."""
    _exigir_analista(sessao)
    rele = _cliente(sessao, cliente)
    progresso("Preparando o painel…", f"{setor} {_competencia(cmpt)}")
    _, resumo, ver = _abrir_resumo(sessao, setor, cmpt, None, rele)
    progresso("Reunindo o histórico…", "competências já fechadas do setor")
    conteudo = {
        "esquema": 1, "tipo": "painel", "setor": setor, "cmpt": cmpt, "ver": ver,
        "publicado_em": (agora or datetime.now().astimezone()).isoformat(timespec="seconds"),
        "resumo": resumo, "serie": _serie(sessao, setor, cmpt, rele),
    }
    pacote = selar(
        sessao.cofre.chave_do_setor(setor), Cabecalho("painel", setor, cmpt, ver, sessao.cofre.kid_atual(setor)), _json(conteudo)
    )
    consolidado = selar(
        sessao.cofre.chave_final(), Cabecalho("consolidado", setor, cmpt, ver, 1),
        _json({**conteudo, "tipo": "consolidado", "publicado_por": sessao.nome}),
    )
    progresso("Publicando para o setor e para o master final…", f"{setor} {_competencia(cmpt)}")
    return rele.publicar(setor, cmpt, pacote, consolidado)


@traduz_erros_do_rele
def fechar_e_publicar(
    sessao: SessaoMaster, setor: str, cmpt: str, progresso: Progresso, *, cliente: Optional[ClienteRele] = None,
    agora: Optional[datetime] = None,
) -> Dict[str, Any]:
    """Fecha a competência (passando pela conferência, se preciso) e publica para o setor e para o master final."""
    _exigir_analista(sessao)
    rele = _cliente(sessao, cliente)
    atual = next((c for c in rele.listar(cmpt) if c["setor"] == setor), None)
    if atual is None:
        raise ErroMaster(f"{setor} não enviou a competência {_competencia(cmpt)}.")
    if atual["estado"] == "reaberta":
        raise ErroMaster("Esta competência foi reaberta e ainda aguarda o novo envio do setor.")
    if atual["estado"] in ("enviada", "retificada"):
        progresso("Colocando em conferência…", f"{setor} {_competencia(cmpt)}")
        rele.definir_estado(setor, cmpt, "em_conferencia")
    if atual["estado"] != "fechada":
        progresso("Fechando a competência…", f"{setor} {_competencia(cmpt)}")
        rele.definir_estado(setor, cmpt, "fechada")
    return publicar_painel(sessao, setor, cmpt, progresso, cliente=rele, agora=agora)


# --- Dados do painel geral ----------------------------------------------------

MAX_MESES_NO_PAINEL = 12


@dataclass(frozen=True)
class DadosGerais:
    """Tudo o que o painel geral precisa: resumos decifrados por (setor, competência) e o que ficou de fora."""

    entradas: List[Entrada]
    resumos: Dict[Tuple[str, str], Dict[str, Any]]
    setores: List[str]
    avisos: List[str]


def _caminho_cache(sessao: SessaoMaster, setor: str, cmpt: str, ver: Any) -> Path:
    return sessao.caminho.parent / "cache" / f"{setor}_{cmpt}_v{ver}.bin"


def _aad_cache(setor: str, cmpt: str, ver: Any) -> bytes:
    return f"{setor}|{cmpt}|{ver}".encode("utf-8")


def _ler_cache(sessao: SessaoMaster, setor: str, cmpt: str, ver: Any) -> Optional[Dict[str, Any]]:
    """Resumo já decifrado antes. Cada versão de um envio é imutável, então setor+mês+versão identificam o conteúdo."""
    try:
        bruto = _caminho_cache(sessao, setor, cmpt, ver).read_bytes()
        claro = AESGCM(sessao.cofre.chave_derivada("cache-resumos")).decrypt(bruto[:12], bruto[12:], _aad_cache(setor, cmpt, ver))
        resumo = json.loads(claro)
    except (OSError, ValueError, InvalidTag):
        return None
    return resumo if isinstance(resumo, dict) else None


def _gravar_cache(sessao: SessaoMaster, setor: str, cmpt: str, ver: Any, resumo: Dict[str, Any]) -> None:
    """Cifra com uma chave derivada do cofre: sem a senha de um master, o cache é ilegível."""
    caminho = _caminho_cache(sessao, setor, cmpt, ver)
    nonce = os.urandom(12)
    claro = json.dumps(resumo, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    cifrado = AESGCM(sessao.cofre.chave_derivada("cache-resumos")).encrypt(nonce, claro, _aad_cache(setor, cmpt, ver))
    try:
        caminho.parent.mkdir(parents=True, exist_ok=True)
        temporario = caminho.with_name(caminho.name + ".tmp")
        temporario.write_bytes(nonce + cifrado)
        os.replace(temporario, caminho)
    except OSError:
        log.warning("nao foi possivel gravar o cache de %s %s", setor, cmpt)  # só deixa de acelerar a próxima leitura


@traduz_erros_do_rele
def dados_gerais(
    sessao: SessaoMaster, progresso: Progresso, *, cliente: Optional[ClienteRele] = None,
    meses: int = MAX_MESES_NO_PAINEL,
) -> DadosGerais:
    """Lê (com cache cifrado) o resumo mais recente de cada setor nos últimos ``meses`` meses."""
    _exigir_analista(sessao)
    rele = _cliente(sessao, cliente)
    progresso("Consultando o relé…", "envios dos setores")
    entradas = listar_entradas(sessao, cliente=rele)
    janela = set(sorted({e.cmpt for e in entradas}, reverse=True)[:meses])
    escolhidas = [e for e in entradas if e.cmpt in janela]
    resumos: Dict[Tuple[str, str], Dict[str, Any]] = {}
    falhas: List[str] = []
    for i, e in enumerate(escolhidas, 1):
        progresso("Lendo os resumos…", f"{i} de {len(escolhidas)} · {e.setor} {_competencia(e.cmpt)}")
        resumo = _ler_cache(sessao, e.setor, e.cmpt, e.ver)
        if resumo is None:
            try:
                _, resumo, _ = _abrir_resumo(sessao, e.setor, e.cmpt, e.ver, rele)
            except ErroMaster as erro:
                falhas.append(f"{e.setor} {_competencia(e.cmpt)} ficou de fora: {erro}")
                continue
            _gravar_cache(sessao, e.setor, e.cmpt, e.ver, resumo)
        resumos[(e.setor, e.cmpt)] = resumo
    abertos = sum(1 for e in escolhidas if (e.setor, e.cmpt) in resumos and e.estado != "fechada")
    avisos = ([f"{abertos} envio(s) ainda não fechado(s) entram nos totais."] if abertos else []) + falhas[:5]
    return DadosGerais(entradas, resumos, sessao.cofre.setores(), avisos)


# --- Master final: só recebe o consolidado publicado -------------------------------

def exportar_cofre_final(sessao: SessaoMaster, destino: Path) -> Path:
    """Grava o cofre dos masters finais (sem as chaves dos setores) para entregar a eles, em pendrive ou pasta segura."""
    _exigir_analista(sessao)
    try:
        dados = sessao.cofre.exportar_final()
    except CofreErro as erro:
        raise ErroMaster(str(erro).capitalize() + ".") from None
    destino = Path(destino)
    try:
        destino.parent.mkdir(parents=True, exist_ok=True)
        temporario = destino.with_name(destino.name + ".tmp")
        temporario.write_bytes(dados)
        os.replace(temporario, destino)
    except OSError as erro:
        raise ErroMaster(f"Não foi possível gravar o cofre do master final ({erro.strerror or erro}).") from None
    return destino


def _publicado_plausivel(item: Any) -> bool:
    return (
        isinstance(item, dict) and isinstance(item.get("setor"), str) and bool(RE_SETOR.match(item["setor"]))
        and isinstance(item.get("cmpt"), str) and bool(RE_CMPT.match(item["cmpt"])) and isinstance(item.get("sha256"), str)
    )


def _abrir_consolidado(sessao: SessaoMaster, setor: str, cmpt: str, cliente: ClienteRele) -> Dict[str, Any]:
    baixado = cliente.baixar_final(setor, cmpt)
    try:
        cabecalho, conteudo = abrir(sessao.cofre.chave_final(), baixado["dados"])
    except PacoteInvalido:
        raise ErroMaster(f"O consolidado de {setor} {_competencia(cmpt)} não pôde ser aberto: foi adulterado ou é de outro cofre.") from None
    if (cabecalho.tipo, cabecalho.setor, cabecalho.cmpt) != ("consolidado", setor, cmpt):
        raise ErroMaster("O consolidado recebido não corresponde ao setor e mês pedidos. Ele foi descartado.")
    try:
        painel = json.loads(conteudo)
    except ValueError:
        raise ErroMaster("O conteúdo do consolidado não pôde ser lido.") from None
    resumo = painel.get("resumo") if isinstance(painel, dict) else None
    if not isinstance(resumo, dict) or resumo.get("esquema") != 1 or not isinstance(resumo.get("linhas"), list):
        raise ErroMaster("O consolidado tem um formato que esta versão do programa não conhece.")
    return resumo


@traduz_erros_do_rele
def dados_do_final(
    sessao: SessaoMaster, progresso: Progresso, *, cliente: Optional[ClienteRele] = None, meses: int = MAX_MESES_NO_PAINEL,
) -> DadosGerais:
    """O que o master final vê: o consolidado que o analista publicou, por setor e competência (nada além disso)."""
    rele = _cliente(sessao, cliente)
    progresso("Consultando o relé…", "competências publicadas")
    publicados = [p for p in rele.listar_final() if _publicado_plausivel(p)]
    janela = set(sorted({p["cmpt"] for p in publicados}, reverse=True)[:meses])
    escolhidos = sorted((p for p in publicados if p["cmpt"] in janela), key=lambda p: (p["cmpt"], p["setor"]), reverse=True)
    resumos: Dict[Tuple[str, str], Dict[str, Any]] = {}
    entradas: List[Entrada] = []
    falhas: List[str] = []
    for i, p in enumerate(escolhidos, 1):
        setor, cmpt, marca = p["setor"], p["cmpt"], "f" + p["sha256"][:12]
        progresso("Lendo o consolidado…", f"{i} de {len(escolhidos)} · {setor} {_competencia(cmpt)}")
        resumo = _ler_cache(sessao, setor, cmpt, marca)
        if resumo is None:
            try:
                resumo = _abrir_consolidado(sessao, setor, cmpt, rele)
            except ErroMaster as erro:
                falhas.append(f"{setor} {_competencia(cmpt)} ficou de fora: {erro}")
                continue
            _gravar_cache(sessao, setor, cmpt, marca, resumo)
        resumos[(setor, cmpt)] = resumo
        entradas.append(Entrada(setor, cmpt, "fechada", int(p.get("ver") or 0), str(p.get("publicado_em", "")), True))
    setores = sorted({e.setor for e in entradas})
    return DadosGerais(entradas, resumos, setores, falhas[:5])
