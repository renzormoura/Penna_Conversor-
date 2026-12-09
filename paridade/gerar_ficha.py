"""Vetores dos servicos da ficha (F4): normalizacao e senhas. Uso: ``python -m paridade.gerar_ficha``.

Os dados sao inventados. Os hashes de senha sao os do ``ficha.servicos.usuarios`` (scrypt): o Java tem de gerar o mesmo
hash e aceitar os que o Python gravou.
"""
from __future__ import annotations

import json
from datetime import date, datetime
from pathlib import Path

from ficha.servicos import normalizacao as n
from ficha.servicos import usuarios

PASTA = Path(__file__).parent / "esperado" / "vetores" / "ficha"

TEXTOS = ["", " ", "José da Silva", "  MARIA   DE  LOURDES ", "João-Pedro d'Ávila Jr.", "ÀÉÎÕÜ çÇ ñ", "ábc", "x1 y2", "Ana e Bia dos Santos",
          "Ünïcödé 123", "de da do", "٠١", "tab\tnova\nlinha", "Ａｂｃ"]
NUMEROS = ["", "123", "12345678901", "529.982.247-25", "52998224725", "11111111111", "00000000000", "1234567", "12345-678", "123456",
           "012.345.678-90", "abc", "898001160660001", "70000000000005", "123456789012345", "٣٤"]
DATAS = ["", "10/06/2026", "2026-06-10", "10062026", "20260610", "31/02/2026", "1899-01-01", "2101-01-01", "10/06/26", "  20260610 ",
         "2026-06-10 00:00:00", " 2026-06-10 10:30", " 20260610 ", "29/02/2024", "29/02/2023", "00/00/0000", "abc", "2026-6-10"]


def _casos():
    saida = []
    for f in ("so_digitos", "sem_acento", "normalizar_nome", "palavras_do_nome", "normalizar_cpf", "cpf_valido", "normalizar_cns",
              "cns_valido", "normalizar_cep", "cep_valido", "normalizar_data", "data_br"):
        entradas = TEXTOS if f in ("sem_acento", "normalizar_nome", "palavras_do_nome") else NUMEROS + DATAS if f != "normalizar_data" else DATAS
        if f == "data_br":
            entradas = ["20260610", "2026061", "abcdefgh", "", "20261301"]
        for e in entradas:
            saida.append({"funcao": f, "entrada": e, "saida": getattr(n, f)(e)})
    saida.append({"funcao": "normalizar_data", "entrada": {"data": "2026-06-10"}, "saida": n.normalizar_data(date(2026, 6, 10))})
    saida.append({"funcao": "normalizar_data", "entrada": {"datahora": "2026-06-10T08:09:10"}, "saida": n.normalizar_data(datetime(2026, 6, 10, 8, 9, 10))})
    saida.append({"funcao": "so_digitos", "entrada": None, "saida": n.so_digitos(None)})
    saida.append({"funcao": "normalizar_nome", "entrada": None, "saida": n.normalizar_nome(None)})
    return saida


def _senhas():
    saida = []
    for senha, sal in [("senha-de-teste-1", bytes(range(16))), ("Ação ñ ü 日本", b"\x01" * 16), ("", b"\xff" * 16), ("x" * 200, b"\0" * 16)]:
        saida.append({"senha": senha, "sal": sal.hex(), "hash": usuarios._hash(senha, sal)})
    return saida


def gerar() -> None:
    PASTA.mkdir(parents=True, exist_ok=True)
    for nome, dados in (("normalizacao", _casos()), ("senhas", _senhas())):
        (PASTA / f"{nome}.json").write_text(json.dumps(dados, ensure_ascii=False, indent=1) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    gerar()
