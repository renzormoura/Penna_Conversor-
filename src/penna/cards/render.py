"""Geração do PDF das fichas: uma ficha por linha da planilha, todas no mesmo arquivo."""
from __future__ import annotations

from pathlib import Path
from typing import Any, Dict, List, Tuple

from ._reportlab import canvas as _canvas
from .content import montar_ficha
from .extras import EXTRA_GAP, desenhar_extras, escala_da_ficha
from .page import cabecalho_rodape, desenhar_pagina
from .pdf_text import exigir_reportlab
from .template import Modelo, carregar_modelo
from .text import valor_texto


def _novo_pdf(caminho: Path, modelo: Modelo, titulo: str):
    caminho = Path(caminho)
    caminho.parent.mkdir(exist_ok=True, parents=True)
    c = _canvas.Canvas(str(caminho), pagesize=modelo.pagina)
    # Codificação de fonte = UTF-8 (sobrescreve o default WinAnsi/Cp1252 do
    # reportlab) para que os glyphs acentuados que o PDF já contém sejam
    # extraídos pelo pdfminer / dumppdf com o texto correto.
    c._doc.userencode = False
    c.setTitle(titulo[:120])
    c.setAuthor("Penna Conversor")
    c.setSubject("Ficha da OCI (APAC)")
    return c


def _desenhar_ficha(c, modelo: Modelo, row: Any) -> None:
    """Desenha as páginas de uma ficha no PDF aberto (a numeração do rodapé recomeça em cada ficha)."""
    ficha = montar_ficha(row)
    # Uma página: o formulário inteiro em escala reduzida e, abaixo dele, o
    # bloco de OUTROS DADOS DA LINHA (quando a linha tem algo fora do
    # formulário) em vez de uma segunda página.
    escala = escala_da_ficha(modelo, ficha)
    nc = modelo.colunas_para(ficha["sobrescritas"])
    ultima = len(modelo.paginas) - 1
    numero = 1
    for i, (r1, r2) in enumerate(modelo.paginas):
        y_fim = desenhar_pagina(c, modelo, ficha["sobrescritas"], r1, r2,
                                 ficha["ocultar"], ficha["suprimir"], escala)
        if i == ultima and ficha["extras"]:
            desenhar_extras(c, modelo, ficha["extras"], escala,
                             y_fim - EXTRA_GAP, nc)
        cabecalho_rodape(c, modelo, numero)
        c.showPage()
        numero += 1


def gerar_ficha_pdf(row: Any, caminho: Path) -> Path:
    """Gera o PDF da ficha de uma linha e devolve o caminho gravado."""
    exigir_reportlab()
    modelo = carregar_modelo()
    nome_paciente = valor_texto(dict(row).get("Nome_Paciente")) if row is not None else ""
    c = _novo_pdf(caminho, modelo, f"Ficha da OCI - {nome_paciente or 'Paciente'}")
    _desenhar_ficha(c, modelo, row)
    c.save()
    return Path(caminho)


def exportar_fichas(df: Any, caminho: Path, progresso=None) -> Tuple[Path, int]:
    """Gera UM PDF com a ficha de cada linha do DataFrame, na ordem da planilha.

    ``progresso(titulo, detalhe)`` é opcional (mesmo contrato da tela de
    carregamento usada pela UI). Devolve ``(caminho do PDF, quantidade de fichas)``.
    O PDF tem um marcador por paciente para navegar pelo índice do leitor de PDF.
    """
    exigir_reportlab()
    linhas: List[Dict[str, str]] = []
    for _, serie in df.iterrows():
        row = {str(chave): valor_texto(valor) for chave, valor in serie.to_dict().items()}
        if any(row.values()):
            linhas.append(row)
    if not linhas:
        raise ValueError("A planilha não tem linhas para gerar fichas.")

    modelo = carregar_modelo()
    total = len(linhas)
    c = _novo_pdf(caminho, modelo, f"Fichas da OCI - {total} paciente(s)")
    for indice, row in enumerate(linhas, start=1):
        nome = row.get("Nome_Paciente") or f"Ficha {indice:03d}"
        chave = f"ficha{indice}"
        c.bookmarkPage(chave)
        c.addOutlineEntry(f"{indice:03d} - {nome}"[:100], chave, level=0)
        _desenhar_ficha(c, modelo, row)
        if progresso is not None:
            progresso(f"Gerando fichas em PDF… {indice}/{total}", nome)
    c.save()
    return Path(caminho), total
