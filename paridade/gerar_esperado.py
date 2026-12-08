"""Gera as saídas de REFERÊNCIA do Python (o oráculo) para o corpus fictício da paridade (F0 da migração, M-02).

Para cada planilha de ``paridade/corpus/`` grava em ``paridade/esperado/<caso>/``:

- ``validacao.txt``: o relatório de consistência, uma ocorrência por linha no formato do RCONSIST, e as regras desativadas;
- ``saida.txt``: o TXT fiscal (bytes exatos, cp1252), só quando não há erro bloqueante (como no Conversor);
- ``comprovante.txt`` e ``demonstrativo.txt``: os relatórios da remessa (bytes exatos, cp1252);
- ``resultado.json``: competência, nome do TXT, contagens, resumo da remessa e o SHA-256 de cada arquivo.

E em ``paridade/esperado/vetores/``: dígito verificador da APAC, CPF e CNS para uma lista fixa de entradas.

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
import json  # noqa: E402
import shutil  # noqa: E402
import subprocess  # noqa: E402
import tempfile  # noqa: E402
from contextlib import contextmanager  # noqa: E402
from pathlib import Path  # noqa: E402
from typing import Any, Dict, Iterator, List  # noqa: E402
from unittest import mock  # noqa: E402

from penna.config import settings as config  # noqa: E402
from penna.core import identifiers  # noqa: E402
from penna.layout import carregar_planilha, competencia_da_planilha, exportar_txt, nome_saida_sugerido  # noqa: E402
from penna.numeracao.lista import dv_confere  # noqa: E402
from penna.reference import legacy_install_dir  # noqa: E402
from penna.remittance import calcular_resumo, establishment  # noqa: E402
from penna.remittance.receipt import montar_comprovante  # noqa: E402
from penna.remittance.statement import secao_apac  # noqa: E402
from penna.validation import validar_planilha  # noqa: E402
from penna.validation.model import formatar_linha_rconsist, tem_erros  # noqa: E402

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
