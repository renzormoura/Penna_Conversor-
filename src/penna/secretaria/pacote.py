"""Pacote ``.penna``: cabeçalho autenticado + conteúdo cifrado com AES-256-GCM (contrato, seção 3).

    "PENNA1" | tamanho do cabeçalho (2 bytes) | cabeçalho JSON | nonce (12) | texto cifrado + etiqueta (16)

Os bytes até o fim do cabeçalho são os dados associados da cifragem: trocar o setor, a competência ou a
versão no cabeçalho invalida o arquivo.
"""
from __future__ import annotations

import json
import os
import re
import struct
from dataclasses import asdict, dataclass
from typing import Tuple

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

MAGIA = b"PENNA1"
VERSAO_FORMATO = 1
TAM_NONCE = 12
TAM_ETIQUETA = 16
TIPOS = ("resumo", "painel", "consolidado")
RE_SETOR = re.compile(r"^[A-Z0-9_]{2,30}$")
RE_CMPT = re.compile(r"^\d{4}(0[1-9]|1[0-2])$")


class PacoteInvalido(ValueError):
    """Pacote adulterado, truncado, de outro formato ou aberto com a chave errada."""


@dataclass(frozen=True)
class Cabecalho:
    tipo: str
    setor: str
    cmpt: str
    ver: int
    kid: int
    f: int = VERSAO_FORMATO

    def __post_init__(self) -> None:
        if self.tipo not in TIPOS:
            raise ValueError(f"tipo inválido: {self.tipo!r}")
        if not RE_SETOR.match(self.setor):
            raise ValueError(f"setor inválido: {self.setor!r}")
        if not RE_CMPT.match(self.cmpt):
            raise ValueError(f"competência inválida: {self.cmpt!r}")
        if not (isinstance(self.ver, int) and 1 <= self.ver <= 9999):
            raise ValueError(f"versão inválida: {self.ver!r}")
        if not (isinstance(self.kid, int) and self.kid >= 1):
            raise ValueError(f"número de chave inválido: {self.kid!r}")


def _exigir_chave(chave: bytes) -> None:
    if not isinstance(chave, (bytes, bytearray)) or len(chave) != 32:
        raise ValueError("a chave do setor deve ter 32 bytes")


def selar(chave: bytes, cabecalho: Cabecalho, conteudo: bytes) -> bytes:
    """Cifra ``conteudo`` e devolve o arquivo ``.penna`` (nonce novo a cada chamada)."""
    _exigir_chave(chave)
    bruto = json.dumps(asdict(cabecalho), separators=(",", ":"), sort_keys=True).encode("utf-8")
    prefixo = MAGIA + struct.pack(">H", len(bruto)) + bruto
    nonce = os.urandom(TAM_NONCE)
    return prefixo + nonce + AESGCM(bytes(chave)).encrypt(nonce, conteudo, prefixo)


def _separar(pacote: bytes) -> Tuple[bytes, bytes, bytes, bytes]:
    """(prefixo autenticado, bytes do cabeçalho, nonce, texto cifrado); levanta PacoteInvalido."""
    if len(pacote) < len(MAGIA) + 2 or pacote[: len(MAGIA)] != MAGIA:
        raise PacoteInvalido("formato desconhecido")
    (tamanho,) = struct.unpack(">H", pacote[len(MAGIA) : len(MAGIA) + 2])
    inicio = len(MAGIA) + 2
    fim = inicio + tamanho
    if len(pacote) < fim + TAM_NONCE + TAM_ETIQUETA:
        raise PacoteInvalido("pacote truncado")
    return pacote[:fim], pacote[inicio:fim], pacote[fim : fim + TAM_NONCE], pacote[fim + TAM_NONCE :]


def _cabecalho_de(bruto: bytes) -> Cabecalho:
    try:
        campos = json.loads(bruto.decode("utf-8"))
        if not isinstance(campos, dict) or campos.get("f") != VERSAO_FORMATO:
            raise PacoteInvalido("versão do formato não suportada")
        return Cabecalho(**campos)
    except PacoteInvalido:
        raise
    except (ValueError, TypeError):
        raise PacoteInvalido("cabeçalho ilegível") from None


def ler_cabecalho(pacote: bytes) -> Cabecalho:
    """Cabeçalho SEM autenticar: serve para escolher a chave (setor e ``kid``); confie só depois de :func:`abrir`."""
    _, bruto, _, _ = _separar(pacote)
    return _cabecalho_de(bruto)


def abrir(chave: bytes, pacote: bytes) -> Tuple[Cabecalho, bytes]:
    """Confere e decifra. Qualquer problema vira :class:`PacoteInvalido`, sem detalhar a causa."""
    _exigir_chave(chave)
    prefixo, bruto, nonce, cifrado = _separar(pacote)
    cabecalho = _cabecalho_de(bruto)
    try:
        conteudo = AESGCM(bytes(chave)).decrypt(nonce, cifrado, prefixo)
    except InvalidTag:
        raise PacoteInvalido("chave errada ou arquivo adulterado") from None
    return cabecalho, conteudo
