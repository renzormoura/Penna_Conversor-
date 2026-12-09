"""Vetores do prontuário em PDF (``penna.prontuarios``), para a paridade do Java (passo 2.9).

Gera em ``esperado/vetores/prontuarios/``:

- ``listagens/*.xlsx`` e ``listagens.json``: Excels fictícios da aba LISTAGEM (feitos pelo openpyxl ou escritos à mão em
  XML cru, com o que o leitor do openpyxl em modo somente leitura decide: dimensão, linhas e células sem número, buracos,
  tipos de célula, datas, época de 1904, linhas ocultas) e, para cada um, o ``eh_arquivo_de_prontuario`` e o
  ``ler_listagem`` (pacientes visíveis e total, ou o erro);
- ``chaves.json``: o ``_chave`` do cabeçalho para textos difíceis e o SHA-256 dele em todo caractere do Unicode 13;
- ``conteudo.json``: o ``montar_prontuario`` de pacientes inventados;
- ``modelo.json``: o modelo do prontuário lido do ``.xlsx`` do projeto, com as páginas e a escala;
- ``exportar.json`` e ``prontuarios.pdf``: o ``exportar_prontuarios`` (as chamadas do documento uma a uma, o desenho em
  contagem e SHA-256, o progresso) e o PDF de verdade, com as fontes que o Java embute;
- ``nomes.json``: o nome do PDF com a data fixa.

Todos os pacientes são inventados.
"""
from __future__ import annotations

import datetime as dt
import hashlib
import io
import tempfile
import unicodedata
import zipfile
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional, Tuple
from unittest import mock

import openpyxl

from penna.prontuarios import conteudo, leitura, render
from penna.prontuarios import eh_arquivo_de_prontuario, exportar_prontuarios, ler_listagem, montar_prontuario
from paridade.vetores_fichas import (DOCUMENTO, QUANDO, Gravador, _desenho, _dump_modelo, _json, _json_compacto,
                                     _zip_fixo, fontes_do_java, linha_da_op)

HOJE = dt.date(2026, 6, 5)
CABECALHO = ["CNS", "NOME DO PACIENTE", "NOME DA MÃE", "DIA", "MÊS ", "ANO", "SEXO", "COR", "PRONTUÁRIO", "CPF",
             "LOGRADOURO", "ENDEREÇO", "NUMERO", "BAIRRO", "CIDADE", "CEP", "TELEFONE "]


def _erro(e: BaseException) -> str:
    """O tipo do erro; a mensagem só quando é do programa (as do openpyxl e do zip mudam de versão para versão)."""
    if isinstance(e, ValueError) and type(e) is ValueError and str(e).startswith(("O arquivo", "A aba", "Nenhum")):
        return f"ERRO: ValueError: {e}"
    return f"ERRO: {type(e).__name__}"


def _ou_erro(f: Callable[[], Any]) -> Any:
    try:
        return f()
    except Exception as e:  # noqa: BLE001 - a quebra do Python também é referência para o Java
        return _erro(e)


# ------------------------------------------------------------------ Excels da LISTAGEM

def paciente(n: int) -> list:
    return [700000000000000 + n, f"PACIENTE INVENTADO {n}", f"MAE INVENTADA {n}", 7, "02", 1980 + n, "F", "03", 1000 + n,
            12345678900 + n, "081", f"RUA DE TESTE {n}", 10 + n, "CENTRO", "MENDES ", "26700000", "24999990000"]


def _pelo_openpyxl(quantos: int = 6, ocultas=(3, 4, 6), titulo: str = "LISTAGEM", antes: Optional[str] = None,
                   cabecalho: Optional[list] = None, linhas: Optional[List[list]] = None) -> bytes:
    wb = openpyxl.Workbook()
    ws = wb.active
    if antes is not None:
        ws.title = antes
        ws.append(["NADA"])
        ws = wb.create_sheet(titulo)
    else:
        ws.title = titulo
    ws.append(cabecalho if cabecalho is not None else CABECALHO)
    for linha in linhas if linhas is not None else [paciente(n) for n in range(1, quantos + 1)]:
        ws.append(linha)
    for linha in ocultas:
        ws.row_dimensions[linha].hidden = True
    wb.create_sheet("Planilha1").append(["DATA", "PACIENTE"])
    wb.properties.created = wb.properties.modified = dt.datetime(2026, 1, 1)
    bruto = io.BytesIO()
    wb.save(bruto)
    return _zip_fixo(bruto.getvalue())


_NS = 'xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"'
_NS_R = 'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"'
_REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

_ESTILOS = f"""<?xml version="1.0" encoding="UTF-8"?>
<styleSheet {_NS}><numFmts count="3"><numFmt numFmtId="164" formatCode="dd/mm/yyyy"/>
<numFmt numFmtId="165" formatCode="[h]:mm"/><numFmt numFmtId="166" formatCode="&quot;dia&quot; 0"/></numFmts>
<fonts count="1"><font><sz val="11"/></font></fonts><fills count="1"><fill><patternFill patternType="none"/></fill></fills>
<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
<cellStyleXfs count="1"><xf/></cellStyleXfs>
<cellXfs count="8"><xf numFmtId="0"/><xf numFmtId="14"/><xf numFmtId="164"/><xf numFmtId="20"/><xf numFmtId="165"/>
<xf numFmtId="166"/><xf numFmtId="46"/><xf numFmtId="49"/></cellXfs>
<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>"""


def _cru(planilha: str, abas: Optional[List[Tuple[str, str]]] = None, estilos: Optional[str] = _ESTILOS,
         textos: Optional[List[str]] = None, data1904: bool = False, alvo: Optional[str] = None,
         extras: Optional[Dict[str, str]] = None) -> bytes:
    """Um ``.xlsx`` escrito à mão. ``abas`` = ``[(nome, xml)]``; a primeira de ``planilha`` é a LISTAGEM."""
    abas = abas if abas is not None else [("LISTAGEM", planilha)]
    arquivos: Dict[str, str] = {}
    tipos = ['<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>',
             '<Default Extension="xml" ContentType="application/xml"/>',
             '<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.'
             'spreadsheetml.sheet.main+xml"/>']
    folhas, rels = [], []
    for i, (nome, xml) in enumerate(abas, start=1):
        caminho = f"worksheets/sheet{i}.xml"
        destino = alvo if (alvo is not None and i == 1) else caminho
        arquivos["xl/" + caminho] = xml
        tipos.append(f'<Override PartName="/xl/{caminho}" ContentType="application/vnd.openxmlformats-officedocument.'
                     'spreadsheetml.worksheet+xml"/>')
        folhas.append(f'<sheet name="{nome}" sheetId="{i}" r:id="rId{i}"/>')
        rels.append(f'<Relationship Id="rId{i}" Type="{_REL}/worksheet" Target="{destino}"/>')
    n = len(abas)
    if estilos is not None:
        arquivos["xl/styles.xml"] = estilos
        rels.append(f'<Relationship Id="rId{n + 1}" Type="{_REL}/styles" Target="styles.xml"/>')
        tipos.append('<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.'
                     'spreadsheetml.styles+xml"/>')
    if textos is not None:
        arquivos["xl/sharedStrings.xml"] = (f'<?xml version="1.0" encoding="UTF-8"?><sst {_NS}>'
                                            + "".join(textos) + "</sst>")
        rels.append(f'<Relationship Id="rId{n + 2}" Type="{_REL}/sharedStrings" Target="sharedStrings.xml"/>')
        tipos.append('<Override PartName="/xl/sharedStrings.xml" ContentType="application/vnd.openxmlformats-'
                     'officedocument.spreadsheetml.sharedStrings+xml"/>')
    pr = '<workbookPr date1904="1"/>' if data1904 else ""
    arquivos["xl/workbook.xml"] = (f'<?xml version="1.0" encoding="UTF-8"?><workbook {_NS} {_NS_R}>{pr}<sheets>'
                                   + "".join(folhas) + "</sheets></workbook>")
    arquivos["xl/_rels/workbook.xml.rels"] = ('<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns='
                                              '"http://schemas.openxmlformats.org/package/2006/relationships">'
                                              + "".join(rels) + "</Relationships>")
    arquivos["_rels/.rels"] = (f'<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.'
                               f'openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" '
                               f'Type="{_REL}/officeDocument" Target="xl/workbook.xml"/></Relationships>')
    arquivos["[Content_Types].xml"] = ('<?xml version="1.0" encoding="UTF-8"?><Types xmlns="http://schemas.'
                                       'openxmlformats.org/package/2006/content-types">' + "".join(tipos) + "</Types>")
    arquivos.update(extras or {})
    saida = io.BytesIO()
    with zipfile.ZipFile(saida, "w", zipfile.ZIP_DEFLATED) as z:
        for nome, texto in arquivos.items():
            info = zipfile.ZipInfo(nome, date_time=QUANDO)
            info.compress_type = zipfile.ZIP_DEFLATED
            z.writestr(info, texto.encode("utf-8"))
    return saida.getvalue()


def _folha(corpo: str, dimensao: Optional[str] = None) -> str:
    dim = f'<dimension ref="{dimensao}"/>' if dimensao else ""
    return f'<?xml version="1.0" encoding="UTF-8"?><worksheet {_NS}>{dim}<sheetData>{corpo}</sheetData></worksheet>'


def _is(texto: str) -> str:
    return f'<is><t xml:space="preserve">{texto}</t></is>'


def _cab(colunas=("CNS", "NOME DO PACIENTE")) -> str:
    letras = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    return '<row r="1">' + "".join(f'<c r="{letras[i]}1" t="inlineStr">{_is(c)}</c>'
                                   for i, c in enumerate(colunas)) + "</row>"


def _linha(r: Any, *celulas: str, extra: str = "") -> str:
    num = "" if r is None else f' r="{r}"'
    return f"<row{num}{extra}>" + "".join(celulas) + "</row>"


def _c(ref: Optional[str], valor: Optional[str] = None, t: Optional[str] = None, s: Optional[int] = None,
       corpo: str = "") -> str:
    attrs = (f' r="{ref}"' if ref else "") + (f' t="{t}"' if t else "") + (f' s="{s}"' if s is not None else "")
    v = f"<v>{valor}</v>" if valor is not None else ""
    return f"<c{attrs}>{corpo}{v}</c>"


COLS_TIPOS = ("CNS", "NOME DO PACIENTE", "DIA", "MES", "ANO", "CPF", "TELEFONE", "PRONTUARIO", "CEP", "NUMERO",
              "BAIRRO", "CIDADE")


def _tipos(data1904: bool = False) -> bytes:
    linhas = [_cab(COLS_TIPOS)]
    valores = [
        # (CNS, NOME, DIA, MES, ANO, CPF, TELEFONE, PRONTUARIO, CEP, NUMERO, BAIRRO, CIDADE)
        [("1", "n"), ("INTEIRO", "is"), ("7", "n"), ("2", "n"), ("1980", "n"), ("12345678900", "n"),
         ("2.5", "n"), ("1E3", "n"), ("1.0", "n"), ("-0", "n"), ("1e-7", "n"), ("12345678901234567890", "n")],
        [("2", "n"), ("DATAS", "is"), ("45000", 1), ("45000.75", 2), ("0.5", 3), ("1.25", 4), ("59", 1),
         ("60", 1), ("61", 1), ("0", 1), ("2958465", 1), ("45000", 5)],
        [("3", "n"), ("OUTROS", "is"), ("1", "b"), ("0", "b"), ("#N/A", "e"), ("TEXTO DE FORMULA", "str"),
         ("2024-02-29T10:20:30.5", "d"), ("2024-02-29", "d"), ("10:20", "d"), ("49.5", 6), ("45000", 7),
         (" 12 ", "n")],
        [("4", "n"), ("POUCO", "is"), ("1_0", "n"), ("+5", "n"), ("٣", "n"), ("1.5E+2", "n"), ("-3", 1),
         ("0.999999999", 3), ("-1.5", 4), (".5", "n"), ("5.", "n"), ("1e2", "n")],
    ]
    letras = "ABCDEFGHIJKL"
    for i, linha in enumerate(valores, start=2):
        celulas = []
        for j, (v, tipo) in enumerate(linha):
            ref = f"{letras[j]}{i}"
            if tipo == "is":
                celulas.append(_c(ref, t="inlineStr", corpo=_is(v)))
            elif isinstance(tipo, int):
                celulas.append(_c(ref, v, s=tipo))
            elif tipo == "n":
                celulas.append(_c(ref, v))
            else:
                celulas.append(_c(ref, v, t=tipo))
        linhas.append(_linha(i, *celulas))
    # fórmula com valor guardado, sem valor e compartilhada
    linhas.append(_linha(6, _c("A6", "5"), _c("B6", "COM FORMULA", t="str", corpo="<f>UPPER(\"x\")</f>"),
                         _c("C6", None, corpo="<f>1+1</f>"), _c("D6", "8", corpo='<f t="shared" si="0">A1</f>')))
    return _cru(_folha("".join(linhas)), data1904=data1904)


def _listagens() -> Dict[str, bytes]:
    x: Dict[str, bytes] = {}
    x["padrao"] = _pelo_openpyxl()
    x["sem_filtro"] = _pelo_openpyxl(ocultas=())
    x["tudo_oculto"] = _pelo_openpyxl(quantos=3, ocultas=(2, 3, 4))
    x["cabecalho_oculto"] = _pelo_openpyxl(quantos=3, ocultas=(1, 3))
    x["aba_minuscula_com_acento"] = _pelo_openpyxl(titulo=" Lístagem ")
    x["aba_em_segundo"] = _pelo_openpyxl(antes="CAPA")
    x["sem_aba"] = _pelo_openpyxl(titulo="OUTRA")
    x["sem_nome_do_paciente"] = _pelo_openpyxl(cabecalho=["CNS", "NOME"])
    x["sem_as_duas_colunas"] = _pelo_openpyxl(cabecalho=["A", "B"])
    x["cabecalho_estranho"] = _pelo_openpyxl(
        cabecalho=["  cns ", "Nome   do\tPaciente", None, "", 12, "SEXO", "SEXO", "côr", "TELEFONE", "CPF"],
        linhas=[[1, "PRIMEIRO", "X", "Y", "Z", "F", "M", 3, None, 1.0],
                [None, None, "SO", "LIXO"],
                ["   ", " ", "ESPACOS"],
                [None, "SO NOME", None, None, None, None, None, None, "  21 9999-0000 "],
                [2, None],
                [3.5, "MEIO", True, False, None, "m", "f", "4", 21999990000.0, "011.444.777-35"]],
        ocultas=())
    x["valores_python"] = _pelo_openpyxl(
        cabecalho=["CNS", "NOME DO PACIENTE", "DIA", "MES", "ANO", "CEP", "PRONTUARIO"],
        linhas=[[1, "DATA", dt.datetime(2024, 2, 29, 10, 20, 30), dt.date(2024, 3, 1), dt.time(10, 20),
                 dt.timedelta(days=1, hours=2), 1e20],
                [2, "FLOAT", 0.1, -0.0, 1e-5, 123456789012.5, 2 ** 70]],
        ocultas=())
    x["muitos"] = _pelo_openpyxl(quantos=230, ocultas=tuple(range(50, 60)))
    x["tipos"] = _tipos()
    x["tipos_1904"] = _tipos(data1904=True)
    x["sem_estilos"] = _cru(_folha(_cab() + _linha(2, _c("A2", "45000", s=1), _c("B2", "X", t="str"))), estilos=None)
    # estilo 0 com formato de data: a célula sem "s" vira data; com s="" não (o openpyxl só olha o atributo ausente)
    x["estilo_zero_e_data"] = _cru(_folha(_cab() + _linha(2, _c("A2", "45000"), _c("B2", "X", t="str"))
                                          + '<row r="3"><c r="A3" s=""><v>45000</v></c><c r="B3" t="str"><v>Y</v></c></row>'),
                                   estilos=_ESTILOS.replace('<xf numFmtId="0"/><xf numFmtId="14"/>',
                                                            '<xf numFmtId="14"/><xf numFmtId="14"/>'))
    x["linhas_e_celulas_sem_numero"] = _cru(_folha(
        _cab(("CNS", "NOME DO PACIENTE", "CPF")) + _linha(None, _c(None, "1"), _c(None, "SEM R", t="str"))
        + _linha(None, _c(None, "2"), _c("C3", "123"), _c(None, "DEPOIS DO C", t="str"))
        + _linha(None, _c("B4", "SO B", t="str"), _c(None, "9"), extra=' hidden="1"')
        + _linha(7, _c(None, "7"), _c(None, "SETE", t="str"))
        + _linha(None, _c(None, "8"), _c(None, "OITO", t="str"), extra=' hidden="1"')))
    x["buracos_e_ocultas"] = _cru(_folha(
        _cab() + _linha(3, _c("A3", "3"), _c("B3", "TRES", t="str"))
        + _linha(5, _c("A5", "5"), _c("B5", "CINCO", t="str"), extra=' hidden="true"')
        + _linha(6, _c("A6", "6"), _c("B6", "SEIS", t="str"), extra=' hidden="True"')
        + _linha(7, _c("A7", "7"), _c("B7", "SETE", t="str"), extra=' hidden="0"')
        + _linha(9, _c("A9", "9"), _c("B9", "NOVE", t="str"), extra=' hidden="false"')
        + _linha(10, _c("A10", "10"), _c("B10", "DEZ", t="str"), extra=' hidden="1" customHeight="1" ht="0"')
        + _linha("12.0", _c("A12", "12"), _c("B12", "DOZE", t="str"))
        + _linha(11, _c("A11", "11"), _c("B11", "ONZE FORA DE ORDEM", t="str"))
        + _linha(11, _c("A11", "111"), _c("B11", "ONZE REPETIDA", t="str"))))
    x["linha_com_numero_ruim"] = _cru(_folha(_cab() + _linha("abc", _c("A2", "1"))))
    x["linha_com_numero_quebrado"] = _cru(_folha(_cab() + _linha("2.5", _c("A2", "1"))))
    x["cabecalho_fora_da_linha_1"] = _cru(_folha(_cab().replace('r="1"', 'r="2"').replace('1"', '2"')
                                                 + _linha(3, _c("A3", "3"), _c("B3", "TRES", t="str"))))
    x["dimensao_curta"] = _cru(_folha(
        _cab(("CNS", "NOME DO PACIENTE", "CPF")) + _linha(2, _c("A2", "1"), _c("B2", "UM", t="str"), _c("C2", "5"))
        + _linha(3, _c("A3", "2"), _c("B3", "DOIS", t="str")) + _linha(4, _c("A4", "3"), _c("B4", "TRES", t="str")),
        dimensao="A1:B3"))
    x["dimensao_que_corta_o_nome"] = _cru(_folha(_cab() + _linha(2, _c("A2", "1"), _c("B2", "UM", t="str")),
                                                 dimensao="A1:A9"))
    x["dimensao_larga"] = _cru(_folha(_cab() + _linha(2, _c("A2", "1"), _c("B2", "UM", t="str")),
                                      dimensao="A1:H9"))
    x["dimensao_so_uma_celula"] = _cru(_folha(_cab() + _linha(2, _c("A2", "1"), _c("B2", "UM", t="str")),
                                              dimensao="A1"))
    x["dimensao_de_colunas"] = _cru(_folha(_cab() + _linha(2, _c("A2", "1"), _c("B2", "UM", t="str")),
                                           dimensao="A:B"))
    x["dimensao_invalida"] = _cru(_folha(_cab(), dimensao="A1:ZZZZ9"))
    x["textos_compartilhados"] = _cru(_folha(
        '<row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c></row>'
        + _linha(2, _c("A2", "2", t="s"), _c("B2", "3", t="s")) + _linha(3, _c("A3", "1"), _c("B3", " 4 ", t="s"))),
        textos=["<si><t>CNS</t></si>", "<si><r><t>NOME DO </t></r><r><rPr><b/></rPr><t>PACIENTE</t></r>"
                "<rPh sb=\"0\" eb=\"1\"><t>FONETICA</t></rPh></si>", "<si><t>_x005F_x0041_ X_x0042_</t></si>",
                '<si><t xml:space="preserve">  COM   ESPACOS  </t><r><t>+TRECHO</t></r></si>',
                "<si><t>QUATRO</t></si>"])
    x["texto_compartilhado_inexistente"] = _cru(_folha(_cab() + _linha(2, _c("A2", "1"), _c("B2", "9", t="s"))),
                                                textos=["<si><t>A</t></si>"])
    x["texto_compartilhado_negativo"] = _cru(_folha(_cab() + _linha(2, _c("A2", "1"), _c("B2", "-1", t="s"))),
                                             textos=["<si><t>A</t></si>", "<si><t>ULTIMO</t></si>"])
    x["dia_fantasma_de_1900"] = _cru(_folha(
        _cab(("CNS", "NOME DO PACIENTE", "DIA", "MES", "ANO", "CPF"))
        + _linha(2, _c("A2", "59", s=1), _c("B2", "X", t="str"), _c("C2", "59.5", s=1), _c("D2", "60", s=1),
                 _c("E2", "60.5", s=2), _c("F2", "61", s=1))))
    x["duracao_quebrada"] = _cru(_folha(
        _cab(("CNS", "NOME DO PACIENTE", "DIA", "MES", "ANO", "CPF"))
        + _linha(2, _c("A2", "1.0000000123", s=4), _c("B2", "X", t="str"), _c("C2", "0.123456789", s=6),
                 _c("D2", "-0.3333333333", s=4), _c("E2", "2.99999999999", s=6), _c("F2", "1.5e-9", s=4))))
    x["numero_nan"] = _cru(_folha(_cab() + _linha(2, _c("A2", "NaN"), _c("B2", "X", t="str"))))
    x["numero_infinito"] = _cru(_folha(_cab() + _linha(2, _c("A2", "1e400"), _c("B2", "X", t="str"))))
    x["numero_nan_na_linha_3"] = _cru(_folha(_cab() + _linha(2, _c("A2", "1"), _c("B2", "X", t="str"))
                                             + _linha(3, _c("A3", "abc"))))
    x["data_fora_do_limite"] = _cru(_folha(_cab() + _linha(2, _c("A2", "1"), _c("B2", "99999999", s=1))))
    x["destino_absoluto"] = _cru(_folha(_cab() + _linha(2, _c("A2", "1"), _c("B2", "ABS", t="str"))),
                                 alvo="/xl/worksheets/sheet1.xml")
    x["outra_aba_listagem_vazia"] = _cru("", abas=[("LISTAGEM", _folha(_cab() + _linha(2, _c("A2", "1"),
                                                                                      _c("B2", "PRIMEIRA", t="str")))),
                                                   ("listagem", _folha(_cab() + _linha(2, _c("A2", "2"))))])
    x["aba_vazia"] = _cru(_folha(""))
    x["linha_vazia_no_meio"] = _cru(_folha(_cab() + "<row r=\"2\"/>" + _linha(3, _c("A3", "3"))
                                           + _linha(4, _c("A4", "4"), extra=' hidden="1"')))
    x["outro_namespace"] = _cru(_folha(_cab() + _linha(2, _c("A2", "1"), _c("B2", "X", t="str")))
                                .replace("spreadsheetml/2006/main", "spreadsheetml/2006/OUTRO"))
    x["xml_quebrado"] = _cru(_folha(_cab() + "<row r=\"2\"><c r=\"A2\"><v>1</v></row>"))
    return x


def _vetores_listagens(pasta: Path) -> List[Dict[str, Any]]:
    destino = pasta / "listagens"
    destino.mkdir(parents=True, exist_ok=True)
    casos = []
    for nome, dados in _listagens().items():
        arquivo = destino / f"{nome}.xlsx"
        arquivo.write_bytes(dados)
        lido = _ou_erro(lambda a=arquivo: ler_listagem(a))
        casos.append({"nome": nome, "arquivo": arquivo.name, "eh": eh_arquivo_de_prontuario(arquivo),
                      "ler": lido if isinstance(lido, str) else {"pacientes": lido.pacientes, "total": lido.total,
                                                                  "ocultos": lido.ocultos}})
    # nomes de arquivo que nem chegam a ser abertos
    with tempfile.TemporaryDirectory() as td:
        for nome, conteudo_ in [("planilha.xls", _listagens()["padrao"]), ("PLANILHA.XLSM", _listagens()["padrao"]),
                                ("texto.xlsx", b"isto nao e um Excel"), ("vazio.xlsx", b"")]:
            arquivo = Path(td) / nome
            arquivo.write_bytes(conteudo_)
            lido = _ou_erro(lambda a=arquivo: ler_listagem(a))
            casos.append({"nome": "arquivo:" + nome, "eh": eh_arquivo_de_prontuario(arquivo),
                          "ler": lido if isinstance(lido, str) else {"pacientes": lido.pacientes, "total": lido.total,
                                                                      "ocultos": lido.ocultos}})
        casos.append({"nome": "arquivo:nao_existe.xlsx", "eh": eh_arquivo_de_prontuario(Path(td) / "nao_existe.xlsx"),
                      "ler": _ou_erro(lambda: ler_listagem(Path(td) / "nao_existe.xlsx"))})
    return casos


# ------------------------------------------------------------------ cabeçalho

CHAVES = ["CNS", " cns ", "NOME DA MÃE", "MÊS ", "Mês", "PRONTUÁRIO", "ENDEREÇO", "a\t\nb", "ß", "ﬁ", "Ǆ", "İ", "",
          "  ", "x\u0301\u0327", "\u00a0nbsp\u00a0", "\u2003em", "\u0345", "ǅ", 12, 12.0, None, True, "Ⅻ", "ﬀ"]


def _vetores_chaves() -> Dict[str, Any]:
    validos = [cp for cp in range(0x110000) if unicodedata.category(chr(cp)) not in ("Cn", "Cs")]
    texto = "\n".join(f"{cp}:{leitura._chave(chr(cp))}" for cp in validos)
    combinantes = [cp for cp in validos if unicodedata.combining(chr(cp))]
    return {"casos": [[v, leitura._chave(v)] for v in CHAVES],
            "intervalos": _intervalos(validos),
            "todos_sha256": hashlib.sha256(texto.encode("utf-8", "surrogatepass")).hexdigest(),
            "combinantes": _intervalos(combinantes)}


def _intervalos(cps: List[int]) -> List[List[int]]:
    saida: List[List[int]] = []
    for cp in cps:
        if saida and saida[-1][1] == cp - 1:
            saida[-1][1] = cp
        else:
            saida.append([cp, cp])
    return saida


# ------------------------------------------------------------------ conteúdo

COLUNAS = leitura.COLUNAS


def _p(**v: Any) -> Dict[str, Any]:
    base = dict(zip(COLUNAS, [str(x).strip() for x in paciente(1)]))
    base.update(v)
    return base


PACIENTES: Dict[str, Dict[str, Any]] = {
    "base": _p(),
    "vazio": {},
    "so_nome": {"NOME DO PACIENTE": "X"},
    "zeros_perdidos": {"NOME DO PACIENTE": "X", "CPF": "1234567890", "CNS": "7000000001", "LOGRADOURO": "999"},
    "documentos_estranhos": _p(CPF="123.456.789-01", CNS="7000 0000 0000 001", DIA="", MES="1"),
    "documentos_longos": _p(CPF="123456789012", CNS="7000000000000012", TELEFONE=" (21) 9999 "),
    "digitos_de_outro_alfabeto": _p(CPF="١٢٣٤٥٦٧٨٩٠", CNS="٧"),
    "sexo_e_cor": _p(SEXO="m", COR="1"),
    "sexo_e_cor_desconhecidos": _p(SEXO="x", COR="99"),
    "cor_com_zeros": _p(COR="004"),
    "cor_zero": _p(COR="0"),
    "cor_texto": _p(COR="PARDA"),
    "data_curta": _p(DIA="1", MES="1", ANO="80"),
    "data_longa": _p(DIA="123", MES="ab", ANO="2000"),
    "via_conhecida_sem_zeros": _p(LOGRADOURO="81"),
    "via_so_zeros": _p(LOGRADOURO="000"),
    "via_vazia": _p(LOGRADOURO=""),
    "so_rua": _p(LOGRADOURO="", NUMERO="", BAIRRO="", CIDADE=""),
    "so_numero": _p(LOGRADOURO="", ENDERECO="", BAIRRO=""),
    "so_bairro_e_cidade": _p(LOGRADOURO="", ENDERECO="", NUMERO=""),
    "endereco_todo_vazio": _p(LOGRADOURO="", ENDERECO="", NUMERO="", BAIRRO="", CIDADE=""),
    "valores_nao_texto": {"NOME DO PACIENTE": 12.0, "CNS": 7.0e14, "CPF": 1234567890.0, "DIA": 7, "MES": 2.0,
                          "ANO": 1980.0, "SEXO": None, "COR": 3.0, "TELEFONE": float("nan"), "NUMERO": True},
    "texto_com_espacos": _p(**{"NOME DO PACIENTE": "  MARIA  ", "NOME DA MAE": "\tJOANA\n", "SEXO": " f "}),
    "infinito": _p(TELEFONE=float("inf")),
}


def _vetores_conteudo() -> List[Dict[str, Any]]:
    casos = []
    for nome, p in PACIENTES.items():
        r = _ou_erro(lambda p=p: montar_prontuario(p))
        casos.append({"nome": nome, "paciente": [[k, v] for k, v in p.items()],
                      "resultado": r if isinstance(r, str) else [[k, v] for k, v in r["sobrescritas"].items()]})
    return casos


# ------------------------------------------------------------------ PDF

def _vetores_exportar(pasta: Path) -> Dict[str, Any]:
    from reportlab import rl_config
    from reportlab.pdfgen import canvas as rl_canvas

    pacientes = [_p(), PACIENTES["so_nome"], _p(**{"NOME DO PACIENTE": ""}),
                 _p(**{"NOME DO PACIENTE": "NOME " * 40}), PACIENTES["texto_com_espacos"], PACIENTES["vazio"]]
    progresso: List[List[str]] = []
    with tempfile.TemporaryDirectory() as td, fontes_do_java():
        gravadores: List[Gravador] = []

        def novo(*a: Any, **k: Any) -> Gravador:
            g = Gravador(*a, **k)
            gravadores.append(g)
            return g

        with mock.patch.object(render._canvas, "Canvas", novo):
            caminho, total = exportar_prontuarios(pacientes, Path(td) / "sub" / "p.pdf",
                                                  lambda t, d: progresso.append([t, d]))
        vazio = _ou_erro(lambda: exportar_prontuarios([], Path(td) / "v.pdf"))
        with mock.patch.object(rl_config, "invariant", 1):
            original = rl_canvas.Canvas

            def invariante(*a: Any, **k: Any):
                k["invariant"] = 1
                return original(*a, **k)

            with mock.patch.object(render._canvas, "Canvas", invariante):
                exportar_prontuarios(pacientes[:3], pasta / "prontuarios.pdf")
    ops = gravadores[0].ops
    return {"pacientes": [[[k, v] for k, v in p.items()] for p in pacientes], "total": total, "nome": caminho.name,
            "progresso": progresso, "documento": [linha_da_op(op) for op in ops if op[0] in DOCUMENTO],
            "desenho": _desenho(ops), "vazio": vazio,
            "um_paciente": [linha_da_op(op) for op in _so_um(pacientes[0])]}


def _so_um(p: Dict[str, Any]) -> List[List[Any]]:
    gravadores: List[Gravador] = []

    def novo(*a: Any, **k: Any) -> Gravador:
        g = Gravador(*a, **k)
        gravadores.append(g)
        return g

    with tempfile.TemporaryDirectory() as td, fontes_do_java(), mock.patch.object(render._canvas, "Canvas", novo):
        exportar_prontuarios([p], Path(td) / "p.pdf")
    return gravadores[0].ops


NOMES = [r"C:\x\PRONTUARIO: a|b.xlsx", "planilha.xlsx", "", ".xlsx", "___.xlsx", "x" * 100 + ".xlsx", "a  b\tc.xlsx",
         "pasta/sub/", "Ação.xlsx", "CON.xlsx", " . nome . .xlsx", 12]


def _vetores_nomes() -> List[List[Any]]:
    class Hoje(dt.date):
        @classmethod
        def today(cls):  # noqa: D102
            return HOJE

    with mock.patch.object(render, "date", Hoje):
        return [[n, render.nome_arquivo_prontuarios(n)] for n in NOMES]


# ------------------------------------------------------------------ geração

def gerar(pasta: Path) -> None:
    pasta.mkdir(parents=True, exist_ok=True)
    for antigo in list(pasta.glob("*.json")) + list(pasta.glob("*.pdf")) + list(pasta.glob("listagens/*")):
        antigo.unlink()
    render._MODELO = None
    modelo = render.carregar_modelo_prontuario()
    dump = _dump_modelo(modelo)
    dump["escala_das_paginas"] = render._escala(modelo)
    (pasta / "modelo.json").write_bytes(_json_compacto(dump))
    (pasta / "listagens.json").write_bytes(_json(_vetores_listagens(pasta)))
    (pasta / "chaves.json").write_bytes(_json(_vetores_chaves()))
    (pasta / "conteudo.json").write_bytes(_json(_vetores_conteudo()))
    (pasta / "nomes.json").write_bytes(_json(_vetores_nomes()))
    (pasta / "exportar.json").write_bytes(_json(_vetores_exportar(pasta)))
    assert conteudo is not None
