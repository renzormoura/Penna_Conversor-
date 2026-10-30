"""Leitura da aba LISTAGEM: reconhece o Excel de prontuário e devolve só as linhas visíveis (as que o filtro deixou)."""
from __future__ import annotations

import re
import unicodedata
import zipfile
from dataclasses import dataclass, field
from pathlib import Path
from typing import Dict, List, Optional, Set
from xml.etree import ElementTree

from penna.cards.text import valor_texto

ABA = "LISTAGEM"
COLUNAS = ("CNS", "NOME DO PACIENTE", "NOME DA MAE", "DIA", "MES", "ANO", "SEXO", "COR", "PRONTUARIO", "CPF",
           "LOGRADOURO", "ENDERECO", "NUMERO", "BAIRRO", "CIDADE", "CEP", "TELEFONE")
OBRIGATORIAS = ("CNS", "NOME DO PACIENTE")
_NS = {"m": "http://schemas.openxmlformats.org/spreadsheetml/2006/main",
       "r": "http://schemas.openxmlformats.org/officeDocument/2006/relationships"}


@dataclass
class Listagem:
    """Pacientes visíveis da LISTAGEM, na ordem em que aparecem, e o tamanho da lista inteira."""

    pacientes: List[Dict[str, str]] = field(default_factory=list)
    total: int = 0                                   # pacientes da aba, ocultos ou não

    @property
    def ocultos(self) -> int:
        return self.total - len(self.pacientes)


def _chave(texto: object) -> str:
    """Cabeçalho sem acento, maiúsculo e sem espaços sobrando (``"MÊS "`` -> ``"MES"``)."""
    base = unicodedata.normalize("NFD", valor_texto(texto))
    return re.sub(r"\s+", " ", "".join(c for c in base if not unicodedata.combining(c))).strip().upper()


def _caminho_da_aba(zf: zipfile.ZipFile) -> Optional[str]:
    """Arquivo XML da aba LISTAGEM dentro do .xlsx (``None`` se não houver)."""
    pasta = ElementTree.fromstring(zf.read("xl/workbook.xml"))
    alvo = next((a.get(f"{{{_NS['r']}}}id") for a in pasta.iterfind(".//m:sheets/m:sheet", _NS)
                 if _chave(a.get("name")) == ABA), None)
    if alvo is None:
        return None
    for rel in ElementTree.fromstring(zf.read("xl/_rels/workbook.xml.rels")):
        if rel.get("Id") == alvo:
            destino = rel.get("Target", "")
            return destino.lstrip("/") if destino.startswith("/") else "xl/" + destino
    return None


def _linhas_ocultas(zf: zipfile.ZipFile, caminho: str) -> Set[int]:
    """Números das linhas escondidas (o filtro do Excel grava ``hidden="1"`` em cada linha que tirou da vista)."""
    ocultas: Set[int] = set()
    with zf.open(caminho) as arquivo:
        for _, no in ElementTree.iterparse(arquivo):
            if no.tag.endswith("}row"):
                if no.get("hidden") in ("1", "true"):
                    ocultas.add(int(no.get("r", "0")))
                no.clear()
    return ocultas


def _cabecalho(linha) -> Dict[str, int]:
    return {_chave(v): i for i, v in enumerate(linha) if v not in (None, "")}


def _valor(linha, indice: Optional[int]) -> str:
    return valor_texto(linha[indice]) if indice is not None and indice < len(linha) else ""


def eh_arquivo_de_prontuario(caminho: Path) -> bool:
    """``True`` se o Excel tem a aba LISTAGEM com as colunas CNS e NOME DO PACIENTE (senão é o Excel de TXT e ficha)."""
    import openpyxl

    if Path(caminho).suffix.lower() not in (".xlsx", ".xlsm"):
        return False
    try:
        with zipfile.ZipFile(caminho) as zf:
            if _caminho_da_aba(zf) is None:
                return False
        wb = openpyxl.load_workbook(caminho, read_only=True, data_only=True)
        try:
            nome = next(n for n in wb.sheetnames if _chave(n) == ABA)
            primeira = next(wb[nome].iter_rows(min_row=1, max_row=1, values_only=True), ())
            return all(c in _cabecalho(primeira) for c in OBRIGATORIAS)
        finally:
            wb.close()
    except (OSError, KeyError, StopIteration, ValueError, zipfile.BadZipFile, ElementTree.ParseError):
        return False
    except Exception:  # noqa: BLE001  arquivo que o openpyxl não abre: não é um Excel de prontuário
        return False


def ler_listagem(caminho: Path) -> Listagem:
    """Lê a LISTAGEM e devolve os pacientes visíveis; cada um é um dicionário com as colunas de :data:`COLUNAS`."""
    import openpyxl

    with zipfile.ZipFile(caminho) as zf:
        arquivo_aba = _caminho_da_aba(zf)
        if arquivo_aba is None:
            raise ValueError(f"O arquivo não tem a aba {ABA}.")
        ocultas = _linhas_ocultas(zf, arquivo_aba)
    wb = openpyxl.load_workbook(caminho, read_only=True, data_only=True)
    try:
        nome = next(n for n in wb.sheetnames if _chave(n) == ABA)
        linhas = wb[nome].iter_rows(values_only=True)
        indices = _cabecalho(next(linhas, ()))
        faltam = [c for c in OBRIGATORIAS if c not in indices]
        if faltam:
            raise ValueError("A aba LISTAGEM não tem a coluna " + " e ".join(faltam) + ".")
        resultado = Listagem()
        for numero, linha in enumerate(linhas, start=2):
            paciente = {c: _valor(linha, indices.get(c)) for c in COLUNAS}
            if not (paciente["CNS"] or paciente["NOME DO PACIENTE"]):
                continue
            resultado.total += 1
            if numero not in ocultas:
                resultado.pacientes.append(paciente)
        return resultado
    finally:
        wb.close()
