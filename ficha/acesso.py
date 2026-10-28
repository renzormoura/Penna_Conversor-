"""Portão de senha da ficha digital.

É uma **cortina**, não um cofre: impede que alguém abra a ficha por engano enquanto ela não é
liberada. Quem tem o executável e conhecimento técnico consegue contornar. A proteção real dos
dados de pacientes vem do login do próprio sistema (``servicos.usuarios``) e das medidas do
plano (``docs/ficha_online/PLANO.md``, seção 8).

O código guarda só o **sal e o hash** (PBKDF2-SHA256); a senha em si não está em nenhum arquivo.
"""
from __future__ import annotations

import hashlib
import hmac
import time
from typing import Callable

ITERACOES = 300_000
SAL = bytes.fromhex("c360ede80edeafb96aa6cff751f0a093")
HASH_ESPERADO = bytes.fromhex("f3e3d4374f10ec3ea2c977be96ddc0452c39f7d2eb243af7cf7507fc0089e01e")

MAX_TENTATIVAS = 3
BLOQUEIO_SEGUNDOS = 60

LIBERADO = "liberado"
ERRADA = "errada"
BLOQUEADO = "bloqueado"


def _hash(senha: str, sal: bytes, iteracoes: int) -> bytes:
    return hashlib.pbkdf2_hmac("sha256", senha.encode("utf-8"), sal, iteracoes)


class Portao:
    """Confere a senha com limite de tentativas; depois de liberado, fica liberado até o programa fechar."""

    def __init__(
        self, esperado: bytes = HASH_ESPERADO, sal: bytes = SAL, iteracoes: int = ITERACOES,
        max_tentativas: int = MAX_TENTATIVAS, bloqueio: float = BLOQUEIO_SEGUNDOS,
        relogio: Callable[[], float] = time.monotonic,
    ) -> None:
        self._esperado = esperado
        self._sal = sal
        self._iteracoes = iteracoes
        self._max = max_tentativas
        self._bloqueio = bloqueio
        self._relogio = relogio
        self._erros = 0
        self._bloqueado_ate = 0.0
        self.liberado = False

    def segundos_de_espera(self) -> int:
        """Segundos até poder tentar de novo (0 se já pode)."""
        return max(0, int(self._bloqueado_ate - self._relogio() + 0.999))

    def tentar(self, senha: str) -> str:
        """``LIBERADO``, ``ERRADA`` ou ``BLOQUEADO`` (excesso de tentativas erradas)."""
        if self.liberado:
            return LIBERADO
        if self.segundos_de_espera() > 0:
            return BLOQUEADO
        if hmac.compare_digest(_hash(senha or "", self._sal, self._iteracoes), self._esperado):
            self.liberado = True
            self._erros = 0
            return LIBERADO
        self._erros += 1
        if self._erros >= self._max:
            self._erros = 0
            self._bloqueado_ate = self._relogio() + self._bloqueio
            return BLOQUEADO
        return ERRADA

    @property
    def tentativas_restantes(self) -> int:
        return self._max - self._erros
