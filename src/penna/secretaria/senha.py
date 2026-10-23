"""Chave derivada de senha (Argon2id) e embrulho AES-GCM, usados pela credencial do setor e pelo cofre."""
from __future__ import annotations

import base64
import os
import unicodedata
from typing import Any, Dict, Optional

from cryptography.hazmat.primitives.kdf.argon2 import Argon2id

# Piso da política de senha (decisão do projeto: 8 caracteres). Sem servidor não há bloqueio por tentativas,
# então vale orientar frases mais longas; o piso só impede senhas curtas demais.
TAMANHO_MINIMO_SENHA = 8

# Custo padrão: ~128 MiB e 4 passadas; centenas de milissegundos num PC de escritório.
CUSTO_PADRAO = {"t": 4, "m": 131072, "p": 4}
# Limites aceitos AO LER um arquivo, para um arquivo malicioso não exigir gigabytes de memória.
_MAX_T, _MAX_M, _MAX_P = 10, 524288, 16   # até 512 MiB
_TAM_SAL = 16


class SenhaFraca(ValueError):
    """Senha abaixo do mínimo da política."""


class ArquivoInvalido(ValueError):
    """Arquivo de credencial ou cofre ilegível, com parâmetros absurdos ou adulterado."""


def exigir_senha(senha: str) -> None:
    if not isinstance(senha, str) or len(senha) < TAMANHO_MINIMO_SENHA:
        raise SenhaFraca(f"a senha precisa ter ao menos {TAMANHO_MINIMO_SENHA} caracteres")


def b64(dados: bytes) -> str:
    return base64.b64encode(dados).decode("ascii")


def desb64(texto: Any) -> bytes:
    try:
        return base64.b64decode(texto, validate=True)
    except (TypeError, ValueError):
        raise ArquivoInvalido("campo base64 inválido") from None


def novo_kdf(custo: Optional[Dict[str, int]] = None) -> Dict[str, Any]:
    c = custo or CUSTO_PADRAO
    return {"alg": "argon2id", "salt": b64(os.urandom(_TAM_SAL)), "t": c["t"], "m": c["m"], "p": c["p"]}


def derivar(senha: str, kdf: Dict[str, Any]) -> bytes:
    """Chave de 32 bytes a partir da senha e dos parâmetros gravados no arquivo."""
    try:
        t, m, p = int(kdf["t"]), int(kdf["m"]), int(kdf["p"])
        sal = desb64(kdf["salt"])
        if kdf["alg"] != "argon2id" or len(sal) < 8:
            raise ArquivoInvalido("parâmetros de senha não suportados")
    except (KeyError, TypeError, ValueError):
        raise ArquivoInvalido("parâmetros de senha ilegíveis") from None
    if not (1 <= t <= _MAX_T and 8 <= m <= _MAX_M and 1 <= p <= _MAX_P):
        raise ArquivoInvalido("parâmetros de senha fora dos limites")
    material = unicodedata.normalize("NFKC", senha).encode("utf-8")
    return Argon2id(salt=sal, length=32, iterations=t, lanes=p, memory_cost=m).derive(material)
