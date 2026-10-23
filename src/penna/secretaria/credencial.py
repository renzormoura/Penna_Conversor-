"""Credencial do setor: arquivo ``.cred`` com a chave, o token e a URL do relé, aberto pela senha do setor.

Não há tabela de senhas nem hash para comparar: a senha certa decifra o arquivo, a errada não.
O nome do setor fica em claro (para a tela de acesso) e é autenticado junto com os parâmetros de senha.
"""
from __future__ import annotations

import json
import os
from dataclasses import dataclass
from typing import Any, Dict, Optional

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

from . import senha as _senha
from .pacote import RE_SETOR

VERSAO = 1


class CredencialInvalida(ValueError):
    """Senha incorreta, arquivo adulterado ou de formato desconhecido (mesma mensagem, de propósito)."""


@dataclass(frozen=True)
class CredencialSetor:
    setor: str
    kid: int
    chave: bytes
    token: str
    url: str

    def __post_init__(self) -> None:
        if not RE_SETOR.match(self.setor):
            raise ValueError(f"setor inválido: {self.setor!r}")
        if len(self.chave) != 32 or self.kid < 1 or not self.token or not self.url:
            raise ValueError("credencial incompleta")


def _aad(cabecalho: Dict[str, Any]) -> bytes:
    campos = {k: cabecalho[k] for k in ("f", "tipo", "setor", "kdf")}
    return json.dumps(campos, separators=(",", ":"), sort_keys=True).encode("utf-8")


def _gravar(cred: CredencialSetor, chave_senha: bytes, kdf: Dict[str, Any]) -> bytes:
    cabecalho = {"f": VERSAO, "tipo": "credencial", "setor": cred.setor, "kdf": kdf}
    conteudo = json.dumps(
        {"kid": cred.kid, "chave": _senha.b64(cred.chave), "token": cred.token, "url": cred.url},
        separators=(",", ":"),
    ).encode("utf-8")
    nonce = os.urandom(12)
    cifrado = AESGCM(chave_senha).encrypt(nonce, conteudo, _aad(cabecalho))
    return json.dumps({**cabecalho, "nonce": _senha.b64(nonce), "ct": _senha.b64(cifrado)}, indent=2).encode("utf-8")


def criar(cred: CredencialSetor, senha: str, *, custo: Optional[Dict[str, int]] = None) -> bytes:
    """Arquivo ``.cred`` protegido por ``senha`` (política: ver ``senha.TAMANHO_MINIMO_SENHA``)."""
    _senha.exigir_senha(senha)
    kdf = _senha.novo_kdf(custo)
    return _gravar(cred, _senha.derivar(senha, kdf), kdf)


def setor_de(dados: bytes) -> str:
    """Setor a que o arquivo pertence, sem senha (apenas para mostrar na tela; não é autenticado)."""
    try:
        setor = json.loads(dados)["setor"]
    except (ValueError, KeyError, TypeError):
        raise CredencialInvalida("senha incorreta ou arquivo inválido") from None
    if not isinstance(setor, str) or not RE_SETOR.match(setor):
        raise CredencialInvalida("senha incorreta ou arquivo inválido")
    return setor


def abrir(dados: bytes, senha: str) -> CredencialSetor:
    try:
        arquivo = json.loads(dados)
        if arquivo["f"] != VERSAO or arquivo["tipo"] != "credencial":
            raise KeyError("versão")
        chave_senha = _senha.derivar(senha, arquivo["kdf"])
        claro = AESGCM(chave_senha).decrypt(
            _senha.desb64(arquivo["nonce"]), _senha.desb64(arquivo["ct"]), _aad(arquivo)
        )
        campos = json.loads(claro)
        return CredencialSetor(
            setor=arquivo["setor"], kid=int(campos["kid"]), chave=_senha.desb64(campos["chave"]),
            token=campos["token"], url=campos["url"],
        )
    except (ValueError, KeyError, TypeError, InvalidTag, _senha.ArquivoInvalido):
        raise CredencialInvalida("senha incorreta ou arquivo inválido") from None


def trocar_senha(
    dados: bytes, senha_atual: str, senha_nova: str, *, custo: Optional[Dict[str, int]] = None
) -> bytes:
    """Mesma credencial com outra senha (novo sal e novo nonce)."""
    return criar(abrir(dados, senha_atual), senha_nova, custo=custo)
