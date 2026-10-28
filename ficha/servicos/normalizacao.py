"""Normalização e validação de identificadores e nomes (puro, sem banco)."""
from __future__ import annotations

import re
import unicodedata
from datetime import date, datetime
from typing import Any

_ESPACOS = re.compile(r"\s+")
_PREPOSICOES = {"DE", "DA", "DO", "DAS", "DOS", "E"}


def so_digitos(valor: Any) -> str:
    return re.sub(r"\D", "", "" if valor is None else str(valor))


def sem_acento(texto: str) -> str:
    return "".join(c for c in unicodedata.normalize("NFD", texto) if unicodedata.category(c) != "Mn")


def normalizar_nome(valor: Any) -> str:
    """Maiúsculas, sem acento, espaços únicos: a chave de busca do nome."""
    texto = sem_acento("" if valor is None else str(valor)).upper()
    texto = re.sub(r"[^A-Z0-9 ]", " ", texto)
    return _ESPACOS.sub(" ", texto).strip()


def palavras_do_nome(valor: Any) -> list:
    """Palavras significativas (sem “de/da/do/e”) para buscar por pedaços do nome, em qualquer ordem."""
    return [p for p in normalizar_nome(valor).split() if p not in _PREPOSICOES]


def normalizar_cpf(valor: Any) -> str:
    """CPF com 11 dígitos (completa o zero que o Excel come); vazio se não houver dígitos."""
    d = so_digitos(valor)
    return d.zfill(11) if d else ""


def cpf_valido(valor: Any) -> bool:
    d = normalizar_cpf(valor)
    if len(d) != 11 or d == d[0] * 11:
        return False
    for tamanho in (9, 10):
        soma = sum(int(c) * (tamanho + 1 - i) for i, c in enumerate(d[:tamanho]))
        digito = (soma * 10 % 11) % 10
        if digito != int(d[tamanho]):
            return False
    return True


def normalizar_cns(valor: Any) -> str:
    d = so_digitos(valor)
    return d.zfill(15) if d else ""


def cns_valido(valor: Any) -> bool:
    """CNS de 15 dígitos: definitivo (começa com 1 ou 2, derivado do PIS) ou provisório (7, 8 ou 9)."""
    d = normalizar_cns(valor)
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
            esperado = d[:11] + "001" + str(digito)
        else:
            esperado = d[:11] + "000" + str(digito)
        return esperado == d
    if d[0] in "789":
        return sum(int(c) * (15 - i) for i, c in enumerate(d)) % 11 == 0
    return False


def normalizar_cep(valor: Any) -> str:
    """CEP com 8 dígitos. Só completa com zero à esquerda o de 7 dígitos (o zero que o Excel come); menos que isso é erro."""
    d = so_digitos(valor)
    return d.zfill(8) if len(d) == 7 else d


def cep_valido(valor: Any) -> bool:
    d = normalizar_cep(valor)
    return len(d) == 8 and d != "00000000"


def normalizar_data(valor: Any) -> str:
    """Data como ``AAAAMMDD`` (aceita ``DD/MM/AAAA``, ``AAAA-MM-DD``, ``DDMMAAAA`` e datas do Excel); vazio se não reconhecer."""
    if isinstance(valor, (datetime, date)):
        return valor.strftime("%Y%m%d")
    texto = "" if valor is None else str(valor).strip()
    if not texto:
        return ""
    d = so_digitos(texto)
    candidatos = []
    if len(d) == 8:
        candidatos = [(d[:4], d[4:6], d[6:]), (d[4:], d[2:4], d[:2])]
    elif len(texto.split("-")[0]) == 4 and len(d) >= 8:
        candidatos = [(d[:4], d[4:6], d[6:8])]
    for ano, mes, dia in candidatos:
        try:
            if not 1900 <= int(ano) <= 2100:
                continue
            date(int(ano), int(mes), int(dia))
        except ValueError:
            continue
        return f"{ano}{mes}{dia}"
    return ""


def data_br(aaaammdd: str) -> str:
    """``20260610`` -> ``10/06/2026`` (vazio se não for data)."""
    if len(aaaammdd) == 8 and aaaammdd.isdigit():
        return f"{aaaammdd[6:]}/{aaaammdd[4:6]}/{aaaammdd[:4]}"
    return ""
