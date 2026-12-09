"""Vetores dos casos de uso (``penna.services``) e da leitura da planilha, para a paridade do Java (F2.12).

Gera em ``esperado/vetores/servicos/``:

- ``carregar.json``: ``carregar_planilha`` (pandas + openpyxl) de Excels feitos pelo openpyxl e escritos à mão, com
  o que o pandas faz de cada célula, de cada cabeçalho e de cada linha em branco: colunas, linhas (todas texto) e a
  linha do Excel de cada uma (``df.index + 2``), ou o tipo do erro;
- ``planilhas/``: os Excels;
- ``mensagens.json``: os textos de status e de diálogo do fim da exportação;
- ``arquivos.json``: ``formatar_tamanho_bytes``, ``eh_planilha_excel`` e ``texto_regras_desativadas``.

Tudo inventado: nenhum dado real.
"""
from __future__ import annotations

import datetime as dt
import io
import shutil
import zipfile
from pathlib import Path
from typing import Any, Dict, List, Optional

import openpyxl

from penna.layout import carregar_planilha
from penna.services import files, messages, validation
from penna.services.export import ResultadoExportacao

from paridade.vetores_fichas import _json, _json_compacto, _zip_fixo
from paridade.vetores_prontuarios import _NS, _REL, _c, _cru, _folha, _is, _linha

COLUNAS_CABECALHO = ("Numero_Apac", "Nome_Paciente", "Competencia")


def _erro(e: BaseException) -> str:
    return f"ERRO: {type(e).__name__}"


def _resultado(caminho: Path) -> Any:
    try:
        df = carregar_planilha(caminho)
    except Exception as e:  # noqa: BLE001 - a quebra do Python também é referência para o Java
        return _erro(e)
    linhas = []
    for linha in df.values.tolist():
        linhas.append([v if isinstance(v, str) else f"<{type(v).__name__}:{v!r}>" for v in linha])
    return {"colunas": [str(c) for c in df.columns], "linhas": linhas, "excel": [int(i) + 2 for i in df.index]}


def _linhas_do_pandas(*linhas: List[Any], cabecalho: Optional[List[Any]] = None, titulo: str = "Planilha") -> bytes:
    wb = openpyxl.Workbook()
    ws = wb.active
    ws.title = titulo
    if cabecalho is not None:
        ws.append(cabecalho)
    for linha in linhas:
        ws.append(list(linha))
    wb.properties.created = wb.properties.modified = dt.datetime(2026, 1, 1)
    bruto = io.BytesIO()
    wb.save(bruto)
    return _zip_fixo(bruto.getvalue())


def _grafico_primeiro() -> bytes:
    """Uma pasta cuja primeira aba é um gráfico (chartsheet): o openpyxl a pula e o pandas lê a seguinte."""
    base = _cru("", abas=[("Grafico", '<?xml version="1.0" encoding="UTF-8"?><chartsheet ' + _NS + "/>"),
                          ("Dados", _folha(_cab(("A",)) + _linha(2, _c("A2", "dados", t="str"))))],
                extras={"xl/worksheets/_rels/sheet1.xml.rels": ('<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.'
                                                                'openxmlformats.org/package/2006/relationships"/>')})
    saida = io.BytesIO()
    with zipfile.ZipFile(io.BytesIO(base)) as origem, zipfile.ZipFile(saida, "w", zipfile.ZIP_DEFLATED) as z:
        for info in origem.infolist():
            dados = origem.read(info.filename)
            if info.filename == "xl/_rels/workbook.xml.rels":
                dados = dados.replace(b'Id="rId1" Type="' + _REL.encode() + b'/worksheet"',
                                      b'Id="rId1" Type="' + _REL.encode() + b'/chartsheet"')
            z.writestr(info, dados)
    return saida.getvalue()


def _planilhas() -> Dict[str, bytes]:
    x: Dict[str, bytes] = {}
    cab3 = ("Numero_Apac", "Nome_Paciente", "Competencia")

    # ---- cabeçalhos
    x["cab_celula_vazia"] = _cru(_folha(
        '<row r="1"><c r="A1" t="inlineStr">' + _is("A") + '</c><c r="C1" t="inlineStr">' + _is("C") + "</c></row>"
        + _linha(2, _c("A2", "1"), _c("B2", "2"), _c("C2", "3"))))
    x["cab_duplicado"] = _cru(_folha(
        _cab(("A", "A", "A", "A.1", "B", "A", "A.1", "A.2")) + _linha(2, *[_c(f"{c}2", str(i)) for i, c in enumerate("ABCDEFGH")])))
    x["cab_nao_texto"] = _cru(_folha(
        '<row r="1"><c r="A1"><v>5</v></c><c r="B1"><v>5.5</v></c><c r="C1" s="1"><v>45000</v></c>'
        '<c r="D1" t="b"><v>1</v></c><c r="E1" t="e"><v>#DIV/0!</v></c><c r="F1" t="str"><v>formula</v></c></row>'
        + _linha(2, *[_c(f"{c}2", "x", t="str") for c in "ABCDEF"])))
    x["cab_com_espacos_e_unicode"] = _cru(_folha(_cab((" Numero_Apac ", "Nome Paciente", "NOME_Á", "\u00a0X")) + _linha(
        2, *[_c(f"{c}2", f"v{c}", t="str") for c in "ABCD"])))
    x["cab_nome_unnamed"] = _cru(_folha(_cab(("Unnamed: 1", "", "B")) + _linha(2, _c("A2", "1"), _c("B2", "2"),
                                                                              _c("C2", "3"))))
    x["so_cabecalho"] = _cru(_folha(_cab(cab3)))
    x["vazia"] = _cru(_folha(""))
    x["cabecalho_na_linha_3"] = _cru(_folha(
        '<row r="3"><c r="A3" t="inlineStr">' + _is("A") + '</c><c r="B3" t="inlineStr">' + _is("B") + "</c></row>"
        + _linha(4, _c("A4", "1"), _c("B4", "2"))))

    x["cab_unnamed_antes_do_literal"] = _cru(_folha(_cab(("", "Unnamed: 0", "B")) + _linha(2, _c("A2", "1"), _c("B2", "2"), _c("C2", "3"))))
    x["cab_bool_e_um"] = _cru(_folha('<row r="1"><c r="A1" t="b"><v>1</v></c><c r="B1"><v>1</v></c><c r="C1" t="b"><v>0</v></c>'
                                     '<c r="D1"><v>0</v></c></row>' + _linha(2, *[_c(f"{c}2", "x", t="str") for c in "ABCD"])))
    x["colunas_vazias_no_fim"] = _cru(_folha(
        '<row r="1"><c r="A1" t="inlineStr">' + _is("A") + '</c><c r="B1" s="1"/><c r="C1" s="1"/></row>'
        + '<row r="2"><c r="A2"><v>1</v></c><c r="B2" s="1"/><c r="C2" s="1"/></row>'))

    x["coluna_bool_e_numero"] = _cru(_folha(
        _cab(("A", "B", "C")) + _linha(2, _c("A2", "1"), _c("B2", "1", t="b"), _c("C2", "0"))
        + _linha(3, _c("A3", "1", t="b"), _c("B3", "1"), _c("C3", "0", t="b"))
        + _linha(4, _c("A4", "0", t="b"), _c("B4", "0"), _c("C4", "2"))))
    x["cab_com_bom"] = _cru(_folha(_cab(("﻿Nome_Paciente", "B")) + _linha(2, _c("A2", "n", t="str"), _c("B2", "b", t="str"))))
    x["cab_com_bom_e_aspas"] = _cru(_folha(_cab(('﻿"ab"c', "B")) + _linha(2, _c("A2", "n", t="str"), _c("B2", "b", t="str"))))
    x["cab_com_bom_e_aspas_abertas"] = _cru(_folha(_cab(('﻿"ab', "B")) + _linha(2, _c("A2", "n", t="str"))))
    x["cab_so_bom"] = _cru(_folha(_cab(("﻿", "B")) + _linha(2, _c("A2", "n", t="str"), _c("B2", "b", t="str"))))
    x["aba_de_grafico_primeiro"] = _grafico_primeiro()

    # ---- tipos de célula
    tipos = (
        _c("A2", "1") + _c("B2", "1.5") + _c("C2", "1E3") + _c("D2", "0.1") + _c("E2", "-0.0") + _c("F2", "1e300")
        + _c("G2", "123456789012345678901") + _c("H2", "1", t="b") + _c("I2", "0", t="b") + _c("J2", "#DIV/0!", t="e")
        + _c("K2", "abc", t="str") + _c("L2", "0", t="s") + _c("M2", None, t="inlineStr", corpo=_is("em linha"))
        + _c("N2", "45000", s=1) + _c("O2", "0.5", s=3) + _c("P2", "45000.75", s=2) + _c("Q2", "1.25", s=4)
        + _c("R2", "12345678.9") + _c("S2", "1e-05") + _c("T2", "100", s=7) + _c("U2", "007", t="str")
        + _c("V2", "2", t="n") + _c("W2", "-3.0") + _c("X2", "99999999999999999999.5"))
    x["tipos"] = _cru(_folha(_cab(tuple("ABCDEFGHIJKLMNOPQRSTUVWX")) + _linha(2, tipos)),
                      textos=["<si><t>texto compartilhado</t></si>"])
    x["tipos_1904"] = _cru(_folha(_cab(("A", "B", "C")) + _linha(2, _c("A2", "1", s=1), _c("B2", "0.5", s=3),
                                                                  _c("C2", "45000", s=2))), data1904=True)
    x["numero_nan"] = _cru(_folha(_cab(("A", "B")) + _linha(2, _c("A2", "NaN"), _c("B2", "1"))))
    x["numero_infinito"] = _cru(_folha(_cab(("A", "B")) + _linha(2, _c("A2", "1e400"), _c("B2", "1"))))
    x["numero_invalido"] = _cru(_folha(_cab(("A", "B")) + _linha(2, _c("A2", "abc"), _c("B2", "1"))))
    x["estilo_data_invalido"] = _cru(_folha(_cab(("A",)) + _linha(2, _c("A2", "1e20", s=1))))
    x["texto_compartilhado_rico"] = _cru(_folha(_cab(("A", "B")) + _linha(2, _c("A2", "0", t="s"), _c("B2", "1", t="s"))),
                                         textos=["<si><r><t>Rico </t></r><r><t>texto</t></r></si>",
                                                 "<si><t>x_x005F_y</t><rPh sb=\"0\" eb=\"1\"><t>fon</t></rPh></si>"])

    # ---- linhas
    x["linhas_em_branco"] = _cru(_folha(
        _cab(cab3) + _linha(2, _c("A2", "1"), _c("B2", "N1", t="str"), _c("C2", "202606", t="str"))
        + _linha(3) + _linha(4, _c("A4", "  ", t="str"), _c("B4", "", t="str"))
        + _linha(5, _c("A5", "2"), _c("B5", "N2", t="str")) + _linha(6, _c("A6", None, s=1))
        + _linha(7) + _linha(8, _c("B8", "N3", t="str")) + _linha(9) + _linha(10, _c("A10", None, s=1))))
    x["linhas_com_buraco"] = _cru(_folha(
        _cab(cab3) + _linha(2, _c("A2", "1"), _c("B2", "N1", t="str")) + _linha(5, _c("A5", "2"), _c("B5", "N2", t="str"))
        + _linha(9, _c("C9", "202606", t="str"))))
    x["primeira_linha_na_3"] = _cru(_folha(
        _linha(3, _c("A3", "Numero_Apac", t="str"), _c("B3", "Nome_Paciente", t="str")) + _linha(4, _c("A4", "1"),
                                                                                              _c("B4", "N", t="str"))))
    x["largura_um"] = _cru(_folha(_cab(("Nome_Paciente",)) + _linha(2, _c("A2", "A", t="str")) + _linha(3)
                                  + _linha(4, _c("A4", "  ", t="str")) + _linha(5, _c("A5", "B", t="str")) + _linha(6)))
    x["largura_um_cabecalho_em_branco"] = _cru(_folha(_linha(1) + _linha(2, _c("A2", "x", t="str")) + _linha(3)))
    x["cabecalho_em_branco_largura_dois"] = _cru(_folha(_linha(1) + _linha(2, _c("A2", "x", t="str"), _c("B2", "y", t="str"))))
    x["linha_mais_larga_que_o_cabecalho"] = _cru(_folha(_cab(("A", "B")) + _linha(
        2, _c("A2", "1"), _c("B2", "2"), _c("C2", "3"), _c("E2", "5"))))
    x["linha_sem_numero"] = _cru(_folha(_cab(("A", "B")) + "<row><c><v>1</v></c><c><v>2</v></c></row>"
                                        + _linha(None, _c(None, "3"), _c("B3", "4"))))
    x["celulas_fora_de_ordem"] = _cru(_folha(_cab(("A", "B", "C")) + _linha(2, _c("C2", "3"), _c("A2", "1"), _c("B2", "2"))))
    x["linha_repetida"] = _cru(_folha(_cab(("A", "B")) + _linha(2, _c("A2", "1"), _c("B2", "2"))
                                      + _linha(2, _c("A2", "9"), _c("B2", "8")) + _linha(3, _c("A3", "7"), _c("B3", "6"))))

    # ---- colunas da planilha
    x["colunas_conhecidas_e_extras"] = _cru(_folha(
        _cab(("Nome_Paciente", "Extra", "Numero_Apac", "Competencia")) + _linha(
            2, _c("A2", "NOME", t="str"), _c("B2", "e", t="str"), _c("C2", "3399999999999", t="str"),
            _c("D2", "202606", t="str"))))
    x["todas_as_colunas"] = _cru(_folha(_cab(_todas_as_colunas()) + _linha(
        2, *[_c(f"{_letra(i)}2", f"v{i}", t="str") for i in range(len(_todas_as_colunas()))])))
    x["numeros_como_numero"] = _cru(_folha(_cab(cab3) + _linha(
        2, _c("A2", "3399999999999"), _c("B2", "N", t="str"), _c("C2", "202606"))
        + _linha(3, _c("A3", "3399999999999.5"), _c("B3", "N", t="str"), _c("C3", "2.02606e5"))))

    # ---- a dimensão declarada (o pandas a descarta: lê todas as células)
    x["dimensao_menor"] = _cru(_folha(_cab(("A", "B", "C", "D")) + _linha(2, *[_c(f"{c}2", f"v{c}", t="str") for c in "ABCD"])
                                      + _linha(3, *[_c(f"{c}3", f"w{c}", t="str") for c in "ABCD"]), dimensao="A1:B2"))
    x["dimensao_maior"] = _cru(_folha(_cab(("A", "B")) + _linha(2, _c("A2", "1"), _c("B2", "2")), dimensao="A1:Z50"))

    # ---- abas e formatos
    x["duas_abas"] = _cru("", abas=[("Dados", _folha(_cab(("A",)) + _linha(2, _c("A2", "primeira", t="str")))),
                                    ("Outra", _folha(_cab(("A",)) + _linha(2, _c("A2", "segunda", t="str"))))])
    x["xml_quebrado"] = _cru("", abas=[("Dados", "<worksheet><sheetData><row")])
    x["sem_aba"] = _cru("", abas=[])

    # ---- feitos pelo openpyxl
    x["openpyxl_tipos"] = _linhas_do_pandas(
        [1, 1.5, "texto", True, False, None, dt.datetime(2026, 6, 15, 10, 30), dt.date(2026, 6, 15), dt.time(10, 20),
         dt.timedelta(days=1, hours=6), "=1+1", 12345678901234567890, 0.1 + 0.2, "ação"],
        [2, 2.0, "x" * 40, False, True, "", dt.datetime(2026, 6, 15, 0, 0, 0, 500000), dt.date(1999, 12, 31),
         dt.time(0, 0), dt.timedelta(hours=-1), "", -5, 1e-7, "😀"],
        cabecalho=[f"C{i}" for i in range(14)])
    x["openpyxl_corpus_like"] = _linhas_do_pandas(
        ["3399999999999", "NOME INVENTADO", "20260615", "202606"], cabecalho=["Numero_Apac", "Nome_Paciente",
                                                                              "Data_Nascimento", "Competencia"])
    return x


def _cab(colunas) -> str:
    return '<row r="1">' + "".join(f'<c r="{_letra(i)}1" t="inlineStr">{_is(c)}</c>' for i, c in enumerate(colunas)) + "</row>"


def _letra(i: int) -> str:
    s = ""
    i += 1
    while i:
        i, r = divmod(i - 1, 26)
        s = chr(65 + r) + s
    return s


def _todas_as_colunas() -> tuple:
    from penna.layout.columns import COLUNAS_PLANILHA
    return tuple(COLUNAS_PLANILHA)


# ------------------------------------------------------------------ mensagens e arquivos

CAMINHOS = [Path("C:/x/APCEO26P.JUN"), Path("/tmp/APCEO26P.JUN"), Path("APCEO26P.JUN"), Path("pasta/COMPROV.TXT")]


def _resultados() -> List[ResultadoExportacao]:
    txt, comp, dem = CAMINHOS[0], CAMINHOS[3], Path("DEM.TXT")
    fichas = Path("fichas.pdf")
    return [
        ResultadoExportacao(),
        ResultadoExportacao(txt=txt),
        ResultadoExportacao(txt=txt, comprovante=comp, demonstrativo=dem),
        ResultadoExportacao(txt=txt, comprovante=comp),
        ResultadoExportacao(txt=txt, aviso_remessa="falhou o histórico"),
        ResultadoExportacao(txt=txt, aviso_remessa="x" * 3, comprovante=comp, demonstrativo=dem),
        ResultadoExportacao(fichas=fichas, total_fichas=3),
        ResultadoExportacao(txt=txt, comprovante=comp, demonstrativo=dem, fichas=fichas, total_fichas=12),
        ResultadoExportacao(txt=CAMINHOS[2], fichas=fichas, total_fichas=0),
    ]


def _res_json(r: ResultadoExportacao) -> Dict[str, Any]:
    return {"txt": str(r.txt) if r.txt else None, "comprovante": str(r.comprovante) if r.comprovante else None,
            "demonstrativo": str(r.demonstrativo) if r.demonstrativo else None, "aviso_remessa": r.aviso_remessa,
            "fichas": str(r.fichas) if r.fichas else None, "total_fichas": r.total_fichas}


def _vetores_mensagens() -> Dict[str, Any]:
    status, dialogo, rotulos = [], [], []
    avisos = ["", "1 regra desativada nesta validação (base ausente).\n• regra A",
              "2 regras desativadas nesta validação (base ausente).\n• A\n• B"]
    for r in _resultados():
        rotulos.append([_res_json(r), messages.rotulo_do_que_saiu(r)])
        for n_avs in (0, 1, 7):
            for competencia, extensao in (("202606", ".JUN"), ("202612", ".DEZ"), ("202606", ""), ("", ".JUN")):
                for aviso in avisos:
                    status.append([_res_json(r), n_avs, competencia, extensao, aviso,
                                   messages.status_exportacao(r, n_avs, competencia, extensao, aviso)])
        for extensao, competencia in ((".JUN", "202606"), ("", "202606"), (".DEZ", "202612")):
            for escolhido in (None, Path("outro/APCEO26P.JUN"), Path("pasta/escolhido.JUN"), Path("APCEO26P.JUN")):
                for n_avs, aviso in ((0, ""), (3, ""), (0, avisos[1]), (5, avisos[2])):
                    dialogo.append([_res_json(r), n_avs, competencia, extensao, str(escolhido) if escolhido else None,
                                    aviso, messages.mensagem_exportacao(
                                        r, n_avs, competencia, extensao, escolhido, Path("pasta/fichas"), aviso,
                                        "{n_avs} aviso(s) encontrados.")])
    return {"rotulos": rotulos, "status": status, "dialogo": dialogo}


def _vetores_arquivos(pasta: Path) -> Dict[str, Any]:
    tamanhos = [0, 1, 1023, 1024, 1025, 1280, 1536, 1792, 2304, 10_000, 1024 * 1024 - 1, 1024 * 1024, 1024 * 1024 + 1, 5_000_000,
                123_456_789, 2 ** 40]
    existentes = pasta / "existentes"
    existentes.mkdir(parents=True, exist_ok=True)
    nomes = ["a.xlsx", "B.XLSX", "c.xlsm", "d.xls", "e.XLS", "f.csv", "g.xltx", "h", ".xlsx", "i.xlsx.txt", "j.Xlsm"]
    for n in nomes:
        (existentes / n).write_bytes(b"x")
    eh = [[n, files.eh_planilha_excel(existentes / n)] for n in nomes] + [["nao_existe.xlsx", False]]
    regras = [[None], [[]], [["regra A"]], [["A", "B"]], [["A", "B", "C"]], [("x",)]]
    texto = [[r[0], validation.texto_regras_desativadas(r[0])] for r in regras]
    shutil.rmtree(existentes)
    return {"tamanhos": [[t, files.formatar_tamanho_bytes(t)] for t in tamanhos], "eh_planilha": eh,
            "regras_desativadas": texto}


def gerar(pasta: Path) -> None:
    pasta.mkdir(parents=True, exist_ok=True)
    dest = pasta / "planilhas"
    if dest.exists():
        shutil.rmtree(dest)
    dest.mkdir()
    casos = []
    for nome, dados in _planilhas().items():
        (dest / f"{nome}.xlsx").write_bytes(dados)
        casos.append({"nome": nome, "arquivo": f"{nome}.xlsx", "resultado": _resultado(dest / f"{nome}.xlsx")})
    (dest / "texto.xlsx").write_bytes(b"isto nao e um Excel")
    (dest / "vazio.xlsx").write_bytes(b"")
    (dest / "planilha.xls").write_bytes(_planilhas()["openpyxl_corpus_like"])
    for nome in ("texto.xlsx", "vazio.xlsx", "planilha.xls"):
        casos.append({"nome": nome, "arquivo": nome, "resultado": _resultado(dest / nome)})
    casos.append({"nome": "nao_existe.xlsx", "arquivo": "nao_existe.xlsx", "resultado": _resultado(dest / "nao_existe.xlsx")})
    (pasta / "carregar.json").write_bytes(_json_compacto(casos))
    (pasta / "mensagens.json").write_bytes(_json_compacto(_vetores_mensagens()))
    (pasta / "arquivos.json").write_bytes(_json(_vetores_arquivos(pasta)))
