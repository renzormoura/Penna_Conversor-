"""Geração e identificação de segredos: tokens do relé e chaves de setor."""
from __future__ import annotations

import hashlib
import os
import secrets

TAMANHO_CHAVE = 32


def novo_token() -> str:
    """Token de acesso ao relé (256 bits). Quem o gera é o computador de quem vai usá-lo."""
    return secrets.token_urlsafe(32)


def hash_do_token(token: str) -> str:
    """SHA-256 em hexadecimal; é só isso que o relé guarda."""
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def nova_chave() -> bytes:
    """Chave AES-256 de um setor."""
    return os.urandom(TAMANHO_CHAVE)
