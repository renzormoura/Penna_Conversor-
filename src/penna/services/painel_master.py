"""Dados da tela do Penna Master, prontos para a interface (JSON simples). Sem Tk e sem relé.

A tela em HTML só desenha o que sai daqui: números já formatados em pt-BR, situação de cada setor, o que cada
ação permite e os gráficos. As regras (quem pode fechar, o que é "aguardando") ficam neste módulo, não na tela.
"""
from __future__ import annotations

from datetime import datetime
from typing import Any, Dict, List, Mapping, Optional, Sequence

from penna.resumo import totais_do_resumo

from . import dashboard as d
from .master import Conferencia, DadosGerais
from .secretaria import ESTADOS

ESTADOS_PARA_FECHAR = ("enviada", "em_conferencia", "retificada", "fechada")
SITUACOES = {**ESTADOS, "retificada": "Retificada", "reaberta": "Reaberta", d.AGUARDANDO: "Aguardando envio"}
MAX_LINHAS_NA_CONFERENCIA = 200


def rotulo_do_mes(cmpt: str) -> str:
    """``202603`` -> ``março de 2026`` (vazio se não for uma competência)."""
    return d.rotulo_competencia(cmpt, longo=True) if len(cmpt) == 6 and cmpt.isdigit() else ""


def _kpi(k: d.Kpi) -> Dict[str, Any]:
    return {"rotulo": k.rotulo, "valor": k.valor, "variacao": k.variacao, "variacao_texto": d.formatar_variacao(k.variacao),
            "detalhe": k.detalhe}


def _acumulado_do_ano(resumos: Mapping[d.Chave, Mapping[str, Any]], cmpt: str) -> int:
    return sum(totais_do_resumo(r)[0] for (_, c), r in resumos.items() if c[:4] == cmpt[:4] and c <= cmpt)


def _acoes(estado: str, analista: bool) -> Dict[str, bool]:
    if not analista:
        return {"conferir": False, "fechar": False, "reabrir": False}
    return {"conferir": estado != d.AGUARDANDO, "fechar": estado in ESTADOS_PARA_FECHAR, "reabrir": estado == "fechada"}


def _situacao(estado: str, analista: bool) -> str:
    if analista:
        return SITUACOES.get(estado, estado)
    return "Aguardando publicação" if estado == d.AGUARDANDO else "Publicado"


def _quando(iso: str) -> str:
    return f"{iso[8:10]}/{iso[5:7]} {iso[11:16]}" if len(iso) >= 16 else ""


def _fechados(dados: DadosGerais) -> List[Dict[str, Any]]:
    """Cada setor fechado em cada mês, do mês mais recente para o mais antigo (a tela agrupa por mês)."""
    fechadas = sorted((e for e in dados.entradas if e.estado == "fechada"), key=lambda e: (e.setor, e.cmpt))
    fechadas.sort(key=lambda e: e.cmpt, reverse=True)  # estável: dentro do mês, os setores seguem em ordem alfabética
    saida = []
    for e in fechadas:
        resumo = dados.resumos.get((e.setor, e.cmpt))
        apacs = totais_do_resumo(resumo)[0] if resumo else 0
        saida.append({"setor": e.setor, "cmpt": e.cmpt, "mes": d.rotulo_competencia(e.cmpt, longo=True),
                      "mes_curto": d.rotulo_competencia(e.cmpt), "apacs": apacs,
                      "apacs_texto": d.formatar_inteiro(apacs) if apacs else "—", "ver": e.ver, "recebido_em": _quando(e.recebido_em)})
    return saida


def montar_painel(dados: DadosGerais, setores: Sequence[str], cmpt: Optional[str], *, analista: bool) -> Dict[str, Any]:
    """Tudo o que a tela principal mostra para a competência ``cmpt`` (a mais recente, se omitida ou desconhecida)."""
    meses = d.meses_com_dados(dados.entradas, dados.resumos)
    escolhida = cmpt if cmpt in meses else (meses[0] if meses else "")
    base = escolhida or datetime.now().strftime("%Y%m")
    ind = d.indicadores_geral(dados.resumos, base, setores, avisos=dados.avisos)
    visao = d.visao_do_mes(dados.entradas, dados.resumos, setores, base)
    kpis = [_kpi(k) for k in ind.kpis[:3]]
    if not analista:
        kpis[2] = {**kpis[2], "rotulo": "Setores publicados", "valor": str(len(ind.setores)),
                   "detalhe": d.rotulo_competencia(base, longo=True)}
    kpis.append({"rotulo": f"Acumulado de {base[:4]}", "valor": d.formatar_inteiro(_acumulado_do_ano(dados.resumos, base)),
                 "variacao": None, "variacao_texto": "", "detalhe": f"janeiro a {d.MESES_LONGOS[int(base[4:6]) - 1]}"})
    return {
        "analista": analista,
        "competencias": [{"cmpt": c, "rotulo": d.rotulo_competencia(c, longo=True)} for c in meses],
        "cmpt": escolhida,
        "rotulo": d.rotulo_competencia(base, longo=True),
        "anterior": d.rotulo_competencia(visao.anterior) if visao.anterior else "",
        "kpis": kpis,
        "fechamento": {"total": len(visao.linhas), "fechados": visao.fechados, "em_conferencia": visao.em_conferencia,
                       "para_conferir": visao.para_conferir, "aguardando": visao.aguardando,
                       "faltam": [linha.setor for linha in visao.linhas if linha.estado == d.AGUARDANDO]},
        "serie": [{"cmpt": p.cmpt, "rotulo": d.rotulo_competencia(p.cmpt), "apacs": p.apacs, "qtde": p.qtde} for p in ind.serie],
        "setores": [
            {"setor": linha.setor, "estado": linha.estado, "situacao": _situacao(linha.estado, analista),
             "apacs": linha.apacs, "apacs_texto": d.formatar_inteiro(linha.apacs) if linha.apacs else "—", "anterior": linha.anterior,
             "variacao": linha.variacao, "variacao_texto": d.formatar_variacao(linha.variacao), "ver": linha.ver,
             "recebido_em": _quando(linha.recebido_em), "publicado": linha.publicado, "acoes": _acoes(linha.estado, analista)}
            for linha in visao.linhas],
        "fechados": _fechados(dados),
        "faixas": [{"rotulo": b.rotulo, "valor": int(b.valor)} for b in ind.faixas],
        "sexos": [{"rotulo": b.rotulo, "valor": int(b.valor)} for b in ind.sexos],
        "municipios": [{"rotulo": b.rotulo, "valor": int(b.valor)} for b in ind.municipios],
        "procedimentos": [{"rotulo": b.rotulo, "valor": int(b.valor), "detalhe": b.detalhe} for b in ind.procedimentos],
        "atividade": [{"quando": q, "setor": s, "texto": t} for q, s, t in d.atividades(dados.entradas)],
        "avisos": list(dados.avisos),
        "vazio": not dados.entradas,
    }


def conferencia_para_json(c: Conferencia, situacao: str = "") -> Dict[str, Any]:
    """O que a janela de conferência mostra: totais, avisos de inconsistência e as linhas do resumo."""
    return {
        "setor": c.setor, "cmpt": c.cmpt, "rotulo": d.rotulo_competencia(c.cmpt, longo=True), "ver": c.ver, "situacao": situacao,
        "gerado_em": c.gerado_em[:16].replace("T", " "), "responsavel": c.responsavel,
        "apacs": d.formatar_inteiro(c.totais.get("apacs", 0)), "qtde": d.formatar_inteiro(c.totais.get("qtde", 0)),
        "total_linhas": len(c.linhas), "problemas": list(c.problemas),
        "linhas": [{k: linha.get(k, "") for k in ("proc", "faixa", "sexo", "municipio", "apacs", "qtde")}
                   for linha in c.linhas[:MAX_LINHAS_NA_CONFERENCIA]],
        "cortadas": max(0, len(c.linhas) - MAX_LINHAS_NA_CONFERENCIA),
    }


def nomes_dos_masters(cofre: Any) -> List[Dict[str, Any]]:
    return [{"nome": n, "papel": cofre.papel_de(n), "voce": n == cofre.aberto_por} for n in cofre.masters]
