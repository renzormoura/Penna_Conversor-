"""Gera as saídas de REFERÊNCIA do Python (o oráculo) para o corpus fictício da paridade (F0 da migração, M-02).

Para cada planilha de ``paridade/corpus/`` grava em ``paridade/esperado/<caso>/``:

- ``validacao.txt``: o relatório de consistência, uma ocorrência por linha no formato do RCONSIST, e as regras desativadas;
- ``saida.txt``: o TXT fiscal (bytes exatos, cp1252), só quando não há erro bloqueante (como no Conversor);
- ``comprovante.txt`` e ``demonstrativo.txt``: os relatórios da remessa (bytes exatos, cp1252);
- ``resultado.json``: competência, nome do TXT, contagens, resumo da remessa e o SHA-256 de cada arquivo.

E em ``paridade/esperado/vetores/``: dígito verificador da APAC, CPF e CNS, e as funções do pacote core (``core.tsv``),
para uma lista fixa de entradas.

O ambiente é fixado para o resultado não depender da máquina:
- configuração: ``penna_config.example.json`` (fictícia);
- tabelas: só as públicas de ``dados/bases_sia``; a instalação do programa original (``C:/APAC``, que pode ter dado real) é
  desligada, e o cache do SIGTAP e o histórico de remessas não são usados;
- data de geração do TXT 01/07/2026 e data do comprovante 01/07/2026;
- estabelecimento fictício (o mesmo do teste golden do comprovante).

Uso (na raiz do projeto): ``python -m paridade.gerar_esperado``. Rode de novo só quando o corpus mudar ou quando uma correção
do Python (congelado) mudar uma saída de propósito; o commit do Python usado fica em ``esperado/MANIFESTO.json``.
"""
from __future__ import annotations

import os

# Antes de qualquer import do penna: nunca ler a instalação do programa original (pode conter dado real).
os.environ["PENNA_APAC_DIR"] = os.path.join(os.path.dirname(os.path.abspath(__file__)), "_sem_instalacao_apac")

import hashlib  # noqa: E402
import importlib  # noqa: E402
import json  # noqa: E402
import shutil  # noqa: E402
import subprocess  # noqa: E402
import tempfile  # noqa: E402
from contextlib import contextmanager  # noqa: E402
from pathlib import Path  # noqa: E402
from typing import Any, Dict, Iterator, List  # noqa: E402
from unittest import mock  # noqa: E402

from penna.config import settings as config  # noqa: E402
import penna.core.competence as core_competence  # noqa: E402
import penna.core.dates as core_dates  # noqa: E402
from penna.core import identifiers  # noqa: E402
from penna.layout import carregar_planilha, competencia_da_planilha, exportar_txt, nome_saida_sugerido  # noqa: E402
from penna.numeracao.lista import dv_confere  # noqa: E402
from penna.reference import bundled_tables_dir, legacy_install_dir  # noqa: E402
from penna.remittance import calcular_resumo, establishment  # noqa: E402
from penna.remittance.receipt import montar_comprovante  # noqa: E402
from penna.remittance.statement import secao_apac  # noqa: E402
from penna.validation import validar_planilha  # noqa: E402
from penna.validation.model import formatar_linha_rconsist, tem_erros  # noqa: E402

from paridade import (  # noqa: E402
    vetores_fichas, vetores_layout, vetores_numeracao, vetores_prontuarios, vetores_referencia, vetores_remessa,
    vetores_resumo, vetores_servicos, vetores_validacao)

core_text = importlib.import_module("penna.core.text")  # o __init__ do core troca o nome text pela função

RAIZ = Path(__file__).resolve().parent.parent
CORPUS = RAIZ / "paridade" / "corpus"
ESPERADO = RAIZ / "paridade" / "esperado"
CONFIG_FICTICIA = RAIZ / "penna_config.example.json"

DATA_TXT = "20260701"
DATA_COMPROVANTE = "01/07/2026"
EST = {"nome": "ESTABELECIMENTO EXEMPLO", "sigla": "EXEMPLO", "cgc": "12345678000195",
       "destino": "SECRETARIA MUNICIPAL DE SAUDE EXEMPLO", "indicador": "M", "cnes": "1234567"}


@contextmanager
def ambiente_fixo() -> Iterator[None]:
    if legacy_install_dir().exists():
        raise SystemExit(f"a pasta {legacy_install_dir()} existe: a referência poderia ler dado real; abortado")
    original = config._config_path
    with tempfile.TemporaryDirectory() as td:
        caminho = Path(td) / "penna_config.json"
        shutil.copyfile(CONFIG_FICTICIA, caminho)
        config._config_path = lambda: caminho
        try:
            with mock.patch("warnings.warn"), \
                    mock.patch("penna.layout.header.generation_date", return_value=DATA_TXT), \
                    mock.patch.object(establishment, "dados_estabelecimento", return_value=dict(EST)):
                config.reload()
                yield
        finally:
            config._config_path = original
            config.reload()


def _sha256(dados: bytes) -> str:
    return hashlib.sha256(dados).hexdigest()


def _validar(df: Any) -> Any:
    return validar_planilha(df, usar_remessa=False, historico_apacs=set(), sigtap_competencia=None)


def _relatorio_validacao(ocorrencias: Any) -> str:
    linhas = [formatar_linha_rconsist(o) for o in ocorrencias]
    linhas += [f"REGRA DESATIVADA: {r}" for r in getattr(ocorrencias, "regras_desativadas", [])]
    return "\n".join(linhas) + "\n"


def gerar_caso(planilha: Path, base: Path = ESPERADO) -> Dict[str, Any]:
    destino = base / planilha.stem
    if destino.exists():
        shutil.rmtree(destino)
    destino.mkdir(parents=True)
    arquivos: Dict[str, bytes] = {}

    df = carregar_planilha(planilha)
    competencia = competencia_da_planilha(df)
    ocorrencias = _validar(df)
    arquivos["validacao.txt"] = _relatorio_validacao(ocorrencias).encode("utf-8")
    resultado: Dict[str, Any] = {
        "caso": planilha.stem,
        "linhas": len(df),
        "competencia": competencia,
        "nome_txt": nome_saida_sugerido(planilha, competencia) if competencia else "",
        "erros": sum(1 for o in ocorrencias if o.tipo == "ERR"),
        "avisos": sum(1 for o in ocorrencias if o.tipo != "ERR"),
        "reprovada": tem_erros(ocorrencias),
    }

    if not resultado["reprovada"] and len(df):
        with tempfile.TemporaryDirectory() as td:
            txt = Path(td) / (resultado["nome_txt"] or "saida.txt")
            try:
                exportar_txt(df, txt)
            except Exception as erro:  # noqa: BLE001 - a falha do Python também é referência para o Java
                resultado["erro_txt"] = f"{type(erro).__name__}: {erro}"
            else:
                arquivos["saida.txt"] = txt.read_bytes()
                resumo = {**calcular_resumo(df), "arquivo": txt.name, "tipo": "1", "substituida": ""}
                resultado["resumo"] = {k: resumo[k] for k in ("competencia", "qtde_apacs", "registros", "checksum")}
                arquivos["comprovante.txt"] = "\r\n".join(
                    montar_comprovante(resumo, EST, DATA_COMPROVANTE)).encode("cp1252", errors="replace")
                descricoes = establishment.descricoes_procedimentos()
                secoes = [secao_apac(dict(serie), pagina, EST, descricoes)
                          for pagina, (_, serie) in enumerate(df.iterrows(), start=1)]
                arquivos["demonstrativo.txt"] = ("\r\n".join(secoes) + "\r\n").encode("cp1252", errors="replace")

    resultado["sha256"] = {nome: _sha256(dados) for nome, dados in sorted(arquivos.items())}
    for nome, dados in arquivos.items():
        (destino / nome).write_bytes(dados)
    (destino / "resultado.json").write_text(json.dumps(resultado, ensure_ascii=False, indent=2, sort_keys=True) + "\n",
                                            encoding="utf-8")
    return resultado


# ---------------------------------------------------------------- vetores (entradas fixas, sem dado real)

def _entradas_identificadores() -> List[str]:
    entradas = ["", "0", "abc", "000.000.001-91", "00000000191", "11111111111", "12345678909", "123456789",
                "700000000000000", "898001160660006", "100000000000007", "200000000000000"]
    entradas += [f"{n:011d}" for n in range(0, 2000, 37)]
    entradas += [f"7{n:014d}" for n in range(0, 3000, 53)]
    entradas += [f"1{n:014d}" for n in range(0, 3000, 61)]
    return entradas


def gerar_vetores(base: Path = ESPERADO) -> None:
    pasta = base / "vetores"
    pasta.mkdir(parents=True, exist_ok=True)
    apacs = [f"{p}{n:05d}{dv}" for p in ("3326700", "3326200", "3326600") for n in range(0, 400, 7) for dv in "0123456789"]
    linhas = [f"{a}\t{'S' if dv_confere(a) else 'N'}" for a in apacs]
    (pasta / "apac_dv.tsv").write_text("numero\tconfere\n" + "\n".join(linhas) + "\n", encoding="utf-8")
    ids = _entradas_identificadores()
    linhas = [f"{e}\t{'S' if identifiers.cpf_valido(e) else 'N'}\t{'S' if identifiers.cns_valido(e) else 'N'}" for e in ids]
    (pasta / "cpf_cns.tsv").write_text("entrada\tcpf_valido\tcns_valido\n" + "\n".join(linhas) + "\n", encoding="utf-8")
    gerar_vetores_core(pasta)


# Entradas difíceis para o pacote core (F2.1): espaços Unicode, acentos, dígitos não ASCII, os nulos textuais do pandas,
# datas e competências em todos os formatos que aparecem, e formatos quase certos que têm de ser recusados.
ENTRADAS_CORE = [
    "", " ", "nan", "None", "NaT", " nan ", "NAN", "none", "abc", "\u00a0Maria\u00a0", "\u2003José\u3000", "\tAna\n",
    "José da Conceição", "JOãO", "joão", "çÇ ñ", "ß", "ǅ", "Ω", "MÃE DE JOSÉ", "  dois  espaços  ", "a\tb", "a\nb",
    "nome muito comprido que passa da largura do campo", "１２３", "٣٤", "x²", "1.234,56", "-12", "+7",
    "20260615", "15/06/2026", "15062026", "2026-06-15", "2026-06-15 00:00:00", "2026-06-15T10:30:00", "2026-6-5",
    "5/6/2026", "15.06.2026", "15-06-2026", "31/02/2026", "29/02/2024", "29/02/2025", "20261340", "99999999",
    "00000000", "0000-01-01", "0001-01-01", "9999-12-31", "24011958", "31121899", "01011800", "01012199", "18000101",
    "202606", "202613", "199912", "210001", "20260601", "30062026", "01/06/2026", "06/2026", "2026-06",
    "2026-06-01 00:00:00", "123", "000000", "132026", "2026-06-15 x\ny", "２０２６-06-15", "2026-06-15\n",
    "000.000.001-91", "00000000191", "191", "1234567890", "123456789012", "12345678909", "111.111.111-11",
    "898 0011 6066 0006", "700000000000000", "100000000000007",
]

FUNCOES_CORE = [
    ("text", core_text.text),
    ("digits", core_text.digits),
    ("text_upper", core_text.text_upper),
    ("pad_right_10", lambda v: core_text.pad_right(v, 10)),
    ("pad_left_10", lambda v: core_text.pad_left(v, 10)),
    ("pad_right_5_x", lambda v: core_text.pad_right(v, 5, "x")),
    ("normalize_date", core_dates.normalize_date),
    ("date_to_txt", core_dates.date_to_txt),
    ("birth_date_to_txt", core_dates.birth_date_to_txt),
    ("is_real_date", lambda v: "S" if core_dates.is_real_date(v) else "N"),
    ("normalize_competence", core_competence.normalize_competence),
    ("normalize_cpf", identifiers.normalize_cpf),
    ("format_cpf", identifiers.format_cpf),
    ("normalize_cns", identifiers.normalize_cns),
    ("normalize_code_10", lambda v: identifiers.normalize_code(v, 10)),
    ("cpf_valido", lambda v: "S" if identifiers.cpf_valido(v) else "N"),
    ("cns_valido", lambda v: "S" if identifiers.cns_valido(v) else "N"),
]


def _esc(s: str) -> str:
    """Escapa barra, tabulação e quebras para caber numa célula do TSV (o Java desfaz igual)."""
    return s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")


def gerar_vetores_core(pasta: Path) -> None:
    linhas = ["entrada\t" + "\t".join(nome for nome, _ in FUNCOES_CORE)]
    for entrada in ENTRADAS_CORE:
        linhas.append("\t".join([_esc(entrada)] + [_esc(f(entrada)) for _, f in FUNCOES_CORE]))
    (pasta / "core.tsv").write_text("\n".join(linhas) + "\n", encoding="utf-8")
    gerar_vetores_config(pasta / "config")
    vetores_referencia.gerar(pasta / "referencia", bundled_tables_dir())
    vetores_layout.gerar(pasta / "layout", CORPUS, pasta.parent, pasta / "config")
    vetores_validacao.gerar(pasta / "validacao", CORPUS, pasta / "layout")
    vetores_remessa.gerar(pasta / "remessa", pasta / "config")
    vetores_numeracao.gerar(pasta / "numeracao")
    vetores_fichas.gerar(pasta / "fichas", CORPUS)
    vetores_prontuarios.gerar(pasta / "prontuarios")
    vetores_resumo.gerar(pasta / "resumo", CORPUS, pasta.parent)
    vetores_servicos.gerar(pasta / "servicos")


# Conteúdos fictícios do penna_config.json (F2.2): None = arquivo ausente; bytes = conteúdo exato do arquivo.
CASOS_CONFIG: Dict[str, Any] = {
    "01_ausente": None,
    "02_json_quebrado": b"{json quebrado",
    "03_nao_e_objeto": b"[1, 2]",
    "04_exemplo": CONFIG_FICTICIA.read_bytes(),
    "05_parcial": {"header": {"orgao_responsavel": "MEU ORGAO"}, "defaults": {"Cnes_Executante": "7654321"}},
    "06_secoes_de_tipo_errado": {"header": "lixo", "defaults": []},
    "07_versoes": {"header": {"versao_por_mes": {"202607": "Versao 05.00"}, "versao": "",
                              "versao_escolhas": {"202606": " Versao 03.21 ", "202601": ""}}},
    "08_zeros_e_vazios": {"header": {"orgao_responsavel": "X", "cgc": "00.000.000/0000-00", "destino": "  "},
                          "defaults": {"Cnes_Executante": 0, "Cod_Orgao_Emiss": None, "Codigo_Municipio": 3304557}},
    "09_numeros_e_logicos": {"header": {"orgao_responsavel": True, "cgc": 12345678000195, "destino": "D",
                                        "versao": 4.01, "extra": [1, "a"]},
                             "defaults": {"Cnes_Executante": "1234567", "Cod_Orgao_Emiss": "M", "Codigo_Municipio": 1.0,
                                          "Novo_Campo": "x"}},
    "10_com_bom": b"\xef\xbb\xbf{}",
    "11_utf8_invalido": b"{\"header\": {\"destino\": \"\xff\"}}",
    "12_nan": b'{"header": {"cgc": NaN, "orgao_responsavel": "A", "destino": "B"}}',
    "13_chave_repetida": b'{"header": {"cgc": "1"}, "header": {"orgao_responsavel": "Y"}}',
    "14_lixo_no_fim": b"{} x",
    "15_secao_vazia_e_mapa_errado": {"header": {"versao_por_mes": "nao e mapa", "versao_escolhas": None},
                                     "defaults": {}},
}
COMPETENCIAS_VERSAO = ["", "202606", "202601", "202607", "202604", "06/2026", "2026-06-01 00:00:00", "abc"]
ENTRADAS_VERSAO = ["", "04.01", "versao 03.21", "VERSAO 1", "  Versao 04.01 ", "x", "versaoX", "Versão 1", "Versao"]


def _versao_ou_erro(competencia: str) -> str:
    """A versão do mês; quando o Python quebra (mapa de versões que não é mapa), a referência é o erro."""
    try:
        return config.get_versao(competencia)
    except AttributeError as erro:
        return f"ERRO: {type(erro).__name__}"


def _caso_config(conteudo: Any) -> Dict[str, Any]:
    with tempfile.TemporaryDirectory() as td:
        caminho = Path(td) / "penna_config.json"
        if conteudo is not None:
            caminho.write_bytes(conteudo if isinstance(conteudo, bytes) else
                                json.dumps(conteudo, ensure_ascii=False, indent=2).encode("utf-8"))
        original = config._config_path
        config._config_path = lambda: caminho
        try:
            with mock.patch("warnings.warn"):
                config.reload()
                problemas = config.problemas_configuracao()
                erro = config._erro_leitura
                saida = {
                    "erro_leitura": bool(erro),
                    "problemas_identidade": [p for p in problemas if p != erro],
                    "header": config.get_header(),
                    "defaults": config.get_defaults(),
                    "versoes": {c: _versao_ou_erro(c) for c in COMPETENCIAS_VERSAO},
                }
                entrada = caminho.read_bytes() if caminho.exists() else None
        finally:
            config._config_path = original
            config.reload()
    return {"entrada": entrada, "saida": saida}


def gerar_vetores_config(pasta: Path) -> None:
    """Um diretório por caso: o ``penna_config.json`` de entrada (se houver) e o ``esperado.json`` do Python."""
    if pasta.exists():
        shutil.rmtree(pasta)
    for nome, conteudo in CASOS_CONFIG.items():
        caso = _caso_config(conteudo)
        destino = pasta / nome
        destino.mkdir(parents=True)
        if caso["entrada"] is not None:
            (destino / "penna_config.json").write_bytes(caso["entrada"])
        (destino / "esperado.json").write_bytes(
            (json.dumps(caso["saida"], ensure_ascii=False, indent=2) + "\n").encode("utf-8"))
    versoes = [[e, config.normalizar_versao(e)] for e in ENTRADAS_VERSAO]
    (pasta / "normalizar_versao.json").write_bytes(
        (json.dumps(versoes, ensure_ascii=False, indent=2) + "\n").encode("utf-8"))


def _commit_do_python() -> Dict[str, Any]:
    def git(*args: str) -> str:
        return subprocess.run(["git", *args], cwd=RAIZ, capture_output=True, text=True, check=False).stdout.strip()
    sujo = bool(git("status", "--porcelain", "--", "src", "ficha"))
    return {"commit": git("rev-parse", "HEAD"), "codigo_python_com_mudancas_nao_commitadas": sujo}


def main() -> None:
    planilhas = sorted(CORPUS.glob("*.xlsx"))
    if not planilhas:
        raise SystemExit("corpus vazio: rode antes python -m paridade.gerar_corpus")
    ESPERADO.mkdir(parents=True, exist_ok=True)
    casos = []
    with ambiente_fixo():
        for planilha in planilhas:
            r = gerar_caso(planilha)
            casos.append(r["caso"])
            situacao = "reprovada" if r["reprovada"] else ("erro no TXT" if "erro_txt" in r else "ok")
            print(f"{r['caso']}: {r['linhas']} linha(s), {r['erros']} erro(s), {r['avisos']} aviso(s) -> {situacao}")
        gerar_vetores()
    manifesto = {"python": _commit_do_python(), "casos": casos, "data_txt": DATA_TXT, "data_comprovante": DATA_COMPROVANTE}
    (ESPERADO / "MANIFESTO.json").write_text(json.dumps(manifesto, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
