"""Saudação do master ao abrir o Penna Master: o primeiro nome dele numa frase sorteada de uma lista.

Regras:

- a frase leva o primeiro nome do master logado ("Bom dia, Ana");
- frases com período só valem nele (manhã até 11h59, tarde até 17h59, noite depois);
- nunca repete a frase da abertura anterior (quando ela é informada);
- nenhuma frase usa adjetivo que dependa do gênero de quem lê.

Sem Tk e sem estado global: o sorteio e o relógio entram por parâmetro, para o teste ser determinístico.
"""
from __future__ import annotations

import random
from datetime import datetime
from typing import Optional, Tuple

MANHA, TARDE, NOITE = "manha", "tarde", "noite"

# (frase, período em que vale; "" = qualquer hora). Mantida em sincronia com a maquete docs/conceito.
SAUDACOES: Tuple[Tuple[str, str], ...] = (
    ("Bom dia, {n}", MANHA),
    ("Boa tarde, {n}", TARDE),
    ("Boa noite, {n}", NOITE),
    ("Olá, {n}", ""),
    ("Como está, {n}?", ""),
    ("Tudo bem, {n}?", ""),
    ("Que bom te ver, {n}", ""),
    ("Boas-vindas de volta, {n}", ""),
    ("Bom te ter por aqui, {n}", ""),
    ("Vamos conferir o mês, {n}?", ""),
    ("Mais um dia de números, {n}", ""),
    ("Vamos fechar o mês, {n}?", ""),
    ("Vamos lá, {n}", MANHA),
    ("Como foi o dia, {n}?", NOITE),
    ("Tarde movimentada, {n}?", TARDE),
)

_TITULOS = frozenset({"dr", "dra", "sr", "sra", "prof", "profa", "eng", "enga", "me", "ma"})


def periodo_do_dia(agora: Optional[datetime] = None) -> str:
    hora = (agora or datetime.now()).hour
    return MANHA if hora < 12 else TARDE if hora < 18 else NOITE


def primeiro_nome(nome: str) -> str:
    """Primeiro nome sem título ("Dra. ana souza" -> "Ana"). Vazio se não houver nome."""
    for pedaco in nome.replace(".", " ").split():
        if pedaco.lower() not in _TITULOS:
            return pedaco.capitalize() if pedaco.islower() or pedaco.isupper() else pedaco
    return ""


def sortear(
    nome: str, agora: Optional[datetime] = None, anterior: Optional[int] = None, rng: Optional[random.Random] = None,
) -> Tuple[str, int]:
    """``(texto, índice)`` da frase sorteada; guarde o índice para passar como ``anterior`` na próxima abertura."""
    tratamento = primeiro_nome(nome)
    if not tratamento:
        return "Olá", -1
    periodo = periodo_do_dia(agora)
    candidatas = [
        (i, frase) for i, (frase, quando) in enumerate(SAUDACOES) if quando in ("", periodo) and i != anterior
    ]
    indice, frase = (rng or random).choice(candidatas)
    return frase.format(n=tratamento), indice


def saudar(nome: str, agora: Optional[datetime] = None, anterior: Optional[int] = None) -> str:
    return sortear(nome, agora, anterior)[0]
