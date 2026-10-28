"""Dados **fictícios** para os testes da ficha (nenhuma pessoa real; CPFs e CNS gerados por fórmula)."""
from __future__ import annotations

import itertools
from typing import Dict


def cpf_com_digitos(base9: str) -> str:
    """CPF válido a partir de 9 dígitos (calcula os dois verificadores)."""
    digitos = [int(c) for c in base9]
    for tamanho in (9, 10):
        soma = sum(d * (tamanho + 1 - i) for i, d in enumerate(digitos[:tamanho]))
        digitos.append((soma * 10 % 11) % 10)
    return "".join(str(d) for d in digitos)


def cns_provisorio(base14: str) -> str:
    """CNS provisório válido (começa com 7, 8 ou 9): ajusta os últimos dígitos até a soma ponderada fechar em 0 módulo 11."""
    for ajuste in range(10):
        base = base14[:-1] + str((int(base14[-1]) + ajuste) % 10)
        for ultimo in range(10):
            candidato = base + str(ultimo)
            if sum(int(c) * (15 - i) for i, c in enumerate(candidato)) % 11 == 0:
                return candidato
    raise ValueError("sem dígito possível")


_contador = itertools.count(1)
_NOMES = ["MARIA CLARA DE ALMEIDA", "JOAO PEDRO SANTOS", "ANA PAULA LIMA", "CARLOS EDUARDO SOUZA", "JULIA FERNANDES ROCHA"]


def paciente_ficticio(**mudancas: str) -> Dict[str, str]:
    """Paciente de mentira, com CPF único e válido a cada chamada."""
    n = next(_contador)
    dados = {
        "cpf": cpf_com_digitos(f"{100000000 + n:09d}"), "cns": "", "nome": _NOMES[n % len(_NOMES)] + f" {n}",
        "mae": "JOANA DE ALMEIDA", "nascimento": "19900315", "sexo": "F", "raca": "03", "nacionalidade": "10",
        "cep": "26700000", "logradouro": "RUA DAS FLORES", "cod_logradouro": "081", "numero": "100", "bairro": "CENTRO",
        "municipio_ibge": "330280", "municipio_nome": "MENDES", "telefone": "24999990000",
    }
    dados.update(mudancas)
    return dados
