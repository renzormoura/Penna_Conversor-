"""Leitura do TXT com as numerações de APAC: um número de 13 dígitos por linha, de um mês só."""
from __future__ import annotations

import re
from collections import Counter
from dataclasses import dataclass, field
from pathlib import Path
from typing import Dict, List

from .tipos import tipo_da_numeracao


@dataclass
class ListaNumeros:
    """Números válidos na ordem do arquivo e o que não deu para aproveitar (sem repetir nenhum número em avisos)."""

    numeros: List[str] = field(default_factory=list)
    repetidos: int = 0
    invalidas: int = 0
    avisos: List[str] = field(default_factory=list)

    def por_tipo(self) -> Dict[str, List[str]]:
        saida: Dict[str, List[str]] = {}
        for numero in self.numeros:
            saida.setdefault(tipo_da_numeracao(numero), []).append(numero)
        return saida

    def contagem(self) -> Dict[str, int]:
        return dict(Counter(tipo_da_numeracao(n) for n in self.numeros))

    def __len__(self) -> int:
        return len(self.numeros)


def ler_texto(texto: str) -> ListaNumeros:
    """Um número por linha; aceita pontuação, ignora linhas em branco e comentários (``#``)."""
    lista = ListaNumeros()
    vistos = set()
    for bruta in (texto or "").splitlines():
        linha = bruta.strip().lstrip("﻿")
        if not linha or linha.startswith("#"):
            continue
        digitos = re.sub(r"\D", "", linha)
        if len(digitos) != 13:
            lista.invalidas += 1
            continue
        if digitos in vistos:
            lista.repetidos += 1
            continue
        vistos.add(digitos)
        lista.numeros.append(digitos)
    if lista.invalidas:
        lista.avisos.append(f"{lista.invalidas} linha(s) não são um número de 13 dígitos e foram ignoradas.")
    if lista.repetidos:
        lista.avisos.append(f"{lista.repetidos} número(s) repetido(s) no arquivo; cada um vale uma vez só.")
    anos = {n[2:4] for n in lista.numeros}
    if len(anos) > 1:
        lista.avisos.append("Há números de anos diferentes no arquivo (" + ", ".join(sorted(anos)) + ").")
    estados = {n[:2] for n in lista.numeros}
    if len(estados) > 1:
        lista.avisos.append("Há números de mais de um estado no arquivo (" + ", ".join(sorted(estados)) + ").")
    desconhecidos = sum(1 for n in lista.numeros if tipo_da_numeracao(n) == "desconhecido")
    if desconhecidos:
        lista.avisos.append(f"{desconhecidos} número(s) com quinto dígito desconhecido não serão usados.")
    return lista


def ler_arquivo(caminho: Path) -> ListaNumeros:
    bruto = Path(caminho).read_bytes()
    for codificacao in ("utf-8-sig", "cp1252"):
        try:
            return ler_texto(bruto.decode(codificacao))
        except UnicodeDecodeError:
            continue
    return ler_texto(bruto.decode("latin-1"))
