"""Um modelo de ficha escrito à mão (XML cru), com o que o modelo do projeto não exercita da leitura do openpyxl.

- ``<col min max>`` com intervalo (a largura vale só para a coluna ``min``), coluna sem ``width`` (13 do openpyxl),
  largura que cai no meio (1.5 * 7 = 10.5: o ``round`` do Python dá 10), coluna e linha escondidas, altura própria;
- sem ``pageMargins`` (as margens padrão do openpyxl);
- mesclagem abaixo da última célula (conta no ``max_row``) e mesclagem cujo canto não tem borda à direita e a célula do
  fim tem (o canto herda), com a borda de cima do canto passando para a faixa;
- cores: ``indexed`` 64 (preto) e ``indexed`` 10 com ``theme`` junto (o ``indexed`` vale mais), tema com ``tint``;
- data (``numFmtId`` 14) fora das células de dados, texto em linha (``inlineStr``), lógico, texto compartilhado com
  trechos formatados;
- cabeçalho com escape ``_x000a_``, fonte e tamanho; regra condicional "contém".
"""
from __future__ import annotations

import io
import zipfile

QUANDO = (2026, 1, 1, 0, 0, 0)

_ARQUIVOS = {
    "[Content_Types].xml": """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
<Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
<Override PartName="/xl/sharedStrings.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml"/>
<Override PartName="/xl/theme/theme1.xml" ContentType="application/vnd.openxmlformats-officedocument.theme+xml"/>
</Types>""",
    "_rels/.rels": """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>""",
    "xl/workbook.xml": """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
<sheets><sheet name="OCI OFTALMOLOGIA" sheetId="1" r:id="rId1"/></sheets>
</workbook>""",
    "xl/_rels/workbook.xml.rels": """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
<Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings" Target="sharedStrings.xml"/>
<Relationship Id="rId4" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/theme" Target="theme/theme1.xml"/>
</Relationships>""",
    "xl/theme/theme1.xml": """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<a:theme xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" name="Inventado"><a:themeElements>
<a:clrScheme name="Inventado">
<a:dk1><a:sysClr val="windowText" lastClr="000000"/></a:dk1><a:lt1><a:sysClr val="window" lastClr="FFFFFF"/></a:lt1>
<a:dk2><a:srgbClr val="1F497D"/></a:dk2><a:lt2><a:srgbClr val="EEECE1"/></a:lt2>
<a:accent1><a:srgbClr val="4F81BD"/></a:accent1><a:accent2><a:srgbClr val="C0504D"/></a:accent2>
<a:accent3><a:srgbClr val="9BBB59"/></a:accent3><a:accent4><a:srgbClr val="8064A2"/></a:accent4>
<a:accent5><a:srgbClr val="4BACC6"/></a:accent5><a:accent6><a:srgbClr val="F79646"/></a:accent6>
<a:hlink><a:srgbClr val="0000FF"/></a:hlink><a:folHlink><a:srgbClr val="800080"/></a:folHlink>
</a:clrScheme>
<a:fontScheme name="Inventado"><a:majorFont><a:latin typeface="Cambria"/><a:ea typeface=""/><a:cs typeface=""/></a:majorFont><a:minorFont><a:latin typeface="Calibri"/><a:ea typeface=""/><a:cs typeface=""/></a:minorFont></a:fontScheme>
<a:fmtScheme name="Inventado"><a:fillStyleLst/><a:lnStyleLst/><a:effectStyleLst/><a:bgFillStyleLst/></a:fmtScheme>
</a:themeElements></a:theme>""",
    "xl/sharedStrings.xml": """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="3" uniqueCount="3">
<si><t>DADOS DO PACIENTE</t></si>
<si><r><t>TEXTO </t></r><r><rPr><b/></rPr><t>EM TRECHOS</t></r></si>
<si><t xml:space="preserve">  ABC NO MEIO  </t></si>
</sst>""",
    "xl/styles.xml": """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<fonts count="4">
<font><sz val="11"/><name val="Calibri"/></font>
<font><b/><i val="0"/><sz val="9"/><color indexed="10" theme="5"/><name val="Arial"/></font>
<font><sz val="0"/><color theme="4" tint="-0.249977111117893"/><name val="Verdana"/></font>
<font><i/><color auto="1"/></font>
</fonts>
<fills count="5">
<fill><patternFill patternType="none"/></fill>
<fill><patternFill patternType="gray125"/></fill>
<fill><patternFill patternType="solid"><fgColor indexed="64"/></patternFill></fill>
<fill><patternFill patternType="solid"><fgColor theme="4" indexed="10"/></patternFill></fill>
<fill><patternFill patternType="solid"><fgColor theme="9" tint="0.3999755851924192"/></patternFill></fill>
</fills>
<borders count="4">
<border><left/><right/><top/><bottom/><diagonal/></border>
<border><left/><right/><top style="medium"><color rgb="FF00B050"/></top><bottom/><diagonal/></border>
<border><left/><right style="thin"><color indexed="64"/></right><top/><bottom style="double"/><diagonal/></border>
<border><left style="none"/><right style="hair"><color theme="1"/></right><top/><bottom/><diagonal/></border>
</borders>
<cellXfs count="8">
<xf numFmtId="0" fontId="0" fillId="0" borderId="0"/>
<xf numFmtId="14" fontId="0" fillId="0" borderId="0"/>
<xf numFmtId="0" fontId="1" fillId="2" borderId="1"><alignment horizontal="center" vertical="top" wrapText="1"/></xf>
<xf numFmtId="0" fontId="2" fillId="3" borderId="2"/>
<xf numFmtId="0" fontId="3" fillId="4" borderId="3"><alignment vertical="center"/></xf>
<xf numFmtId="0" fontId="0" fillId="1" borderId="0"/>
<xf numFmtId="0" fontId="0" fillId="0" borderId="2"/>
<xf numFmtId="0" fontId="0" fillId="0" borderId="1"/>
</cellXfs>
<dxfs count="1"><dxf><fill><patternFill><bgColor rgb="FFFFC7CE"/></patternFill></fill></dxf></dxfs>
</styleSheet>""",
    "xl/worksheets/sheet1.xml": """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<sheetFormatPr defaultRowHeight="12.5"/>
<cols>
<col min="1" max="3" width="1.5" customWidth="1"/>
<col min="5" max="5" customWidth="1"/>
<col min="6" max="6" width="20" hidden="1"/>
<col min="8" max="9" width="0"/>
</cols>
<sheetData>
<row r="1" ht="30" customHeight="1"><c r="A1" t="s"><v>0</v></c><c r="B1" s="2" t="inlineStr"><is><t>EM LINHA</t></is></c></row>
<row r="2"><c r="A2" s="1"><v>45000</v></c><c r="B2" t="b"><v>1</v></c><c r="C2" t="s"><v>1</v></c><c r="D2" s="3"><v>12.5</v></c></row>
<row r="3" hidden="1"><c r="A3" s="4"><v>7</v></c><c r="B3" t="s"><v>2</v></c></row>
<row r="5"><c r="A5" s="7"/><c r="C6" s="6"/></row>
<row r="6"><c r="C6" s="6"/></row>
<row><c r="E7" s="5" t="str"><v>FORMULA</v></c><c s="4"><v>1E3</v></c></row>
</sheetData>
<mergeCells count="3">
<mergeCell ref="A5:C6"/>
<mergeCell ref="D9:E10"/>
<mergeCell ref="A12:B13"/>
</mergeCells>
<conditionalFormatting sqref="A1:D3"><cfRule type="containsText" dxfId="0" priority="1" operator="containsText" text="ABC"><formula>NOT(ISERROR(SEARCH("ABC",A1)))</formula></cfRule></conditionalFormatting>
<conditionalFormatting sqref="E1:E9"><cfRule type="containsText" dxfId="0" priority="2" operator="containsText" text="x"><formula>NOT(ISERROR(SEARCH("",E1)))</formula></cfRule><cfRule type="cellIs" dxfId="0" priority="3" operator="equal"><formula>1</formula></cfRule></conditionalFormatting>
<headerFooter><oddHeader>&amp;L&amp;"Arial,Negrito"ESQ&amp;C&amp;12 LINHA UM_x000a_LINHA &amp;K00FF00DOIS&amp;RDIR</oddHeader><oddFooter>&amp;CMEIO&amp;RFolha &amp;P de &amp;N</oddFooter></headerFooter>
</worksheet>""",
}


def modelo_estranho() -> bytes:
    """O ``.xlsx``, com data fixa em cada entrada do zip."""
    saida = io.BytesIO()
    with zipfile.ZipFile(saida, "w", zipfile.ZIP_DEFLATED) as z:
        for nome, conteudo in _ARQUIVOS.items():
            info = zipfile.ZipInfo(nome, date_time=QUANDO)
            info.compress_type = zipfile.ZIP_DEFLATED
            z.writestr(info, conteudo.encode("utf-8"))
    return saida.getvalue()
