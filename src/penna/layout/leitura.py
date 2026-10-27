"""Leitura do TXT APAC-MAG já gerado: devolve linhas no formato da planilha, só com o necessário para o resumo.

É o caminho inverso de :mod:`penna.layout.body`: as posições vêm da própria ordem dos campos de
:class:`~penna.layout.body.ApacBody`, então uma mudança de layout vale para a escrita e para a leitura.
Só saem procedimentos, quantidades, nascimento, sexo e município; nome, CPF, CNS e endereço não são lidos.
"""
from __future__ import annotations

from dataclasses import fields
from functools import lru_cache
from typing import Any, Dict, List, Tuple

from .body import ApacBody, body_from_row
from .constants import COMPETENCIA_INDEFINIDA, MAX_PROCEDIMENTOS_SECUNDARIOS

Row = Dict[str, Any]


class TxtInvalido(ValueError):
    """O arquivo não tem a estrutura de um TXT APAC-MAG."""


@lru_cache(maxsize=1)
def _posicoes() -> Dict[str, Tuple[int, int]]:
    """Início e fim de cada campo do bloco 14 (o ``14`` do começo ocupa as duas primeiras posições)."""
    exemplo = body_from_row({})
    posicoes: Dict[str, Tuple[int, int]] = {}
    inicio = 2
    for campo in fields(ApacBody):
        fim = inicio + len(getattr(exemplo, campo.name))
        posicoes[campo.name] = (inicio, fim)
        inicio = fim
    return posicoes


def _campo(linha: str, nome: str) -> str:
    inicio, fim = _posicoes()[nome]
    return linha[inicio:fim].strip()


def ler_txt_apac(texto: str) -> Tuple[str, List[Row]]:
    """(competência ``AAAAMM``, uma linha por APAC). Levanta :class:`TxtInvalido` se não houver nenhuma APAC."""
    apacs: List[Row] = []
    por_numero: Dict[str, Row] = {}
    competencia = ""
    for linha in texto.splitlines():
        tipo = linha[:2]
        if tipo == "14" and len(linha) >= 100:
            numero = _campo(linha, "numero_apac")
            comp = _campo(linha, "competencia")
            if not competencia and comp and comp != COMPETENCIA_INDEFINIDA:
                competencia = comp
            registro: Row = {
                "Numero_Apac": numero, "Data_Nascimento": _campo(linha, "data_nascimento"), "Sexo": _campo(linha, "sexo"),
                "IBGE": _campo(linha, "ibge"), "Cod_Procedimento": _campo(linha, "procedimento_principal"), "Quantidade": "",
            }
            apacs.append(registro)
            por_numero[numero] = registro
        elif tipo == "13" and len(linha) >= 44:
            registro = por_numero.get(linha[8:21].strip())
            if registro is None:
                continue
            codigo, quantidade = linha[21:31].strip(), linha[37:44].strip()
            if registro["Quantidade"] == "" and codigo == registro["Cod_Procedimento"]:
                registro["Quantidade"] = quantidade
                continue
            usados = sum(1 for k in registro if k.startswith("Sec") and k.endswith("_Cod_Procedimento"))
            if usados < MAX_PROCEDIMENTOS_SECUNDARIOS:
                registro[f"Sec{usados + 1}_Cod_Procedimento"] = codigo
                registro[f"Sec{usados + 1}_Quantidade"] = quantidade
    if not apacs:
        raise TxtInvalido("O arquivo não tem nenhuma APAC no formato do TXT APAC-MAG.")
    return competencia, apacs
