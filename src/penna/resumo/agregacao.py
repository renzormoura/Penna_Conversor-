"""Agregação da planilha em um resumo SEM dados de pessoas (contrato, seção 3.1).

Entra a planilha (uma linha por APAC); sai apenas contagem por procedimento, faixa etária, sexo e
município. CPF, CNS, nomes, endereço, número da APAC e datas exatas nunca chegam ao resultado.

Células pequenas identificam pessoas ("1 mulher de 92 anos naquele bairro"), então são agrupadas em
duas etapas até atingirem o mínimo: primeiro some a faixa etária e o sexo, depois o município.
"""
from __future__ import annotations

import json
from collections import defaultdict
from datetime import datetime
from typing import Any, Dict, Iterable, List, Mapping, Tuple

from penna.core import digits, normalize_code, normalize_date, resolve_row_value

ESQUEMA = 1
MINIMO_POR_CELULA = 5
MAX_SECUNDARIOS = 9
NAO_INFORMADO = "ND"
AGRUPADO = "*"
_FAIXAS = ((4, "0-4"), (14, "5-14"), (19, "15-19"), (39, "20-39"), (59, "40-59"))
_FAIXA_IDOSO = "60+"

Chave = Tuple[str, str, str, str]  # procedimento, faixa, sexo, município


def faixa_etaria(nascimento: Any, competencia: str) -> str:
    """Faixa etária na competência (mês a mês, como o validador); ``ND`` se a data ou a idade não servirem."""
    data = normalize_date(nascimento)
    if len(data) != 8 or len(competencia) < 6 or not competencia[:6].isdigit():
        return NAO_INFORMADO
    ano_ref, mes_ref = int(competencia[:4]), int(competencia[4:6])
    idade = ano_ref - int(data[:4]) - (1 if mes_ref < int(data[4:6]) else 0)
    if idade < 0 or idade > 130:
        return NAO_INFORMADO
    for limite, rotulo in _FAIXAS:
        if idade <= limite:
            return rotulo
    return _FAIXA_IDOSO


def _sexo(linha: Mapping[str, Any]) -> str:
    valor = resolve_row_value(dict(linha), "Sexo").upper()[:1]
    return valor if valor in ("M", "F") else NAO_INFORMADO


def _municipio(linha: Mapping[str, Any]) -> str:
    codigo = digits(resolve_row_value(dict(linha), "IBGE", "Codigo_Municipio"))
    return codigo[:6] if len(codigo) >= 6 else NAO_INFORMADO


def _procedimentos(linha: Mapping[str, Any]) -> Dict[str, int]:
    """Código (10 dígitos) -> quantidade somada, do principal e dos secundários da linha."""
    linha = dict(linha)
    pares = [("Cod_Procedimento", "Quantidade")]
    pares += [(f"Sec{i}_Cod_Procedimento", f"Sec{i}_Quantidade") for i in range(1, MAX_SECUNDARIOS + 1)]
    somas: Dict[str, int] = defaultdict(int)
    for coluna_codigo, coluna_qtde in pares:
        codigo = normalize_code(resolve_row_value(linha, coluna_codigo), 10)
        if len(codigo) != 10:
            continue
        qtde = digits(resolve_row_value(linha, coluna_qtde))
        somas[codigo] += int(qtde) if qtde else 0
    return dict(somas)


def _somar(destino: Dict[Chave, List[int]], chave: Chave, apacs: int, qtde: int) -> None:
    acumulado = destino.setdefault(chave, [0, 0])
    acumulado[0] += apacs
    acumulado[1] += qtde


def agrupar_celulas_pequenas(celulas: Dict[Chave, List[int]], minimo: int = MINIMO_POR_CELULA) -> Dict[Chave, List[int]]:
    """Mantém as células com ``apacs >= minimo`` e funde as demais, primeiro sem faixa/sexo e depois sem município."""
    final: Dict[Chave, List[int]] = {}
    sem_demografia: Dict[Chave, List[int]] = {}
    for (proc, faixa, sexo, municipio), (apacs, qtde) in celulas.items():
        if apacs >= minimo:
            _somar(final, (proc, faixa, sexo, municipio), apacs, qtde)
        else:
            _somar(sem_demografia, (proc, AGRUPADO, AGRUPADO, municipio), apacs, qtde)
    for (proc, faixa, sexo, municipio), (apacs, qtde) in sem_demografia.items():
        if apacs >= minimo:
            _somar(final, (proc, faixa, sexo, municipio), apacs, qtde)
        else:
            _somar(final, (proc, AGRUPADO, AGRUPADO, AGRUPADO), apacs, qtde)
    return final


def agregar(
    linhas: Iterable[Mapping[str, Any]],
    competencia: str,
    *,
    app: str = "penna-conversor",
    responsavel: str = "",
    minimo: int = MINIMO_POR_CELULA,
    agora: datetime | None = None,
) -> Dict[str, Any]:
    """Resumo agregado da competência (dicionário pronto para serializar em JSON)."""
    celulas: Dict[Chave, List[int]] = {}
    total_apacs = total_qtde = 0
    for linha in linhas:
        procedimentos = _procedimentos(linha)
        if not procedimentos:
            continue
        faixa = faixa_etaria(resolve_row_value(dict(linha), "Data_Nascimento"), competencia)
        sexo, municipio = _sexo(linha), _municipio(linha)
        total_apacs += 1
        for codigo, qtde in procedimentos.items():
            _somar(celulas, (codigo, faixa, sexo, municipio), 1, qtde)
            total_qtde += qtde
    final = agrupar_celulas_pequenas(celulas, minimo)
    momento = (agora or datetime.now().astimezone()).isoformat(timespec="seconds")
    return {
        "esquema": ESQUEMA,
        "cmpt": competencia[:6],
        "gerado_em": momento,
        "app": app,
        "responsavel": responsavel[:60],
        "totais": {"apacs": total_apacs, "qtde": total_qtde},
        "linhas": [
            {"proc": proc, "faixa": faixa, "sexo": sexo, "municipio": municipio, "apacs": apacs, "qtde": qtde}
            for (proc, faixa, sexo, municipio), (apacs, qtde) in sorted(final.items())
        ],
    }


def para_bytes(resumo: Mapping[str, Any]) -> bytes:
    """JSON compacto em UTF-8, o conteúdo que vai cifrado no pacote."""
    return json.dumps(resumo, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
