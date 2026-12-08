"""Vetores do pacote layout (F2.4 da migração): o que o Python gera para o TXT APAC-MAG, para o Java conferir.

Grava em ``paridade/esperado/vetores/layout/``:

- ``linhas.json``: linhas fictícias difíceis -> campos do bloco 14, blocos da APAC e o TXT inteiro (base64, cp1252);
- ``txt.json``: listas de linhas prontas -> ``render_txt``, ``build_header`` e ``compute_checksum`` (inclusive as que quebram);
- ``cabecalho_por_config.json``: o cabeçalho e o TXT de uma APAC com cada ``penna_config.json`` de ``vetores/config``;
- ``nomes.json``: sigla e extensão do mês, nome sugerido e extensão forçada;
- ``leitura.json``: ``ler_txt_apac`` de TXTs prontos (os do corpus e alguns estranhos);
- ``corpus/<caso>.json``: as linhas de cada planilha do corpus como o pandas as entrega ao gerador; o Java monta o TXT com
  elas e compara com ``esperado/<caso>/saida.txt`` (a leitura do Excel em si é do passo 2.12).

Roda dentro do ``ambiente_fixo`` de ``gerar_esperado`` (config de exemplo, data do TXT 01/07/2026). Só dado fictício.
"""
from __future__ import annotations

import base64
import json
import os
import tempfile
from contextlib import contextmanager
from pathlib import Path
from typing import Any, Callable, Dict, Iterator, List
from unittest import mock

import pandas as pd

from penna.config import settings as config
from penna.layout import (
    apacs_sem_numero,
    body_from_row,
    build_header,
    build_patient_lines,
    carregar_planilha,
    competencia_da_planilha,
    compute_checksum,
    exportar_txt,
    extensao_mes_competencia,
    forcar_extensao_mes,
    nome_saida_sugerido,
    normalize_output_name,
    render_txt,
    sigla_mes_competencia,
)
from penna.layout.leitura import ler_txt_apac
from tests.test_golden_txt import LINHA_REFERENCIA

DATA_TXT = "20260701"
Row = Dict[str, str]


def _erro(e: BaseException) -> str:
    return f"ERRO: {type(e).__name__}"


def _ou_erro(f: Callable[[], Any]) -> Any:
    try:
        return f()
    except Exception as e:  # noqa: BLE001 - a quebra do Python também é referência para o Java
        return _erro(e)


def _txt_b64(linhas: List[Row]) -> str:
    """O TXT que ``exportar_txt`` grava para estas linhas (base64), ou o erro."""
    with tempfile.TemporaryDirectory() as td:
        saida = Path(td) / "saida.txt"
        try:
            exportar_txt(pd.DataFrame(linhas) if linhas else pd.DataFrame(), saida)
        except Exception as e:  # noqa: BLE001
            return _erro(e)
        return base64.b64encode(saida.read_bytes()).decode("ascii")


def _ref(**mudancas: str) -> Row:
    linha = {**LINHA_REFERENCIA, **mudancas}
    return {k: v for k, v in linha.items() if v is not None}


def _sem(*campos: str) -> Row:
    return {k: v for k, v in LINHA_REFERENCIA.items() if k not in campos}


def _secundarios(n: int, inicio: int = 1) -> Row:
    linha: Row = {}
    for i in range(inicio, inicio + n):
        linha[f"Sec{i}_Cod_Procedimento"] = f"02110601{i:02d}"
        linha[f"Sec{i}_Cbo"] = "225265"
        linha[f"Sec{i}_Quantidade"] = str(i)
    return linha


# Linhas fictícias: cada uma força uma regra do bloco 14, 06 ou 13 (ou um jeito de o Java errar).
LINHAS: Dict[str, Row] = {
    "vazia": {},
    "referencia": dict(LINHA_REFERENCIA),
    "acentos_e_unicode": _ref(Nome_Paciente="joão ﬁ ßtraße ǅ", Nome_Da_Mae="Ana Maria ",
                              Bairro="  São  Cristóvão ", Rua="rua ç"),
    "nome_comprido_com_emoji": _ref(Nome_Paciente="😀" * 3 + "A" * 40, Nome_Da_Mae="𝔄𝔅" * 20),
    "telefone_formatado": _ref(Telefone="(21) 98765-4321"),
    "telefone_um_digito": _ref(Telefone="1"),
    "telefone_digitos_arabes": _ref(Telefone="٢١٩٨٧٦٥٤٣٢١"),
    "telefone_longo": _ref(Telefone="+55 (21) 3333-4444 ramal 12"),
    "cid_minusculo_com_ponto": _ref(Cid_Princ="h40.1"),
    "cid_so_espaco": _ref(Cid_Princ="   "),
    "cid_largo_e_acento": _ref(Cid_Princ="Ç1２3x9"),
    "cid_longo": _ref(Cid_Princ="H401234"),
    "numero_apac_com_letras": _ref(Numero_Apac="ABC"),
    "numero_apac_longo": _ref(Numero_Apac="33267000000171234"),
    "numero_apac_float": _ref(Numero_Apac="3326700000017.0"),
    "numero_apac_vazio": _sem("Numero_Apac"),
    "nove_secundarios": {**_sem("Sec1_Cod_Procedimento", "Sec2_Cod_Procedimento"), **_secundarios(10)},
    "secundario_com_buraco": {**_sem("Sec1_Cod_Procedimento", "Sec2_Cod_Procedimento"), **_secundarios(1, inicio=3)},
    "secundario_sem_codigo": _ref(Sec1_Cod_Procedimento="", Sec1_Cbo="999999"),
    "quantidades_estranhas": _ref(Quantidade="1.0", Sec1_Quantidade="abc", Sec2_Quantidade=""),
    "codigo_uf_proprio": _ref(Codigo_UF="RJ"),
    "codigo_uf_sinal": _ref(Codigo_UF="-"),
    "codigo_uf_longo": _ref(**{"Código_UF": "3355"}),
    "uf_do_numero": _ref(Cod_Orgao_Emiss="SEMDIGITO"),
    "municipio_curto": _ref(Codigo_Municipio="123"),
    "municipio_so_ibge": {**_sem("Codigo_Municipio"), "IBGE": "330455"},
    "municipio_longo": _ref(Codigo_Municipio="3304557999"),
    "data_emissao": _ref(Data_Emissao="15/06/2026"),
    "competencia_indefinida": {"Nome_Paciente": "SEM DATA", "Numero_Apac": "3326700000017"},
    "competencia_pelas_datas": {**_sem("Competencia"), "Data_Autorizacao": "02/05/2026"},
    "cns_e_cpf_com_letras": _ref(Cns_Paciente="AMB", Cpf_Paciente="AMB"),
    "cpf_longo": _ref(Cpf_Paciente="123.456.789-09 0001"),
    "cns_executante_do_medico": _ref(Cns_Executante="", Medico_Cns="700000000000009"),
    "cns_executante_do_config": _ref(Cns_Executante="", Medico_Cns=""),
    "nomes_de_coluna_variados": {"nome paciente": "MARIA", " NUMERO-APAC ": "3326700000017", "competencia": "202606",
                                 "cod/procedimento": "0905010035", "Nome_Paciente": "nan"},
    "nulos_textuais": _ref(Nome_Da_Mae="nan", Bairro="None", Email="NaT", Rua="NONE"),
    "tipo_atendimento": _ref(Tip_Atendimento="5", Uf_Nascimento="21", Etnia="X1"),
    "situacao_rua_e_raca": _ref(Situacao_De_Rua="s", Raca=""),
    "logradouro_com_texto": {**_sem("Rua"), "Logradouro": "travessa 100 b"},
    "codigo_logradouro": _ref(Codigo_Logradouro="12345"),
    "datas_estranhas": _ref(Data_Nascimento="1955-06-15 00:00:00", Inicio_Validade="31/02/2026",
                            Data_Alta_Obito="2026-6-5", Data_Solicitacao="abc"),
    "responsavel_proprio": _ref(Nome_Do_Responsavel="responsável legal"),
    "fora_do_cp1252": _ref(Nome_Paciente="ŁUKASZ Ω"),
    "caractere_de_controle": _ref(Nome_Paciente="A\x81B"),
    "texto_com_tab_e_quebra": _ref(Complemento="a\tb\nc", Email="x y"),
    "apac_anterior": _ref(Numero_Apac_Anterior="3326700000016"),
    "orgao_longo": _ref(Cod_Orgao_Emiss="M3550300019999"),
}


def _vetores_linhas() -> List[Dict[str, Any]]:
    saida = []
    for nome, linha in LINHAS.items():
        saida.append({
            "nome": nome,
            "linha": linha,
            "corpo": _ou_erro(lambda: {k: v for k, v in body_from_row(linha).__dict__.items()}),
            "blocos": _ou_erro(lambda: build_patient_lines(linha)),
            "txt": _txt_b64([linha]),
        })
    return saida


def _blocos(linha: Row) -> List[str]:
    return build_patient_lines(linha)


def _vetores_txt() -> List[Dict[str, Any]]:
    ref = _blocos(LINHA_REFERENCIA)
    indefinida = _blocos(LINHAS["competencia_indefinida"])
    b13 = ref[2]
    casos: Dict[str, List[str]] = {
        "vazio": [],
        "so_brancos": ["", "   ", "\t"],
        "referencia": ref,
        "duas_apacs": ref + _blocos(_ref(Numero_Apac="3326700000028", Competencia="202605")),
        "competencia_indefinida_primeiro": indefinida + ref,
        "so_indefinida": indefinida,
        "so_um_13": [b13],
        "ultimo_e_14": ref[:1],
        "ultimo_13_curto": ref[:2] + [b13[:60]],
        "13_com_letra_na_quantidade": ref[:2] + [b13[:37] + "00a0b01" + b13[44:]],
        "14_numero_com_letra": ["14202606ABC0000000017" + " " * 516],
        "14_numero_com_sinal_e_espaco": ["14202606  -0000000012" + " " * 516, "14202606 +00000000_99" + " " * 516],
        "14_numero_digitos_arabes": ["14202606" + "٣" * 13 + " " * 516],
        "14_curto": ["14202606123"],
        "13_curto": ref[:2] + ["13202606332670000001709050100"],
        "linhas_com_espacos_no_meio": [ref[0], "  ", ref[1], ref[2]],
        "emoji_na_competencia": ["14😀02606" + "3326700000017" + " " * 516],
    }
    saida = []
    for nome, linhas in casos.items():
        saida.append({
            "nome": nome,
            "linhas": linhas,
            "render": _ou_erro(lambda: render_txt(list(linhas))),
            "cabecalho": _ou_erro(lambda: build_header(list(linhas))),
            "checksum": _ou_erro(lambda: compute_checksum(list(linhas))),
        })
    return saida


@contextmanager
def _config(arquivo: Path) -> Iterator[None]:
    original = config._config_path
    config._config_path = lambda: arquivo
    try:
        with mock.patch("warnings.warn"):
            config.reload()
            yield
    finally:
        config._config_path = original
        config.reload()


def _vetores_por_config(pasta_config: Path) -> Dict[str, Any]:
    linhas = _blocos(LINHA_REFERENCIA)
    saida: Dict[str, Any] = {"linhas": linhas, "casos": {}}
    for caso in sorted(p for p in pasta_config.iterdir() if p.is_dir()):
        with _config(caso / "penna_config.json"):
            saida["casos"][caso.name] = {
                "cabecalho": _ou_erro(lambda: build_header(list(linhas))),
                "txt": _txt_b64([LINHA_REFERENCIA]),
            }
    return saida


NOMES_PLANILHA = ["base exemplo.xlsx", "BASE EXEMPLO.XLSX", "planilha.xlsx", "minha.planilha.xlsx", ".xlsx",
                  "semextensao", "a.", "a..", "relatório junho.xlsx", "x.tar.gz", "ÁGUA.XLSX"]
NOMES_SAIDA = ["saida.txt", "saida", "saida.JUN", ".hidden", "a.b.c", "a.", "fim..", "relatório.txt"]
COMPETENCIAS = ["202606", "", "abc", "06/2026", "202613", "2026-06-15", "15062026", "202612", "202601"]


def _vetores_nomes() -> Dict[str, Any]:
    return {
        "sigla": {c: sigla_mes_competencia(c) for c in COMPETENCIAS},
        "extensao": {c: extensao_mes_competencia(c) for c in COMPETENCIAS},
        "nome_base": {n: normalize_output_name(Path(n)) for n in NOMES_PLANILHA},
        "nome_sugerido": [[n, c, nome_saida_sugerido(Path(n), c)] for n in NOMES_PLANILHA for c in ("202606", "", "x")],
        "forcar_extensao": [[n, c, str(forcar_extensao_mes(n, c))] for n in NOMES_SAIDA for c in ("202606", "")],
    }


def _ler(texto: str) -> Any:
    def f() -> Any:
        competencia, apacs = ler_txt_apac(texto)
        return {"competencia": competencia, "apacs": apacs}
    return _ou_erro(f)


def _vetores_leitura(esperado: Path) -> List[Dict[str, Any]]:
    textos: Dict[str, str] = {}
    for saida in sorted(esperado.glob("*/saida.txt")):
        textos[f"corpus_{saida.parent.name}"] = saida.read_bytes().decode("cp1252")
    ref = _blocos(LINHA_REFERENCIA)
    muitos = _blocos({**LINHA_REFERENCIA, **_secundarios(9)})
    textos.update({
        "vazio": "",
        "lixo": "isto nao e um TXT\r\n",
        "14_com_99_caracteres": ref[0][:99] + "\r\n",
        "separado_por_vt_e_ff": "\x0b".join(ref) + "\x0c",
        "13_antes_do_14": "\r\n".join([ref[2], ref[0]]),
        "13_de_outra_apac": "\r\n".join([ref[0], ref[2].replace("3326700000017", "3326700000099")]),
        "apac_repetida": "\r\n".join(ref + ref),
        "mais_de_nove_secundarios": "\r\n".join(muitos + [muitos[-1]] * 3),
        "indefinida_e_depois_real": "\r\n".join(_blocos(LINHAS["competencia_indefinida"]) + ref),
        "principal_repetido": "\r\n".join(ref[:3] + [ref[2]]),
        "13_curto": "\r\n".join(ref[:2] + [ref[2][:43]]),
    })
    return [{"nome": nome, "texto": texto, "resultado": _ler(texto)} for nome, texto in textos.items()]


def _vetores_corpus(corpus: Path, pasta: Path) -> None:
    pasta.mkdir(parents=True, exist_ok=True)
    for planilha in sorted(corpus.glob("*.xlsx")):
        df = carregar_planilha(planilha)
        apacs_sem_numero(df)  # o exportar_txt faz isto antes de montar as linhas
        linhas = [{str(k): v for k, v in serie.to_dict().items()} for _, serie in df.iterrows()]
        for linha in linhas:
            for k, v in linha.items():
                if not isinstance(v, str):
                    raise SystemExit(f"{planilha.name}: valor que não é texto em {k!r}: {v!r}")
        # Também para as planilhas que a validação reprova (o gerador não olha a validação); a quebra também é referência.
        with tempfile.TemporaryDirectory() as td:
            saida = Path(td) / "saida.txt"
            try:
                exportar_txt(df, saida)
                txt = base64.b64encode(saida.read_bytes()).decode("ascii")
            except Exception as e:  # noqa: BLE001
                txt = _erro(e)
        conteudo = {"competencia": competencia_da_planilha(df), "linhas": linhas, "txt": txt}
        (pasta / f"{planilha.stem}.json").write_bytes(_json(conteudo))


def _json(dados: Any) -> bytes:
    return (json.dumps(dados, ensure_ascii=False, indent=1) + "\n").encode("utf-8")


def _esvaziar(pasta: Path) -> None:
    """Esvazia a pasta sem apagá-la (no Windows, apagar a pasta falha se algum programa está dentro dela)."""
    pasta.mkdir(parents=True, exist_ok=True)
    for item in pasta.iterdir():
        if item.is_dir():
            _esvaziar(item)
            try:
                item.rmdir()
            except OSError:
                pass  # pasta em uso: fica vazia, e quem grava depois a recria com exist_ok
        else:
            os.remove(item)


def gerar(pasta: Path, corpus: Path, esperado: Path, pasta_config: Path) -> None:
    _esvaziar(pasta)
    with mock.patch("penna.layout.header.generation_date", return_value=DATA_TXT):
        (pasta / "linhas.json").write_bytes(_json(_vetores_linhas()))
        (pasta / "txt.json").write_bytes(_json(_vetores_txt()))
        (pasta / "cabecalho_por_config.json").write_bytes(_json(_vetores_por_config(pasta_config)))
        (pasta / "nomes.json").write_bytes(_json(_vetores_nomes()))
        (pasta / "leitura.json").write_bytes(_json(_vetores_leitura(esperado)))
        _vetores_corpus(corpus, pasta / "corpus")
