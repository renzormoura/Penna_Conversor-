"""Gera uma planilha FICTÍCIA de APACs para testar o envio à Secretaria (sem dado real de ninguém).

    python relay/gerar_planilha_ficticia.py [saida.xlsx] [quantidade]

As linhas partem da linha de referência dos testes e variam sexo, idade e município para o dashboard ter o que mostrar.
"""
from __future__ import annotations

import sys
from pathlib import Path

import pandas as pd

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from penna.layout import COLUNAS_PLANILHA  # noqa: E402
from tests.test_golden_txt import LINHA_REFERENCIA  # noqa: E402

NASCIMENTOS = ("19400615", "19551102", "19680321", "19790818", "19850127", "19930904", "20000512", "20110730")
MUNICIPIOS = (("3302809", 5), ("3304557", 2), ("3301009", 1))   # pesos: o primeiro predomina


def gerar(quantidade: int) -> pd.DataFrame:
    municipios = [codigo for codigo, peso in MUNICIPIOS for _ in range(peso)]
    linhas = []
    for i in range(quantidade):
        linha = dict(LINHA_REFERENCIA)
        linha["Numero_Apac"] = f"33267000{i + 1:05d}"
        linha["Data_Nascimento"] = NASCIMENTOS[i % len(NASCIMENTOS)]
        linha["Sexo"] = "F" if i % 3 else "M"
        linha["IBGE"] = municipios[i % len(municipios)]
        linha["Codigo_Municipio"] = municipios[i % len(municipios)][:6]
        linhas.append(linha)
    colunas = list(dict.fromkeys([*COLUNAS_PLANILHA, *LINHA_REFERENCIA]))
    return pd.DataFrame(linhas, columns=colunas)


def main() -> None:
    saida = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("planilha_ficticia.xlsx")
    quantidade = int(sys.argv[2]) if len(sys.argv) > 2 else 120
    gerar(quantidade).to_excel(saida, index=False)
    print(f"{quantidade} APAC(s) fictícia(s) em {saida.resolve()}")


if __name__ == "__main__":
    main()
