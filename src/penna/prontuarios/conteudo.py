"""Conteúdo do prontuário: ``paciente -> células do modelo`` (puro, sem PDF)."""
from __future__ import annotations

import re
from typing import Any, Dict

from penna.cards.constants import RACAS, SEXOS, TIPOS_LOGRADOURO
from penna.cards.text import formatar_cpf, valor_texto


def _digitos(valor: str, tamanho: int) -> str:
    """Só os dígitos, com zeros à esquerda até ``tamanho`` (o Excel guarda CPF e CNS como número e perde os zeros)."""
    d = re.sub(r"\D", "", valor)
    return d.zfill(tamanho) if d and len(d) < tamanho else d


def _nascimento(dia: str, mes: str, ano: str) -> str:
    if not (dia and mes and ano):
        return ""
    return f"{dia.zfill(2)}/{mes.zfill(2)}/{ano}"


def _tipo_da_via(codigo: str) -> str:
    """Sigla do tipo da via (RUA, AV., EST.); código que o programa não conhece fica como veio na LISTAGEM."""
    sem_zeros = codigo.lstrip("0")
    return TIPOS_LOGRADOURO.get(sem_zeros, codigo)


def montar_prontuario(paciente: Dict[str, Any]) -> Dict[str, Any]:
    """Células do modelo preenchidas com os dados do paciente; o restante do prontuário fica em branco."""
    def p(coluna: str) -> str:
        return valor_texto(paciente.get(coluna))

    cpf = _digitos(p("CPF"), 11)
    sexo = p("SEXO").upper()
    cor = p("COR")
    celulas = {
        "A6": _digitos(p("CNS"), 15),
        "E6": _nascimento(p("DIA"), p("MES"), p("ANO")),
        "A9": formatar_cpf(cpf) if len(cpf) == 11 else cpf,
        "E9": SEXOS.get(sexo, sexo),
        "A12": p("NOME DO PACIENTE"),
        "E12": RACAS.get(cor, RACAS.get(cor.lstrip("0"), cor)),
        "A15": p("NOME DA MAE"),
        "E15": p("TELEFONE"),
        "A18": _tipo_da_via(p("LOGRADOURO")),
        "B18": p("ENDERECO"),
        "E18": p("PRONTUARIO"),
        "A19": p("NUMERO"),
        "B19": p("BAIRRO"),
        "D19": p("CIDADE"),
    }
    return {"sobrescritas": {ref: valor for ref, valor in celulas.items() if valor}, "ocultar": set(), "suprimir": set(),
            "extras": []}
