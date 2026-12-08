"""Inventário dos testes do Python com o destino de cada um no Java (F0 da migração, seção 9.1 do plano).

Lista TODOS os testes que o ``unittest`` descobre em ``tests`` e ``tests_ficha`` (o mesmo que o CI roda) e grava
``paridade/INVENTARIO_TESTES.md``. Nenhum teste some na migração sem uma linha dizendo para onde vai ou por que não vai.

Uso (na raiz do projeto): ``python -m paridade.inventario``. O destino é por arquivo (tabela ``DESTINOS`` abaixo); é uma
PROPOSTA para o responsável revisar, e muda aqui, não no Markdown gerado.
"""
from __future__ import annotations

import inspect
import unittest
from collections import defaultdict
from pathlib import Path
from typing import Dict, Iterator, List, Tuple

RAIZ = Path(__file__).resolve().parent.parent
SAIDA = RAIZ / "paridade" / "INVENTARIO_TESTES.md"

NUCLEO = "penna-nucleo"
WEB = "penna-web"
NAO = "não migra"
REVISAR = "revisar"

# arquivo -> (destino, observação). Motivos aceitos para "não migra" (plano 9.1): tela Tkinter, janela pywebview,
# portão do Beta, variante SQLite, Master desktop; e, desde Q-04, o relé da Secretaria.
DESTINOS: Dict[str, Tuple[str, str]] = {
    # ---- tests (Conversor) ----
    "tests/test_arquitetura.py": (NUCLEO, "vira teste ArchUnit (F1)"),
    "tests/test_bases_sia.py": (NUCLEO, "leitura das bases SIA (F2)"),
    "tests/test_bases_zbf_diretas.py": (NUCLEO, "leitura das bases .ZBF (F2)"),
    "tests/test_caches_validacao.py": (NUCLEO, "caches da validação (F2)"),
    "tests/test_competencia_escolhida.py": (NUCLEO, "competência escolhida (F2)"),
    "tests/test_competencia_mes.py": (NUCLEO, "competência e extensão do TXT (F2)"),
    "tests/test_config_seguro.py": (NUCLEO, "portão da configuração (F2)"),
    "tests/test_correcoes_planilha_real.py": (NUCLEO, "leitura da planilha (F2)"),
    "tests/test_dados_antigos.py": (REVISAR, "lançamento de dados antigos: entra na web?"),
    "tests/test_dashboard.py": (REVISAR, "dashboards: a parte de cálculo migra se o painel da web usar; a do Master desktop não"),
    "tests/test_datas_txt.py": (NUCLEO, "datas do TXT (F2)"),
    "tests/test_exportacao_opcoes.py": (NAO, "tela Tkinter"),
    "tests/test_fichas.py": (NUCLEO, "fichas em PDF (F2, comparação de PDF 9.3)"),
    "tests/test_golden_txt.py": (NUCLEO, "TXT byte a byte; também coberto pela paridade (paridade/esperado)"),
    "tests/test_identificacao_apac.py": (NUCLEO, "CPF, CNS e raça (F2; vetores em paridade/esperado/vetores)"),
    "tests/test_janela_master.py": (NAO, "Master desktop"),
    "tests/test_layout_estrutura.py": (NUCLEO, "estrutura do layout (F2)"),
    "tests/test_master.py": (NAO, "Master desktop e relé (Q-04); o perfil Master da web está em tests_ficha/test_resumo_master.py"),
    "tests/test_motor_regras.py": (NUCLEO, "motor de validação (F2)"),
    "tests/test_numeracao_apac.py": (NUCLEO, "numeração e dígito verificador (F2; vetores em paridade/esperado/vetores)"),
    "tests/test_painel_master.py": (NAO, "Master desktop"),
    "tests/test_parse_caminho_rede.py": (NAO, "arrastar arquivo na tela Tkinter"),
    "tests/test_ponte_master.py": (NAO, "Master desktop"),
    "tests/test_prontuarios.py": (NUCLEO, "prontuário em PDF (F2, 9.3)"),
    "tests/test_remessa.py": (NUCLEO, "remessa (F2)"),
    "tests/test_remessa_golden.py": (NUCLEO, "comprovante e demonstrativo byte a byte; também na paridade"),
    "tests/test_resumo.py": (NUCLEO, "resumo agregado sem dado de pessoa (F2)"),
    "tests/test_saudacao.py": (NAO, "Master desktop"),
    "tests/test_secretaria.py": (NAO, "relé da Secretaria retirado (Q-04)"),
    "tests/test_secretaria_envio.py": (NAO, "relé da Secretaria retirado (Q-04)"),
    "tests/test_servicos.py": (NUCLEO, "casos de uso sem tela (F2)"),
    "tests/test_sigtap_automatico.py": (REVISAR, "parte é download do SIGTAP (migra), parte é o seletor da tela Tkinter (não migra)"),
    "tests/test_sigtap_zip.py": (NUCLEO, "ZIP do SIGTAP (F2)"),
    "tests/test_tarefas_ui.py": (NAO, "tela Tkinter"),
    "tests/test_ui_dashboard.py": (NAO, "tela Tkinter"),
    "tests/test_ui_master.py": (NAO, "Master desktop"),
    "tests/test_ui_secretaria.py": (NAO, "tela Tkinter e relé (Q-04)"),
    "tests/test_ui_widgets.py": (NAO, "tela Tkinter"),
    "tests/test_validador_exportacao.py": (NUCLEO, "validação antes do TXT (F2)"),
    "tests/test_validador_regras.py": (NUCLEO, "regras e severidades (F2)"),
    "tests/test_validador_sigtap.py": (NUCLEO, "regras SIGTAP (F2)"),
    "tests/test_validador_texto_txt.py": (NUCLEO, "tamanho e cp1252 do TXT (F2)"),
    "tests/test_versao_mes.py": (NUCLEO, "versão do cabeçalho por mês (F2)"),
    # ---- tests_ficha (ficha e Penna Web) ----
    "tests_ficha/test_acesso_e_dados.py": (WEB, "banco, auditoria e usuários (F3/F4, Testcontainers)"),
    "tests_ficha/test_arquitetura_e_guarda.py": (NAO, "guarda do código Python; no Java a arquitetura é ArchUnit (F1)"),
    "tests_ficha/test_beta_main.py": (NAO, "janela pywebview do Beta"),
    "tests_ficha/test_catalogo.py": (WEB, "catálogo de OCI (F4)"),
    "tests_ficha/test_cids.py": (WEB, "CIDs por procedimento (F4)"),
    "tests_ficha/test_estoque_numeros.py": (WEB, "estoque de números com trava do PostgreSQL (F4)"),
    "tests_ficha/test_fichas_e_lote.py": (WEB, "ficha, estados, permissões e TXT igual ao do Conversor (F4)"),
    "tests_ficha/test_identificacao.py": (WEB, "identificação na ficha (F4)"),
    "tests_ficha/test_importador.py": (WEB, "importação do Excel (F4)"),
    "tests_ficha/test_importador_banco.py": (WEB, "importação da aba BANCO DE DADOS (F4)"),
    "tests_ficha/test_importador_profissionais.py": (WEB, "importação de profissionais (F4)"),
    "tests_ficha/test_pacientes.py": (WEB, "pacientes: normalização, validação e busca (F4)"),
    "tests_ficha/test_painel.py": (WEB, "números da tela inicial (F4)"),
    "tests_ficha/test_ponte_e_pagina.py": (WEB, "a ponte vira o contrato da API (9.4); o que é da janela pywebview não migra"),
    "tests_ficha/test_programa_pagamento.py": (WEB, "programa de pagamento (F4)"),
    "tests_ficha/test_resumo_master.py": (WEB, "perfil Master na web (F4)"),
    "tests_ficha/test_web.py": (WEB, "sessão, segurança, upload e download (F5)"),
    "tests_ficha/test_web_conversor.py": (WEB, "Conversor Excel pela web (F5)"),
}


def _testes(suite: unittest.TestSuite) -> Iterator[unittest.TestCase]:
    for item in suite:
        if isinstance(item, unittest.TestSuite):
            yield from _testes(item)
        else:
            yield item


def _arquivo(teste: unittest.TestCase) -> str:
    try:
        return Path(inspect.getfile(type(teste))).resolve().relative_to(RAIZ).as_posix()
    except (TypeError, ValueError):
        return "(desconhecido)"


def _descricao(teste: unittest.TestCase) -> str:
    doc = getattr(type(teste), teste._testMethodName, None).__doc__ or ""
    primeira = doc.strip().splitlines()[0] if doc.strip() else ""
    return primeira.replace("|", "\\|")


def coletar() -> Dict[str, List[Tuple[str, str]]]:
    # do mesmo jeito que o CI: "discover -s tests" e "discover -s tests_ficha -t ." (um loader para cada)
    suites = [unittest.TestLoader().discover(str(RAIZ / "tests")),
              unittest.TestLoader().discover(str(RAIZ / "tests_ficha"), top_level_dir=str(RAIZ))]
    por_arquivo: Dict[str, List[Tuple[str, str]]] = defaultdict(list)
    for suite in suites:
        for teste in _testes(suite):
            if type(teste).__name__ in ("_FailedTest", "ModuleImportFailure"):
                raise SystemExit(f"falha ao importar: {teste.id()}")
            nome = f"{type(teste).__name__}.{teste._testMethodName}"
            por_arquivo[_arquivo(teste)].append((nome, _descricao(teste)))
    return por_arquivo


def gerar() -> str:
    por_arquivo = coletar()
    sem_destino = sorted(set(por_arquivo) - set(DESTINOS))
    if sem_destino:
        raise SystemExit(f"arquivos de teste sem destino na tabela DESTINOS: {sem_destino}")
    total = sum(len(v) for v in por_arquivo.values())
    por_destino: Dict[str, int] = defaultdict(int)
    for arquivo, testes in por_arquivo.items():
        por_destino[DESTINOS[arquivo][0]] += len(testes)

    out = ["# Inventário dos testes do Python (destino no Java)", "",
           "Gerado por `python -m paridade.inventario` (não edite à mão: o destino muda na tabela `DESTINOS` do script).", "",
           f"Total: **{total} testes** em {len(por_arquivo)} arquivos.", "",
           "| Destino | Testes |", "|---|---|"]
    out += [f"| {d} | {n} |" for d, n in sorted(por_destino.items())]
    out += ["", "`revisar` = o destino depende de uma decisão do responsável (ver a observação).", "",
            "## Por arquivo", "", "| Arquivo | Testes | Destino | Observação |", "|---|---|---|---|"]
    for arquivo in sorted(por_arquivo):
        destino, obs = DESTINOS[arquivo]
        out.append(f"| `{arquivo}` | {len(por_arquivo[arquivo])} | {destino} | {obs} |")
    out += ["", "## Todos os testes", ""]
    for arquivo in sorted(por_arquivo):
        destino, _ = DESTINOS[arquivo]
        out += [f"### `{arquivo}` ({destino})", ""]
        out += [f"- `{nome}`" + (f": {desc}" if desc else "") for nome, desc in sorted(por_arquivo[arquivo])]
        out.append("")
    return "\n".join(out)


def main() -> None:
    texto = gerar()
    SAIDA.write_text(texto, encoding="utf-8")
    print(texto.split("## Por arquivo")[0])


if __name__ == "__main__":
    main()
