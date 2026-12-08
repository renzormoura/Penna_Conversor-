"""Vetores do pacote validation (F2.5 da migração): o que o Python acusa, para o Java conferir.

Grava em ``paridade/esperado/vetores/validacao/``:

- ``catalogo.json``: os códigos do catálogo, a severidade de cada um e a severidade das hipóteses;
- ``caracteres.json``: os caracteres em que o ``str.isdigit()`` do Python difere de "dígito decimal" e os que cabem no
  cp1252 (o Java confere cada ponto de código, um por um);
- ``auxiliares.json``: ``caractere_invalido_no_txt`` e ``idade_em_anos`` para entradas difíceis;
- ``planilhas.json``: planilhas fictícias (uma linha difícil cada, mais algumas de várias linhas) validadas em quatro
  cenários de bases: injetadas (fictícias), vazias, as do projeto e sem SIGTAP. O resultado é a lista de ocorrências
  (com o ``SEQ``) e as regras desativadas;
- ``contexto.json``: o contexto que o Python monta com as bases do projeto, por competência, resumido (tamanho e um
  SHA-256 de uma forma canônica simples) para o Java conferir as consultas às tabelas.

O corpus de ponta a ponta não precisa de vetor próprio: o Java valida as linhas de ``vetores/layout/corpus`` e compara
com ``esperado/<caso>/validacao.txt``. Por isso aqui se confere que essas linhas são as mesmas que a validação recebe.

Roda dentro do ``ambiente_fixo`` de ``gerar_esperado``. Só dado fictício.
"""
from __future__ import annotations

import hashlib
import json
import math
from pathlib import Path
from typing import Any, Dict, List, Optional

import pandas as pd

from penna.layout import apacs_sem_numero, carregar_planilha
from penna.validation import CATALOGO_CODIGOS, SEVERIDADE_HIPOTESE, SEVERIDADE_PADRAO, validar_planilha
from penna.validation.context import montar_contexto
from penna.validation.rules.procedures import idade_em_anos
from penna.validation.rules.text import caractere_invalido_no_txt
from tests.test_golden_txt import LINHA_REFERENCIA

Row = Dict[str, Any]


def _ref(**mudancas: Optional[str]) -> Row:
    linha = {**LINHA_REFERENCIA, **mudancas}
    return {k: v for k, v in linha.items() if v is not None}


def _sem(*campos: str) -> Row:
    return {k: v for k, v in LINHA_REFERENCIA.items() if k not in campos}


# ------------------------------------------------------------------ bases fictícias (cenário "injetado")

BASES_INJETADAS: Dict[str, Any] = {
    "base_ceps": {"01001000", "20000000", "00000123"},
    "catalogo_pa": {
        "090501003": {"PA_ID": "090501003", "PA_CMP": "202606", "PA_IDADEMX": "130", "PA_IDADEMN": "18",
                      "PA_SEXO": "A", "PA_QTDMAX": "1", "PA_SECOBRI": "S"},
        "021106023": {"PA_ID": "021106023", "PA_CMP": "202606", "PA_IDADEMX": "abc", "PA_IDADEMN": "0",
                      "PA_SEXO": "F", "PA_QTDMAX": " 5 ", "PA_SECOBRI": "N"},
        "021106010": {"PA_ID": "021106010", "PA_CMP": "202606", "PA_IDADEMX": "", "PA_IDADEMN": "60",
                      "PA_SEXO": " m ", "PA_QTDMAX": "1_0", "PA_SECOBRI": ""},
        "030101007": {"PA_ID": "030101007", "PA_CMP": "202606", "PA_IDADEMX": "10", "PA_IDADEMN": "",
                      "PA_SEXO": "", "PA_QTDMAX": "-1", "PA_SECOBRI": "s"},
        "000000012": {"PA_ID": "000000012", "PA_CMP": "202606", "PA_IDADEMX": "٩٩", "PA_IDADEMN": "",
                      "PA_SEXO": "ſ", "PA_QTDMAX": "٣", "PA_SECOBRI": "ſ"},
    },
    "pares_secundarios": {
        "090501003": {"021106023": "2", "21106010": "", "021106012": "000", "211060100": "1"},
        "030101007": {},
    },
    "habilitacoes_exigidas": {"090501003": {"0601"}, "021106023": {"0602", "0603"}, "021106010": set()},
    "habilitacoes_cnes": {"0603"},
    "cids_registros": [
        {"CD_COD": "H401", "CMP_INI": "200801", "CMP_FIM": "", "RESTRSEXO": ""},
        {"CD_COD": "N40", "CMP_INI": "", "CMP_FIM": "", "RESTRSEXO": "1"},
        {"CD_COD": "N40", "CMP_INI": "", "CMP_FIM": "", "RESTRSEXO": "2"},
        {"CD_COD": "O80", "CMP_INI": "200001", "CMP_FIM": "209912", "RESTRSEXO": " 2 "},
        {"CD_COD": "Z00", "CMP_INI": "203001", "CMP_FIM": "", "RESTRSEXO": ""},
        {"CD_COD": " h50 ", "CMP_INI": "", "CMP_FIM": "202001", "RESTRSEXO": "1"},
        {"CD_COD": "", "CMP_INI": "", "CMP_FIM": "", "RESTRSEXO": "1"},
    ],
    "regras_condicionadas": {"090501003": {"0009", "0010"}, "021106023": {"0001"}},
    "historico_apacs": {"3326700000099"},
}

BASES_VAZIAS: Dict[str, Any] = {
    "base_ceps": set(), "catalogo_pa": {}, "pares_secundarios": {}, "habilitacoes_exigidas": {},
    "habilitacoes_cnes": set(), "cids_registros": [], "regras_condicionadas": {}, "historico_apacs": set(),
}

CENARIOS: Dict[str, Dict[str, Any]] = {
    "injetado": {"usar_remessa": False, **BASES_INJETADAS},
    "vazio": {"usar_remessa": False, **BASES_VAZIAS},
    "projeto": {"usar_remessa": False, "historico_apacs": set()},
    "sem_sigtap": {"usar_remessa": False, "usar_sigtap": False},
}


# ------------------------------------------------------------------ linhas fictícias difíceis (uma planilha cada)

def _proc(principal: str, quantidade: str, *secundarios: tuple) -> Row:
    linha = _sem(*[f"Sec{i}_{c}" for i in (1, 2) for c in ("Cod_Procedimento", "Cbo", "Quantidade")])
    linha.update(Cod_Procedimento=principal, Quantidade=quantidade)
    for i, (codigo, qtd) in enumerate(secundarios, start=1):
        linha.update({f"Sec{i}_Cod_Procedimento": codigo, f"Sec{i}_Cbo": "225265", f"Sec{i}_Quantidade": qtd})
    return linha


LINHAS: Dict[str, Row] = {
    "vazia": {},
    "referencia": dict(LINHA_REFERENCIA),
    # 000005: número da APAC
    "apac_sem_numero": _sem("Numero_Apac"),
    "apac_zeros": _ref(Numero_Apac="000"),
    "apac_letras": _ref(Numero_Apac="  ABC  "),
    "apac_zeros_e_traco": _ref(Numero_Apac="0-0"),
    "apac_digitos_arabes": _ref(Numero_Apac="٣٣٢٦٧"),
    # 010084 e 030001
    "historico": _ref(Numero_Apac="3326700000099"),
    "cnes_diferente": _ref(Cnes_Executante="7654321"),
    "cnes_longo": _ref(Cnes_Executante="123456789"),
    "cnes_curto": _ref(Cnes_Executante="1234-567"),
    "cnes_vazio": _sem("Cnes_Executante"),
    # 010025, 010090, 010042, 010083
    "nascimento_invalido": _ref(Data_Nascimento="31/02/2000"),
    "nascimento_vazio": _sem("Data_Nascimento"),
    "datas_invalidas": _ref(Fim_Validade="32/13/2026", Data_Emissao="abc", Inicio_Validade="00/00/0000"),
    "solicitacao_antes_do_nascimento": _ref(Data_Solicitacao="01/01/1950"),
    "solicitacao_no_nascimento": _ref(Data_Solicitacao="15/06/1955"),
    "encerramento_depois_do_fim": _ref(Data_Alta_Obito="2026-07-01"),
    # 010091 e 010092
    "texto_com_quebra": _ref(Nome_Paciente="JOAO\nSILVA", Bairro="A\tB", Rua="X\rY"),
    "texto_com_controle": _ref(Nome_Da_Mae="MAE\x01", Complemento="\x7f", Email="a\x1fb"),
    "texto_fora_do_cp1252": _ref(Bairro="ŁODZ", Rua="RUA \u0081", Nome_Paciente="ZOË €"),
    "texto_emoji_e_longo": _ref(Nome_Paciente="😀" * 31, Etnia="ABCDE", INE="12345678901"),
    "texto_no_limite": _ref(Nome_Paciente="A" * 30, Numero_Endereco="12345", Cid_Causas_Assoc="H401"),
    "texto_astral_no_limite": _ref(Nome_Paciente="𝔄" * 30),
    "texto_c1": _ref(Nome_Profissional="NOME\u0085"),
    # 010022 (CEP)
    "cep_vazio": _sem("Cep"),
    "cep_curto": _ref(Cep="123"),
    "cep_longo": _ref(Cep="200000001"),
    "cep_com_traco": _ref(Cep="20000-000"),
    # 010027 e 010096 (raça)
    "raca_vazia": _sem("Raca"),
    "raca_um_digito": _ref(Raca="1"),
    "raca_06": _ref(Raca="06"),
    "raca_99": _ref(Raca="99"),
    "raca_texto": _ref(Raca="abc"),
    "raca_largura_total": _ref(Raca="１"),
    "raca_longa": _ref(Raca="0123"),
    "raca_99_antes_de_2023": _ref(Raca="99", Competencia="202303"),
    "raca_99_em_abril_2023": _ref(Raca="99", Competencia="202304"),
    "raca_99_sem_competencia": _sem("Competencia", "Raca", "Data_Autorizacao", "Data_Solicitacao", "Data_Alta_Obito",
                                    "Fim_Validade", "Inicio_Validade"),
    # 010093, 010094, 010095
    "cpf_invalido": _ref(Cpf_Paciente="12345678900", Cns_Paciente=None),
    "cpf_zeros": _ref(Cpf_Paciente="00000000000", Cns_Paciente=None),
    "cpf_curto_invalido": _ref(Cpf_Paciente="123", Cns_Paciente=None),
    "cns_invalido": _ref(Cpf_Paciente=None, Cns_Paciente="700000000000000"),
    "cns_curto": _ref(Cpf_Paciente=None, Cns_Paciente="7"),
    "sem_cpf_e_cns": _ref(Cpf_Paciente=None, Cns_Paciente=None),
    # 010032 (logradouro)
    "logradouro_vazio": _sem("Logradouro"),
    "logradouro_longo": _ref(Logradouro="1234"),
    "logradouro_texto": _ref(Logradouro="AB"),
    "logradouro_arabe": _ref(Logradouro="١٢"),
    "logradouro_sobrescrito": _ref(Logradouro="8²"),
    "logradouro_circulado": _ref(Logradouro="①"),
    "logradouro_por_codigo": _ref(Logradouro="RUA", Codigo_Logradouro=" 81 "),
    "logradouro_cod_alternativo": _ref(Logradouro="RUA", Cod_Logradouro="9999"),
    # sexo e CID
    "sexo_minusculo": _ref(Sexo="feminino", Cid_Princ="N40"),
    "sexo_indefinido": _ref(Sexo="I", Cid_Princ="O80"),
    "sexo_vazio": _sem("Sexo"),
    "cid_feminino_em_homem": _ref(Cid_Princ="O80.0"),
    "cid_com_espacos": _ref(Cid_Princ="H 40 1"),
    "cid_minusculo": _ref(Cid_Princ="h401"),
    "cid_inexistente": _ref(Cid_Princ="X999"),
    "cid_futuro": _ref(Cid_Princ="Z00"),
    "cid_vencido_strip": _ref(Cid_Princ="H50", Sexo="F"),
    "cid_vazio": _sem("Cid_Princ"),
    "cid_cedilha": _ref(Cid_Princ="ç123"),
    # procedimentos
    "pmae_quantidade_zero": _proc("0905010035", "0", ("0211060232", ""), ("0211060100", "000")),
    "pmae_tudo_certo": _proc("0905010035", "1", ("0211060230", "1")),
    "nao_pmae_quantidade_zero": _proc("0211060232", "0"),
    "principal_sem_secundario": _proc("0905010035", "1"),
    "principal_curto": _proc("12", "1", ("0211060100", "1")),
    "idade_minima": _proc("0211060100", "1"),
    "idade_maxima": _ref(Cod_Procedimento="0301010072", Data_Nascimento="01012000"),
    "idade_corrompida": _proc("0211060232", "7", ("0211060100", "2")),
    "sexo_do_procedimento": _ref(Sexo="M", Cod_Procedimento="0211060232", Sec1_Cod_Procedimento="0211060100"),
    "quantidade_unicode": _proc("0000000123", "٤", ("0211060100", "11")),
    "quantidade_enorme": _proc("0905010035", "99999999999999999999999", ("0211060232", "3")),
    "par_nao_permitido": _proc("0905010035", "1", ("0211060999", "1"), ("0211060100", "5")),
    "par_sem_zero_e_limite_vazio": _proc("0905010035", "1", ("0211060101", "9"), ("0211060120", "4")),
    "par_limite_vazio_quantidade_grande": _proc("0905010035", "1", ("0211060101", "1000"), ("0211060120", "10000")),
    "par_limite_estourado":_proc("0905010035", "1", ("0211060232", "3")),
    "principal_sem_pares": _proc("0301010072", "1", ("0211060100", "1")),
    "condicionada_sem_quantidade": _proc("0905010035", "1", ("0211060232", "00"), ("0211060100", "")),
    "habilitacao_lista_fixa": _proc("0211060127", "1", ("0211060020", "1")),
    "nove_secundarios": {**_proc("0905010035", "1"), **{
        f"Sec{i}_Cod_Procedimento": f"02110601{i:02d}" for i in range(1, 11)}, **{
        f"Sec{i}_Quantidade": str(i) for i in range(1, 11)}},
    "colunas_com_nomes_variados": {"competência": "202606", "numero apac": "3326700000017", "data-nascimento": "15061955",
                                   "SEXO": "f", "cod procedimento": "0905010035", "Nome_Paciente": "nan"},
}


# ------------------------------------------------------------------ planilhas de várias linhas

def _planilhas() -> Dict[str, List[Row]]:
    planilhas: Dict[str, List[Row]] = {f"linha_{nome}": [linha] for nome, linha in LINHAS.items()}
    a, b = _ref(Raca="77"), _ref(Numero_Apac="3326700000025", Raca="77", Logradouro="AB")
    julho = _ref(Competencia="202607", Numero_Apac="3326700000031", Raca="77")
    sem_competencia = {k: v for k, v in LINHAS["raca_99_sem_competencia"].items()}
    sem_competencia.update(Numero_Apac="3326700000042")
    planilhas.update({
        "vazia": [],
        "seq_reinicia_por_apac": [a, a, b, a],
        "competencia_divergente": [a, julho, dict(julho, Numero_Apac="3326700000032"), sem_competencia, b],
        "primeira_sem_competencia": [sem_competencia, a, julho],
        "numero_invalido_no_meio": [a, LINHAS["apac_zeros"], a],
        "competencia_formato_data": [_ref(Competencia="01/06/2026"), _ref(Competencia="2026-06-15 00:00:00")],
    })
    return planilhas


# ------------------------------------------------------------------ serialização

def _jsonavel(valor: Any) -> Any:
    if isinstance(valor, (set, frozenset)):
        return sorted(valor)
    if isinstance(valor, dict):
        return {k: _jsonavel(v) for k, v in valor.items()}
    if isinstance(valor, list):
        return [_jsonavel(v) for v in valor]
    if isinstance(valor, float) and math.isnan(valor):
        return None
    return valor


def _linhas_do_df(linhas: List[Row]) -> List[Row]:
    """O que a validação recebe de fato: o pandas junta as colunas e põe NaN onde a linha não tem a coluna."""
    if not linhas:
        return []
    df = pd.DataFrame(linhas)
    return [{str(k): _jsonavel(v) for k, v in dict(serie).items()} for _, serie in df.iterrows()]


def _validar(linhas: List[Row], cenario: Dict[str, Any]) -> Dict[str, Any]:
    df = pd.DataFrame(linhas) if linhas else None
    resultado = validar_planilha(df, **cenario)
    return {
        "ocorrencias": [[o.cmpt, o.num_apac, o.tipo, o.seq, o.cod, o.descricao] for o in resultado],
        "desativadas": list(resultado.regras_desativadas),
    }


def _vetores_planilhas() -> List[Dict[str, Any]]:
    vetores = []
    for nome, linhas in _planilhas().items():
        vetores.append({
            "nome": nome,
            "linhas": _linhas_do_df(linhas),
            "resultados": {c: _validar(linhas, kw) for c, kw in CENARIOS.items()},
        })
    return vetores


def _canonico(valor: Any) -> str:
    """Forma canônica simples (a mesma do Java): dicionário e conjunto ordenados, lista na ordem."""
    if valor is None:
        return "None"
    if isinstance(valor, str):
        return valor
    if isinstance(valor, (set, frozenset)):
        return "[" + ",".join(sorted(_canonico(v) for v in valor)) + "]"
    if isinstance(valor, list):
        return "[" + ",".join(_canonico(v) for v in valor) + "]"
    if isinstance(valor, dict):
        return "{" + ",".join(f"{k}:{_canonico(valor[k])}" for k in sorted(valor)) + "}"
    raise TypeError(type(valor))


def _resumo(valor: Any) -> Any:
    if valor is None:
        return None
    return {"tamanho": len(valor), "sha256": hashlib.sha256(_canonico(valor).encode("utf-8")).hexdigest()}


CAMPOS_CONTEXTO = ("base_ceps", "catalogo_pa", "pares_secundarios", "habilitacoes_exigidas", "habilitacoes_cnes",
                   "cids_validos", "cids_registros", "cids_restricoes", "regras_condicionadas", "historico_apacs")


def _vetores_contexto() -> Dict[str, Any]:
    vetores: Dict[str, Any] = {}
    for comp in ("202606", "202001", "200712", "199901", "", "209912"):
        for usar_sigtap in (True, False):
            ctx = montar_contexto(comp, usar_sigtap=usar_sigtap, usar_remessa=False)
            vetores[f"{comp or 'vazia'}_{'sigtap' if usar_sigtap else 'sem_sigtap'}"] = {
                "competencia": comp, "usar_sigtap": usar_sigtap,
                **{campo: _resumo(getattr(ctx, campo)) for campo in CAMPOS_CONTEXTO},
            }
    return vetores


def _vetores_caracteres() -> Dict[str, Any]:
    digito_nao_decimal = [c for c in range(0x110000) if chr(c).isdigit() and not chr(c).isdecimal()]
    cp1252 = []
    for c in range(0x110000):
        if 0xD800 <= c <= 0xDFFF:
            continue
        try:
            chr(c).encode("cp1252")
        except UnicodeEncodeError:
            continue
        cp1252.append(c)
    return {"digito_nao_decimal": digito_nao_decimal, "cp1252": cp1252}


def _vetores_auxiliares() -> Dict[str, Any]:
    textos = ["", "ABC", "\n", "A\tB", "\r", "\x00", "\x1f", " ", "\x7f", "\x80", "\x81", "\x9f", "€", "Ł", "😀",
              "ok\x0bfim", " ", "é́", "ÿ", "ā"]
    idades = [("19550615", "202606"), ("19550715", "202606"), ("20260601", "202606"), ("", "202606"),
              ("19550615", ""), ("abcd0615", "202606"), ("1955", "202606"), ("195506", "2026"),
              ("٢٠٠٠0101", "202606"), ("20300101", "202606")]
    return {
        "caractere_invalido": {t: caractere_invalido_no_txt(t) for t in textos},
        "idade_em_anos": [[n, c, idade_em_anos(n, c)] for n, c in idades],
    }


def _conferir_corpus(corpus: Path, pasta_layout: Path) -> None:
    """As linhas de ``vetores/layout/corpus`` (depois do ``apacs_sem_numero``) são as que a validação recebe."""
    for planilha in sorted(corpus.glob("*.xlsx")):
        df = carregar_planilha(planilha)
        antes = [dict(serie) for _, serie in df.iterrows()]
        apacs_sem_numero(df)
        depois = [dict(serie) for _, serie in df.iterrows()]
        if antes != depois:
            raise SystemExit(f"{planilha.name}: a validação não recebe as linhas de vetores/layout/corpus")
        gravado = json.loads((pasta_layout / "corpus" / f"{planilha.stem}.json").read_text(encoding="utf-8"))
        if gravado["linhas"] != [{str(k): v for k, v in linha.items()} for linha in antes]:
            raise SystemExit(f"{planilha.name}: vetores/layout/corpus desatualizado")


def _json(dados: Any) -> bytes:
    return (json.dumps(dados, ensure_ascii=False, indent=1) + "\n").encode("utf-8")


def gerar(pasta: Path, corpus: Path, pasta_layout: Path) -> None:
    pasta.mkdir(parents=True, exist_ok=True)
    for antigo in pasta.glob("*.json"):
        antigo.unlink()
    _conferir_corpus(corpus, pasta_layout)
    (pasta / "catalogo.json").write_bytes(_json({
        "catalogo": CATALOGO_CODIGOS, "severidade": SEVERIDADE_PADRAO, "severidade_hipotese": SEVERIDADE_HIPOTESE,
    }))
    (pasta / "caracteres.json").write_bytes(
        (json.dumps(_vetores_caracteres(), separators=(",", ":")) + "\n").encode("ascii"))
    (pasta / "auxiliares.json").write_bytes(_json(_vetores_auxiliares()))
    (pasta / "bases_injetadas.json").write_bytes(_json(_jsonavel(BASES_INJETADAS)))
    (pasta / "planilhas.json").write_bytes(_json(_vetores_planilhas()))
    (pasta / "contexto.json").write_bytes(_json(_vetores_contexto()))
