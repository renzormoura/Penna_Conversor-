"""Tipo da numeração (quinto dígito do número) e tipo exigido por cada procedimento principal.

Só **comum** (quinto dígito 2) e **OCI** (7) são entregues automaticamente. Os demais tipos são reconhecidos e contados, mas
nunca distribuídos sozinhos: as fontes (``docs/APAC_REQUISITOS.md``) não dizem qual série usar para cada procedimento.
"""
from __future__ import annotations

from typing import Optional

from .indefinidos import CIRURGIA_AMBULATORIAL, IMAGEM_E_PMAE, RADIOTERAPIA

COMUM, OCI = "comum", "oci"
AUTOMATICOS = (COMUM, OCI)

_PELO_QUINTO = {
    "2": COMUM, "6": "cirurgia", "7": OCI, "9": "creditos", "8": "extra", "0": "parcela",
    "1": "aih", "5": "aih_cirurgia",
}
ROTULOS = {
    COMUM: "APAC comum (2)", OCI: "OCI (7)", "cirurgia": "Cirurgia eletiva (6)", "creditos": "Créditos Financeiros (9)",
    "extra": "Série extra (8)", "parcela": "Parcela única (0)", "aih": "AIH comum (1)", "aih_cirurgia": "AIH de cirurgia (5)",
    "desconhecido": "Quinto dígito desconhecido",
}


def tipo_da_numeracao(numero: str) -> str:
    """Tipo pelo quinto dígito de um número de 13 dígitos."""
    return _PELO_QUINTO.get(numero[4:5], "desconhecido") if len(numero) == 13 else "desconhecido"


def tipo_do_procedimento(codigo: str) -> Optional[str]:
    """Tipo do número que o procedimento principal pede: ``comum``, ``oci`` ou ``None`` (o faturamento digita o número)."""
    digitos = "".join(c for c in str(codigo or "") if c.isdigit())
    base = digitos[:9]
    if len(base) < 9:
        return None
    if base.startswith("09"):
        return OCI
    if base in IMAGEM_E_PMAE or base in CIRURGIA_AMBULATORIAL or base in RADIOTERAPIA:
        return None
    return COMUM
