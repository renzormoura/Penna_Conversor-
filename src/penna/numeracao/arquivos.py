"""Arquivos que o usuário baixa: a planilha com a numeração preenchida e as listas de números que sobraram e que foram usados."""
from __future__ import annotations

from pathlib import Path
from typing import Iterable

from .distribuir import Distribuicao


def salvar_lista(numeros: Iterable[str], destino: Path) -> int:
    """Um número por linha (o mesmo formato que o programa lê); devolve quantos gravou."""
    numeros = list(numeros)
    Path(destino).write_text("".join(f"{n}\n" for n in numeros), encoding="utf-8")
    return len(numeros)


def salvar_planilha_numerada(origem: Path, distribuicao: Distribuicao, destino: Path) -> Path:
    """Cópia da planilha com ``Numero_Apac`` preenchido; o original nunca é alterado.

    ``.xlsx`` e ``.xlsm`` mantêm formatação e demais colunas (só as células de número mudam). ``.xls`` não pode ser regravado, então
    vira um ``.xlsx`` novo só com os dados lidos. Devolve o caminho realmente gravado.
    """
    origem, destino = Path(origem), Path(destino)
    if origem.suffix.lower() in (".xlsx", ".xlsm"):
        from openpyxl import load_workbook

        livro = load_workbook(origem, keep_vba=origem.suffix.lower() == ".xlsm")
        folha = livro.active
        coluna = next((c.column for c in folha[1] if str(c.value or "").strip().lower() == "numero_apac"), None)
        if coluna is not None:
            for linha, numero in distribuicao.novos.items():
                celula = folha.cell(row=linha, column=coluna)
                celula.number_format = "@"
                celula.value = numero
            livro.save(destino)
            return destino
    destino = destino.with_suffix(".xlsx")
    distribuicao.df.to_excel(destino, index=False, engine="openpyxl")
    return destino
