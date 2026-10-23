"""Resumo agregado: contagem por procedimento/faixa/sexo/município e nenhuma informação de pessoa."""
from __future__ import annotations

import json
import unittest
from datetime import datetime, timezone

from penna.resumo import MINIMO_POR_CELULA, agregar, faixa_etaria, para_bytes

CMPT = "202606"


def linha(**campos):
    base = {
        "Cod_Procedimento": "0905010035", "Quantidade": "1", "Data_Nascimento": "19900315", "Sexo": "F",
        "IBGE": "3303401",
    }
    base.update(campos)
    return base


class TestFaixaEtaria(unittest.TestCase):
    def test_limites_das_faixas(self):
        casos = {
            "20260601": "0-4", "20220101": "0-4", "20210601": "5-14", "20120101": "5-14", "20110601": "15-19",
            "20070101": "15-19", "20060601": "20-39", "19870101": "20-39", "19860601": "40-59",
            "19670101": "40-59", "19660601": "60+", "19300101": "60+",
        }
        for nascimento, esperado in casos.items():
            with self.subTest(nascimento):
                self.assertEqual(faixa_etaria(nascimento, CMPT), esperado)

    def test_aniversario_ainda_nao_ocorrido_na_competencia(self):
        self.assertEqual(faixa_etaria("20060715", CMPT), "15-19")  # 19 anos até julho
        self.assertEqual(faixa_etaria("20060601", CMPT), "20-39")

    def test_formatos_de_data_e_dados_ruins(self):
        self.assertEqual(faixa_etaria("15/03/1990", CMPT), "20-39")
        for ruim in ("", None, "abc", "20990101", "18000101"):
            with self.subTest(ruim):
                self.assertEqual(faixa_etaria(ruim, CMPT), "ND")
        self.assertEqual(faixa_etaria("19900315", ""), "ND")


class TestAgregacao(unittest.TestCase):
    def test_celula_grande_fica_detalhada(self):
        r = agregar([linha(Quantidade="2")] * 6, CMPT)
        self.assertEqual(r["linhas"], [{
            "proc": "0905010035", "faixa": "20-39", "sexo": "F", "municipio": "330340", "apacs": 6, "qtde": 12,
        }])
        self.assertEqual(r["totais"], {"apacs": 6, "qtde": 12})
        self.assertEqual(r["cmpt"], CMPT)

    def test_celula_pequena_perde_faixa_e_sexo_mas_mantem_o_municipio(self):
        linhas = [linha(Data_Nascimento="19900315")] * 3 + [linha(Data_Nascimento="19500101", Sexo="M")] * 3
        r = agregar(linhas, CMPT)
        self.assertEqual(len(r["linhas"]), 1)
        self.assertEqual((r["linhas"][0]["faixa"], r["linhas"][0]["sexo"], r["linhas"][0]["municipio"]), ("*", "*", "330340"))
        self.assertEqual(r["linhas"][0]["apacs"], 6)

    def test_ainda_pequena_perde_tambem_o_municipio(self):
        linhas = [linha(IBGE="3303401"), linha(IBGE="3304557"), linha(IBGE="3300100")]
        r = agregar(linhas, CMPT)
        self.assertEqual([(x["faixa"], x["sexo"], x["municipio"], x["apacs"]) for x in r["linhas"]], [("*", "*", "*", 3)])

    def test_nenhuma_celula_detalhada_abaixo_do_minimo(self):
        linhas = []
        for i in range(40):
            linhas.append(linha(Data_Nascimento=f"{1940 + i}0101", Sexo="M" if i % 2 else "F", IBGE=f"33{i % 7:04d}1"))
        for celula in agregar(linhas, CMPT)["linhas"]:
            if celula["faixa"] != "*":
                self.assertGreaterEqual(celula["apacs"], MINIMO_POR_CELULA)
        self.assertEqual(sum(c["apacs"] for c in agregar(linhas, CMPT)["linhas"]), 40)

    def test_minimo_configuravel(self):
        r = agregar([linha()] * 2, CMPT, minimo=2)
        self.assertEqual(r["linhas"][0]["faixa"], "20-39")

    def test_secundarios_somam_e_codigo_repetido_conta_uma_apac(self):
        l = linha(Sec1_Cod_Procedimento="0211060100", Sec1_Quantidade="3",
                  Sec2_Cod_Procedimento="0905010035", Sec2_Quantidade="4")
        r = agregar([l] * 5, CMPT)
        por_proc = {x["proc"]: x for x in r["linhas"]}
        self.assertEqual(por_proc["0905010035"]["apacs"], 5)
        self.assertEqual(por_proc["0905010035"]["qtde"], 5 * (1 + 4))
        self.assertEqual(por_proc["0211060100"]["qtde"], 15)
        self.assertEqual(r["totais"]["apacs"], 5)

    def test_linhas_sem_procedimento_e_valores_faltando(self):
        r = agregar([{"Nome_Paciente": "X"}, linha(Quantidade="", Sexo="", IBGE="", Data_Nascimento="")] * 1, CMPT)
        self.assertEqual(r["totais"]["apacs"], 1)
        celula = r["linhas"][0]
        self.assertEqual((celula["faixa"], celula["sexo"], celula["municipio"], celula["qtde"]),
                         ("*", "*", "*", 0))

    def test_codigo_de_procedimento_curto_e_completado_e_invalido_e_ignorado(self):
        r = agregar([linha(Cod_Procedimento="905010035")] * 5 + [linha(Cod_Procedimento="12")] * 5, CMPT)
        self.assertEqual([x["proc"] for x in r["linhas"]], ["0000000012", "0905010035"])
        r = agregar([linha(Cod_Procedimento="12345678901")] * 5, CMPT)
        self.assertEqual(r["linhas"], [])

    def test_saida_deterministica_e_data_injetavel(self):
        agora = datetime(2026, 7, 3, 12, 0, tzinfo=timezone.utc)
        a = agregar([linha(), linha(Sexo="M")] * 5, CMPT, agora=agora)
        b = agregar([linha(Sexo="M"), linha()] * 5, CMPT, agora=agora)
        self.assertEqual(a, b)
        self.assertEqual(a["gerado_em"], "2026-07-03T12:00:00+00:00")


class TestSemDadosPessoais(unittest.TestCase):
    """O resumo nunca carrega nada que identifique alguém, qualquer que seja o conteúdo da planilha."""

    SENTINELAS = {
        "Cpf_Paciente": "99988877766", "Cns_Paciente": "700000000000001", "Nome_Paciente": "FULANO SENTINELA DA SILVA",
        "Nome_Da_Mae": "MARIA SENTINELA", "Nome_Do_Responsavel": "RESPONSAVEL SENTINELA", "Rua": "RUA SENTINELA",
        "Bairro": "BAIRRO SENTINELA", "Telefone": "21987654321", "Email": "sentinela@exemplo.test",
        "Numero_Apac": "3399999999999", "Cep": "25800999", "Cid_Princ": "Z999", "No_Prontuario": "PRONT777",
        "Medico_Nome": "DR SENTINELA", "Medico_Cpf": "11122233344", "Complemento": "APTO SENTINELA",
        "Data_Nascimento": "19680422",
    }

    def test_nenhum_valor_pessoal_chega_ao_resumo(self):
        linhas = [linha(**self.SENTINELAS) for _ in range(7)]
        texto = para_bytes(agregar(linhas, CMPT, responsavel="")).decode("utf-8")
        for coluna, valor in self.SENTINELAS.items():
            with self.subTest(coluna):
                self.assertNotIn(valor, texto)
        self.assertNotIn("19680422", texto)
        self.assertNotIn("1968", texto)

    def test_campos_do_resumo_sao_so_os_do_contrato(self):
        r = agregar([linha(**self.SENTINELAS)] * 6, CMPT)
        self.assertEqual(set(r), {"esquema", "cmpt", "gerado_em", "app", "responsavel", "totais", "linhas"})
        self.assertEqual(set(r["linhas"][0]), {"proc", "faixa", "sexo", "municipio", "apacs", "qtde"})
        self.assertEqual(json.loads(para_bytes(r)), r)

    def test_responsavel_e_so_texto_curto(self):
        self.assertEqual(len(agregar([linha()], CMPT, responsavel="x" * 500)["responsavel"]), 60)


class TestVersao(unittest.TestCase):
    def test_versao_do_pacote_acompanha_o_pyproject(self):
        import re
        from pathlib import Path

        from penna import __version__

        pyproject = (Path(__file__).resolve().parent.parent / "pyproject.toml").read_text(encoding="utf-8")
        self.assertEqual(re.search(r'^version = "([^"]+)"', pyproject, re.M).group(1), __version__)

    def test_resumo_enviado_informa_a_versao_do_programa(self):
        import pandas as pd

        from penna import __version__
        from penna.services.secretaria import preparar_resumo

        pronto = preparar_resumo(pd.DataFrame([{"Cod_Procedimento": "0905010035", "Quantidade": "1"}] * 5), "202606")
        self.assertEqual(json.loads(pronto.conteudo)["app"], f"penna-conversor {__version__}")


if __name__ == "__main__":
    unittest.main()
