"""Importa os profissionais de uma planilha do Conversor (aba ``base`` ou qualquer aba com as mesmas colunas).

Lê o profissional que executa (``Nome_Profissional``, ``Cns_Executante``, ``Cbo``, ``Cnes_Executante``, ``Equipe``,
``Equipe_Area``; o CPF vem de ``Medico_Cpf`` quando o médico é a mesma pessoa). Quem aparece em várias linhas vira um só.
A pessoa é reconhecida pelo CNS, depois pelo CPF e por fim por nome + CBO, então a importação pode ser repetida sem duplicar.
O CBO é obrigatório (vai em cada linha do TXT): sem ele a linha não entra e é contada. Há uma prévia que só conta.
O relatório traz só números.
"""
from __future__ import annotations

import sqlite3
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Callable, Dict, Optional, Tuple

from ..dados import transacao
from . import auditoria, profissionais
from .importador_banco import _chave_coluna, _texto
from .normalizacao import cns_valido, cpf_valido, normalizar_cns, normalizar_cpf, normalizar_nome, so_digitos

Progresso = Callable[[str, str], None]

COLUNAS: Dict[str, Tuple[str, ...]] = {
    "nome": ("NOME_PROFISSIONAL",), "cns": ("CNS_EXECUTANTE",), "cbo": ("CBO",), "cnes": ("CNES_EXECUTANTE",),
    "equipe": ("EQUIPE",), "area": ("EQUIPE_AREA",), "med_nome": ("MEDICO_NOME",), "med_cns": ("MEDICO_CNS",), "med_cpf": ("MEDICO_CPF",),
}
OBRIGATORIAS = ("nome", "cns", "cbo")


@dataclass
class Relatorio:
    """Só números: o que entraria ou entrou e o que ficou de fora."""

    profissionais: bool = True
    previa: bool = False
    linhas: int = 0
    novos: int = 0
    atualizados: int = 0
    repetidos_unidos: int = 0
    sem_nome: int = 0
    sem_cbo: int = 0
    cns_invalido_removido: int = 0
    cpf_invalido_removido: int = 0
    solicitantes_diferentes: int = 0     # médico solicitante que não é o executante: a planilha não traz o CBO dele

    def como_dict(self) -> Dict[str, Any]:
        return dict(self.__dict__)


def _localizar(caminho: Path):
    """Abre a planilha e devolve ``(wb, aba, indices)`` da primeira aba com as colunas esperadas (``base`` primeiro), ou ``None``."""
    import openpyxl

    wb = openpyxl.load_workbook(caminho, read_only=True, data_only=True)
    abas = sorted(wb.worksheets, key=lambda ws: _chave_coluna(ws.title) != "BASE")
    for ws in abas:
        cab = next(ws.iter_rows(min_row=1, max_row=1, values_only=True), ())
        titulos = [_chave_coluna(c) for c in cab]
        indice = {campo: next((titulos.index(n) for n in nomes if n in titulos), -1) for campo, nomes in COLUNAS.items()}
        if all(indice[c] >= 0 for c in OBRIGATORIAS):
            return wb, ws, indice
    wb.close()
    return None


def tem_profissionais(caminho: Path) -> bool:
    try:
        achado = _localizar(Path(caminho))
    except Exception:       # noqa: BLE001 - arquivo ilegível: o erro aparece na importação
        return False
    if achado is None:
        return False
    achado[0].close()
    return True


def _existente(con: sqlite3.Connection, d: Dict[str, str]) -> Optional[Dict[str, Any]]:
    for coluna in ("cns", "cpf"):
        if d[coluna]:
            linha = con.execute(f"SELECT * FROM profissional WHERE {coluna} = ? ORDER BY id LIMIT 1", (d[coluna],)).fetchone()
            if linha:
                return dict(linha)
    linha = con.execute("SELECT * FROM profissional WHERE nome = ? AND cbo = ? ORDER BY id LIMIT 1", (d["nome"], d["cbo"])).fetchone()
    return dict(linha) if linha else None


def importar(
    con: sqlite3.Connection, caminho: Path, usuario: str = "importacao", progresso: Optional[Progresso] = None,
    so_previa: bool = False,
) -> Relatorio:
    """Lê a planilha e grava os profissionais (ou só conta, com ``so_previa``). Pode ser repetido."""
    progresso = progresso or (lambda titulo, detalhe="": None)
    caminho = Path(caminho)
    progresso("Lendo o Excel…", caminho.name)
    achado = _localizar(caminho)
    if achado is None:
        raise profissionais.ErroProfissional("Não achei as colunas dos profissionais (Nome_Profissional, Cns_Executante e Cbo).")
    wb, ws, indice = achado
    relatorio = Relatorio(previa=so_previa)
    escolhidos: Dict[Tuple, Dict[str, str]] = {}
    try:
        for linha in ws.iter_rows(min_row=2, values_only=True):
            if all(_texto(c) == "" for c in linha):
                continue
            relatorio.linhas += 1
            v = {c: (_texto(linha[i]) if 0 <= i < len(linha) else "") for c, i in indice.items()}
            nome = " ".join(v["nome"].split()).upper()
            if not nome:
                relatorio.sem_nome += 1
                continue
            cbo = so_digitos(v["cbo"])
            if len(cbo) != 6:
                relatorio.sem_cbo += 1
                continue
            cns = normalizar_cns(v["cns"])
            if cns and not cns_valido(cns):
                relatorio.cns_invalido_removido += 1
                cns = ""
            mesmo_medico = normalizar_nome(v["med_nome"]) == normalizar_nome(nome) or (cns and normalizar_cns(v["med_cns"]) == cns)
            cpf = normalizar_cpf(v["med_cpf"]) if mesmo_medico else ""
            if cpf and not cpf_valido(cpf):
                relatorio.cpf_invalido_removido += 1
                cpf = ""
            if v["med_nome"] and not mesmo_medico:
                relatorio.solicitantes_diferentes += 1
            d = {"nome": nome, "cns": cns, "cpf": cpf, "cbo": cbo, "cnes": so_digitos(v["cnes"]), "equipe": v["equipe"], "area": v["area"]}
            chave = ("cns", cns) if cns else (("cpf", cpf) if cpf else ("nome", nome, cbo))
            if chave in escolhidos:
                relatorio.repetidos_unidos += 1
                d = {c: (d[c] or escolhidos[chave][c]) for c in d}
            escolhidos[chave] = d
    finally:
        wb.close()
    with transacao(con):
        for d in escolhidos.values():
            existente = _existente(con, d)
            if so_previa:
                relatorio.atualizados += 1 if existente else 0
                relatorio.novos += 0 if existente else 1
                continue
            if existente:
                d = {c: (d[c] or (existente.get(c) or "")) for c in d}
            profissionais.salvar(con, d, usuario, existente["id"] if existente else None)
            if existente:
                relatorio.atualizados += 1
            else:
                relatorio.novos += 1
    if not so_previa:
        with transacao(con):
            auditoria.registrar(con, usuario, "importacao", caminho.name, "importar_profissionais", depois=relatorio.como_dict())
    return relatorio
