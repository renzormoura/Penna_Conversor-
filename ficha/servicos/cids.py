"""CIDs que o SIGTAP aceita em cada procedimento (``rl_procedimento_cid``), com o nome do CID (``tb_cid``).

Só leitura, direto do ZIP do SIGTAP que o Conversor já guarda em ``dados/sigtap_cache``; nada do Conversor é alterado.
"""
from __future__ import annotations

import threading
import zipfile
from pathlib import Path
from typing import Dict, List, Optional, Tuple

from penna import paths
from penna.reference import sigtap
from penna.reference.sigtap.layouts import ler_txt_zip

from .normalizacao import so_digitos

# posições dos TXT do SIGTAP (<tabela>_layout.txt): código do procedimento 1-10, CID 11-14, "principal" 15
_PROC, _CID, _PRINCIPAL = (0, 10), (10, 14), (14, 15)
_CODIGO_TB_CID, _NOME_TB_CID = (0, 4), (4, 104)

_cache: Dict[str, Tuple[Dict[str, List[Tuple[str, bool]]], Dict[str, str]]] = {}
_trava = threading.Lock()


def _zip_da_competencia(competencia: str) -> Optional[Path]:
    """O ZIP mais novo que não passa da competência de trabalho (sem nenhum assim, o mais antigo que existir)."""
    try:
        em_cache = sorted(sigtap.listar_competencias_cache())
    except OSError:
        return None
    if not em_cache:
        return None
    ate = [c for c in em_cache if c <= competencia]
    escolhida = ate[-1] if ate else (em_cache[0] if competencia else em_cache[-1])
    caminho = paths.executable_dir() / "dados" / "sigtap_cache" / f"TabelaUnificada_{escolhida}.zip"
    return caminho if caminho.exists() else None


def _tabelas(caminho: Path) -> Tuple[Dict[str, List[Tuple[str, bool]]], Dict[str, str]]:
    chave = str(caminho)
    with _trava:
        if chave in _cache:
            return _cache[chave]
    por_procedimento: Dict[str, List[Tuple[str, bool]]] = {}
    nomes: Dict[str, str] = {}
    try:
        with zipfile.ZipFile(caminho) as zf:
            for linha in ler_txt_zip(zf, "rl_procedimento_cid.txt"):
                proc, cid = linha[slice(*_PROC)].strip(), linha[slice(*_CID)].strip().upper()
                if len(proc) == 10 and cid:
                    por_procedimento.setdefault(proc, []).append((cid, linha[slice(*_PRINCIPAL)].strip().upper() == "S"))
            for linha in ler_txt_zip(zf, "tb_cid.txt"):
                cid = linha[slice(*_CODIGO_TB_CID)].strip().upper()
                if cid:
                    nomes[cid] = linha[slice(*_NOME_TB_CID)].strip()
    except (zipfile.BadZipFile, OSError):
        return {}, {}
    with _trava:
        _cache[chave] = (por_procedimento, nomes)
    return por_procedimento, nomes


def do_procedimento(codigo: str, competencia: str = "") -> List[Dict[str, object]]:
    """``[{codigo, nome, principal}]`` ordenado por código; lista vazia quando o SIGTAP não restringe o CID (ou não há tabela)."""
    caminho = _zip_da_competencia(competencia)
    if caminho is None:
        return []
    por_procedimento, nomes = _tabelas(caminho)
    digitos = so_digitos(codigo)
    return [{"codigo": cid, "nome": nomes.get(cid, ""), "principal": principal}
            for cid, principal in sorted(por_procedimento.get(digitos, []))]


def limpar_cache() -> None:
    with _trava:
        _cache.clear()
