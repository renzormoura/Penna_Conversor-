"""Conferência das fichas com **as mesmas regras do Conversor** (validação APAC-MAG, somente leitura).

Aceita as linhas no formato da planilha (colunas do Conversor) e devolve o relatório de consistência, de modo que o erro
aparece na hora da digitação e não só na hora de gerar o TXT.
"""
from __future__ import annotations

from dataclasses import replace
from typing import Any, Dict, List, Sequence

import pandas as pd

from penna.layout import COLUNAS_PLANILHA
from penna.services.validation import resolver_sigtap
from penna.validation import Ocorrencia, ResultadoValidacao, resumo, validar_planilha
from penna.validation.model import ERR

Linha = Dict[str, Any]

# Regras que o Conversor só avisa enquanto não há amostra do APAC (planilhas antigas); a ficha é dado novo e as trata como erro.
CODIGOS_DE_IDENTIFICACAO = frozenset({"010093", "010094", "010095", "010096"})


def tabela(linhas: Sequence[Linha]) -> pd.DataFrame:
    """As linhas como o Conversor as lê do Excel: todas as colunas esperadas, tudo como texto."""
    df = pd.DataFrame([{k: ("" if v is None else str(v)) for k, v in linha.items()} for linha in linhas], dtype=str)
    for coluna in COLUNAS_PLANILHA:
        if coluna not in df.columns:
            df[coluna] = ""
    return df.fillna("")


def validar(linhas: Sequence[Linha], competencia: str = "") -> ResultadoValidacao:
    """Relatório de consistência das linhas (ERR bloqueia a geração do TXT; AVS só avisa)."""
    df = tabela(linhas)
    sigtap = resolver_sigtap("", competencia)
    resultado = validar_planilha(df, sigtap_competencia=sigtap or None)
    promovidas = ResultadoValidacao(
        (replace(o, tipo=ERR) if o.cod in CODIGOS_DE_IDENTIFICACAO else o for o in resultado), resultado.regras_desativadas)
    return promovidas


def como_dicts(ocorrencias: Sequence[Ocorrencia]) -> List[Dict[str, Any]]:
    """Para a tela: tipo, número da APAC, código e descrição."""
    return [{"tipo": o.tipo, "apac": o.num_apac, "codigo": o.cod, "descricao": o.descricao, "bloqueia": o.bloqueia}
            for o in sorted(ocorrencias, key=lambda o: (o.tipo != "ERR", o.num_apac))]


def contagem(ocorrencias: Sequence[Ocorrencia]) -> Dict[str, int]:
    erros, avisos = resumo(ocorrencias)
    return {"erros": erros, "avisos": avisos}
