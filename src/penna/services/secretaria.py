"""Casos de uso do envio à Secretaria: acesso do setor, resumo agregado, envio com fila e status.

Sem Tk: a tela só chama estas funções (em segundo plano) e mostra o resultado. Nada de dado de
pessoa sai daqui: o que vai ao relé é o resumo agregado, cifrado com a chave do setor.
"""
from __future__ import annotations

import json
import logging
import os
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional, Tuple

from penna import __version__, paths
from penna.resumo import agregar, para_bytes
from penna.secretaria import Cabecalho, CredencialInvalida, CredencialSetor, PacoteInvalido, abrir, selar
from penna.secretaria import credencial as arquivo_credencial
from penna.secretaria.fila import FilaEnvio, ItemFila
from penna.secretaria.rele import ClienteRele, ErroRele

log = logging.getLogger("penna.secretaria")

Progresso = Callable[[str, str], None]

NOME_CREDENCIAL = "credencial.cred"

ESTADOS = {
    "enviada": "Recebida",
    "em_conferencia": "Em conferência",
    "fechada": "Fechada",
    "reaberta": "Reaberta para correção",
    "retificada": "Retificada, aguardando conferência",
}

_MENSAGENS = {
    "nao_autorizado": "A Secretaria não reconheceu esta credencial. Peça uma credencial nova ao master.",
    "proibido": "Esta credencial não tem permissão para essa operação.",
    "competencia_fechada": "A competência {cmpt} já foi fechada pela Secretaria. Peça ao master para reabri-la.",
    "relogio_fora": "A data e a hora deste computador estão incorretas. Acerte o relógio e tente de novo.",
    "arquivo_grande": "O resumo ficou grande demais para o envio.",
    "versao_antiga": "Existe na Secretaria um envio mais novo desta competência. Tente novamente.",
    "contrato_invalido": "Esta versão do programa não é compatível com a Secretaria. Atualize o programa.",
    "operacao_invalida": "Esta versão do programa não é compatível com a Secretaria. Atualize o programa.",
    "nao_publicado": "A Secretaria ainda não publicou o painel desta competência.",
    "competencia_nao_fechada": "A competência ainda não foi fechada pela Secretaria, então não há painel.",
    "inexistente": "A Secretaria não encontrou esta competência para o seu setor.",
    "sem_conexao": "Sem conexão com a Secretaria. Tente de novo quando houver internet.",
    "ocupado": "A Secretaria está ocupada com outra operação. Tente de novo em instantes.",
    "resposta_invalida": "A Secretaria respondeu algo inesperado. Tente de novo mais tarde.",
}
MENSAGEM_OFFLINE = (
    "Sem conexão com a Secretaria. O envio ficou guardado neste computador e será refeito "
    "assim que houver internet (use Status do envio ou envie de novo)."
)


class ErroEnvio(Exception):
    """Problema que o usuário precisa saber, já em linguagem de usuário."""


class AcessoNegado(ErroEnvio):
    """Senha incorreta ou credencial inválida."""


@dataclass(frozen=True)
class ResumoPronto:
    """Resumo agregado pronto para enviar, com os números para o usuário conferir antes."""

    cmpt: str
    conteudo: bytes
    apacs: int
    qtde: int
    linhas: int


@dataclass(frozen=True)
class ResultadoEnvio:
    enviado: bool
    cmpt: str
    ver: int
    recibo: Optional[Dict[str, Any]] = None
    pendentes: int = 0
    avisos: Tuple[str, ...] = ()


@dataclass(frozen=True)
class SituacaoSecretaria:
    online: bool
    competencias: List[Dict[str, Any]] = field(default_factory=list)
    reenviados: int = 0
    pendentes: int = 0
    avisos: Tuple[str, ...] = ()


# --- Armazenamento local -----------------------------------------------------

def pasta_local() -> Path:
    return paths.user_data_dir() / "secretaria"


def _pasta(pasta: Optional[Path]) -> Path:
    return Path(pasta) if pasta is not None else pasta_local()


def _fila(pasta: Optional[Path]) -> FilaEnvio:
    return FilaEnvio(_pasta(pasta) / "fila")


def caminho_credencial(pasta: Optional[Path] = None) -> Path:
    return _pasta(pasta) / NOME_CREDENCIAL


def setor_instalado(pasta: Optional[Path] = None) -> Optional[str]:
    """Setor da credencial já instalada neste computador (``None`` se não houver)."""
    try:
        return arquivo_credencial.setor_de(caminho_credencial(pasta).read_bytes())
    except (OSError, CredencialInvalida):
        return None


def instalar_credencial(origem: Path, pasta: Optional[Path] = None) -> str:
    """Copia o ``.cred`` entregue pelo master para a pasta do programa e devolve o setor."""
    try:
        dados = Path(origem).read_bytes()
        setor = arquivo_credencial.setor_de(dados)
    except OSError as erro:
        raise ErroEnvio(f"Não foi possível ler a credencial: {erro.strerror or erro}") from None
    except CredencialInvalida:
        raise ErroEnvio("Este arquivo não é uma credencial de setor do Penna.") from None
    destino = caminho_credencial(pasta)
    destino.parent.mkdir(parents=True, exist_ok=True)
    temporario = destino.with_name(destino.name + ".tmp")
    temporario.write_bytes(dados)
    os.replace(temporario, destino)
    return setor


def desbloquear(senha: str, pasta: Optional[Path] = None) -> CredencialSetor:
    try:
        dados = caminho_credencial(pasta).read_bytes()
    except OSError:
        raise ErroEnvio("Nenhuma credencial instalada neste computador.") from None
    try:
        return arquivo_credencial.abrir(dados, senha)
    except CredencialInvalida:
        raise AcessoNegado("Senha incorreta.") from None


def pendentes(pasta: Optional[Path] = None) -> int:
    return len(_fila(pasta).pendentes())


# --- Resumo ------------------------------------------------------------------

def preparar_resumo(df: Any, competencia: str, responsavel: str = "") -> ResumoPronto:
    """Agrega a planilha validada. Não lê nem guarda nenhum dado de pessoa."""
    if len(competencia) < 6 or not competencia[:6].isdigit():
        raise ErroEnvio("Não foi possível identificar a competência da planilha.")
    resumo = agregar(df.to_dict("records"), competencia, responsavel=responsavel, app=f"penna-conversor {__version__}")
    if not resumo["linhas"]:
        raise ErroEnvio("A planilha não tem procedimentos para resumir.")
    return ResumoPronto(
        cmpt=resumo["cmpt"], conteudo=para_bytes(resumo), apacs=resumo["totais"]["apacs"],
        qtde=resumo["totais"]["qtde"], linhas=len(resumo["linhas"]),
    )


# --- Envio -------------------------------------------------------------------

def _mensagem(erro: ErroRele, cmpt: str = "") -> str:
    modelo = _MENSAGENS.get(erro.codigo)
    return modelo.format(cmpt=f"{cmpt[:4]}/{cmpt[4:6]}" if cmpt else "") if modelo \
        else f"A Secretaria recusou o envio ({erro.codigo})."


def _versao_remota(competencias: List[Dict[str, Any]], cmpt: str) -> int:
    return max((int(c.get("ver") or 0) for c in competencias if c.get("cmpt") == cmpt), default=0)


def _realinhar(cred: CredencialSetor, cliente: ClienteRele, fila: FilaEnvio, item: ItemFila) -> ItemFila:
    """A Secretaria já tem versão igual ou maior: relê o pacote e o grava de novo com a próxima versão."""
    nova = max(_versao_remota(cliente.status(), item.cmpt), item.ver, fila.ultima_versao(item.cmpt)) + 1
    try:
        _, conteudo = abrir(cred.chave, fila.ler_pacote(item))
    except PacoteInvalido:
        raise ErroEnvio("Um envio guardado neste computador não pôde ser aberto com esta credencial.") from None
    pacote = selar(cred.chave, Cabecalho("resumo", cred.setor, item.cmpt, nova, cred.kid), conteudo)
    return fila.adicionar(cred.setor, item.cmpt, nova, pacote)


def _enviar_item(cred: CredencialSetor, cliente: ClienteRele, fila: FilaEnvio, item: ItemFila) -> Dict[str, Any]:
    """Envia um item da fila; remove-o ao receber o recibo. Levanta ErroRele em qualquer recusa."""
    for tentativa in (0, 1):
        try:
            recibo = cliente.enviar(item.cmpt, item.ver, fila.ler_pacote(item))
        except ErroRele as erro:
            if erro.codigo == "versao_antiga" and tentativa == 0:
                item = _realinhar(cred, cliente, fila, item)
                continue
            raise
        fila.remover(item)
        fila.registrar_recibo({"cmpt": item.cmpt, "ver": item.ver, "estado": recibo.get("estado", ""),
                               "recebido_em": recibo.get("recebido_em", ""), "sha256": recibo.get("sha256", "")})
        return {**recibo, "cmpt": item.cmpt, "ver": item.ver}
    raise ErroRele("versao_antiga")  # pragma: no cover  (o laço sempre retorna ou levanta antes)


def _descarregar_fila(
    cred: CredencialSetor, cliente: ClienteRele, fila: FilaEnvio, progresso: Progresso
) -> Tuple[int, List[str], bool]:
    """Tenta enviar tudo o que está na fila. Devolve (enviados, avisos, ainda_online)."""
    enviados, avisos = 0, []
    for item in fila.pendentes():
        progresso("Enviando pendências…", f"competência {item.cmpt[:4]}/{item.cmpt[4:6]}, versão {item.ver}")
        try:
            _enviar_item(cred, cliente, fila, item)
            enviados += 1
        except ErroRele as erro:
            if erro.transitorio:
                fila.registrar_falha(item, erro.codigo)
                return enviados, avisos, False
            fila.remover(item)  # recusa definitiva: o envio é refeito a partir da planilha
            avisos.append(f"Envio pendente de {item.cmpt[:4]}/{item.cmpt[4:6]} descartado: {_mensagem(erro, item.cmpt)}")
    return enviados, avisos, True


def _status_ou_none(cliente: ClienteRele) -> Optional[List[Dict[str, Any]]]:
    """Status na Secretaria; ``None`` se estiver sem conexão. Recusas definitivas viram ErroEnvio."""
    try:
        return cliente.status()
    except ErroRele as erro:
        if erro.transitorio:
            return None
        raise ErroEnvio(_mensagem(erro)) from erro


def enviar_resumo(
    cred: CredencialSetor,
    resumo: ResumoPronto,
    progresso: Progresso,
    *,
    pasta: Optional[Path] = None,
    cliente: Optional[ClienteRele] = None,
) -> ResultadoEnvio:
    """Cifra o resumo, guarda na fila e envia. Sem conexão, o pacote fica na fila (``enviado=False``)."""
    cliente = cliente or ClienteRele(cred.url, cred.token)
    fila = _fila(pasta)
    progresso("Conectando à Secretaria…", "")
    remotas = _status_ou_none(cliente)
    avisos: List[str] = []
    if remotas is not None:
        _, avisos, _ = _descarregar_fila(cred, cliente, fila, progresso)
    ver = max(fila.ultima_versao(resumo.cmpt), _versao_remota(remotas or [], resumo.cmpt)) + 1
    pacote = selar(cred.chave, Cabecalho("resumo", cred.setor, resumo.cmpt, ver, cred.kid), resumo.conteudo)
    item = fila.adicionar(cred.setor, resumo.cmpt, ver, pacote)
    if remotas is None:
        fila.registrar_falha(item, "sem_conexao")
        return ResultadoEnvio(False, resumo.cmpt, ver, None, len(fila.pendentes()), tuple(avisos))
    progresso("Enviando o resumo…", f"competência {resumo.cmpt[:4]}/{resumo.cmpt[4:6]}, versão {ver}")
    try:
        recibo = _enviar_item(cred, cliente, fila, item)
    except ErroRele as erro:
        if erro.transitorio:
            fila.registrar_falha(item, erro.codigo)
            return ResultadoEnvio(False, resumo.cmpt, ver, None, len(fila.pendentes()), tuple(avisos))
        fila.remover(item)
        raise ErroEnvio(_mensagem(erro, resumo.cmpt)) from erro
    return ResultadoEnvio(True, resumo.cmpt, recibo["ver"], recibo, len(fila.pendentes()), tuple(avisos))


def sincronizar(
    cred: CredencialSetor,
    progresso: Progresso,
    *,
    pasta: Optional[Path] = None,
    cliente: Optional[ClienteRele] = None,
) -> SituacaoSecretaria:
    """Reenvia as pendências e devolve o status das competências na Secretaria."""
    cliente = cliente or ClienteRele(cred.url, cred.token)
    fila = _fila(pasta)
    progresso("Conectando à Secretaria…", "")
    remotas = _status_ou_none(cliente)
    if remotas is None:
        return SituacaoSecretaria(False, [], 0, len(fila.pendentes()))
    reenviados, avisos, _ = _descarregar_fila(cred, cliente, fila, progresso)
    if reenviados:
        remotas = _status_ou_none(cliente) or remotas
    return SituacaoSecretaria(True, remotas, reenviados, len(fila.pendentes()), tuple(avisos))


# --- Painel publicado pela Secretaria ---------------------------------------------

def competencias_com_painel(cred: CredencialSetor, *, cliente: Optional[ClienteRele] = None) -> List[str]:
    """Competências fechadas e publicadas para o setor, da mais recente para a mais antiga."""
    cliente = cliente or ClienteRele(cred.url, cred.token)
    try:
        competencias = cliente.status()
    except ErroRele as erro:
        raise ErroEnvio(_mensagem(erro)) from erro
    return sorted((c["cmpt"] for c in competencias if c.get("estado") == "fechada" and c.get("publicado")), reverse=True)


def baixar_painel(cred: CredencialSetor, cmpt: str, *, cliente: Optional[ClienteRele] = None) -> Dict[str, Any]:
    """Baixa e decifra o painel da competência, conferindo que é deste setor e deste mês."""
    cliente = cliente or ClienteRele(cred.url, cred.token)
    try:
        pacote = cliente.painel(cmpt)
    except ErroRele as erro:
        raise ErroEnvio(_mensagem(erro, cmpt)) from erro
    try:
        cabecalho, conteudo = abrir(cred.chave, pacote)
    except PacoteInvalido:
        raise ErroEnvio(
            "Não foi possível abrir o painel: ele foi cifrado com outra chave ou foi alterado. "
            "Peça uma credencial nova à Secretaria."
        ) from None
    if (cabecalho.tipo, cabecalho.setor, cabecalho.cmpt) != ("painel", cred.setor, cmpt):
        raise ErroEnvio("O painel recebido não corresponde ao seu setor e mês. Ele foi descartado.")
    try:
        painel = json.loads(conteudo)
    except ValueError:
        raise ErroEnvio("O painel recebido não pôde ser lido.") from None
    if not isinstance(painel, dict) or painel.get("esquema") != 1 or not isinstance(painel.get("resumo"), dict):
        raise ErroEnvio("O painel tem um formato que esta versão do programa não conhece. Atualize o programa.")
    return painel
