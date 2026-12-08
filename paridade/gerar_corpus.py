"""Gera o corpus FICTÍCIO de planilhas do Conversor para a paridade Python x Java (F0 da migração, M-02).

Nenhum dado real: nomes inventados, CPF e CNS calculados por fórmula a partir de bases óbvias (000000001...), números
de APAC com prefixo fictício e o dígito verificador calculado aqui. As planilhas usam os mesmos cabeçalhos que o
Conversor lê (``penna.layout.COLUNAS_PLANILHA``).

Uso (na raiz do projeto):

    python -m paridade.gerar_corpus            # cria só as planilhas que faltam
    python -m paridade.gerar_corpus --refazer  # recria todas (mudança intencional do corpus)

Depois de mudar o corpus, gere de novo as saídas de referência: ``python -m paridade.gerar_esperado``.
"""
from __future__ import annotations

import argparse
import datetime as dt
from pathlib import Path
from typing import Any, Callable, Dict, List

from openpyxl import Workbook

from penna.layout import COLUNAS_PLANILHA

PASTA = Path(__file__).resolve().parent / "corpus"
Linha = Dict[str, Any]

# data fixa nas propriedades do arquivo: o mesmo corpus gera o mesmo conteúdo
_DATA_FIXA = dt.datetime(2026, 12, 7, 0, 0, 0)


# ---------------------------------------------------------------- identificadores fictícios (calculados)

def cpf(base9: str) -> str:
    """CPF com os dois dígitos verificadores calculados a partir de 9 dígitos."""
    d = [int(c) for c in base9]
    for tamanho in (9, 10):
        soma = sum(x * (tamanho + 1 - i) for i, x in enumerate(d[:tamanho]))
        d.append((soma * 10 % 11) % 10)
    return "".join(map(str, d))


def cns_provisorio(base14: str) -> str:
    """CNS provisório (começa com 7, 8 ou 9) cuja soma ponderada fecha em 0 módulo 11."""
    for ajuste in range(10):
        base = base14[:-1] + str((int(base14[-1]) + ajuste) % 10)
        for ultimo in range(10):
            candidato = base + str(ultimo)
            if sum(int(c) * (15 - i) for i, c in enumerate(candidato)) % 11 == 0:
                return candidato
    raise ValueError("sem dígito possível")


def apac(base12: str) -> str:
    """Número de APAC de 13 dígitos: os 12 primeiros módulo 11, com 10 virando 0 (regra confirmada em 30/10/2026)."""
    return base12 + str((int(base12) % 11) % 10)


def _apac_n(n: int) -> str:
    return apac(f"3326700{n:05d}")   # UF 33, ano 26, quinto 7 (OCI), sequência fictícia


# ---------------------------------------------------------------- linha base (mesma APAC do golden, com identificadores válidos)

def base(n: int = 1) -> Linha:
    return {
        "Competencia": "202606",
        "Numero_Apac": _apac_n(n),
        "Cnes_Executante": "1234567",
        "Nome_Paciente": f"PACIENTE FICTICIO {n:03d}",
        "Nome_Da_Mae": "MAE FICTICIA DA SILVA",
        "Data_Nascimento": "15061955",
        "Sexo": "M",
        "Raca": "01",
        "Cep": "01001000",
        "Logradouro": "081",
        "Rua": "RUA DAS FLORES",
        "Numero_Endereco": "340",
        "Complemento": "CASA 2",
        "Bairro": "CENTRO",
        "Codigo_Municipio": "3550308",
        "Telefone": "21987654321",
        "Email": "fulano@example.com",
        "Cpf_Paciente": cpf(f"{n:09d}"),
        "Cns_Paciente": cns_provisorio(f"7000000000{n:04d}"),
        "Cod_Procedimento": "0905010035",
        "Cbo": "225265",
        "Quantidade": "1",
        "Sec1_Cod_Procedimento": "0211060232",
        "Sec1_Cbo": "225265",
        "Sec1_Quantidade": "1",
        "Sec2_Cod_Procedimento": "0211060100",
        "Sec2_Cbo": "225265",
        "Sec2_Quantidade": "2",
        "Cid_Princ": "H40",
        "Inicio_Validade": "20260501",
        "Fim_Validade": "20260630",
        "Data_Solicitacao": "20260601",
        "Data_Autorizacao": "20260602",
        "Data_Alta_Obito": "20260630",
        "Motivo_Saida": "11",
        "Nome_Profissional": "PROFISSIONAL FICTICIO",
        "Medico_Cns": cns_provisorio("70000000009001"),
        "Autorizador_Nome": "AUTORIZADOR FICTICIO",
        "Autorizador_Cns": cns_provisorio("70000000009002"),
        "Cod_Orgao_Emiss": "M355030001",
    }


def _com(n: int, **mudancas: Any) -> Linha:
    linha = base(n)
    linha.update(mudancas)
    return linha


# ---------------------------------------------------------------- casos

def caso_referencia() -> List[Linha]:
    return [base(1)]


def caso_varias_apacs() -> List[Linha]:
    sem_secundarios = {f"Sec{i}_{c}": "" for i in (1, 2) for c in ("Cod_Procedimento", "Cbo", "Quantidade")}
    return [
        base(1),
        _com(2, Sexo="F", Raca="03"),
        _com(3, Complemento="", Email="", Telefone=""),
        _com(4, **sem_secundarios),
        _com(5, Quantidade="3", Sec2_Quantidade="5"),
        _com(6, Raca="05", Sexo="F", Motivo_Saida="12"),
    ]


def caso_textos() -> List[Linha]:
    longo = "MARIA " + "DE " * 12 + "ALCANTARA FRANCISCA ANTONIA JOAQUINA"
    return [
        _com(1, Nome_Paciente="JOÃO DA CONCEIÇÃO ÁVILA", Nome_Da_Mae="INÊS DE ÓRFÃ ÜBER", Rua="AVENIDA BRASÍLIA",
             Bairro="SÃO CRISTÓVÃO"),
        _com(2, Nome_Paciente="  jose   da  silva  ", Nome_Da_Mae="maria das dores", Rua="rua sem nome"),
        _com(3, Nome_Paciente=longo, Nome_Da_Mae=longo, Rua="RUA " + "MUITO " * 15 + "COMPRIDA",
             Complemento="BLOCO B APARTAMENTO 1203 FUNDOS COM ENTRADA PELA LATERAL"),
        _com(4, Nome_Paciente="ANA D'ÁVILA SANT'ANNA", Nome_Da_Mae="LUIZA FERREIRA-LIMA", Email="FULANO@EXAMPLE.COM"),
    ]


def caso_datas() -> List[Linha]:
    """Datas nos formatos que aparecem nas planilhas: texto, com barra, ISO, número de série e célula de data do Excel."""
    return [
        _com(1, Data_Nascimento="15/06/1955"),
        _com(2, Data_Nascimento="1955-06-15"),
        _com(4, Data_Nascimento=dt.datetime(1955, 6, 15)),    # célula de data do Excel
        _com(5, Data_Solicitacao="01/06/2026", Data_Autorizacao="02/06/2026", Data_Alta_Obito="30/06/2026"),
        _com(6, Inicio_Validade=dt.datetime(2026, 5, 1), Fim_Validade=dt.datetime(2026, 6, 30)),
    ]


def caso_identificacao() -> List[Linha]:
    """CPF e CNS em todas as combinações (os códigos 010093 a 010096 só avisam no Conversor)."""
    c7 = cpf("000000007")
    return [
        _com(1, Cpf_Paciente=f"{c7[:3]}.{c7[3:6]}.{c7[6:9]}-{c7[9:]}"),   # CPF com máscara
        _com(2, Cpf_Paciente=""),                                         # sem CPF, com CNS
        _com(3, Cpf_Paciente="00000000300"),                              # CPF inválido
        _com(4, Cns_Paciente=""),                                         # sem CNS
        _com(5, Cns_Paciente="700000000000000"),                          # CNS inválido
        _com(6, Cpf_Paciente="", Cns_Paciente=""),                        # sem os dois
        _com(7, Cns_Paciente=cns_provisorio("80000000000007")),           # CNS provisório começando com 8
    ]


def caso_erros() -> List[Linha]:
    """Linhas que bloqueiam o TXT: o Python só gera o relatório de consistência."""
    return [
        _com(1, Numero_Apac=""),
        _com(2, Cod_Procedimento="0000000000"),
        _com(3, Sexo="X"),
        _com(4, Cid_Princ=""),
        _com(5, Cep="123"),
        _com(6, Data_Nascimento="31/02/1955"),
        _com(7, Data_Nascimento=20255),   # número de série do Excel (célula numérica): o Python recusa (010025)
    ]


def caso_codigos() -> List[Linha]:
    """Uma linha mirando cada código do catálogo de validação (o relatório diz quais o Python de fato aponta)."""
    return [
        _com(1, Raca="77"),                                                   # 010027 raça inválida
        _com(2, Raca="99"),                                                   # 010096 raça 99
        _com(3, Logradouro="999"),                                            # 010032 logradouro inválido
        _com(4, Data_Solicitacao="20260601", Data_Nascimento="20260715"),     # 010042 solicitação antes do nascimento
        _com(5, Data_Alta_Obito="20260731"),                                  # 010083 encerramento depois do fim
        _com(6, Data_Autorizacao="99999999"),                                 # 010090 data inválida em outro campo
        _com(7, Rua="RUA\tCOM TABULACAO", Bairro="BAIRRO ŁODZ"),       # 010091 controle e letra fora do cp1252
        _com(8, Quantidade="999"),                                            # 000008 quantidade acima do máximo
        _com(9, Cid_Princ="Z999"),                                            # 010040 CID inexistente
        _com(10, Cid_Princ="N40", Sexo="F"),                                  # 010041 CID não permitido para o sexo
        _com(11, Data_Nascimento="19000101"),                                 # 000016 idade máxima
        _com(12, Cnes_Executante="7654321"),                                  # 030001 CNES executante
    ]


def caso_outro_mes() -> List[Linha]:
    """Competência de julho (extensão .JUL) e uma linha com competência divergente."""
    julho = {"Competencia": "202607", "Inicio_Validade": "20260601", "Fim_Validade": "20260731",
             "Data_Solicitacao": "20260701", "Data_Autorizacao": "20260702", "Data_Alta_Obito": "20260731"}
    return [_com(1, **julho), _com(2, **julho), _com(3)]


def caso_vazia() -> List[Linha]:
    return []


CASOS: Dict[str, Callable[[], List[Linha]]] = {
    "01_referencia": caso_referencia,
    "02_varias_apacs": caso_varias_apacs,
    "03_textos": caso_textos,
    "04_datas": caso_datas,
    "05_identificacao": caso_identificacao,
    "06_erros": caso_erros,
    "07_outro_mes": caso_outro_mes,
    "09_codigos": caso_codigos,
    "08_vazia": caso_vazia,
}


def escrever(caminho: Path, linhas: List[Linha]) -> None:
    colunas = ["Competencia", *COLUNAS_PLANILHA]
    wb = Workbook()
    ws = wb.active
    ws.title = "Planilha1"
    ws.append(colunas)
    for linha in linhas:
        desconhecidas = set(linha) - set(colunas)
        if desconhecidas:
            raise ValueError(f"colunas fora do layout: {sorted(desconhecidas)}")
        ws.append([linha.get(c, "") for c in colunas])
    wb.properties.creator = "paridade"
    wb.properties.created = wb.properties.modified = _DATA_FIXA
    caminho.parent.mkdir(parents=True, exist_ok=True)
    wb.save(caminho)


def main(argv: List[str] | None = None) -> None:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--refazer", action="store_true", help="recria todas as planilhas")
    args = parser.parse_args(argv)
    for nome, fazer in CASOS.items():
        destino = PASTA / f"{nome}.xlsx"
        if destino.exists() and not args.refazer:
            continue
        escrever(destino, fazer())
        print(f"gerado: {destino.relative_to(PASTA.parent.parent)}")


if __name__ == "__main__":
    main()
