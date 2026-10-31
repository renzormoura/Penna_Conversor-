"""PDF dos prontuários: um por paciente, duas páginas A4 cada (exames e assinaturas / anotações), num único arquivo."""
from __future__ import annotations

import re
from datetime import date
from pathlib import Path
from typing import Any, Dict, List, Optional, Sequence, Tuple

from penna.cards._reportlab import canvas as _canvas
from penna.cards.page import cabecalho_rodape, desenhar_pagina
from penna.cards.pdf_text import exigir_reportlab
from penna.cards.template import Modelo, bases_template
from penna.cards.text import valor_texto

from .conteudo import montar_prontuario

NOME_MODELO = "modelo_prontuario.xlsx"
FOLHA = "PRONTUARIO"
COLUNAS = 8                               # A..H
PAGINAS = ((1, 32), (36, 63))             # frente: dados, exames e assinaturas; verso: anotações de enfermagem e observações

_MODELO: Optional[Modelo] = None


def achar_modelo() -> Path:
    for base in bases_template():
        caminho = base / "dados" / NOME_MODELO
        if caminho.exists():
            return caminho
    raise FileNotFoundError(f"modelo do prontuário não encontrado (dados/{NOME_MODELO})")


def carregar_modelo_prontuario() -> Modelo:
    global _MODELO
    if _MODELO is None:
        modelo = Modelo(achar_modelo(), folha=FOLHA, colunas=COLUNAS, enxuto=True)
        modelo.paginas = list(PAGINAS)
        _MODELO = modelo
    return _MODELO


def _escala(modelo: Modelo) -> float:
    """Escala única para as duas páginas: 100% quando cabe, senão a menor que faz a página mais alta caber em A4."""
    larg_pag, alt_pag = modelo.pagina
    util_w = larg_pag - modelo.margem_esq - modelo.margem_dir
    util_h = alt_pag - modelo.margem_topo - modelo.margem_base
    mais_alta = max(modelo.altura_intervalo(r1, r2) for r1, r2 in modelo.paginas)
    return min(1.0, util_h / mais_alta, util_w / modelo.xs[modelo.n_colunas])


def nome_arquivo_prontuarios(excel_path: Any) -> str:
    """``Prontuarios_<planilha>_AAAAMMDD.pdf`` (seguro para o Windows)."""
    base = re.sub(r'[\\/:*?"<>|]', " ", Path(str(excel_path)).stem)
    base = re.sub(r"\s+", " ", base).strip(" ._")[:80] or "planilha"
    return f"Prontuarios_{base}_{date.today():%Y%m%d}.pdf"


def exportar_prontuarios(pacientes: Sequence[Dict[str, Any]], caminho: Path, progresso=None) -> Tuple[Path, int]:
    """Gera UM PDF com o prontuário de cada paciente, na ordem recebida. Devolve ``(caminho, quantidade)``."""
    exigir_reportlab()
    if not pacientes:
        raise ValueError("Nenhum paciente para gerar prontuários.")
    modelo = carregar_modelo_prontuario()
    escala = _escala(modelo)
    caminho = Path(caminho)
    caminho.parent.mkdir(exist_ok=True, parents=True)
    c = _canvas.Canvas(str(caminho), pagesize=modelo.pagina)
    c._doc.userencode = False
    c.setTitle(f"Prontuários - {len(pacientes)} paciente(s)")
    c.setAuthor("Penna Conversor")
    c.setSubject("Prontuário médico")
    total = len(pacientes)
    for indice, paciente in enumerate(pacientes, start=1):
        nome = valor_texto(paciente.get("NOME DO PACIENTE")) or f"Paciente {indice:03d}"
        chave = f"prontuario{indice}"
        c.bookmarkPage(chave)
        c.addOutlineEntry(f"{indice:03d} - {nome}"[:100], chave, level=0)
        conteudo = montar_prontuario(paciente)
        for numero, (r1, r2) in enumerate(modelo.paginas, start=1):
            desenhar_pagina(c, modelo, conteudo["sobrescritas"], r1, r2, conteudo["ocultar"], conteudo["suprimir"], escala)
            cabecalho_rodape(c, modelo, numero)
            c.showPage()
        if progresso is not None:
            progresso(f"Gerando prontuários em PDF… {indice}/{total}", nome)
    c.save()
    return caminho, total
