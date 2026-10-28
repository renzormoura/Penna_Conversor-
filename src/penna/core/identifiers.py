"""Normalização de identificadores numéricos (CPF, CNS, códigos)."""
from __future__ import annotations

from typing import Any

from .text import digits, text


def normalize_cpf(value: Any) -> str:
    """CPF com 11 dígitos sem pontuação; vazio se não houver dígitos."""
    raw = digits(value)
    return raw.zfill(11) if raw else ""


def format_cpf(value: Any) -> str:
    """``000.000.000-00``; completa com zeros à esquerda o CPF que o Excel gravou como número.

    Com 1 a 11 dígitos devolve o CPF formatado (``1234567890`` -> ``012.345.678-90``); sem
    dígitos ou com mais de 11 não é CPF e o texto original volta como está.
    """
    d = digits(value)
    if not d or len(d) > 11:
        return text(value)
    d = d.zfill(11)
    return f"{d[:3]}.{d[3:6]}.{d[6:9]}-{d[9:]}"


def normalize_cns(value: Any) -> str:
    """CNS com 15 dígitos; vazio se não houver dígitos."""
    raw = digits(value)
    return raw.zfill(15) if raw else ""


def cpf_valido(value: Any) -> bool:
    """CPF com 11 dígitos, não repetido e com os dois dígitos verificadores corretos (módulo 11)."""
    d = normalize_cpf(value)
    if len(d) != 11 or d == d[0] * 11:
        return False
    for tamanho in (9, 10):
        soma = sum(int(c) * (tamanho + 1 - i) for i, c in enumerate(d[:tamanho]))
        if (soma * 10 % 11) % 10 != int(d[tamanho]):
            return False
    return True


def cns_valido(value: Any) -> bool:
    """CNS de 15 dígitos: definitivo (começa com 1 ou 2, derivado do PIS) ou provisório (7, 8 ou 9)."""
    d = normalize_cns(value)
    if len(d) != 15:
        return False
    if d[0] in "12":
        soma = sum(int(c) * (15 - i) for i, c in enumerate(d[:11]))
        digito = 11 - soma % 11
        if digito == 11:
            digito = 0
        if digito == 10:
            soma += 2
            digito = 11 - soma % 11
            return d == d[:11] + "001" + str(digito)
        return d == d[:11] + "000" + str(digito)
    if d[0] in "789":
        return sum(int(c) * (15 - i) for i, c in enumerate(d)) % 11 == 0
    return False


def normalize_code(value: Any, width: int) -> str:
    """Código numérico completado com zeros à esquerda até ``width``."""
    raw = digits(value)
    return raw.zfill(width) if raw else ""
