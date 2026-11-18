"""Cadastro e busca de pacientes (D-22, D-24): CPF, CNS, nome ou nome da mãe; quem digita confere e confirma."""
from __future__ import annotations

import sqlite3
from datetime import date
from typing import Any, Dict, List, Optional, Tuple

from ..dados import transacao
from . import auditoria
from .normalizacao import (
    cep_valido,
    cns_valido,
    cpf_valido,
    normalizar_cep,
    normalizar_cns,
    normalizar_cpf,
    normalizar_data,
    normalizar_nome,
    palavras_do_nome,
    so_digitos,
)

CAMPOS = (
    "cpf", "cns", "nome", "mae", "nascimento", "sexo", "raca", "etnia", "nacionalidade", "situacao_rua",
    "cep", "logradouro", "cod_logradouro", "numero", "complemento", "bairro", "municipio_ibge", "municipio_nome",
    "telefone", "email", "prontuario", "responsavel",
)
OBRIGATORIOS = ("cpf", "nome", "mae", "nascimento", "sexo")  # D-25: sem CPF não existe paciente nesta rede
ROTULOS = {
    "cpf": "CPF", "cns": "CNS", "nome": "Nome", "mae": "Nome da mãe", "nascimento": "Data de nascimento", "sexo": "Sexo",
    "cep": "CEP", "raca": "Raça/cor", "telefone": "Telefone", "numero": "Número",
}
LIMITE_PADRAO = 20


class ErroPaciente(Exception):
    """Dados do paciente inválidos (``problemas`` traz a lista para a tela)."""

    def __init__(self, problemas: List[str]) -> None:
        super().__init__("; ".join(problemas))
        self.problemas = problemas


def limpar(dados: Dict[str, Any]) -> Dict[str, str]:
    """Só os campos conhecidos, normalizados e como texto."""
    saida = {campo: ("" if dados.get(campo) is None else str(dados.get(campo)).strip()) for campo in CAMPOS}
    saida["cpf"] = normalizar_cpf(saida["cpf"])
    saida["cns"] = normalizar_cns(saida["cns"])
    saida["nascimento"] = normalizar_data(saida["nascimento"]) or saida["nascimento"]
    saida["cep"] = normalizar_cep(saida["cep"])
    saida["sexo"] = saida["sexo"].upper()[:1]
    saida["telefone"] = so_digitos(saida["telefone"])
    saida["municipio_ibge"] = so_digitos(saida["municipio_ibge"])
    saida["situacao_rua"] = (saida["situacao_rua"].upper()[:1] or "N")
    saida["cod_logradouro"] = so_digitos(saida["cod_logradouro"]) or "081"
    for campo in ("nome", "mae", "responsavel", "logradouro", "bairro", "municipio_nome", "complemento"):
        saida[campo] = " ".join(saida[campo].split())
    return saida


def validar(dados: Dict[str, Any], hoje: Optional[date] = None) -> List[str]:
    """Problemas que impedem salvar (lista vazia = pode salvar). Mensagens prontas para a tela."""
    d = limpar(dados)
    problemas: List[str] = []
    for campo in OBRIGATORIOS:
        if not d[campo]:
            problemas.append(f"Informe {ROTULOS[campo].lower() if campo != 'cpf' else 'o CPF'}.")
    if d["cpf"] and not cpf_valido(d["cpf"]):
        problemas.append("CPF inválido (confira os números).")
    if d["cns"] and not cns_valido(d["cns"]):
        problemas.append("CNS inválido (confira os 15 números).")
    if d["nascimento"]:
        if len(d["nascimento"]) != 8 or not normalizar_data(d["nascimento"]):
            problemas.append("Data de nascimento inválida.")
        elif d["nascimento"] > (hoje or date.today()).strftime("%Y%m%d"):
            problemas.append("A data de nascimento está no futuro.")
    if d["sexo"] and d["sexo"] not in ("M", "F"):
        problemas.append("Sexo deve ser M ou F.")
    if d["cep"] and not cep_valido(d["cep"]):
        problemas.append("CEP inválido.")
    return problemas


def _linha_para_dict(linha: sqlite3.Row) -> Dict[str, Any]:
    return {chave: linha[chave] for chave in linha.keys() if chave not in ("nome_norm", "mae_norm")}


def obter(con: sqlite3.Connection, paciente_id: int) -> Optional[Dict[str, Any]]:
    linha = con.execute("SELECT * FROM paciente WHERE id = ?", (paciente_id,)).fetchone()
    return _linha_para_dict(linha) if linha else None


def por_cpf(con: sqlite3.Connection, cpf: str) -> Optional[Dict[str, Any]]:
    linha = con.execute("SELECT * FROM paciente WHERE cpf = ?", (normalizar_cpf(cpf),)).fetchone()
    return _linha_para_dict(linha) if linha else None


def por_cns(con: sqlite3.Connection, cns: str) -> Optional[Dict[str, Any]]:
    linha = con.execute("SELECT * FROM paciente WHERE cns = ? ORDER BY atualizado_em DESC LIMIT 1", (normalizar_cns(cns),)).fetchone()
    return _linha_para_dict(linha) if linha else None


def salvar(
    con: sqlite3.Connection, dados: Dict[str, Any], usuario: str, origem: str = "ficha", validar_antes: bool = True,
    auditar: bool = True, paciente_id: Optional[int] = None,
) -> Tuple[int, bool]:
    """Grava o paciente (cria ou atualiza pelo CPF, ou pelo ``paciente_id`` quando já se sabe quem é). Devolve ``(id, criado)``.
    Registra na auditoria o que mudou."""
    d = limpar(dados)
    if validar_antes:
        problemas = validar(d)
        if problemas:
            raise ErroPaciente(problemas)
    agora = auditoria.agora()
    with transacao(con):
        if paciente_id is not None:
            existente = con.execute("SELECT * FROM paciente WHERE id = ?", (paciente_id,)).fetchone()
        else:
            existente = con.execute("SELECT * FROM paciente WHERE cpf = ?", (d["cpf"],)).fetchone() if d["cpf"] else None
        if existente:
            antes = _linha_para_dict(existente)
            mudancas = auditoria.diferencas({c: (antes[c] or "") for c in CAMPOS}, d)
            if mudancas:
                con.execute(
                    f"UPDATE paciente SET {', '.join(c + ' = ?' for c in CAMPOS)}, nome_norm = ?, mae_norm = ?, "
                    "atualizado_em = ?, atualizado_por = ? WHERE id = ?",
                    (*[d[c] if (c != "cpf" or d[c]) else None for c in CAMPOS], normalizar_nome(d["nome"]), normalizar_nome(d["mae"]),
                     agora, usuario, existente["id"]))
                if auditar:
                    auditoria.registrar(con, usuario, "paciente", existente["id"], "alterar", depois=mudancas)
            return existente["id"], False
        cursor = con.execute(
            f"INSERT INTO paciente ({', '.join(CAMPOS)}, nome_norm, mae_norm, origem, criado_em, atualizado_em, atualizado_por) "
            f"VALUES ({', '.join('?' for _ in CAMPOS)}, ?, ?, ?, ?, ?, ?)",
            (*[d[c] if (c != "cpf" or d[c]) else None for c in CAMPOS], normalizar_nome(d["nome"]), normalizar_nome(d["mae"]),
             origem, agora, agora, usuario))
        if auditar:
            auditoria.registrar(con, usuario, "paciente", cursor.lastrowid, "criar", depois={"cpf_final": d["cpf"][-4:], "origem": origem})
        return cursor.lastrowid, True


def confirmar(con: sqlite3.Connection, paciente_id: int, usuario: str) -> None:
    """“Está tudo certo”: marca os dados como conferidos hoje (a data de atualização é mostrada a quem digita)."""
    with transacao(con):
        con.execute("UPDATE paciente SET atualizado_em = ?, atualizado_por = ? WHERE id = ?", (auditoria.agora(), usuario, paciente_id))
        auditoria.registrar(con, usuario, "paciente", paciente_id, "confirmar")


def _todas_as_palavras(coluna: str, palavras: List[str]) -> Tuple[str, List[str]]:
    return " AND ".join(f"{coluna} LIKE ?" for _ in palavras), [f"%{p}%" for p in palavras]


def buscar(con: sqlite3.Connection, termo: str, limite: int = LIMITE_PADRAO) -> List[Dict[str, Any]]:
    """Acha pacientes por CPF (11 dígitos), CNS (15), nome ou nome da mãe (pedaços, em qualquer ordem, sem acento).

    Cada resultado traz ``achado_por`` (``cpf``, ``cns``, ``nome`` ou ``mae``). O mais parecido vem primeiro.
    """
    texto = (termo or "").strip()
    if not texto:
        return []
    numeros = so_digitos(texto)
    if numeros and len(numeros) == len(texto.replace(".", "").replace("-", "").replace(" ", "")):
        if len(numeros) <= 11:
            achado = por_cpf(con, numeros) if len(numeros) >= 9 else None
            return [{**achado, "achado_por": "cpf"}] if achado else []
        if len(numeros) == 15:
            achado = por_cns(con, numeros)
            return [{**achado, "achado_por": "cns"}] if achado else []
        return []
    palavras = palavras_do_nome(texto)
    if not palavras:
        return []
    chave = normalizar_nome(texto)
    resultados: List[Dict[str, Any]] = []
    vistos = set()
    for coluna, origem in (("nome_norm", "nome"), ("mae_norm", "mae")):
        clausula, parametros = _todas_as_palavras(coluna, palavras)
        linhas = con.execute(
            f"SELECT * FROM paciente WHERE {clausula} ORDER BY ({coluna} = ?) DESC, ({coluna} LIKE ?) DESC, {coluna} LIMIT ?",
            (*parametros, chave, f"{chave}%", limite)).fetchall()
        for linha in linhas:
            if linha["id"] not in vistos:
                vistos.add(linha["id"])
                resultados.append({**_linha_para_dict(linha), "achado_por": origem})
    return resultados[:limite]


def endereco_do_cep(con: sqlite3.Connection, cep: str) -> Optional[Dict[str, str]]:
    """O endereço mais comum entre os pacientes que já moram nesse CEP (a base de CEP se forma sozinha, sem custo)."""
    d = normalizar_cep(cep)
    if len(d) != 8:
        return None
    linha = con.execute(
        "SELECT logradouro, cod_logradouro, bairro, municipio_ibge, municipio_nome, COUNT(*) n FROM paciente "
        "WHERE cep = ? AND logradouro != '' GROUP BY logradouro, cod_logradouro, bairro, municipio_ibge, municipio_nome "
        "ORDER BY n DESC LIMIT 1", (d,)).fetchone()
    return {k: linha[k] for k in ("logradouro", "cod_logradouro", "bairro", "municipio_ibge", "municipio_nome")} if linha else None


def total(con: sqlite3.Connection) -> int:
    return con.execute("SELECT COUNT(*) FROM paciente").fetchone()[0]
