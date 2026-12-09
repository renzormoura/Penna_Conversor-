"""Vetores do resumo agregado (``penna.resumo``) para a paridade do Java (F2.10).

Gera em ``esperado/vetores/resumo/``:

- ``faixas.json``: ``faixa_etaria`` para pares (nascimento, competência) difíceis;
- ``agregar.json``: ``agregar`` e ``para_bytes`` de linhas inventadas, das planilhas do corpus e das linhas que o
  ``ler_txt_apac`` lê do TXT esperado de cada uma (com mínimo 5 e 1), com o relógio fixo;
- ``analise.json``: ``por_procedimento``, ``por_faixa``, ``por_sexo``, ``por_municipio`` (vários limites) e
  ``totais_do_resumo`` de linhas de resumo com valores bons e estranhos;
- ``variacao.json``: ``variacao_percentual``.

Tudo inventado: nenhum dado real.
"""
from __future__ import annotations

import math
import random
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Callable, Dict, List

from penna.layout import carregar_planilha
from penna.layout.leitura import ler_txt_apac
from penna.resumo import (
    agregar,
    faixa_etaria,
    para_bytes,
    por_faixa,
    por_municipio,
    por_procedimento,
    por_sexo,
    totais_do_resumo,
    variacao_percentual,
)

from paridade.vetores_fichas import _json, _json_compacto

AGORA = datetime(2026, 7, 3, 12, 0, 0, tzinfo=timezone(timedelta(hours=-3)))


def _erro(e: BaseException) -> str:
    return f"ERRO: {type(e).__name__}"


def _ou_erro(f: Callable[[], Any]) -> Any:
    try:
        return f()
    except Exception as e:  # noqa: BLE001 - a quebra do Python também é referência para o Java
        return _erro(e)


def _pares(linha: Any) -> Any:
    """A linha como vai para o JSON: ``[[chave, valor], ...]`` (a ordem das colunas conta)."""
    return [[k, v] for k, v in linha.items()] if isinstance(linha, dict) else linha


# ------------------------------------------------------------------ faixa etária

NASCIMENTOS: List[Any] = [
    "", None, "abc", "19900315", "15/03/1990", "1990-03-15", "1990-03-15 00:00:00", "15031990", "199003",
    "20260601", "20260701", "20990101", "18000101", "18950101", "18960601", "19000229", "20000229", "20240229",
    "٢٠٢٠٠١٠١", "19٩٠0315", "2026.06.15", "31/02/2000", 19900315, 19900315.0, 1.5, True, "1990315", "0",
    "20060715", "20060601", "20060630", "19660601", "19660701", "19960601", "19960701",
    "19000101", "19010101", "19000601", "19000701",
]
COMPETENCIAS = ["202606", "202601", "202612", "2026", "", "202606xx", " 202606", "２０２６０６", "٢٠٢٦٠٦",
                "2026²6", "202613", "202600", "000101", "999912", "20260", "203006", "203106", "203112", "203201"]


def _vetores_faixas() -> List[List[Any]]:
    return [[n, c, _ou_erro(lambda n=n, c=c: faixa_etaria(n, c))] for n in NASCIMENTOS for c in COMPETENCIAS]


# ------------------------------------------------------------------ agregar

def _linha(**campos: Any) -> Dict[str, Any]:
    base = {"Cod_Procedimento": "0905010035", "Quantidade": "1", "Data_Nascimento": "19900315", "Sexo": "F",
            "IBGE": "3303401"}
    base.update(campos)
    return base


def _sorteadas(rng: random.Random, n: int) -> List[Dict[str, Any]]:
    codigos = ["0905010035", "0211060100", "905010035", "12", "12345678901", "", "0905010043", "abc"]
    sexos = ["F", "M", "f", "m", "", "X", "Masculino", "feminino", " F", "ﬀ", "ß"]
    ibges = ["3303401", "3304557", "3300100", "330340", "33034", "", "abc", "3303401-9", "٣٣٠٣٤٠١"]
    nascs = ["19900315", "19500101", "20200101", "20100601", "", "abc", "15/03/1970", "20990101", "19300101"]
    linhas = []
    for _ in range(n):
        linha = {"Cod_Procedimento": rng.choice(codigos), "Quantidade": rng.choice(["1", "2", "", "3", "x", "10"]),
                 "Data_Nascimento": rng.choice(nascs), "Sexo": rng.choice(sexos), "IBGE": rng.choice(ibges)}
        for i in range(1, rng.randint(0, 4)):
            linha[f"Sec{i}_Cod_Procedimento"] = rng.choice(codigos)
            linha[f"Sec{i}_Quantidade"] = rng.choice(["1", "2", "", "5"])
        linhas.append(linha)
    return linhas


def _casos_inventados() -> List[Dict[str, Any]]:
    rng = random.Random(2010)
    casos: List[Dict[str, Any]] = [
        {"nome": "grande", "linhas": [_linha(Quantidade="2")] * 6},
        {"nome": "pequena_perde_demografia", "linhas": [_linha()] * 3 + [_linha(Data_Nascimento="19500101", Sexo="M")] * 3},
        {"nome": "pequena_perde_municipio", "linhas": [_linha(IBGE="3303401"), _linha(IBGE="3304557"), _linha(IBGE="3300100")]},
        {"nome": "minimo_2", "linhas": [_linha()] * 2, "minimo": 2},
        {"nome": "minimo_0", "linhas": [_linha(), _linha(Sexo="M")], "minimo": 0},
        {"nome": "minimo_negativo", "linhas": [_linha()], "minimo": -1},
        {"nome": "secundarios", "linhas": [_linha(Sec1_Cod_Procedimento="0211060100", Sec1_Quantidade="3",
                                                  Sec2_Cod_Procedimento="0905010035", Sec2_Quantidade="4")] * 5},
        {"nome": "secundario_9_e_10", "linhas": [_linha(Sec9_Cod_Procedimento="0211060100", Sec9_Quantidade="2",
                                                       Sec10_Cod_Procedimento="0211060119", Sec10_Quantidade="7")] * 5},
        {"nome": "sem_procedimento", "linhas": [{"Nome_Paciente": "X"}, _linha(Quantidade="", Sexo="", IBGE="",
                                                                               Data_Nascimento="")]},
        {"nome": "codigos_curtos_e_longos", "linhas": [_linha(Cod_Procedimento="905010035")] * 5
         + [_linha(Cod_Procedimento="12")] * 5 + [_linha(Cod_Procedimento="12345678901")] * 5},
        {"nome": "vazia", "linhas": []},
        {"nome": "colunas_com_outro_nome", "linhas": [{"cod procedimento": "0905010035", "QUANTIDADE": "2",
                                                       "data-nascimento": "19900315", "SEXO": "m",
                                                       "codigo_municipio": "3303401"}] * 5},
        {"nome": "ibge_na_segunda_coluna", "linhas": [_linha(IBGE="", Codigo_Municipio="3304557")] * 5},
        {"nome": "valores_nao_texto", "linhas": [{"Cod_Procedimento": 905010035, "Quantidade": 2.0,
                                                  "Data_Nascimento": 19900315, "Sexo": None, "IBGE": 3303401.0}] * 5},
        {"nome": "nan_e_none", "linhas": [{"Cod_Procedimento": "0905010035", "Quantidade": math.nan,
                                           "Data_Nascimento": "nan", "Sexo": "None", "IBGE": None}] * 5},
        {"nome": "quantidade_com_lixo", "linhas": [_linha(Quantidade="2 un"), _linha(Quantidade="-3"),
                                                   _linha(Quantidade="1.5"), _linha(Quantidade="٣"),
                                                   _linha(Quantidade="1e3")]},
        {"nome": "quantidade_enorme", "linhas": [_linha(Quantidade="9" * 40)] * 5},
        {"nome": "quantidade_no_limite", "linhas": [_linha(Quantidade="7" * 4300)]},
        {"nome": "quantidade_alem_do_limite", "linhas": [_linha(Quantidade="7" * 4301)]},
        {"nome": "competencia_curta", "linhas": [_linha()] * 5, "competencia": "2026"},
        {"nome": "competencia_com_lixo", "linhas": [_linha()] * 5, "competencia": "202606xx"},
        {"nome": "competencia_sobrescrito", "linhas": [_linha()] * 5, "competencia": "2026²6"},
        {"nome": "competencia_arabe", "linhas": [_linha()] * 5, "competencia": "٢٠٢٦٠٦"},
        {"nome": "sexo_ligatura", "linhas": [_linha(Sexo="ﬀ")] * 5 + [_linha(Sexo="ß")] * 5
         + [_linha(Sexo="ẞ")] * 5},
        {"nome": "municipios_unicode", "linhas": [l for m in ("3303401", "３３０３４０１",
                                                              "𝟑𝟑𝟎𝟑𝟒𝟎")
                                                  for l in [_linha(IBGE=m)] * 5]},
        {"nome": "responsavel", "linhas": [_linha()] * 5, "responsavel": "Á" * 70 + "😀" * 5},
        {"nome": "responsavel_emoji", "linhas": [_linha()] * 5, "responsavel": "😀" * 70},
        {"nome": "responsavel_controles", "linhas": [_linha()] * 5, "responsavel": "a\"b\\c\nd\te\x01f\x7fg h"},
        {"nome": "app", "linhas": [_linha()] * 5, "app": "penna-master 9.9.9"},
        {"nome": "agora_utc", "linhas": [_linha()] * 5,
         "agora": datetime(2026, 1, 2, 3, 4, 5, 678901, tzinfo=timezone.utc)},
        {"nome": "agora_meia_hora", "linhas": [_linha()] * 5,
         "agora": datetime(999, 12, 31, 23, 59, 59, tzinfo=timezone(timedelta(hours=5, minutes=30)))},
        {"nome": "agora_segundos_no_fuso", "linhas": [_linha()] * 5,
         "agora": datetime(2026, 7, 3, 12, 0, tzinfo=timezone(timedelta(hours=-3, seconds=-15)))},
    ]
    for i in range(12):
        casos.append({"nome": f"sorteio_{i}", "linhas": _sorteadas(rng, rng.choice([5, 20, 60, 150])),
                      "minimo": rng.choice([1, 3, 5, 5, 5])})
    return casos


def _caso_agregar(caso: Dict[str, Any]) -> Dict[str, Any]:
    agora = caso.get("agora", AGORA)
    kwargs = {k: caso[k] for k in ("app", "responsavel", "minimo") if k in caso}
    cmpt = caso.get("competencia", "202606")
    saida: Dict[str, Any] = {"nome": caso["nome"], "linhas": [_pares(x) for x in caso["linhas"]], "competencia": cmpt,
                             "agora": agora.isoformat(), **kwargs}
    try:
        r = agregar(caso["linhas"], cmpt, agora=agora, **kwargs)
    except Exception as e:  # noqa: BLE001 - a quebra do Python também é referência para o Java
        saida["erro"] = _erro(e)
        return saida
    saida["resumo"] = r
    saida["bytes"] = _ou_erro(lambda: para_bytes(r).decode("utf-8"))
    return saida


def _casos_do_corpus(corpus: Path, esperado: Path) -> List[Dict[str, Any]]:
    casos = []
    for planilha in sorted(corpus.glob("*.xlsx")):
        df = carregar_planilha(planilha)
        linhas = df.to_dict("records")
        for minimo in (5, 1):
            casos.append({"nome": f"{planilha.stem}#planilha#{minimo}", "linhas": linhas, "minimo": minimo})
        txt = esperado / planilha.stem / "saida.txt"
        if txt.exists():
            cmpt, do_txt = ler_txt_apac(txt.read_bytes().decode("cp1252", "replace"))
            for minimo in (5, 1):
                casos.append({"nome": f"{planilha.stem}#txt#{minimo}", "linhas": do_txt, "minimo": minimo,
                              "competencia": cmpt})
    return casos


# ------------------------------------------------------------------ análise

def _linha_resumo(proc: Any = "0905010035", faixa: Any = "20-39", sexo: Any = "F", municipio: Any = "330340",
                  apacs: Any = 6, qtde: Any = 12) -> Dict[str, Any]:
    return {"proc": proc, "faixa": faixa, "sexo": sexo, "municipio": municipio, "apacs": apacs, "qtde": qtde}


def _casos_analise() -> List[Dict[str, Any]]:
    rng = random.Random(1010)
    estranhos: List[Any] = [None, True, False, "7", " 8 ", "1_0", "x", "1.5", 2.9, -2.9, math.nan, 1e300, [], {},
                            "٣", "²", -4, 0, "", "9" * 4301]
    casos: List[Dict[str, Any]] = [
        {"nome": "do_teste", "linhas": [_linha_resumo("B", qtde=5, apacs=5), _linha_resumo("A", qtde=9, apacs=3),
                                        _linha_resumo("B", faixa="60+", qtde=5, apacs=5),
                                        _linha_resumo("C", qtde=10, apacs=1)]},
        {"nome": "faixas", "linhas": [_linha_resumo(faixa=f, apacs=a) for f, a in
                                      (("60+", 2), ("*", 3), ("0-4", 1), ("ND", 4), ("20-39", 5), ("", 1),
                                       ("80+", 2), ("abc", 0), ("zz", -1), ("5-14", 0), (None, 3))]},
        {"nome": "sexos", "linhas": [_linha_resumo(sexo=s, apacs=a) for s, a in
                                     (("F", 4), ("M", 0), ("*", 2), ("F", 1), ("X", 9), ("Feminino", 3), (None, 1))]},
        {"nome": "municipios", "linhas": [_linha_resumo(municipio=f"33000{i}", apacs=10 - i) for i in range(9)]
         + [_linha_resumo(municipio="*", apacs=3), _linha_resumo(municipio="ND", apacs=2),
            _linha_resumo(municipio="Outros", apacs=1), _linha_resumo(municipio="330003", apacs=1),
            _linha_resumo(municipio="ä", apacs=7), _linha_resumo(municipio="😀", apacs=7),
            _linha_resumo(municipio="Ａ", apacs=7)]},
        {"nome": "empates_e_zeros", "linhas": [_linha_resumo(proc=p, apacs=a, qtde=q) for p, a, q in
                                               (("B", 1, 1), ("A", 1, 1), ("C", 2, 1), ("", 5, 5), ("D", 0, 0),
                                                ("E", -1, 0), ("😀", 1, 1), ("￿", 1, 1))]},
        {"nome": "sem_campos", "linhas": [{}, {"apacs": 2}, {"proc": "X"}, {"qtde": 3, "proc": 5}]},
        {"nome": "valores_estranhos", "linhas": [_linha_resumo(proc=p, apacs=v, qtde=v) for p, v in
                                                 zip("abcdefghijklmnopqrst", estranhos)]},
        {"nome": "tipos_no_campo", "linhas": [_linha_resumo(proc=v, faixa=v, sexo=v, municipio=v, apacs=1, qtde=1)
                                              for v in (1, 1.0, True, None, [1, "a"], {"a": 1}, 1e16, -0.0)]},
        {"nome": "outros_negativo", "linhas": [_linha_resumo(municipio=f"33000{i}", apacs=a) for i, a in
                                               enumerate((9, 8, 7, 6, -20, 1, 2))]},
        {"nome": "outros_e_nao_detalhado_negativos", "linhas": [_linha_resumo(municipio="*", apacs=-3)]
         + [_linha_resumo(municipio=f"33000{i}", apacs=a) for i, a in enumerate((5, 4, -9, 3, 3, 3, 3, 3))]},
        {"nome": "vazia", "linhas": []},
        {"nome": "infinito", "linhas": [_linha_resumo(apacs=math.inf)]},
        {"nome": "nao_e_dicionario", "linhas": [_linha_resumo(), "texto"]},
    ]
    for i in range(10):
        linhas = []
        for _ in range(rng.randint(1, 40)):
            linhas.append(_linha_resumo(
                proc=rng.choice(["0905010035", "0211060100", "0211060119", "0905010043"]),
                faixa=rng.choice(["0-4", "5-14", "15-19", "20-39", "40-59", "60+", "*", "ND"]),
                sexo=rng.choice(["F", "M", "*", "ND"]),
                municipio=rng.choice(["330340", "330455", "330010", "330020", "330030", "330040", "330050", "*", "ND"]),
                apacs=rng.randint(0, 30), qtde=rng.randint(0, 60)))
        casos.append({"nome": f"sorteio_{i}", "linhas": linhas})
    return casos


def _caso_analise(caso: Dict[str, Any]) -> Dict[str, Any]:
    linhas = caso["linhas"]
    saida: Dict[str, Any] = {"nome": caso["nome"], "linhas": linhas,
                             "por_procedimento": _ou_erro(lambda: [list(x) for x in por_procedimento(linhas)]),
                             "por_faixa": _ou_erro(lambda: [list(x) for x in por_faixa(linhas)]),
                             "por_sexo": _ou_erro(lambda: [list(x) for x in por_sexo(linhas)])}
    for limite in (6, 2, 0, -1, 100):
        saida[f"por_municipio_{limite}"] = _ou_erro(lambda limite=limite: [list(x) for x in por_municipio(linhas, limite)])
    return saida


TOTAIS: List[Any] = [
    {"totais": {"apacs": 7, "qtde": 9}, "linhas": []},
    {"linhas": [_linha_resumo(qtde=4), _linha_resumo(qtde=6)]},
    {"totais": {"apacs": "x"}},
    {"totais": {"apacs": 3, "qtde": 0}, "linhas": [_linha_resumo(qtde=4)]},
    {"totais": None, "linhas": [_linha_resumo(qtde="5")]},
    {"totais": {}, "linhas": None},
    {"totais": {"apacs": 1}, "linhas": None},
    {"totais": {"apacs": 1, "qtde": 2}, "linhas": None},
    {"totais": [], "linhas": "abc"},
    {"totais": [], "linhas": ""},
    {"totais": [], "linhas": {}},
    {"totais": [], "linhas": {"a": 1}},
    {"totais": [1], "linhas": []},
    {"totais": "x"},
    {"totais": 0, "linhas": 5},
    {"totais": {"apacs": 2.7, "qtde": "1_000"}},
    {"totais": {"apacs": math.inf}},
    {"totais": {"qtde": math.nan}, "linhas": [_linha_resumo(qtde=math.inf)]},
    {"linhas": [_linha_resumo(qtde=None), {"x": 1}, _linha_resumo(qtde=True)]},
    {"linhas": [_linha_resumo(), 3]},
    {},
]


def _vetores_variacao() -> List[List[Any]]:
    valores = [0, 0.0, -0.0, 1, 100, 110, 50, -50, 3, 7, 1e-300, 1e300, math.inf, -math.inf, math.nan, 0.1, 2 ** 52,
               2 ** 53 - 1]
    return [[a, b, _ou_erro(lambda a=a, b=b: variacao_percentual(a, b))] for a in valores for b in valores]


def gerar(pasta: Path, corpus: Path, esperado: Path) -> None:
    pasta.mkdir(parents=True, exist_ok=True)
    (pasta / "faixas.json").write_bytes(_json_compacto(_vetores_faixas()))
    agregados = [_caso_agregar(c) for c in _casos_inventados() + _casos_do_corpus(corpus, esperado)]
    (pasta / "agregar.json").write_bytes(_json_compacto(agregados))
    analise = {"casos": [_caso_analise(c) for c in _casos_analise()],
               "totais": [[t, _ou_erro(lambda t=t: list(totais_do_resumo(t)))] for t in TOTAIS]}
    (pasta / "analise.json").write_bytes(_json(analise))
    (pasta / "variacao.json").write_bytes(_json_compacto(_vetores_variacao()))
