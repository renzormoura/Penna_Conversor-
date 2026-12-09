"""Vetores do pacote cards (F2.8 da migração, fichas em PDF): o que o Python lê, monta e desenha, para o Java conferir.

Grava em ``paridade/esperado/vetores/fichas/``:

- ``textos.json``: ``valor_texto``, os formatos (data, procedimento, CEP, CPF, competência), ``rotulo_coluna``,
  ``procedimento_completo`` (com a S_PA do projeto), ``nome_arquivo_fichas``, as caixas marcadas e ``preparar_texto``;
- ``medidas.json``: largura (``medir``) e quebra de linha (``quebrar``) de textos difíceis em cada fonte;
- ``larguras.json``: a tabela de larguras inteira de cada fonte (SHA-256 de todo código com largura própria);
- ``modelo_*.json``: o modelo lido do ``.xlsx`` (e ``modelo_estranho.xlsx``, escrito à mão com o que o do projeto não exercita) (geometria, células, mesclagens, realces, seções e listas), do modelo
  enxuto do projeto, do mesmo com um "original" fictício ao lado e do original fictício sozinho
  (``original_ficticio.xlsx``, gravado aqui com datas fixas);
- ``fichas.json``: para cada linha, o ``montar_ficha``, a escala e o desenho (as chamadas ao canvas, uma por linha de
  texto, ou só a contagem e o SHA-256 delas nas linhas do corpus);
- ``exportar.json`` e ``fichas.pdf``: o ``exportar_fichas`` de uma planilha fictícia (chamadas ao canvas e o PDF de
  verdade, em modo invariante do reportlab).

As fontes são as que o Java embute (Carlito no lugar da Calibri, Liberation Sans no lugar da Arial, mesma métrica),
lidas de ``java/penna-nucleo/src/main/resources``. Só dados inventados.
"""
from __future__ import annotations

import hashlib
import io
import json
import math
import re
import tempfile
import zipfile
from contextlib import ExitStack, contextmanager
from pathlib import Path
from typing import Any, Callable, Dict, Iterator, List, Tuple
from unittest import mock

import pandas as pd

from penna.cards import content, extras, page, pdf_text, render, template
from penna.cards import text as cards_text
from penna.cards.content import _caixa, _caixa_do_codigo, montar_ficha
from penna.cards.files import nome_arquivo_fichas
from penna.cards.template import Modelo

from paridade.modelo_estranho import modelo_estranho

RAIZ = Path(__file__).resolve().parents[1]
MODELO_ENXUTO = RAIZ / "dados" / "modelo_ficha_oci_oftalmologia.xlsx"
FONTES = RAIZ / "java" / "penna-nucleo" / "src" / "main" / "resources" / "br" / "com" / "penna" / "nucleo" / "fichas" / "fontes"
ARQUIVOS_FONTE = {
    ("Calibri", False, False): "Carlito-Regular.ttf",
    ("Calibri", True, False): "Carlito-Bold.ttf",
    ("Calibri", False, True): "Carlito-Italic.ttf",
    ("Calibri", True, True): "Carlito-BoldItalic.ttf",
    ("Arial", False, False): "LiberationSans-Regular.ttf",
    ("Arial", True, False): "LiberationSans-Bold.ttf",
    ("Arial", False, True): "LiberationSans-Italic.ttf",
    ("Arial", True, True): "LiberationSans-BoldItalic.ttf",
}
ESTABELECIMENTO = "CLINICA INVENTADA DE OLHOS"
QUANDO = (2026, 1, 1, 0, 0, 0)


def _erro(e: BaseException) -> str:
    return f"ERRO: {type(e).__name__}"


def _ou_erro(f: Callable[[], Any]) -> Any:
    try:
        return f()
    except Exception as e:  # noqa: BLE001 - a quebra do Python também é referência para o Java
        return _erro(e)


def _json(dados: Any) -> bytes:
    return (json.dumps(dados, ensure_ascii=False, indent=1) + "\n").encode("utf-8")


def _json_compacto(dados: Any) -> bytes:
    """Os arquivos grandes (modelo, fichas): sem recuo; numa lista, um item por linha."""
    if not isinstance(dados, list):
        return (json.dumps(dados, ensure_ascii=False, separators=(",", ":")) + "\n").encode("utf-8")
    return ("[\n" + ",\n".join(json.dumps(i, ensure_ascii=False, separators=(",", ":")) for i in dados)
            + "\n]\n").encode("utf-8")


# ------------------------------------------------------------------ fontes do Java

_REGISTRADAS: Dict[str, bool] = {}


def fonte_do_java(nome: str, negrito: bool, italico: bool) -> str:
    """O ``fonte`` do Python com as fontes que o Java embute: Arial -> Liberation Sans, qualquer outra -> Carlito.

    Diferença de propósito: no Windows o Python procura ``calibribi.ttf`` (o arquivo é ``calibriz.ttf``) e cai para a
    Helvetica no negrito itálico; aqui (e no Java) o negrito itálico é a Carlito Bold Italic.
    """
    from reportlab.pdfbase import pdfmetrics
    from reportlab.pdfbase.ttfonts import TTFont

    familia = "Arial" if nome == "Arial" else "Calibri"
    alias = f"Penna-{familia}-{int(bool(negrito))}{int(bool(italico))}"
    if alias not in _REGISTRADAS:
        arquivo = FONTES / ARQUIVOS_FONTE[(familia, bool(negrito), bool(italico))]
        pdfmetrics.registerFont(TTFont(alias, str(arquivo)))
        _REGISTRADAS[alias] = True
    return alias


@contextmanager
def fontes_do_java() -> Iterator[None]:
    with ExitStack() as pilha:
        for modulo in (pdf_text, page, extras):
            pilha.enter_context(mock.patch.object(modulo, "fonte", fonte_do_java))
        yield


# ------------------------------------------------------------------ canvas que grava

def _num(v: Any) -> float:
    return float(v)


def _cor(c: Any) -> str:
    return "#%02X%02X%02X" % tuple(int(round(x * 255)) for x in (c.red, c.green, c.blue))


class _Caminho:
    def __init__(self) -> None:
        self.retangulos: List[Tuple[float, ...]] = []

    def rect(self, x, y, w, h) -> None:
        self.retangulos.append((_num(x), _num(y), _num(w), _num(h)))


class Gravador:
    """Canvas do reportlab que só anota as chamadas (o que o Java desenha tem de ser igual, chamada a chamada)."""

    def __init__(self, arquivo: Any = None, pagesize: Any = None, **_: Any) -> None:
        self.ops: List[List[Any]] = []
        self._doc = type("Doc", (), {"userencode": True})()
        if pagesize is not None:
            self.ops.append(["pagina", _num(pagesize[0]), _num(pagesize[1])])

    def _op(self, *args: Any) -> None:
        self.ops.append(list(args))

    def setTitle(self, t):
        self._op("titulo", t)

    def setAuthor(self, t):
        self._op("autor", t)

    def setSubject(self, t):
        self._op("assunto", t)

    def saveState(self):
        self._op("salvar")

    def restoreState(self):
        self._op("restaurar")

    def translate(self, x, y):
        self._op("transladar", _num(x), _num(y))

    def scale(self, x, y):
        self._op("escalar", _num(x), _num(y))

    def setFillColor(self, c):
        self._op("cor_fundo", _cor(c))

    def setStrokeColor(self, c):
        self._op("cor_linha", _cor(c))

    def setLineWidth(self, w):
        self._op("espessura", _num(w))

    def rect(self, x, y, w, h, stroke=1, fill=0):
        self._op("retangulo", _num(x), _num(y), _num(w), _num(h), int(bool(stroke)), int(bool(fill)))

    def line(self, x0, y0, x1, y1):
        self._op("linha", _num(x0), _num(y0), _num(x1), _num(y1))

    def beginPath(self):
        return _Caminho()

    def clipPath(self, caminho, stroke=1, fill=0):
        for r in caminho.retangulos:
            self._op("recorte", *r)

    def setFont(self, nome, tamanho):
        self._op("fonte", nome, _num(tamanho))

    def drawString(self, x, y, t):
        self._op("texto", _num(x), _num(y), t)

    def drawCentredString(self, x, y, t):
        self._op("texto_centro", _num(x), _num(y), t)

    def drawRightString(self, x, y, t):
        self._op("texto_direita", _num(x), _num(y), t)

    def showPage(self):
        self._op("nova_pagina")

    def bookmarkPage(self, chave):
        self._op("marcador", chave)

    def addOutlineEntry(self, titulo, chave, level=0):
        self._op("indice", titulo, chave, int(level))

    def save(self):
        self._op("fim")


def linha_da_op(op: List[Any]) -> str:
    """Uma chamada por linha: nome e argumentos com o ``str()`` do Python, separados por tabulação (sem escape: os
    textos do desenho já passaram por ``preparar_texto``, que troca tabulação e quebra por espaço)."""
    return "\t".join(str(a) for a in op)


def _desenho(ops: List[List[Any]]) -> Dict[str, Any]:
    texto = "\n".join(linha_da_op(op) for op in ops)
    return {"chamadas": len(ops), "sha256": hashlib.sha256(texto.encode("utf-8")).hexdigest()}


# ------------------------------------------------------------------ modelo

def _zip_fixo(dados: bytes) -> bytes:
    """O mesmo xlsx com data fixa em cada entrada do zip (para o arquivo sair igual em toda geração)."""
    saida = io.BytesIO()
    with zipfile.ZipFile(io.BytesIO(dados)) as zin, zipfile.ZipFile(saida, "w", zipfile.ZIP_DEFLATED) as zout:
        for item in zin.infolist():
            info = zipfile.ZipInfo(item.filename, date_time=QUANDO)
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = item.external_attr
            conteudo = zin.read(item.filename)
            if item.filename == "docProps/core.xml":  # o openpyxl grava a hora do save
                conteudo = re.sub(rb"(<dcterms:modified[^>]*>)[^<]*", rb"\g<1>2026-01-01T00:00:00Z", conteudo)
            zout.writestr(info, conteudo)
    return saida.getvalue()


def original_ficticio() -> bytes:
    """Um "modelo original" inventado: o enxuto com a amostra (OCI, procedimentos, dados de paciente) preenchida."""
    import datetime as dt

    import openpyxl

    wb = openpyxl.load_workbook(MODELO_ENXUTO)
    ws = wb["OCI OFTALMOLOGIA"]
    ws["C5"] = "09.05.01.003-5 - OCI AVALIAÇÃO INVENTADA EM OFTALMOLOGIA"
    for r in range(36, 46):
        if ws.cell(r, 4).value:
            ws.cell(r, 3).value = f"TEXTO DA LINHA {r} COM ACENTUAÇÃO"
    ws["G10"] = "PACIENTE DA AMOSTRA"
    ws["K12"] = dt.datetime(2020, 3, 4)
    ws["B36"] = "(  X  )"
    wb.properties.created = dt.datetime(2026, 1, 1)
    wb.properties.modified = dt.datetime(2026, 1, 1)
    bruto = io.BytesIO()
    wb.save(bruto)
    return _zip_fixo(bruto.getvalue())


def _dump_modelo(m: Modelo) -> Dict[str, Any]:
    def info(i: Dict[str, Any]) -> Dict[str, Any]:
        return {"valor": i["valor"], "fonte": list(i["fonte"]), "cor_fonte": i["cor_fonte"], "al": list(i["al"]),
                "fill": i["fill"], "bordas": {k: list(v) for k, v in i["bordas"].items()}}

    return {
        "nc": m.nc, "n_colunas": m.n_colunas, "linhas_total": m.linhas_total,
        "larguras": m.larguras, "xs": m.xs, "alturas": m.alturas, "ys": m.ys,
        "margens": [m.margem_esq, m.margem_dir, m.margem_topo, m.margem_base, m.alt_cabecalho, m.alt_rodape],
        "pagina": list(m.pagina), "cabecalho_centro": m.cabecalho_centro, "rodape_direita": m.rodape_direita,
        "tema": {str(k): v for k, v in sorted(m._tema.items())},
        "valores_originais": m._valores_originais,
        "merges": sorted([list(k) + list(v) for k, v in m.merges.items()]),
        "celulas": [[r, c, info(i)] for (r, c), i in sorted(m.celulas.items())],
        "condicionais": [list(c) for c in m.condicionais],
        "secoes": [list(s) for s in m.secoes],
        "paginas": [list(p) for p in m.paginas],
        "proc_linhas": [list(p) for p in m.proc_linhas], "geral_linhas": [list(p) for p in m.geral_linhas],
        "cid_esq": [list(p) for p in m.cid_esq], "cid_dir": [list(p) for p in m.cid_dir],
        "escala": m.escala,
    }


# ------------------------------------------------------------------ textos

VALORES: List[Any] = [None, "", "  abc  ", " \u00a0x\u00a0 ", 12.0, 12.5, -3.0, 0.0, 1e20, 1.5e-7, float("nan"),
                      float("inf"), 7, -3, 0, True, False, "٣٤", "12.0", [], [1]]
DATAS = ["", "2025-08-01", "2025-8-1", "2025-08-01 10:20:30", "2025-08-01T10:20", "2025-08-01x", "01/08/2025",
         "1-8-2025", "1/8/25", "20250801", "01082025", "18991231", "31121899", "21011301", "12345678", "٢٠٢٥٠٨٠١",
         "٢٠٢٥-٠٨-٠١", "0001-01-01", " 20250801 ", "2025/08/01", "abc", 20250801.0, 20250801]
PROCEDIMENTOS = ["", "0905010035", "090501003", "09.05.01.003-5", "09050100", "09050100355", " 0905010035 ",
                 "٠٩٠٥٠١٠٠٣٥", "OCI 0905010035", 905010035.0, 905010035, None, "0²05010035"]
CEPS = ["", "01001000", "01001-000", "1001000", "010010000", "٠١٠٠١٠٠٠", 1001000.0, None, "CEP 01001000"]
COLUNAS = ["Data_Nascimento", "DataX", "data_x", "Inicio_Validade", "Fim_Validade", "Cod_Procedimento",
           "Sec1_Cod_Procedimento", "Cpf_Paciente", "Medico_Cpf", "Autorizador_Cpf", "Competencia", "Cep", "Nome"]
VALORES_COLUNA = ["", "20250801", "0905010035", "11144477735", "1114447773", "202508", "20250", "01001000",
                  " texto ", 12.0, None, "٢٠٢٥٠٨"]
ROTULOS = ["Cid_Causas_Assoc", "__a__b__", "nome", "x", "Ação_Já", "_", "", "a  b", 12]
NOMES_ARQUIVO = [("C:/pasta/Planilha APAC.xlsx", "202508"), ("planilha.xlsx", ""), ("planilha.xlsx", "2025"),
                 ("planilha.xlsx", "20250801"), ("planilha.xlsx", "٢٠٢٥٠٨"), ('a*b?c<d>e|f"g.xlsx', "202508"),
                 ("CON.xlsx", ""), ("con.xlsx", ""), ("COM1.xlsx", ""), ("LPT9.xlsx", ""), ("NUL", ""),
                 ("...xlsx", ""), ("  .  .xlsx", ""), ("x" * 100 + ".xlsx", ""), ("a   b\t c.xlsx", ""),
                 ("pasta/sub/", ""), ("", ""), (".", ""), ("__x__.xlsx", ""), ("Ação Já.xlsx", "202501"),
                 ("a.b.c.xlsx", "")]
CAIXAS = ["(      ) texto", "(  ) a (  ) b", "()", "( )", "sem caixa", "", "(\t\n )", "(    X )", "(       )"]
CAIXAS_CODIGO = [("(      ) 11 - ALTA (      ) 12 - B", "12"), ("(      ) 11 - ALTA (      ) 12 - B", "11"),
                 ("(      ) 11 - ALTA (      ) 112 - B", "11"), ("(  )11", "11"), ("(  ) 110", "11"),
                 ("x", "11"), ("", "11"), ("(  ) 11", ""), ("(  ) a.b", "a.b"), ("(  ) 1", "1")]
PREPARAR = ["a\tb\nc\rd", "x\x00y\x1fz\x7f\x80", "ção ✓ 😀", "", "  "]
COMPLETOS = [("", None), ("09.05.01.003-5", None), ("09.05.01.003-5", "09.05.01.003-5 - TEXTO DO MODELO"),
             ("09.05.01.003-5", "OUTRO 09.05.01.004-1 TEXTO"), ("09.05.01.003", "x 09.05.01.003-A y"),
             ("02.11.06.023-0", ""), ("02.11.06.023", None), ("0211", None), ("99.99.99.999-9", None),
             ("09.05.01.003-5", "x09.05.01.003-5"), ("٠٩٠٥٠١٠٠٣٥", None), ("texto", "texto")]


def _vetores_textos() -> Dict[str, Any]:
    t = cards_text
    return {
        "valor_texto": [[v, _ou_erro(lambda v=v: t.valor_texto(v))] for v in VALORES],
        "formatar_data": [[v, _ou_erro(lambda v=v: t.formatar_data(v))] for v in DATAS],
        "formatar_procedimento": [[v, _ou_erro(lambda v=v: t.formatar_procedimento(v))] for v in PROCEDIMENTOS],
        "formatar_cep": [[v, _ou_erro(lambda v=v: t.formatar_cep(v))] for v in CEPS],
        "formatar": [[c, v, _ou_erro(lambda c=c, v=v: t.formatar(c, v))] for c in COLUNAS for v in VALORES_COLUNA],
        "rotulo_coluna": [[v, t.rotulo_coluna(v)] for v in ROTULOS],
        "procedimento_completo": [[d, m, t.procedimento_completo(d, m)] for d, m in COMPLETOS],
        "nome_arquivo_fichas": [[p, c, nome_arquivo_fichas(p, c)] for p, c in NOMES_ARQUIVO],
        "caixa": [[v, _caixa(v, True), _caixa(v, False)] for v in CAIXAS],
        "caixa_do_codigo": [[v, c, _caixa_do_codigo(v, c)] for v, c in CAIXAS_CODIGO],
        "preparar_texto": [[v, pdf_text.preparar_texto(v, "Penna-Calibri-00")] for v in PREPARAR],
    }


MEDIDAS = ["", " ", "a", "Ação", "MARIA CLARA DE ALMEIDA", "\u00a0", "\u00ad", "😀", "x\u0301", "€‚ƒ„…†‡ˆ‰Š",
           "WWWWWWWWWWWWWWWWWWWWWWWW", "palavra muito-comprida-sem-espaço-nenhum-aqui", "a  b   c", " começa",
           "termina ", "(      ) 11 - ALTA CURADO    (      ) 12 - ALTA MELHORADO", "日本"]
LARGURAS = [4.0, 20.0, 55.5, 120.0, 400.0]


def _vetores_medidas() -> List[Dict[str, Any]]:
    casos = []
    for chave in ARQUIVOS_FONTE:
        nome = fonte_do_java(*chave)
        for tamanho in (9.0, 11.0):
            for texto in MEDIDAS:
                casos.append({"fonte": list(chave), "nome_pdf": nome, "tamanho": tamanho, "texto": texto,
                              "largura": pdf_text.medir(texto, nome, tamanho),
                              "quebras": [pdf_text.quebrar(texto, nome, tamanho, w) for w in LARGURAS]})
    return casos


def _vetores_larguras() -> Dict[str, Any]:
    """A tabela de larguras inteira de cada fonte (a do reportlab): a padrão (glifo 0) e o SHA-256 das linhas
    ``código:largura`` de todo código (0 a 0x10FFFF) cuja largura não é a padrão."""
    from reportlab.pdfbase import pdfmetrics

    saida = {}
    for chave in ARQUIVOS_FONTE:
        nome = fonte_do_java(*chave)
        face = pdfmetrics.getFont(nome).face
        dw = face.defaultWidth
        linhas = [f"{cp}:{w!r}" for cp, w in sorted(face.charWidths.items()) if cp < 0x110000 and w != dw]
        saida[nome] = {"padrao": dw, "codigos": len(linhas),
                       "sha256": hashlib.sha256("\n".join(linhas).encode("utf-8")).hexdigest()}
    return saida


# ------------------------------------------------------------------ fichas

def linha_base() -> Dict[str, Any]:
    linha: Dict[str, Any] = {
        "Numero_Apac": "3526700000010", "Competencia": "202606", "Cnes_Solicitante": "1234567",
        "Cnes_Executante": "7654321", "Inicio_Validade": "20260601", "Fim_Validade": "20260831",
        "Tipo_Apac": "3", "Cpf_Paciente": "11144477735", "Cns_Paciente": "712345678901234",
        "Nome_Paciente": "PACIENTE INVENTADA DA SILVA", "Nome_Da_Mae": "MAE INVENTADA", "Nome_Profissional": "MEDICO FICTICIO",
        "Cep": "01001000", "Logradouro": "81", "Rua": "RUA DAS PALMEIRAS", "Numero_Endereco": "45",
        "Codigo_Logradouro": "81", "Complemento": "CASA 2", "Bairro": "BAIRRO NOVO", "Telefone": "21900000000",
        "Codigo_Municipio": "3550308", "Nome_Municipio": "CIDADE INVENTADA", "Raca": "3", "Data_Nascimento": "19800102",
        "Sexo": "M", "Cod_Procedimento": "0905010035", "Cbo": "225265", "Quantidade": "1",
        "Cid_Princ": "H40", "Cid_Secun": "", "Cid_Causas_Assoc": "", "Motivo_Saida": "12",
        "Data_Alta_Obito": "20260620", "Data_Solicitacao": "20260528", "Data_Autorizacao": "20260601",
        "Autorizador_Cns": "712345678901235", "Autorizador_Cpf": "12345678909", "Autorizador_Nome": "AUTORIZADOR FICTICIO",
        "Cod_Orgao_Emiss": "M355030001", "Medico_Cns": "712345678901236", "Medico_Cpf": "98765432100",
        "Medico_Nome": "MEDICO FICTICIO", "Nacionalidade": "10", "Email": "", "Etnia": "",
        "Sec1_Cod_Procedimento": "021106023", "Sec1_Cbo": "225265", "Sec1_Quantidade": "1",
        "Sec2_Cod_Procedimento": "0301010072", "Sec2_Cbo": "225265", "Sec2_Quantidade": "2",
    }
    return linha


def _com(**mudancas: Any) -> Dict[str, Any]:
    linha = linha_base()
    for chave, valor in mudancas.items():
        if valor is _TIRAR:
            linha.pop(chave, None)
        else:
            linha[chave] = valor
    return linha


_TIRAR = object()

LINHAS: Dict[str, Any] = {
    "base": linha_base(),
    "vazia": {},
    "tudo_vazio": {k: "" for k in linha_base()},
    "feminino_raca_indigena": _com(Sexo="feminino", Raca="04"),
    "raca_desconhecida": _com(Raca="7", Sexo="x"),
    "logradouro_pelo_texto": _com(Codigo_Logradouro="", Logradouro="AV. BRASIL", Rua=""),
    "logradouro_digitos_no_texto": _com(Codigo_Logradouro="", Logradouro="R 31", Rua=""),
    "rua_com_tipo": _com(Codigo_Logradouro="", Logradouro="", Rua="avenida das flores"),
    "rua_tipo_abreviado": _com(Codigo_Logradouro="", Logradouro="", Rua="EST. A. VELHA"),
    "rua_repete_o_tipo": _com(Codigo_Logradouro="81", Rua="RUA. - DAS FLORES"),
    "codigo_via_longo": _com(Codigo_Logradouro="12345", Rua="QUALQUER"),
    "municipio_pelo_codigo": _com(Nome_Municipio="", IBGE="3304557"),
    "procedimentos_varios": _com(**{f"Sec{i}_Cod_Procedimento": c for i, c in enumerate(
        ["021106002", "021106010", "0211060259", "021106012", "021106017", "020502008", "021106022", "041701006"], 1)},
        **{f"Sec{i}_Quantidade": str(i) for i in range(1, 9)}),
    "procedimento_fora_da_lista": _com(Sec1_Cod_Procedimento="0101010010", Sec2_Cod_Procedimento=""),
    "consulta_ausente": _com(Sec2_Cod_Procedimento=""),
    "as_duas_consultas": _com(Sec3_Cod_Procedimento="030101030", Sec3_Cbo="225265", Sec3_Quantidade="1"),
    "cids_dos_dois_lados": _com(Cid_Princ="H00", Cid_Secun="h52", Cid_Causas_Assoc="C690; H40,H25"),
    "cid_fora_do_catalogo": _com(Cid_Princ="Z99", Cid_Secun="H40"),
    "cid_mesma_linha": _com(Cid_Princ="H00", Cid_Secun="H42"),
    "motivos_18": _com(Motivo_Saida="18"),
    "motivo_sem_campo": _com(Motivo_Saida="21"),
    "motivo_15": _com(Motivo_Saida="15"),
    "terceiro": _com(Cnes_Terceiro="1111111"),
    "validade_so_um_lado": _com(Fim_Validade=_TIRAR),
    # início da validade nos extras sem a coluna do fim: o Python quebra (ValueError no index da ordenação)
    "validade_orfa": _com(Inicio_Validade="20260605", Fim_Validade=_TIRAR),
    "inf_quebra": _com(Valor_Inf=float("inf")),
    "muitos_extras": _com(**{f"Coluna_Extra_{i}": f"valor {i} " * (i % 4 + 1) for i in range(1, 14)}),
    "extras_compridos": _com(Observacao="TEXTO MUITO COMPRIDO " * 12, Equipe="EQ1", INE="0000123"),
    "valores_numericos": _com(Quantidade=2.0, Cep=1001000.0, Numero_Endereco=12, Data_Nascimento=19800102.0,
                              Cpf_Paciente=11144477735.0, Valor_Nan=float("nan"), Logico=True),
    "nome_com_acentos_e_controles": _com(Nome_Paciente="JOÃO D'ÁVILA\tSEGUNDO\nNOME", Complemento="AP\x0b 1"),
    "nomes_compridos": _com(Nome_Paciente="NOME " * 30, Nome_Da_Mae="M" * 120, Bairro="B " * 60),
    "texto_nao_aplica": _com(Sec1_Cod_Procedimento="021106023", Complemento="NAO APLICA NESSA OCI"),
    "procedimento_principal_outro": _com(Cod_Procedimento="0905010043"),
    "procedimento_sem_descricao": _com(Cod_Procedimento="9999999999"),
    "medico_so_autorizador": _com(Medico_Nome="", Medico_Cns="", Nome_Profissional=""),
    "competencia_e_datas_estranhas": _com(Competencia="2026-06", Data_Solicitacao="28/05/2026",
                                          Data_Autorizacao="2026-06-01", Inicio_Validade="xx"),
    "chaves_nao_texto": {1: "um", 2.0: "dois", None: "nada", "Nome_Paciente": "CHAVES"},
    # rótulo maior que a coluna dos extras: cortado de dois em dois caracteres
    "coluna_de_nome_enorme": _com(**{"Coluna_" + "Muito_" * 12 + "Comprida": "valor", "Wwwwwwwwwwwwwwwwwwwwwwwwww": "w"}),
}
# casos que imprimem o desenho inteiro (o resto: só contagem e SHA-256)
DESENHO_COMPLETO = {"base", "vazia", "cids_dos_dois_lados", "muitos_extras"}


def _resultado_ficha(f: Dict[str, Any]) -> Dict[str, Any]:
    return {
        "sobrescritas": [[k, v] for k, v in f["sobrescritas"].items()],
        "cobertos": sorted(str(c) for c in f["cobertos"]),
        "extras": [list(e) for e in f["extras"]],
        "blocos": [{"titulo": b["titulo"], "itens": [list(i) for i in b["itens"]]} for b in f["blocos"]],
        "ocultar": sorted(f["ocultar"]),
        "suprimir": sorted(list(s) for s in f["suprimir"]),
    }


def _linha_json(linha: Any) -> Any:
    """A linha como vai para o JSON: chave que não é texto vira ``[tipo, valor]`` (o Java remonta o objeto)."""
    if not isinstance(linha, dict):
        return linha
    return [[k, v] for k, v in linha.items()]


@contextmanager
def _modelo_ativo(m: Modelo, estabelecimento: str) -> Iterator[None]:
    with mock.patch.object(template, "_MODELO", m), \
            mock.patch.object(content, "nome_estabelecimento", return_value=estabelecimento):
        yield


def _ficha(nome: str, linha: Any, m: Modelo, estab: str, completo: bool) -> Dict[str, Any]:
    with _modelo_ativo(m, estab), fontes_do_java():
        try:
            ficha = montar_ficha(linha)
        except Exception as e:  # noqa: BLE001 - a quebra do Python também é referência para o Java
            return {"nome": nome, "linha": _linha_json(linha), "estabelecimento": estab, "erro": _erro(e)}
        escala = extras.escala_da_ficha(m, ficha)
        c = Gravador(pagesize=m.pagina)
        render._desenhar_ficha(c, m, linha)
    caso = {"nome": nome, "linha": _linha_json(linha), "estabelecimento": estab, "ficha": _resultado_ficha(ficha),
            "escala": escala, "nc": m.colunas_para(ficha["sobrescritas"]), "desenho": _desenho(c.ops)}
    if completo:
        caso["chamadas"] = [linha_da_op(op) for op in c.ops]
    return caso


def _linhas_do_corpus(corpus: Path) -> List[Tuple[str, Dict[str, str]]]:
    from penna.layout.workbook import carregar_planilha

    linhas = []
    for planilha in sorted(corpus.glob("*.xlsx")):
        df = carregar_planilha(planilha)
        for i, (_, serie) in enumerate(df.iterrows(), start=1):
            linha = {str(k): cards_text.valor_texto(v) for k, v in serie.to_dict().items()}
            linhas.append((f"{planilha.stem}#{i}", linha))
    return linhas


def _vetores_fichas(m_enxuto: Modelo, m_com_original: Modelo, corpus: Path) -> List[Dict[str, Any]]:
    casos = []
    for nome, linha in LINHAS.items():
        casos.append(_ficha(nome, linha, m_enxuto, ESTABELECIMENTO, nome in DESENHO_COMPLETO))
    casos.append(_ficha("sem_estabelecimento", linha_base(), m_enxuto, "", False))
    casos.append(_ficha("com_original", linha_base(), m_com_original, ESTABELECIMENTO, True))
    casos.append(_ficha("com_original_outro_procedimento", _com(Cod_Procedimento="0905010043"), m_com_original,
                        ESTABELECIMENTO, False))
    for nome, linha in _linhas_do_corpus(corpus):
        casos.append(_ficha("corpus:" + nome, linha, m_enxuto, ESTABELECIMENTO, False))
    return casos


# ------------------------------------------------------------------ exportar (PDF inteiro)

PLANILHA_EXPORTAR = ["base", "cids_dos_dois_lados", "muitos_extras", "nome_com_acentos_e_controles", "tudo_vazio",
                     "consulta_ausente"]


# as chamadas do documento (fora o desenho de cada ficha), gravadas uma a uma
DOCUMENTO = {"pagina", "titulo", "autor", "assunto", "marcador", "indice", "nova_pagina", "fim"}


def _df_exportar() -> pd.DataFrame:
    linhas = [LINHAS[n] for n in PLANILHA_EXPORTAR]
    colunas: List[str] = []
    for linha in linhas:
        for chave in linha:
            if chave not in colunas:
                colunas.append(chave)
    return pd.DataFrame([{c: linha.get(c, "") for c in colunas} for linha in linhas], columns=colunas, dtype=object)


def _vetores_exportar(m: Modelo, pasta: Path) -> Dict[str, Any]:
    from reportlab import rl_config
    from reportlab.pdfgen import canvas as rl_canvas

    df = _df_exportar()
    with tempfile.TemporaryDirectory() as td, _modelo_ativo(m, ESTABELECIMENTO), fontes_do_java():
        gravadores: List[Gravador] = []

        def novo(*a: Any, **k: Any) -> Gravador:
            g = Gravador(*a, **k)
            gravadores.append(g)
            return g

        with mock.patch.object(render._canvas, "Canvas", novo):
            caminho, total = render.exportar_fichas(df, Path(td) / "sub" / "fichas.pdf")
        vazia = _ou_erro(lambda: render.exportar_fichas(pd.DataFrame([{"a": "", "b": None}]), Path(td) / "v.pdf"))
        sem_linhas = _ou_erro(lambda: render.exportar_fichas(pd.DataFrame(), Path(td) / "v.pdf"))
        avulsas = []
        for linha in [_com(Nome_Paciente="PACIENTE " * 20), _com(Nome_Paciente=""), {}]:
            antes = len(gravadores)
            with mock.patch.object(render._canvas, "Canvas", novo):
                render.gerar_ficha_pdf(linha, Path(td) / "avulsa.pdf")
            g = gravadores[antes]
            avulsas.append({"linha": _linha_json(linha), "desenho": _desenho(g.ops),
                            "documento": [linha_da_op(op) for op in g.ops if op[0] in DOCUMENTO]})

        # o PDF de verdade, em modo invariante (datas e identificadores fixos)
        with mock.patch.object(rl_config, "invariant", 1):
            original = rl_canvas.Canvas

            def invariante(*a: Any, **k: Any):
                k["invariant"] = 1
                return original(*a, **k)

            with mock.patch.object(render._canvas, "Canvas", invariante):
                render.exportar_fichas(df, pasta / "fichas.pdf")
    return {"colunas": list(df.columns), "linhas": [[None if v is None else v for v in r] for r in df.values.tolist()],
            "total": total, "nome": caminho.name, "desenho": _desenho(gravadores[0].ops),
            "documento": [linha_da_op(op) for op in gravadores[0].ops if op[0] in DOCUMENTO],
            "planilha_vazia": vazia, "planilha_sem_linhas": sem_linhas, "avulsas": avulsas}


# (linha, coluna, texto) para o realce condicional do modelo estranho: a regra é "contém", sem diferenciar maiúsculas
REALCES = [(1, 1, "ABC"), (2, 2, "xx abc yy"), (3, 4, "ABCD"), (4, 1, "ABC"), (1, 5, "ABC"), (2, 3, "AB C"),
           (1, 1, ""), (3, 3, "aBc")]


# ------------------------------------------------------------------ geração

def gerar(pasta: Path, corpus: Path) -> None:
    pasta.mkdir(parents=True, exist_ok=True)
    for antigo in list(pasta.glob("*.json")) + list(pasta.glob("*.pdf")) + list(pasta.glob("*.xlsx")):
        antigo.unlink()
    (pasta / "original_ficticio.xlsx").write_bytes(original_ficticio())
    with tempfile.TemporaryDirectory() as td:
        original = Path(td) / "MODELO_FATURAMENTO_OCI_FICTICIO.xlsx"
        original.write_bytes((pasta / "original_ficticio.xlsx").read_bytes())
        with mock.patch.object(template, "achar_template_original", return_value=None):
            m_enxuto = Modelo(MODELO_ENXUTO)
        with mock.patch.object(template, "achar_template_original", return_value=original):
            m_com_original = Modelo(MODELO_ENXUTO)
        m_original = Modelo(original)
    (pasta / "modelo_enxuto.json").write_bytes(_json_compacto(_dump_modelo(m_enxuto)))
    (pasta / "modelo_com_original.json").write_bytes(_json(
        {"valores_originais": m_com_original._valores_originais, "resto_igual_ao_enxuto":
         {k: v for k, v in _dump_modelo(m_com_original).items() if k != "valores_originais"}
         == {k: v for k, v in _dump_modelo(m_enxuto).items() if k != "valores_originais"}}))
    (pasta / "modelo_original.json").write_bytes(_json_compacto(_dump_modelo(m_original)))
    (pasta / "modelo_estranho.xlsx").write_bytes(modelo_estranho())
    m_estranho = Modelo(pasta / "modelo_estranho.xlsx")
    estranho = _dump_modelo(m_estranho)
    estranho["realces"] = [[r, c, t, m_estranho.realce_condicional(r, c, t)] for r, c, t in REALCES]
    (pasta / "modelo_estranho.json").write_bytes(_json(estranho))
    (pasta / "textos.json").write_bytes(_json(_vetores_textos()))
    with fontes_do_java():
        (pasta / "medidas.json").write_bytes(_json(_vetores_medidas()))
        (pasta / "larguras.json").write_bytes(_json(_vetores_larguras()))
    (pasta / "fichas.json").write_bytes(_json_compacto(_vetores_fichas(m_enxuto, m_com_original, corpus)))
    (pasta / "exportar.json").write_bytes(_json(_vetores_exportar(m_enxuto, pasta)))
    assert not math.isnan(m_enxuto.escala)
