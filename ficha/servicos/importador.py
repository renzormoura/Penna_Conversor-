"""Importa o Excel gigante (histórico de pacientes) para o banco (D-20, R-07).

Roda **na máquina do usuário** e devolve só **contagens** (nenhum dado de pessoa vai para o relatório). O Excel não é
alterado. Quando a mesma pessoa aparece várias vezes, vale a linha **mais recente** (pela competência; empate: a última
da planilha). Sem CPF não existe paciente (D-25): essas linhas são contadas e puladas.
"""
from __future__ import annotations

import sqlite3
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional

from penna.core import resolve_competence, resolve_row_value
from penna.layout import carregar_planilha

from ..dados import transacao
from . import auditoria, pacientes
from .normalizacao import cep_valido, cns_valido, cpf_valido, normalizar_cep, normalizar_cns, normalizar_cpf, normalizar_data

Progresso = Callable[[str, str], None]
LOTE = 500

# coluna do banco -> nomes aceitos na planilha (o primeiro é o do Conversor)
COLUNAS: Dict[str, tuple] = {
    "cpf": ("Cpf_Paciente", "CPF", "Cpf"), "cns": ("Cns_Paciente", "CNS", "Cns"), "nome": ("Nome_Paciente", "Nome", "Paciente"),
    "mae": ("Nome_Da_Mae", "Nome_Mae", "Mae"), "nascimento": ("Data_Nascimento", "Nascimento"), "sexo": ("Sexo",),
    "raca": ("Raca", "Raça"), "etnia": ("Etnia",), "nacionalidade": ("Nacionalidade",), "situacao_rua": ("Situacao_De_Rua",),
    "cep": ("Cep", "CEP"), "logradouro": ("Rua", "Endereco", "Endereço"), "cod_logradouro": ("Codigo_Logradouro", "Logradouro"),
    "numero": ("Numero_Endereco", "Numero"), "complemento": ("Complemento",), "bairro": ("Bairro",),
    "municipio_ibge": ("Codigo_Municipio", "IBGE"), "municipio_nome": ("Nome_Municipio", "Municipio", "Município"),
    "telefone": ("Telefone", "Fone"), "email": ("Email", "E-mail"), "prontuario": ("No_Prontuario", "Prontuario"),
    "responsavel": ("Nome_Do_Responsavel", "Responsavel"),
}


@dataclass
class Relatorio:
    """Só números: o que entrou, o que foi pulado e a qualidade dos dados."""

    linhas: int = 0
    pacientes_novos: int = 0
    pacientes_atualizados: int = 0
    sem_cpf: int = 0
    cpf_invalido: int = 0
    repetidos_unidos: int = 0
    cns_invalido_removido: int = 0
    data_invalida: int = 0
    cep_invalido_removido: int = 0
    sem_mae: int = 0
    linhas_puladas: List[int] = field(default_factory=list)   # números de linha do Excel (para o usuário corrigir lá)

    def como_dict(self) -> Dict[str, Any]:
        return {**self.__dict__, "linhas_puladas": self.linhas_puladas[:200], "total_puladas": len(self.linhas_puladas)}


def _de_linha(row: Dict[str, Any]) -> Dict[str, str]:
    return {campo: resolve_row_value(row, *nomes) for campo, nomes in COLUNAS.items()}


def importar(
    con: sqlite3.Connection, caminho: Path, usuario: str = "importacao", progresso: Optional[Progresso] = None,
) -> Relatorio:
    """Lê o Excel e grava os pacientes. Pode ser repetido: quem já existe é só atualizado."""
    progresso = progresso or (lambda titulo, detalhe="": None)
    progresso("Lendo o Excel…", Path(caminho).name)
    df = carregar_planilha(Path(caminho))
    relatorio = Relatorio(linhas=len(df))

    escolhidos: Dict[str, tuple] = {}     # cpf -> (competência, ordem, dados)
    for ordem, (indice, serie) in enumerate(df.iterrows()):
        row = serie.to_dict()
        dados = _de_linha(row)
        cpf = normalizar_cpf(dados["cpf"])
        if not cpf:
            relatorio.sem_cpf += 1
            relatorio.linhas_puladas.append(int(indice) + 2)
            continue
        if not cpf_valido(cpf):
            relatorio.cpf_invalido += 1
            relatorio.linhas_puladas.append(int(indice) + 2)
            continue
        dados["cpf"] = cpf
        chave = (resolve_competence(row), ordem)
        if cpf in escolhidos:
            relatorio.repetidos_unidos += 1
            if chave < escolhidos[cpf][0]:
                continue
        escolhidos[cpf] = (chave, dados)

    total = len(escolhidos)
    itens = list(escolhidos.values())
    for inicio in range(0, total, LOTE):
        progresso("Gravando os pacientes…", f"{min(inicio + LOTE, total)}/{total}")
        with transacao(con):
            for _, dados in itens[inicio:inicio + LOTE]:
                _limpar_qualidade(dados, relatorio)
                _, criado = pacientes.salvar(con, dados, usuario, origem="importacao", validar_antes=False, auditar=False)
                if criado:
                    relatorio.pacientes_novos += 1
                else:
                    relatorio.pacientes_atualizados += 1
    with transacao(con):
        auditoria.registrar(con, usuario, "importacao", Path(caminho).name, "importar", depois=relatorio.como_dict())
    return relatorio


def _limpar_qualidade(dados: Dict[str, str], relatorio: Relatorio) -> None:
    """Tira o que está claramente errado (e conta), para o cadastro não nascer sujo."""
    if dados["cns"] and not cns_valido(normalizar_cns(dados["cns"])):
        dados["cns"] = ""
        relatorio.cns_invalido_removido += 1
    nascimento = normalizar_data(dados["nascimento"])
    if dados["nascimento"] and not nascimento:
        relatorio.data_invalida += 1
    dados["nascimento"] = nascimento
    if dados["cep"] and not cep_valido(normalizar_cep(dados["cep"])):
        dados["cep"] = ""
        relatorio.cep_invalido_removido += 1
    if not dados["mae"]:
        relatorio.sem_mae += 1
    if not dados["nome"]:
        dados["nome"] = "SEM NOME"
