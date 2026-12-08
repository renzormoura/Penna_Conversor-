"""Vetores do pacote remittance (F2.6 da migração): o que o Python grava na remessa, para o Java conferir.

Grava em ``paridade/esperado/vetores/remessa/``:

- ``formatacao.json``: ``com_dv``, ``data``, ``cpf``, ``cep`` e ``cgc`` para entradas difíceis;
- ``estabelecimento.json``: ``dados_estabelecimento`` com cada ``penna_config.json`` de ``vetores/config`` e S_SS
  fictícias (ou nenhuma);
- ``tabelas.json``: as descrições da S_PA e as regras condicionadas da S_PAREGR do projeto, resumidas (tamanho e
  SHA-256 de uma forma canônica);
- ``comprovante.json``: o comprovante (bytes em cp1252) de resumos e estabelecimentos fictícios;
- ``demonstrativo.json``: a seção de cada linha fictícia difícil e um documento com várias linhas (bytes);
- ``registro.json``: o que ``registrar_remessa`` grava (com o relógio fixo) e devolve, com os caminhos trocados por
  ``<BASE>``, a barra normalizada para ``/`` e o fim de linha dos arquivos de texto (o do sistema) para ``\n``;
- ``historico.json``: uma árvore de remessas fictícia e o que ``apacs_exportadas`` lê dela.

O comprovante e o demonstrativo do corpus não precisam de vetor: o Java os monta com as linhas de
``vetores/layout/corpus`` e compara com ``esperado/<caso>/``. Roda dentro do ``ambiente_fixo``. Só dado fictício.
"""
from __future__ import annotations

import base64
import datetime as dt
import hashlib
import json
import os
import tempfile
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional
from unittest import mock

import pandas as pd

from paridade.vetores_layout import _config
from penna import reference
from penna.remittance import establishment, formatting, history
from penna.remittance.receipt import montar_comprovante
from penna.remittance.statement import secao_apac
from tests.test_golden_txt import LINHA_REFERENCIA

# O ambiente_fixo troca dados_estabelecimento por um valor fixo; o vetor precisa da função de verdade.
DADOS_ESTABELECIMENTO = establishment.dados_estabelecimento
HOJE = "01/07/2026"
AGORA = dt.datetime(2026, 7, 1, 10, 20, 30)

EST = {"nome": "ESTABELECIMENTO EXEMPLO", "sigla": "EXEMPLO", "cgc": "12345678000195",
       "destino": "SECRETARIA MUNICIPAL DE SAUDE EXEMPLO", "indicador": "M", "cnes": "1234567"}


def _erro(e: BaseException) -> str:
    return f"ERRO: {type(e).__name__}"


def _ou_erro(f: Callable[[], Any]) -> Any:
    try:
        return f()
    except Exception as e:  # noqa: BLE001 - a quebra do Python também é referência para o Java
        return _erro(e)


def _b64(dados: bytes) -> str:
    return base64.b64encode(dados).decode("ascii")


def _cp1252(texto: str) -> str:
    return _b64(texto.encode("cp1252", errors="replace"))


# ------------------------------------------------------------------ formatação

def _vetores_formatacao() -> Dict[str, Any]:
    codigos = ["1234567890", "123456", "123456789", "123456789012", "123", "", "12345678901", "3326700000017", "٣٣٢٦٧٠٠٠٠٠٠١٧", "abc", "12-34", None]
    datas = ["15061955", "19550615", "20260630", "31122026", "00000000", "1234567", "abc", "", None, "15/06/1955",
             "2026-06-30", "99999999", "01139999", "٠١٠١٢٠٠٠", "13132026", "32012026", "  15061955 ", "nan"]
    cpfs = ["12345678909", "1234567890", "123", "", "123456789012", "abc", "123.456.789-09", None, "nan"]
    ceps = ["01001000", "1001000", "123456789", "", "abc", "20000-000", None]
    cgcs = ["12345678000195", "123", "", "123456789012345", "12.345.678/0001-95", None]
    return {
        "com_dv": [[c, q, formatting.com_dv(c, q)] for c in codigos if c is not None for q in (6, 9, 12)],
        "data": [[d, formatting.data(d)] for d in datas],
        "cpf": [[c, formatting.cpf(c)] for c in cpfs],
        "cep": [[c, formatting.cep(c)] for c in ceps],
        "cgc": [[c, formatting.cgc(c)] for c in cgcs],
        "digitos": [[v, p, formatting.digitos(v, p)] for v in ("12a3", "", None, "abc") for p in ("", "0", "APAC")],
    }


# ------------------------------------------------------------------ estabelecimento

S_SS: Dict[str, Optional[List[Dict[str, str]]]] = {
    "sem_s_ss": None,
    "completa": [{"SS_UFNOME": " secretaria exemplo ", "SS_SIGL": " sesex ", "SS_CGC": "12.345.678/0001-95",
                  "SS_NM": " fundo municipal ", "SS_IN": " e ", "SS_UPS": "1234567"}],
    "vazia": [{"SS_UFNOME": "", "SS_SIGL": "", "SS_CGC": "", "SS_NM": "", "SS_IN": "", "SS_UPS": ""}],
    "acentos": [{"SS_UFNOME": "saúde straße", "SS_SIGL": "ß", "SS_CGC": "abc", "SS_NM": "ǅ", "SS_IN": "ﬁ",
                 "SS_UPS": "٣٣"}],
    "duas_linhas": [{"SS_UFNOME": "PRIMEIRA", "SS_IN": "M"}, {"SS_UFNOME": "SEGUNDA", "SS_IN": "E"}],
}


def _vetores_estabelecimento(pasta_config: Path) -> Dict[str, Any]:
    saida: Dict[str, Any] = {"s_ss": S_SS, "casos": {}}
    for caso in sorted(p for p in pasta_config.iterdir() if p.is_dir()):
        with _config(caso / "penna_config.json"):
            for nome, registros in S_SS.items():
                with mock.patch.object(reference, "carregar_tabela", return_value=registros):
                    saida["casos"][f"{caso.name}/{nome}"] = _ou_erro(DADOS_ESTABELECIMENTO)
    return saida


# ------------------------------------------------------------------ tabelas do projeto

def _canonico(valor: Any) -> str:
    """A mesma forma canônica de ``vetores_validacao``."""
    if isinstance(valor, str):
        return valor
    if isinstance(valor, list):
        return "[" + ",".join(_canonico(v) for v in valor) + "]"
    if isinstance(valor, dict):
        return "{" + ",".join(f"{k}:{_canonico(valor[k])}" for k in sorted(valor)) + "}"
    raise TypeError(type(valor))


def _resumo(valor: Any) -> Dict[str, Any]:
    return {"tamanho": len(valor), "sha256": hashlib.sha256(_canonico(valor).encode("utf-8")).hexdigest()}


def _vetores_tabelas() -> Dict[str, Any]:
    descricoes = establishment.descricoes_procedimentos()
    procedimentos = sorted({(r.get("REG_PA") or "").strip() for r in reference.carregar_tabela("S_PAREGR") or []})
    regras = {p: establishment.regras_do_procedimento(p) for p in procedimentos}
    return {
        "descricoes": _resumo(descricoes),
        "regras": _resumo(regras),
        "amostra_regras": {p: establishment.regras_do_procedimento(p) for p in ("090501003", "", "999999999")},
    }


# ------------------------------------------------------------------ comprovante

RESUMOS: Dict[str, Dict[str, Any]] = {
    "normal": {"competencia": "202606", "qtde_apacs": 3, "registros": 12, "checksum": "1440", "arquivo": "X.JUN",
               "tipo": "1", "substituida": ""},
    "correcao": {"competencia": "202607", "qtde_apacs": 1, "registros": 4, "checksum": "1111", "arquivo": "a b.JUL",
                 "tipo": "2", "substituida": ""},
    "substituicao_sem_numero": {"competencia": "202606", "qtde_apacs": 1, "registros": 4, "checksum": "1111",
                                "arquivo": "X.JUN", "tipo": "3", "substituida": ""},
    "substituicao": {"competencia": "202606", "qtde_apacs": 1, "registros": 4, "checksum": "1111",
                     "arquivo": "X.JUN", "tipo": "3", "substituida": "123456"},
    "tipo_desconhecido": {"competencia": "202606", "qtde_apacs": 1, "registros": 4, "checksum": "1111",
                          "arquivo": "X.JUN", "tipo": "9", "substituida": "777"},
    "competencia_vazia": {"competencia": "", "qtde_apacs": 0, "registros": 1, "checksum": "1111", "arquivo": "",
                          "tipo": "1", "substituida": ""},
    "competencia_longa": {"competencia": "2026061", "qtde_apacs": 0, "registros": 1, "checksum": "1111",
                          "arquivo": "Ł.JUN", "tipo": "1", "substituida": ""},
    "numeros_grandes": {"competencia": "000000", "qtde_apacs": 1234567, "registros": 123456, "checksum": "2221",
                        "arquivo": "X.JUN", "tipo": "1", "substituida": ""},
    "numeros_negativos": {"competencia": "202606", "qtde_apacs": -1, "registros": -12, "checksum": "1111",
                          "arquivo": "X.JUN", "tipo": "1", "substituida": ""},
}

ESTABELECIMENTOS: Dict[str, Dict[str, str]] = {
    "exemplo": EST,
    "sigla_curta": {**EST, "sigla": "SES"},
    "sigla_longa_e_sem_cgc":{**EST, "sigla": "ABCDEFGH", "cgc": ""},
    "fora_do_cp1252": {**EST, "nome": "ŁÓDŹ 😀", "destino": "Ω", "indicador": ""},
    "cgc_longo": {**EST, "cgc": "123456789012345678"},
}


def _vetores_comprovante() -> List[Dict[str, Any]]:
    casos = []
    for nr, resumo in RESUMOS.items():
        for ne, est in ESTABELECIMENTOS.items():
            if ne != "exemplo" and nr != "normal":
                continue
            casos.append({"nome": f"{nr}/{ne}", "resumo": resumo, "est": est, "hoje": HOJE,
                          "bytes": _cp1252("\r\n".join(montar_comprovante(resumo, est, HOJE)))})
    return casos


# ------------------------------------------------------------------ demonstrativo

def _ref(**mudancas: Optional[str]) -> Dict[str, Any]:
    linha = {**LINHA_REFERENCIA, **mudancas}
    return {k: v for k, v in linha.items() if v is not None}


def _secundarios(n: int) -> Dict[str, str]:
    linha: Dict[str, str] = {}
    for i in range(1, n + 1):
        linha.update({f"Sec{i}_Cod_Procedimento": f"02110601{i:02d}", f"Sec{i}_Cbo": "225265",
                      f"Sec{i}_Quantidade": str(i * 1000)})
    return linha


LINHAS: Dict[str, Dict[str, Any]] = {
    "referencia": dict(LINHA_REFERENCIA),
    "vazia": {},
    "maiusculas_completas": _ref(Nome_Paciente="joão ß straße ǅ ﬁm", Rua="rua ç", Bairro="são cristóvão",
                                 Nome_Da_Mae="mãe", Cid_Princ="h40.1", Cid_Secun="z99x9"),
    "textos_longos": _ref(Nome_Paciente="A" * 40, Rua="B" * 40, Bairro="C" * 40, Complemento="D" * 20,
                          Nome_Profissional="E" * 40, Autorizador_Nome="F" * 40, Nome_Da_Mae="G" * 40),
    "fora_do_cp1252": _ref(Nome_Paciente="ŁUKASZ 😀", Email="ω@exemplo", INE="𝔄"),
    "responsavel_vazio": _ref(Nome_Do_Responsavel=""),
    "responsavel_proprio": _ref(Nome_Do_Responsavel="tutor legal"),
    "sexo_e_raca": _ref(Sexo=" f", Raca="1"),
    "sexo_estranho": _ref(Sexo="x", Raca="77"),
    "sem_sexo_e_raca": _ref(Sexo=None, Raca=None),
    "telefone_curto": _ref(Telefone="1"),
    "telefone_vazio": _ref(Telefone=None),
    "telefone_formatado": _ref(Telefone="(21) 98765-4321"),
    "logradouro_por_codigo": _ref(Codigo_Logradouro="12", Logradouro="999"),
    "logradouro_longo": _ref(Logradouro="12345"),
    "sem_identificadores": _ref(Cpf_Paciente=None, Cep=None, Medico_Cns=None, Autorizador_Cns=None),
    "cpfs_curtos": _ref(Cpf_Paciente="1234567890", Medico_Cpf="123", Autorizador_Cpf="123456789012"),
    "cnes_da_linha": _ref(Cnes_Executante="7654321"),
    "cnes_longo": _ref(Cnes_Executante="123456789"),
    "sem_cnes": _ref(Cnes_Executante=None),
    "nove_secundarios": {**_ref(), **_secundarios(9)},
    "secundario_sem_codigo": _ref(Sec1_Cod_Procedimento="", Sec1_Quantidade="5"),
    "quantidades": _ref(Quantidade="", Sec1_Quantidade="12345678", Sec2_Quantidade="abc"),
    "sem_principal": _ref(Cod_Procedimento=None),
    "principal_curto": _ref(Cod_Procedimento="12"),
    "motivo_vazio": _ref(Motivo_Saida=None),
    "motivo_outro": _ref(Motivo_Saida="1"),
    "motivo_longo": _ref(Motivo_Saida="215"),
    "datas_estranhas": _ref(Inicio_Validade="2026-05-01", Fim_Validade="abc", Data_Nascimento="19550615",
                            Data_Alta_Obito="31/06/2026"),
    "situacao_de_rua": _ref(Situacao_De_Rua="sim"),
    "situacao_de_rua_espaco": _ref(Situacao_De_Rua="  "),
    "apac_vazia": _ref(Numero_Apac=None),
    "apac_longa": _ref(Numero_Apac="12345678901234567"),
    "nulos_textuais": _ref(Nome_Paciente="nan", Rua="None", Bairro="NaT", Uf_Nascimento="RJ", No_Prontuario="P-1"),
    "outro_principal": _ref(Cod_Procedimento="0211060232"),
}

PAGINAS = {"referencia": 1, "vazia": 2, "nove_secundarios": 10000, "apac_longa": 12345}


def _vetores_demonstrativo() -> Dict[str, Any]:
    descricoes = establishment.descricoes_procedimentos()
    secoes = []
    for nome, linha in LINHAS.items():
        for ne in ("exemplo", "sem_cnes"):
            est = EST if ne == "exemplo" else {**EST, "cnes": ""}
            pagina = PAGINAS.get(nome, 7)
            secoes.append({"nome": f"{nome}/{ne}", "linha": linha, "pagina": pagina, "est": est,
                           "texto": _ou_erro(lambda: secao_apac(dict(linha), pagina, est, descricoes))})
    documento = [LINHAS["referencia"], LINHAS["fora_do_cp1252"], LINHAS["nove_secundarios"]]
    texto = "\r\n".join(secao_apac(d, p, EST, descricoes) for p, d in enumerate(documento, start=1)) + "\r\n"
    return {"secoes": secoes, "documento": {"linhas": documento, "est": EST, "bytes": _cp1252(texto)}}


# ------------------------------------------------------------------ registro da remessa e histórico

class _Relogio(dt.datetime):
    @classmethod
    def now(cls, tz: Any = None) -> "_Relogio":  # noqa: ARG003
        return cls(2026, 7, 1, 10, 20, 30)


PLANILHAS_REGISTRO: Dict[str, Dict[str, Any]] = {
    "duas_apacs": {"linhas": [dict(LINHA_REFERENCIA), _ref(Numero_Apac="3326700000025")], "tipo": "1"},
    "apac_sem_numero": {"linhas": [_ref(Numero_Apac=None), _ref(Numero_Apac="12")], "tipo": "2"},
    "substituicao": {"linhas": [dict(LINHA_REFERENCIA)], "tipo": "3", "substituida": "000123"},
    "sem_txt": {"linhas": [dict(LINHA_REFERENCIA)], "tipo": "1", "sem_txt": True},
    "sem_competencia": {"linhas": [_ref(Competencia=None, Data_Autorizacao=None, Data_Solicitacao=None,
                                        Data_Alta_Obito=None, Fim_Validade=None, Inicio_Validade=None)], "tipo": "1"},
    "apac_unicode": {"linhas": [_ref(Numero_Apac="٣٣٢٦٧٠٠٠٠٠٠١٧")], "tipo": "1"},
    "apac_longa": {"linhas": [_ref(Numero_Apac="1234567890123456")], "tipo": "1"},
}


def _sem_base(texto: str, base: Path) -> str:
    """Troca a pasta temporária por ``<BASE>`` e a barra do Windows por ``/`` (o vetor não depende da máquina)."""
    for forma in (json.dumps(str(base))[1:-1], str(base)):
        texto = texto.replace(forma, "<BASE>")
    return texto.replace("\\\\", "/").replace("\\", "/")


def _arvore(base: Path) -> Dict[str, str]:
    arquivos = {}
    for p in sorted(base.rglob("*")):
        if p.is_file():
            dados = p.read_bytes()
            rel = p.relative_to(base).as_posix()
            if p.name in ("apacs.txt", "remessa.json"):  # modo texto: o fim de linha é o do sistema
                dados = dados.replace(os.linesep.encode("ascii"), b"\n")
            arquivos[rel] = _sem_base(dados.decode("utf-8"), base) if p.suffix == ".json" else _b64(dados)
    return arquivos


def _vetores_registro() -> List[Dict[str, Any]]:
    casos = []
    for nome, caso in PLANILHAS_REGISTRO.items():
        with tempfile.TemporaryDirectory() as td:
            raiz = Path(td)
            txt = raiz / "SAIDA.JUN"
            if not caso.get("sem_txt"):
                txt.write_bytes(b"conteudo do TXT\r\n")
            base = raiz / "remessas"
            with mock.patch.object(history, "datetime", _Relogio):
                retorno = _ou_erro(lambda: history.registrar_remessa(
                    txt, pd.DataFrame(caso["linhas"]), caso["tipo"], caso.get("substituida", ""), pasta_base=base))
            if isinstance(retorno, dict):
                retorno = json.loads(_sem_base(json.dumps(retorno, ensure_ascii=False), base))
            casos.append({"nome": nome, "linhas": json.loads(pd.DataFrame(caso["linhas"]).to_json(orient="records")),
                          "tipo": caso["tipo"], "substituida": caso.get("substituida", ""),
                          "sem_txt": bool(caso.get("sem_txt")), "retorno": retorno,
                          "arquivos": _arvore(base) if base.exists() else {}})
    return casos


# Árvore de remessas fictícia: caminho relativo -> bytes (None = pasta).
ARVORE: Dict[str, Optional[bytes]] = {
    "202605/apacs.txt": b"3326700000017\n123\n\n abc \nnan\n",
    "202606/20260701_102030/apacs.txt": b"3326700000099\r\n\x81 3326700000098\x0c3326700000097\x1c12-34\n",
    "202606/20260701_102030/remessa.json": b"{}",
    "202606/x/y/apacs.txt": b"1111111111111\n",
    "apacs.txt": b"2222222222222\n",
    ".oculta/apacs.txt": b"3333333333333\n",
    "202607/apacs.txt/": None,
    "202609/a/apacs.txt": b"12345678901234567\n\xa0\xa05\xa0\n",
    "202610/b/apacs.txt": b"",
}


def _vetores_historico() -> Dict[str, Any]:
    with tempfile.TemporaryDirectory() as td:
        base = Path(td)
        for rel, dados in ARVORE.items():
            if dados is None:
                (base / rel).mkdir(parents=True, exist_ok=True)
            else:
                (base / rel).parent.mkdir(parents=True, exist_ok=True)
                (base / rel).write_bytes(dados)
        lidas = sorted(history.apacs_exportadas(base))
        inexistente = sorted(history.apacs_exportadas(base / "nao_existe"))
    return {"arvore": {k: (None if v is None else _b64(v)) for k, v in ARVORE.items()},
            "apacs": lidas, "base_inexistente": inexistente}


# ------------------------------------------------------------------ gravação

def _json(dados: Any) -> bytes:
    return (json.dumps(dados, ensure_ascii=False, indent=1) + "\n").encode("utf-8")


def gerar(pasta: Path, pasta_config: Path) -> None:
    pasta.mkdir(parents=True, exist_ok=True)
    for antigo in pasta.glob("*.json"):
        antigo.unlink()
    (pasta / "formatacao.json").write_bytes(_json(_vetores_formatacao()))
    (pasta / "estabelecimento.json").write_bytes(_json(_vetores_estabelecimento(pasta_config)))
    (pasta / "tabelas.json").write_bytes(_json(_vetores_tabelas()))
    (pasta / "comprovante.json").write_bytes(_json(_vetores_comprovante()))
    (pasta / "demonstrativo.json").write_bytes(_json(_vetores_demonstrativo()))
    (pasta / "registro.json").write_bytes(_json(_vetores_registro()))
    (pasta / "historico.json").write_bytes(_json(_vetores_historico()))
