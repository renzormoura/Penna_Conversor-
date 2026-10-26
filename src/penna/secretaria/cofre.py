"""Cofre dos masters: chaves de todos os setores e tokens, aberto pela senha de CADA master.

Há dois papéis, com chaves diferentes:

* **analista** confere, fecha e publica. Abre o conteúdo completo (chaves dos setores, tokens) e também a
  chave do final.
* **final** só recebe o consolidado que o analista publica. Não tem a chave dos setores: o que ele abre
  é uma seção separada (URL do relé e os tokens dos finais), cifrada com a "chave do final".

Uma chave-mestra aleatória cifra o conteúdo do analista; a chave do final fica dentro dele (e na seção
dos finais). Cada master tem um "espaço" (slot) com a chave do seu papel embrulhada pela própria senha.
Assim, vários masters abrem o mesmo cofre com senhas diferentes, e adicionar, remover ou trocar a senha
de um não muda a dos outros.

O arquivo de um final (:meth:`Cofre.exportar_final`) leva só a seção dos finais e os espaços deles: nem o
conteúdo do analista vai junto.

Limite assumido: remover um master do arquivo não anula cópias antigas do cofre que ele já tenha. Para
isso existem :meth:`Cofre.rotacionar_todos` (novas chaves de setor) e a revogação do token no relé.
"""
from __future__ import annotations

import json
import os
from typing import Any, Dict, List, Optional

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.hkdf import HKDF

from . import senha as _senha
from .credencial import CredencialSetor
from .pacote import RE_SETOR
from .segredos import nova_chave

VERSAO = 2          # formato do arquivo; a versão 1 (só analistas, sem seção do final) ainda abre
_AAD_V = 1          # versão usada nos dados autenticados: não muda, para não invalidar espaços já gravados
ANALISTA, FINAL = "analista", "final"
PAPEIS = (ANALISTA, FINAL)


class CofreInvalido(ValueError):
    """Senha incorreta, arquivo adulterado ou de formato desconhecido (mesma mensagem, de propósito)."""


class CofreErro(ValueError):
    """Operação recusada pelo estado do cofre (master repetido, setor inexistente, etc.)."""


def _aad(*partes: Any) -> bytes:
    return json.dumps(partes, separators=(",", ":"), ensure_ascii=False).encode("utf-8")


def _aad_slot(nome: str, papel: str) -> bytes:
    # o espaço do analista mantém o formato da versão 1; o do final inclui o papel
    return _aad(_AAD_V, "slot", nome) if papel == ANALISTA else _aad(_AAD_V, "slot", nome, papel)


class Cofre:
    def __init__(
        self, conteudo: Optional[Dict[str, Any]], final: Dict[str, Any], chave_mestra: Optional[bytes],
        chave_final: bytes, slots: List[Dict[str, Any]], aberto_por: str, papel: str,
    ):
        self._conteudo = conteudo          # só o analista o tem
        self._final = final                # url e tokens dos finais
        self._mk = chave_mestra
        self._fk = chave_final
        self._slots = slots
        self.aberto_por = aberto_por
        self.papel = papel
        if conteudo is not None:
            conteudo.setdefault("hashes", {})  # hash do token vigente de cada setor (para revogar depois)
        final.setdefault("tokens", {})
        final.setdefault("url", "")

    # --- criação e abertura --------------------------------------------------

    @classmethod
    def criar(cls, nome: str, senha: str, url: str, token: str, *, custo: Optional[Dict[str, int]] = None) -> "Cofre":
        """Cofre novo com um analista (quem o cria). ``token`` é o token desse master no relé."""
        fk = nova_chave()
        conteudo = {"tokens": {}, "setores": {}, "chave_final": _senha.b64(fk)}
        cofre = cls(conteudo, {"url": url, "tokens": {}}, nova_chave(), fk, [], nome, ANALISTA)
        cofre._novo_slot(nome, senha, ANALISTA, custo)
        conteudo["tokens"][nome] = token
        return cofre

    @classmethod
    def abrir(cls, dados: bytes, senha: str, nome: Optional[str] = None) -> "Cofre":
        """Abre com a senha de qualquer master (ou só do ``nome`` indicado)."""
        try:
            arquivo = json.loads(dados)
            if arquivo["f"] not in (1, VERSAO) or arquivo["tipo"] != "cofre":
                raise KeyError("versão")
            slots = list(arquivo["slots"])
            for slot in slots:
                if nome is not None and slot["nome"] != nome:
                    continue
                papel = slot.get("papel", ANALISTA)
                if papel not in PAPEIS:
                    continue
                chave = cls._abrir_slot(slot, senha, papel)
                if chave is None:
                    continue
                return cls._montar(arquivo, slots, slot["nome"], papel, chave)
        except (ValueError, KeyError, TypeError, InvalidTag, _senha.ArquivoInvalido):
            pass
        raise CofreInvalido("senha incorreta ou arquivo inválido")

    @classmethod
    def _montar(cls, arquivo: Dict[str, Any], slots: List[Dict[str, Any]], nome: str, papel: str, chave: bytes) -> "Cofre":
        if papel == ANALISTA:
            claro = AESGCM(chave).decrypt(_senha.desb64(arquivo["nonce"]), _senha.desb64(arquivo["ct"]), _aad(_AAD_V, "cofre"))
            conteudo = json.loads(claro)
            if "chave_final" in conteudo:
                fk = _senha.desb64(conteudo["chave_final"])
                final = cls._abrir_final(arquivo, fk)
            else:  # cofre da versão 1: nasce a chave do final e a URL passa para a seção dos finais
                fk = nova_chave()
                conteudo["chave_final"] = _senha.b64(fk)
                final = {"url": conteudo.pop("url", ""), "tokens": {}}
            return cls(conteudo, final, chave, fk, slots, nome, ANALISTA)
        return cls(None, cls._abrir_final(arquivo, chave), None, chave, slots, nome, FINAL)

    @staticmethod
    def _abrir_final(arquivo: Dict[str, Any], fk: bytes) -> Dict[str, Any]:
        secao = arquivo["final"]
        claro = AESGCM(fk).decrypt(_senha.desb64(secao["nonce"]), _senha.desb64(secao["ct"]), _aad(_AAD_V, "final"))
        final = json.loads(claro)
        if not isinstance(final, dict):
            raise ValueError("seção do final inválida")
        return final

    @staticmethod
    def _abrir_slot(slot: Dict[str, Any], senha: str, papel: str) -> Optional[bytes]:
        chave = _senha.derivar(senha, slot["kdf"])
        try:
            return AESGCM(chave).decrypt(_senha.desb64(slot["nonce"]), _senha.desb64(slot["ct"]), _aad_slot(slot["nome"], papel))
        except InvalidTag:
            return None

    def chave_derivada(self, rotulo: str) -> bytes:
        """Chave de 32 bytes para um uso local deste cofre (ex.: cache cifrado), derivada da chave do papel."""
        origem = self._mk if self._mk is not None else self._fk
        return HKDF(algorithm=hashes.SHA256(), length=32, salt=None, info=f"penna/{self.papel}/{rotulo}".encode("utf-8")).derive(origem)

    def serializar(self, *, so_final: bool = False) -> bytes:
        """Bytes para gravar em disco (nonce novo a cada gravação). ``so_final`` omite o conteúdo do analista."""
        nonce_f = os.urandom(12)
        claro_f = json.dumps(self._final, separators=(",", ":")).encode("utf-8")
        saida: Dict[str, Any] = {
            "f": VERSAO, "tipo": "cofre",
            "slots": [s for s in self._slots if s.get("papel", ANALISTA) == FINAL] if so_final else self._slots,
            "final": {"nonce": _senha.b64(nonce_f), "ct": _senha.b64(AESGCM(self._fk).encrypt(nonce_f, claro_f, _aad(_AAD_V, "final")))},
        }
        if self._conteudo is not None and not so_final:
            nonce = os.urandom(12)
            claro = json.dumps(self._conteudo, separators=(",", ":")).encode("utf-8")
            saida["nonce"] = _senha.b64(nonce)
            saida["ct"] = _senha.b64(AESGCM(self._mk).encrypt(nonce, claro, _aad(_AAD_V, "cofre")))
        return json.dumps(saida, indent=2).encode("utf-8")

    def exportar_final(self) -> bytes:
        """Arquivo para os masters finais: só a seção deles e os espaços deles (sem chaves de setor)."""
        self._exigir_analista()
        if not self.masters_do_papel(FINAL):
            raise CofreErro("cadastre um master final antes de exportar o cofre dele")
        return self.serializar(so_final=True)

    # --- permissões ------------------------------------------------------------

    def _exigir_analista(self) -> Dict[str, Any]:
        if self._conteudo is None:
            raise CofreErro("esta ação é só do master analista")
        return self._conteudo

    def chave_final(self) -> bytes:
        """Chave que cifra o consolidado publicado para os finais (o analista sela, o final abre)."""
        return self._fk

    # --- masters -------------------------------------------------------------

    def _novo_slot(self, nome: str, senha: str, papel: str, custo: Optional[Dict[str, int]]) -> None:
        _senha.exigir_senha(senha)
        if not nome:
            raise CofreErro("nome do master vazio")
        if nome in self.masters:
            raise CofreErro(f"já existe um master chamado {nome!r}")
        if papel not in PAPEIS:
            raise CofreErro(f"papel desconhecido: {papel!r}")
        kdf = _senha.novo_kdf(custo)
        nonce = os.urandom(12)
        protegida = self._mk if papel == ANALISTA else self._fk
        cifrado = AESGCM(_senha.derivar(senha, kdf)).encrypt(nonce, protegida, _aad_slot(nome, papel))
        slot = {"nome": nome, "kdf": kdf, "nonce": _senha.b64(nonce), "ct": _senha.b64(cifrado)}
        if papel == FINAL:
            slot["papel"] = FINAL
        self._slots.append(slot)

    @property
    def masters(self) -> List[str]:
        return [s["nome"] for s in self._slots]

    def papel_de(self, nome: str) -> str:
        for slot in self._slots:
            if slot["nome"] == nome:
                return slot.get("papel", ANALISTA)
        raise CofreErro(f"master inexistente: {nome!r}")

    def masters_do_papel(self, papel: str) -> List[str]:
        return [s["nome"] for s in self._slots if s.get("papel", ANALISTA) == papel]

    def adicionar_master(
        self, nome: str, senha: str, token: str, *, papel: str = ANALISTA, custo: Optional[Dict[str, int]] = None
    ) -> None:
        conteudo = self._exigir_analista()
        self._novo_slot(nome, senha, papel, custo)
        (conteudo["tokens"] if papel == ANALISTA else self._final["tokens"])[nome] = token

    def remover_master(self, nome: str) -> None:
        conteudo = self._exigir_analista()
        if nome not in self.masters:
            raise CofreErro(f"master inexistente: {nome!r}")
        if nome == self.aberto_por:
            raise CofreErro("um master não remove a si mesmo")
        self._slots = [s for s in self._slots if s["nome"] != nome]
        conteudo["tokens"].pop(nome, None)
        self._final["tokens"].pop(nome, None)

    def trocar_senha(self, nome: str, senha_nova: str, *, custo: Optional[Dict[str, int]] = None) -> None:
        """Troca a senha de um master. O analista redefine a de qualquer um; o final, só a própria."""
        if nome not in self.masters:
            raise CofreErro(f"master inexistente: {nome!r}")
        if self.papel == FINAL and nome != self.aberto_por:
            raise CofreErro("o master final só troca a própria senha")
        _senha.exigir_senha(senha_nova)  # valida antes de apagar o espaço antigo
        papel = self.papel_de(nome)
        self._slots = [s for s in self._slots if s["nome"] != nome]
        self._novo_slot(nome, senha_nova, papel, custo)

    # --- relé e setores ------------------------------------------------------

    @property
    def url(self) -> str:
        return self._final["url"]

    def definir_url(self, url: str) -> None:
        """URL do relé (pode ser configurada depois de criar o cofre, quando o relé já estiver publicado)."""
        self._final["url"] = url

    def hash_do_setor(self, setor: str) -> Optional[str]:
        """Hash do token vigente do setor, se este cofre o conhece."""
        return self._exigir_analista()["hashes"].get(setor)

    def definir_hash_do_setor(self, setor: str, hash_token: str) -> None:
        self._setor(setor)
        self._exigir_analista()["hashes"][setor] = hash_token

    def token_de(self, nome: str) -> str:
        if self._conteudo is not None and nome in self._conteudo["tokens"]:
            return self._conteudo["tokens"][nome]
        try:
            return self._final["tokens"][nome]
        except KeyError:
            raise CofreErro(f"sem token para {nome!r}") from None

    def setores(self) -> List[str]:
        return sorted(self._exigir_analista()["setores"])

    def cadastrar_setor(self, setor: str) -> int:
        """Gera a primeira chave do setor e devolve o ``kid`` (1)."""
        conteudo = self._exigir_analista()
        if not RE_SETOR.match(setor):
            raise CofreErro(f"setor inválido: {setor!r}")
        if setor in conteudo["setores"]:
            raise CofreErro(f"setor já cadastrado: {setor!r}")
        conteudo["setores"][setor] = {"atual": 1, "chaves": {"1": _senha.b64(nova_chave())}}
        return 1

    def _setor(self, setor: str) -> Dict[str, Any]:
        try:
            return self._exigir_analista()["setores"][setor]
        except KeyError:
            raise CofreErro(f"setor não cadastrado: {setor!r}") from None

    def kid_atual(self, setor: str) -> int:
        return self._setor(setor)["atual"]

    def chave_do_setor(self, setor: str, kid: Optional[int] = None) -> bytes:
        """Chave do setor; ``kid`` omitido = a atual. Chaves antigas continuam para abrir pacotes antigos."""
        registro = self._setor(setor)
        numero = registro["atual"] if kid is None else kid
        try:
            return _senha.desb64(registro["chaves"][str(numero)])
        except KeyError:
            raise CofreErro(f"{setor}: sem chave número {numero}") from None

    def rotacionar(self, setor: str) -> int:
        """Nova chave para o setor (a anterior fica guardada). Exige gerar nova credencial para o setor."""
        registro = self._setor(setor)
        novo = registro["atual"] + 1
        registro["chaves"][str(novo)] = _senha.b64(nova_chave())
        registro["atual"] = novo
        return novo

    def rotacionar_todos(self) -> Dict[str, int]:
        return {setor: self.rotacionar(setor) for setor in self.setores()}

    def credencial_do_setor(self, setor: str, token: str) -> CredencialSetor:
        """Dados da credencial do setor; ``token`` é o que o master gerou e cadastrou no relé para ele."""
        return CredencialSetor(setor=setor, kid=self.kid_atual(setor), chave=self.chave_do_setor(setor),
                               token=token, url=self.url)
