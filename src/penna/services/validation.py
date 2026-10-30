"""Caso de uso: ler a planilha e validá-la (pré-validação e etapa inicial da exportação)."""
from __future__ import annotations

from dataclasses import dataclass
from pathlib import Path
from typing import Any, Callable, Iterable

from penna.layout import aplicar_competencia, carregar_planilha, competencia_da_planilha
from penna.reference import sigtap
from penna.validation import ResultadoValidacao, validar_planilha

Progresso = Callable[[str, str], None]


@dataclass(frozen=True)
class PlanilhaValidada:
    """Planilha lida, a competência que vale e o relatório de consistência.

    ``competencia`` é a escolhida pelo usuário ou, em Automático, a da planilha (``competencia_planilha``).
    """

    df: Any
    competencia: str
    ocorrencias: ResultadoValidacao
    competencia_planilha: str = ""
    distribuicao: Any = None      # numeração distribuída pelo programa (``None`` sem lista de números)


def resolver_sigtap(escolhido: str, competencia_planilha: str = "") -> str:
    """Competência SIGTAP a usar, sem tocar na UI (segura em thread).

    - seleção manual: exatamente o que o usuário escolheu;
    - Automático: o ZIP do mês da planilha, se já estiver em cache, para evitar
      o fallback ao mês anterior dos DBF locais.
    """
    if escolhido:
        return escolhido
    if not competencia_planilha:
        return ""
    try:
        em_cache = sigtap.listar_competencias_cache()
    except OSError:  # pasta de cache inacessível: segue com as bases locais
        return ""
    return competencia_planilha if competencia_planilha in em_cache else ""


def validar_arquivo(excel_path: Path, escolha_sigtap: str, progresso: Progresso, numeracao: Any = None) -> PlanilhaValidada:
    """Lê a planilha, define a competência, resolve a base SIGTAP e valida.

    ``escolha_sigtap`` é o mês escolhido pelo usuário (vazio = Automático, o mês da planilha). A escolha manda
    sobre a planilha: todas as linhas passam a valer nesse mês, para a validação e para o TXT.

    ``numeracao`` é a lista de números APAC (``penna.numeracao.ListaNumeros``): as linhas sem ``Numero_Apac`` recebem número antes
    da validação, para o relatório já valer para o que será gerado.

    Roda dentro da thread da tarefa; ``progresso(titulo, detalhe)`` atualiza a tela de carregamento.
    """
    progresso("Lendo a planilha…", excel_path.name)
    df = carregar_planilha(excel_path)
    da_planilha = competencia_da_planilha(df)
    competencia = escolha_sigtap or da_planilha
    if escolha_sigtap:
        df = aplicar_competencia(df, escolha_sigtap)
    distribuicao = None
    if numeracao is not None and len(numeracao):
        from penna.numeracao import distribuir

        progresso("Distribuindo a numeração…", f"{len(numeracao)} números na lista")
        distribuicao = distribuir(df, numeracao, competencia=competencia)
        df = distribuicao.df
    sigtap = resolver_sigtap(escolha_sigtap, competencia)
    progresso("Conferindo a consistência…", "aplicando as regras APAC-MAG — pode levar alguns segundos")
    return PlanilhaValidada(df, competencia, validar_planilha(df, sigtap_competencia=sigtap or None), da_planilha, distribuicao)


def texto_regras_desativadas(regras: Iterable[str] | None) -> str:
    """Aviso de validação parcial (``""`` quando todas as regras rodaram).

    Primeira linha: resumo curto (status); as demais listam as regras que ficaram de fora.
    """
    regras = list(regras or ())
    if not regras:
        return ""
    plural = "regras desativadas" if len(regras) != 1 else "regra desativada"
    return f"{len(regras)} {plural} nesta validação (base ausente).\n" + "\n".join(f"• {r}" for r in regras)
