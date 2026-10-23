"""Cofre do master: chaves de todos os setores e tokens, aberto pela senha de CADA master.

Uma chave-mestra aleatória cifra o conteúdo. Cada master tem um "espaço" (slot) com essa chave-mestra
embrulhada pela própria senha. Assim, vários masters abrem o mesmo cofre com senhas diferentes, e
adicionar, remover ou trocar a senha de um não muda a dos outros.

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

VERSAO = 1


class CofreInvalido(ValueError):
    """Senha incorreta, arquivo adulterado ou de formato desconhecido (mesma mensagem, de propósito)."""


class CofreErro(ValueError):
    """Operação recusada pelo estado do cofre (master repetido, setor inexistente, etc.)."""


def _aad(*partes: Any) -> bytes:
    return json.dumps(partes, separators=(",", ":"), ensure_ascii=False).encode("utf-8")


class Cofre:
    def __init__(self, conteudo: Dict[str, Any], chave_mestra: bytes, slots: List[Dict[str, Any]], aberto_por: str):
        self._conteudo = conteudo
        self._conteudo.setdefault("hashes", {})  # hash do token vigente de cada setor (para revogar depois)
        self._mk = chave_mestra
        self._slots = slots
        self.aberto_por = aberto_por

    # --- criação e abertura --------------------------------------------------

    @classmethod
    def criar(cls, nome: str, senha: str, url: str, token: str, *, custo: Optional[Dict[str, int]] = None) -> "Cofre":
        """Cofre novo com um master (quem o cria). ``token`` é o token desse master no relé."""
        cofre = cls({"url": url, "tokens": {}, "setores": {}}, nova_chave(), [], nome)
        cofre._novo_slot(nome, senha, custo)
        cofre._conteudo["tokens"][nome] = token
        return cofre

    @classmethod
    def abrir(cls, dados: bytes, senha: str, nome: Optional[str] = None) -> "Cofre":
        """Abre com a senha de qualquer master (ou só do ``nome`` indicado)."""
        try:
            arquivo = json.loads(dados)
            if arquivo["f"] != VERSAO or arquivo["tipo"] != "cofre":
                raise KeyError("versão")
            slots = list(arquivo["slots"])
            for slot in slots:
                if nome is not None and slot["nome"] != nome:
                    continue
                mk = cls._abrir_slot(slot, senha)
                if mk is None:
                    continue
                claro = AESGCM(mk).decrypt(
                    _senha.desb64(arquivo["nonce"]), _senha.desb64(arquivo["ct"]), _aad(VERSAO, "cofre")
                )
                return cls(json.loads(claro), mk, slots, slot["nome"])
        except (ValueError, KeyError, TypeError, InvalidTag, _senha.ArquivoInvalido):
            pass
        raise CofreInvalido("senha incorreta ou arquivo inválido")

    @staticmethod
    def _abrir_slot(slot: Dict[str, Any], senha: str) -> Optional[bytes]:
        chave = _senha.derivar(senha, slot["kdf"])
        try:
            return AESGCM(chave).decrypt(
                _senha.desb64(slot["nonce"]), _senha.desb64(slot["ct"]), _aad(VERSAO, "slot", slot["nome"])
            )
        except InvalidTag:
            return None

    def chave_derivada(self, rotulo: str) -> bytes:
        """Chave de 32 bytes para um uso local deste cofre (ex.: cache cifrado), derivada da chave-mestra."""
        return HKDF(algorithm=hashes.SHA256(), length=32, salt=None, info=f"penna/{rotulo}".encode("utf-8")).derive(self._mk)

    def serializar(self) -> bytes:
        """Bytes para gravar em disco (nonce novo a cada gravação)."""
        nonce = os.urandom(12)
        claro = json.dumps(self._conteudo, separators=(",", ":")).encode("utf-8")
        cifrado = AESGCM(self._mk).encrypt(nonce, claro, _aad(VERSAO, "cofre"))
        return json.dumps(
            {"f": VERSAO, "tipo": "cofre", "slots": self._slots, "nonce": _senha.b64(nonce), "ct": _senha.b64(cifrado)},
            indent=2,
        ).encode("utf-8")

    # --- masters -------------------------------------------------------------

    def _novo_slot(self, nome: str, senha: str, custo: Optional[Dict[str, int]]) -> None:
        _senha.exigir_senha(senha)
        if not nome:
            raise CofreErro("nome do master vazio")
        if nome in self.masters:
            raise CofreErro(f"já existe um master chamado {nome!r}")
        kdf = _senha.novo_kdf(custo)
        nonce = os.urandom(12)
        cifrado = AESGCM(_senha.derivar(senha, kdf)).encrypt(nonce, self._mk, _aad(VERSAO, "slot", nome))
        self._slots.append({"nome": nome, "kdf": kdf, "nonce": _senha.b64(nonce), "ct": _senha.b64(cifrado)})

    @property
    def masters(self) -> List[str]:
        return [s["nome"] for s in self._slots]

    def adicionar_master(self, nome: str, senha: str, token: str, *, custo: Optional[Dict[str, int]] = None) -> None:
        self._novo_slot(nome, senha, custo)
        self._conteudo["tokens"][nome] = token

    def remover_master(self, nome: str) -> None:
        if nome not in self.masters:
            raise CofreErro(f"master inexistente: {nome!r}")
        if nome == self.aberto_por:
            raise CofreErro("um master não remove a si mesmo")
        self._slots = [s for s in self._slots if s["nome"] != nome]
        self._conteudo["tokens"].pop(nome, None)

    def trocar_senha(self, nome: str, senha_nova: str, *, custo: Optional[Dict[str, int]] = None) -> None:
        """Troca a senha de um master (qualquer master com o cofre aberto pode redefinir a de outro)."""
        if nome not in self.masters:
            raise CofreErro(f"master inexistente: {nome!r}")
        _senha.exigir_senha(senha_nova)  # valida antes de apagar o espaço antigo
        self._slots = [s for s in self._slots if s["nome"] != nome]
        self._novo_slot(nome, senha_nova, custo)

    # --- relé e setores ------------------------------------------------------

    @property
    def url(self) -> str:
        return self._conteudo["url"]

    def definir_url(self, url: str) -> None:
        """URL do relé (pode ser configurada depois de criar o cofre, quando o relé já estiver publicado)."""
        self._conteudo["url"] = url

    def hash_do_setor(self, setor: str) -> Optional[str]:
        """Hash do token vigente do setor, se este cofre o conhece."""
        return self._conteudo["hashes"].get(setor)

    def definir_hash_do_setor(self, setor: str, hash_token: str) -> None:
        self._setor(setor)
        self._conteudo["hashes"][setor] = hash_token

    def token_de(self, nome: str) -> str:
        try:
            return self._conteudo["tokens"][nome]
        except KeyError:
            raise CofreErro(f"sem token para {nome!r}") from None

    def setores(self) -> List[str]:
        return sorted(self._conteudo["setores"])

    def cadastrar_setor(self, setor: str) -> int:
        """Gera a primeira chave do setor e devolve o ``kid`` (1)."""
        if not RE_SETOR.match(setor):
            raise CofreErro(f"setor inválido: {setor!r}")
        if setor in self._conteudo["setores"]:
            raise CofreErro(f"setor já cadastrado: {setor!r}")
        self._conteudo["setores"][setor] = {"atual": 1, "chaves": {"1": _senha.b64(nova_chave())}}
        return 1

    def _setor(self, setor: str) -> Dict[str, Any]:
        try:
            return self._conteudo["setores"][setor]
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
