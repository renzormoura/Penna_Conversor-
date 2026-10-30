"""Leitura dos TXT com as numerações de APAC.

O arquivo que a Secretaria entrega tem um cabeçalho (``Distribuição de APAC OCI (Competência: 02/2026 - Quantidade: 420)``,
``Município: ...``) e depois os números de 13 dígitos, vários por linha, separados por ``|`` e com o dígito verificador depois de
um hífen (``332670058192-0``). Um arquivo por tipo (comum, eletiva, OCI, AIH eletiva); o programa junta quantos forem soltos.
Também lê o formato simples de um número por linha.
"""
from __future__ import annotations

import re
import unicodedata
from collections import Counter
from dataclasses import dataclass, field
from pathlib import Path
from typing import Dict, List, Optional, Set

from .tipos import tipo_da_numeracao

_CABECALHO = re.compile(
    r"Distribui\w+\s+de\s+(?P<titulo>.+?)\s*\(\s*Compet\w+:\s*(?P<mes>\d{2})/(?P<ano>\d{4})\s*-\s*Quantidade:\s*(?P<qtd>\d+)\s*\)", re.I)
_QUINTOS_DO_TITULO = {"APAC COMUM": "2", "APAC ELETIVA": "6", "APAC OCI": "7", "AIH COMUM": "1", "AIH ELETIVA": "5"}


def dv_confere(numero: str) -> bool:
    """Dígito verificador: os 12 primeiros dígitos, lidos como um número, módulo 11 (10 vira 0).

    Conferido contra 721 numerações reais entregues pela Secretaria (comum, eletiva, OCI e AIH eletiva), sem nenhuma exceção.
    """
    return len(numero) == 13 and numero.isdigit() and (int(numero[:12]) % 11) % 10 == int(numero[12])


def _sem_acento(texto: str) -> str:
    return "".join(c for c in unicodedata.normalize("NFD", texto) if unicodedata.category(c) != "Mn").lower()


@dataclass
class ArquivoNumeros:
    """O que se sabe de um TXT recebido (para mostrar na tela)."""

    nome: str = ""
    titulo: str = ""              # "APAC OCI", "APAC Comum"...
    competencia: str = ""         # AAAAMM, se o cabeçalho trouxe
    declarada: Optional[int] = None
    lidos: int = 0
    ja_utilizado: bool = False    # o nome do arquivo diz "JA UTILIZADA": os números não são distribuídos


@dataclass
class ListaNumeros:
    """Números válidos (na ordem em que foram lidos) e o que não deu para aproveitar."""

    numeros: List[str] = field(default_factory=list)
    ja_utilizados: Set[str] = field(default_factory=set)
    arquivos: List[ArquivoNumeros] = field(default_factory=list)
    repetidos: int = 0
    invalidas: int = 0
    dv_errado: int = 0
    avisos: List[str] = field(default_factory=list)

    def __len__(self) -> int:
        return len(self.numeros)

    def por_tipo(self) -> Dict[str, List[str]]:
        saida: Dict[str, List[str]] = {}
        for numero in self.numeros:
            saida.setdefault(tipo_da_numeracao(numero), []).append(numero)
        return saida

    def contagem(self) -> Dict[str, int]:
        """Números ainda disponíveis por tipo (os de arquivos já utilizados não contam)."""
        return dict(Counter(tipo_da_numeracao(n) for n in self.numeros if n not in self.ja_utilizados))

    def competencias(self) -> List[str]:
        return sorted({a.competencia for a in self.arquivos if a.competencia})

    def juntar(self, outra: "ListaNumeros") -> "ListaNumeros":
        """Nova lista com os dois conjuntos; número que já estava na primeira não entra de novo."""
        junta = ListaNumeros(
            numeros=list(self.numeros), ja_utilizados=set(self.ja_utilizados), arquivos=list(self.arquivos),
            repetidos=self.repetidos, invalidas=self.invalidas, dv_errado=self.dv_errado,
            avisos=[a for a in self.avisos if "repetido" not in a and "competências diferentes" not in a])
        existentes = set(junta.numeros)
        for numero in outra.numeros:
            if numero in existentes:
                junta.repetidos += 1
                continue
            existentes.add(numero)
            junta.numeros.append(numero)
        junta.ja_utilizados |= {n for n in outra.ja_utilizados if n in existentes}
        junta.arquivos.extend(outra.arquivos)
        junta.invalidas += outra.invalidas
        junta.dv_errado += outra.dv_errado
        junta.avisos += [a for a in outra.avisos if a not in junta.avisos and "repetido" not in a]
        if junta.repetidos:
            junta.avisos.append(f"{junta.repetidos} número(s) repetido(s); cada um vale uma vez só.")
        competencias = junta.competencias()
        if len(competencias) > 1:
            junta.avisos.append("Os arquivos são de competências diferentes (" + ", ".join(f"{c[4:]}/{c[:4]}" for c in competencias) + ").")
        return junta


def ler_texto(texto: str, nome: str = "", ja_utilizado: bool = False) -> ListaNumeros:
    """Lê o conteúdo de um TXT. Linhas só de texto (cabeçalho, município) não são números e são ignoradas."""
    lista = ListaNumeros()
    info = ArquivoNumeros(nome=nome, ja_utilizado=ja_utilizado)
    lista.arquivos.append(info)
    vistos: Set[str] = set()
    for bruta in (texto or "").splitlines():
        linha = bruta.strip().lstrip("﻿").strip('"').strip()
        if not linha or linha.startswith("#"):
            continue
        cabecalho = _CABECALHO.search(linha)
        if cabecalho:
            info.titulo = cabecalho.group("titulo").strip()
            info.competencia = cabecalho.group("ano") + cabecalho.group("mes")
            info.declarada = int(cabecalho.group("qtd"))
            continue
        if re.search(r"[A-Za-zÀ-ÿ]", linha):
            continue                                   # município e outras linhas de texto
        for pedaco in linha.split("|"):
            digitos = re.sub(r"\D", "", pedaco)
            if not digitos:
                continue
            if len(digitos) != 13:
                lista.invalidas += 1
            elif not dv_confere(digitos):
                lista.dv_errado += 1
            elif digitos in vistos:
                lista.repetidos += 1
            else:
                vistos.add(digitos)
                lista.numeros.append(digitos)
    info.lidos = len(lista.numeros)
    if ja_utilizado:
        lista.ja_utilizados = set(lista.numeros)
    if lista.invalidas:
        lista.avisos.append(f"{lista.invalidas} trecho(s) não são um número de 13 dígitos e foram ignorados.")
    if lista.dv_errado:
        lista.avisos.append(f"{lista.dv_errado} número(s) com dígito verificador que não confere foram ignorados.")
    if lista.repetidos:
        lista.avisos.append(f"{lista.repetidos} número(s) repetido(s) no arquivo; cada um vale uma vez só.")
    if info.declarada is not None and info.declarada != info.lidos:
        lista.avisos.append(f"O cabeçalho diz {info.declarada} números, mas li {info.lidos}.")
    esperado = _QUINTOS_DO_TITULO.get(re.sub(r"\s+", " ", info.titulo).upper())
    if esperado and any(n[4] != esperado for n in lista.numeros):
        lista.avisos.append(f"Há números que não são de {info.titulo} (o quinto dígito deveria ser {esperado}).")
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
    caminho = Path(caminho)
    bruto = caminho.read_bytes()
    for codificacao in ("utf-8-sig", "cp1252"):
        try:
            texto = bruto.decode(codificacao)
            break
        except UnicodeDecodeError:
            continue
    else:
        texto = bruto.decode("latin-1")
    return ler_texto(texto, caminho.name, "utilizad" in _sem_acento(caminho.stem))
