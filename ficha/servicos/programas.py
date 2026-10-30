"""Programa de pagamento da APAC: a série (quinto dígito) que o SIGTAP não decide sozinho.

Alguns procedimentos podem ser pagos por mais de um programa, e o quinto dígito do número diz qual. O digitador escolhe entre as
opções que valem para o procedimento (lista em ``docs/APAC_TIPOS_POR_PROCEDIMENTO.csv``). A série 9 (Agora Tem Especialistas,
Créditos Financeiros) também exige a fonte orçamentária e o CPF do paciente (só indígena pode usar o CNS), conforme as notas
03.17 e 03.21 do APAC. O campo de emendas parlamentares não é mais usado nessa série (nota 03.19).
"""
from __future__ import annotations

from typing import Any, Dict, List

from penna.numeracao.indefinidos import CIRURGIA_AMBULATORIAL, IMAGEM_E_PMAE, RADIOTERAPIA

from .normalizacao import so_digitos

TIPO_DA_SERIE = {"2": "comum", "6": "cirurgia", "7": "oci", "9": "creditos"}
ROTULOS = {
    "2": "Comum (2)", "6": "Cirurgia eletiva (6)", "7": "Mais Acesso a Especialistas (7)",
    "9": "Agora Tem Especialistas, Créditos Financeiros (9)",
}
FONTES = {
    "01": "Serviço de saúde da atenção especializada",
    "02": "Equipes volantes da atenção especializada",
    "03": "Crédito financeiro: parcelas vencidas e vincendas",
    "04": "Crédito financeiro: transação tributária",
}
RACA_INDIGENA = "05"


def opcoes(codigo: str) -> List[Dict[str, str]]:
    """As séries entre as quais o digitador escolhe para o procedimento (lista vazia: o programa decide sozinho)."""
    base = so_digitos(codigo)[:9]
    if base in IMAGEM_E_PMAE:
        series = ("7", "9")
    elif base in CIRURGIA_AMBULATORIAL:
        series = ("6", "9")
    elif base in RADIOTERAPIA:
        series = ("2", "9")
    else:
        return []
    return [{"serie": s, "rotulo": ROTULOS[s]} for s in series]


def fontes() -> List[Dict[str, str]]:
    return [{"codigo": c, "rotulo": r} for c, r in FONTES.items()]


def problemas_da_serie(serie: str, fonte: str, paciente: Dict[str, Any]) -> List[str]:
    """O que falta para a série 9 poder receber número (as demais séries não pedem nada a mais)."""
    if serie != "9":
        return []
    problemas = []
    if fonte not in FONTES:
        problemas.append("A série 9 exige a fonte orçamentária.")
    if not paciente.get("cpf") and paciente.get("raca") != RACA_INDIGENA:
        problemas.append("A série 9 exige o CPF do paciente (só indígena pode usar o CNS).")
    return problemas
