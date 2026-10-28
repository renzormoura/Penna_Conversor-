"""Catálogo de procedimentos e pacotes de OCI, a partir do SIGTAP que o Conversor já carrega (somente leitura).

Um **pacote** é o procedimento principal (por exemplo, uma OCI) com os secundários compatíveis (``S_PAPA``).
Quem digita escolhe o pacote e desmarca o que não foi feito (D-38: todas as OCIs, e extensível a outros procedimentos).
"""
from __future__ import annotations

from dataclasses import dataclass
from typing import Any, Dict, List, Optional

from penna.validation import lookups

from .normalizacao import normalizar_nome, so_digitos


class CatalogoIndisponivel(Exception):
    """A tabela de procedimentos (SIGTAP) não está disponível neste computador."""


@dataclass(frozen=True)
class Procedimento:
    codigo: str            # 10 dígitos (9 + dígito verificador), como vai no TXT
    id9: str
    nome: str
    principal: bool        # pode ser procedimento principal de APAC
    secundario: bool
    exige_secundario: bool
    exige_cbo: bool
    qtd_max: int
    oci: bool
    sexo: str              # "M", "F" ou "A" (ambos)
    idade_min: int         # em anos (999 = sem limite)
    idade_max: int

    def como_dict(self) -> Dict[str, Any]:
        return {
            "codigo": self.codigo, "nome": self.nome, "oci": self.oci, "exige_secundario": self.exige_secundario,
            "exige_cbo": self.exige_cbo, "qtd_max": self.qtd_max,
        }


def _numero(texto: str, padrao: int) -> int:
    try:
        return int((texto or "").strip() or padrao)
    except ValueError:
        return padrao


def _de_registro(r: Dict[str, str]) -> Procedimento:
    id9 = (r.get("PA_ID") or "").strip()
    nome = (r.get("PA_DC") or "").strip()
    return Procedimento(
        codigo=id9 + (r.get("PA_DV") or "").strip(), id9=id9, nome=nome,
        principal=(r.get("PA_PRINC") or "").strip().upper() == "S",
        secundario=(r.get("PA_SECUN") or "").strip().upper() == "S",
        exige_secundario=(r.get("PA_SECOBRI") or "").strip().upper() == "S",
        exige_cbo=(r.get("PA_EXIGCBO") or "").strip().upper() == "S",
        qtd_max=_numero(r.get("PA_QTDMAX", ""), 9999),
        oci=normalizar_nome(nome).startswith("OCI"),
        sexo=(r.get("PA_SEXO") or "A").strip().upper() or "A",
        idade_min=_numero(r.get("PA_IDADEMN", ""), 999), idade_max=_numero(r.get("PA_IDADEMX", ""), 999),
    )


class Catalogo:
    """Procedimentos vigentes na competência e as compatibilidades principal x secundário."""

    def __init__(self, procedimentos: Dict[str, Procedimento], pares: Dict[str, Dict[str, str]], competencia: str) -> None:
        self._por_codigo = procedimentos
        self._por_id9 = {p.id9: p for p in procedimentos.values()}
        self._pares = pares
        self.competencia = competencia

    def __len__(self) -> int:
        return len(self._por_codigo)

    def obter(self, codigo: str) -> Optional[Procedimento]:
        d = so_digitos(codigo)
        return self._por_codigo.get(d.zfill(10)) if len(d) >= 10 else self._por_id9.get(d.zfill(9))

    def nomes(self) -> Dict[str, str]:
        """``{código de 10 dígitos: nome}`` de todos os procedimentos."""
        return {codigo: p.nome for codigo, p in self._por_codigo.items()}

    def ocis(self) -> List[Procedimento]:
        return sorted((p for p in self._por_codigo.values() if p.oci and p.principal), key=lambda p: p.nome)

    def buscar(self, termo: str, somente_principais: bool = True, limite: int = 30) -> List[Procedimento]:
        """Por código (pedaço) ou por nome (palavras em qualquer ordem). As OCIs vêm primeiro."""
        texto = (termo or "").strip()
        if not texto:
            return self.ocis()[:limite]
        numeros = so_digitos(texto)
        if numeros and len(numeros) == len(texto.replace(".", "").replace("-", "").replace(" ", "")):
            achados = [p for p in self._por_codigo.values() if p.codigo.startswith(numeros) or p.id9.startswith(numeros)]
        else:
            palavras = normalizar_nome(texto).split()
            achados = [p for p in self._por_codigo.values() if all(w in normalizar_nome(p.nome) for w in palavras)]
        if somente_principais:
            achados = [p for p in achados if p.principal]
        return sorted(achados, key=lambda p: (not p.oci, p.nome))[:limite]

    def pacote(self, codigo: str) -> Dict[str, Any]:
        """O principal e os secundários compatíveis (todos marcados por padrão; quem digita desmarca)."""
        principal = self.obter(codigo)
        if principal is None:
            raise KeyError(f"Procedimento {codigo} não encontrado no SIGTAP da competência {self.competencia}.")
        secundarios: List[Dict[str, Any]] = []
        for id9, qtmax in sorted(self._pares.get(principal.id9, {}).items()):
            sec = self._por_id9.get(id9)
            if sec is None:
                continue
            maximo = _numero(qtmax, 9999)
            secundarios.append({**sec.como_dict(), "qtd_max": maximo, "quantidade": 1, "marcado": True})
        return {"principal": {**principal.como_dict(), "quantidade": 1}, "secundarios": secundarios}


_cache: Dict[tuple, Catalogo] = {}


def carregar(competencia: str = "", sigtap_competencia: Optional[str] = None) -> Catalogo:
    """Catálogo da competência (memorizado). Levanta :class:`CatalogoIndisponivel` se não houver tabela."""
    chave = (competencia, sigtap_competencia)
    if chave in _cache:
        return _cache[chave]
    bruto = lookups.carregar_catalogo_procedimentos(competencia, sigtap_competencia)
    if not bruto:
        raise CatalogoIndisponivel("A tabela de procedimentos (SIGTAP) não foi encontrada neste computador.")
    procedimentos = {}
    for registro in bruto.values():
        p = _de_registro(registro)
        if p.id9:
            procedimentos[p.codigo] = p
    pares = lookups.pares_secundarios(competencia or max((r.get("PA_CMP", "") for r in bruto.values()), default=""), sigtap_competencia) or {}
    catalogo = Catalogo(procedimentos, pares, competencia)
    _cache[chave] = catalogo
    return catalogo


def limpar_cache() -> None:
    _cache.clear()
