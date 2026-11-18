"""O Conversor (Excel para TXT) dentro do Penna Web: o mesmo caminho do Conversor instalado, pelo navegador. Só dados inventados."""
from __future__ import annotations

import contextlib
import json
import os
import shutil
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import pandas as pd
from penna.layout import COLUNAS_PLANILHA
from penna.services import export as exportacao_conversor
from tests.test_config_seguro import EXEMPLO, config_em
from tests.test_exportacao_opcoes import linha_valida
from tests.test_prontuarios import criar_excel

from tests_ficha.base import texto_da_secretaria
from tests_ficha.test_web import CABECALHO, BaseNumero, BaseWeb


class BaseConversor(BaseWeb):
    def setUp(self):
        super().setUp()
        self.dados = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.dados, ignore_errors=True)
        pilha = contextlib.ExitStack()
        self.addCleanup(pilha.close)
        pilha.enter_context(config_em(EXEMPLO.read_text(encoding="utf-8")))
        pilha.enter_context(mock.patch.dict(os.environ, {"LOCALAPPDATA": str(self.dados / "local")}))   # controle de números usados
        remessas = self.dados / "remessas"
        for modulo in ("history", "statement", "locations"):
            alvo = f"penna.remittance.{modulo}.default_remittances_dir"
            with contextlib.suppress(AttributeError):
                pilha.enter_context(mock.patch(alvo, return_value=remessas))
        pilha.enter_context(mock.patch.object(exportacao_conversor, "_registrar_remessa", wraps=exportacao_conversor._registrar_remessa))
        self.entrar("adm")

    # ---------------------------------------------------------------- ajudas

    def enviar(self, nome: str, conteudo: bytes, cliente=None) -> str:
        r = (cliente or self.http).post("/api/enviar", files={"arquivo": (nome, conteudo)}, headers=CABECALHO).json()
        self.assertTrue(r["ok"], r)
        return r["codigo"]

    def excel(self, linhas, nome="planilha.xlsx") -> Path:
        df = pd.DataFrame(linhas, dtype=str)
        for coluna in COLUNAS_PLANILHA:
            if coluna not in df.columns:
                df[coluna] = ""
        caminho = self.dados / nome
        df.to_excel(caminho, index=False, engine="openpyxl")
        return caminho

    def carregar(self, caminho: Path, cliente=None) -> dict:
        codigo = self.enviar(caminho.name, caminho.read_bytes(), cliente)
        return self.chamar("conversor_planilha", codigo, cliente=cliente)


class TestConversorPeloNavegador(BaseConversor):
    def test_so_analista_e_administrador_usam(self):
        digitadora = __import__("fastapi.testclient", fromlist=["TestClient"]).TestClient(self.app)
        self.addCleanup(digitadora.close)
        self.entrar("ana", cliente=digitadora)
        r = self.chamar("conversor_estado", cliente=digitadora)
        self.assertFalse(r["ok"])
        self.assertIn("analista ou do administrador", r["erro"])
        self.assertTrue(self.chamar("conversor_estado")["ok"])

    def test_sem_entrar_nao_ha_conversor(self):
        r = self.chamar("conversor_estado", cliente=__import__("fastapi.testclient", fromlist=["TestClient"]).TestClient(self.app))
        self.assertFalse(r["ok"])

    def test_planilha_boa_confere_e_gera_txt_comprovante_e_fichas_para_baixar(self):
        r = self.carregar(self.excel([linha_valida()]))
        self.assertTrue(r["ok"], r)
        self.assertEqual(r["conferencia"]["erros"], 0, r["conferencia"]["ocorrencias"])
        self.assertEqual(r["conferencia"]["extensao"], ".JUN")
        gerado = self.chamar("conversor_gerar", True, True)
        self.assertTrue(gerado["ok"], gerado)
        self.assertFalse(gerado["reprovada"])
        self.assertEqual(gerado["total_fichas"], 1)
        for chave in ("txt", "comprovante", "demonstrativo", "fichas"):
            self.assertTrue(gerado[chave].startswith("/api/arquivo/"), (chave, gerado[chave]))
            baixado = self.http.get(gerado[chave])
            self.assertEqual(baixado.status_code, 200, chave)
            self.assertGreater(len(baixado.content), 50, chave)
        self.assertTrue(gerado["txt"].upper().endswith(".JUN"))
        self.assertTrue(self.http.get(gerado["fichas"]).content.startswith(b"%PDF-"))
        texto = self.http.get(gerado["txt"]).content.decode("cp1252")
        self.assertTrue(texto.startswith("01#APAC202606000001"), texto[:25])
        self.assertNotIn(str(self.dados), json.dumps(gerado), "nenhum caminho do servidor chega à página")

    def test_o_txt_e_identico_ao_do_conversor_instalado(self):
        planilha = self.excel([linha_valida()])
        self.carregar(planilha)
        gerado = self.chamar("conversor_gerar", True, False)
        do_conversor = exportacao_conversor.converter_excel_para_txt(planilha, self.dados / "do_conversor.txt")
        self.assertEqual(self.http.get(gerado["txt"]).content, do_conversor.read_bytes())

    def test_planilha_com_erro_nao_gera_nada_e_mostra_o_relatorio(self):
        ruim = dict(linha_valida(), Data_Nascimento="31021990", Raca="99")      # data de nascimento e raça/cor inválidas bloqueiam
        r = self.carregar(self.excel([ruim]))
        self.assertGreater(r["conferencia"]["erros"], 0)
        gerado = self.chamar("conversor_gerar", True, True)
        self.assertTrue(gerado["ok"])
        self.assertTrue(gerado["reprovada"])
        self.assertNotIn("txt", gerado)
        self.assertTrue(any(o["bloqueia"] for o in gerado["conferencia"]["ocorrencias"]))

    def test_nada_marcado_e_recusado(self):
        self.carregar(self.excel([linha_valida()]))
        r = self.chamar("conversor_gerar", False, False)
        self.assertFalse(r["ok"])
        self.assertIn("Marque", r["erro"])

    def test_config_ausente_bloqueia_a_geracao_como_no_conversor(self):
        self.carregar(self.excel([linha_valida()]))
        with config_em(None):
            r = self.chamar("conversor_gerar", True, False)
        self.assertFalse(r["ok"])
        self.assertIn("penna_config.json", r["erro"])

    def test_arquivo_que_nao_e_excel_e_codigo_inventado_sao_recusados(self):
        r = self.chamar("conversor_planilha", self.enviar("coisa.txt", b"abc"))
        self.assertFalse(r["ok"])
        self.assertIn("Excel", r["erro"])
        r = self.chamar("conversor_planilha", "../../etc/passwd")
        self.assertFalse(r["ok"])
        self.assertIn("não foi encontrado", r["erro"])

    def test_gerar_sem_planilha(self):
        r = self.chamar("conversor_gerar", True, False)
        self.assertFalse(r["ok"])

    def test_um_analista_nao_enxerga_a_planilha_do_outro(self):
        from fastapi.testclient import TestClient
        self.carregar(self.excel([linha_valida()]))
        with self.provedor.conexao() as con:
            from ficha.servicos import usuarios
            usuarios.criar(con, "bia", "Bia", "senha-segura-1", "analista", "FATURAMENTO")
        outra = TestClient(self.app)
        self.addCleanup(outra.close)
        self.entrar("bia", cliente=outra)
        self.assertEqual(self.chamar("conversor_estado", cliente=outra)["arquivo"], "")
        self.assertEqual(self.chamar("conversor_estado")["arquivo"], "planilha.xlsx")


class TestConversorNumeracao(BaseConversor):
    def _lista(self, quantos=5):
        numeros = [BaseNumero.numero("7", s) for s in range(1, quantos + 1)]
        return self.enviar("APAC OCI - 202606.txt", texto_da_secretaria("APAC OCI", "202606", numeros).encode())

    def test_distribui_os_numeros_gera_e_marca_como_usados(self):
        sem_numero = dict(linha_valida(), Numero_Apac="")
        r = self.carregar(self.excel([sem_numero]))
        self.assertEqual(r["numeracao"]["total"], 0)
        r = self.chamar("conversor_numeros_adicionar", [self._lista()])
        self.assertTrue(r["ok"], r)
        self.assertEqual(r["numeracao"]["total"], 5)
        self.assertEqual(r["numeracao"]["novos"], 1)
        self.assertEqual(r["conferencia"]["erros"], 0, r["conferencia"]["ocorrencias"])
        gerado = self.chamar("conversor_gerar", True, False)
        self.assertTrue(gerado["ok"] and not gerado["reprovada"], gerado)
        texto = self.http.get(gerado["txt"]).content.decode("cp1252")
        self.assertIn(BaseNumero.numero("7", 1), texto)
        usados = json.loads((self.dados / "local" / "PennaConversor" / "numeracao_usada.json").read_text(encoding="utf-8"))["usados"]
        self.assertIn(BaseNumero.numero("7", 1), usados)

    def test_baixar_excel_numerado_sobras_e_usados(self):
        self.carregar(self.excel([dict(linha_valida(), Numero_Apac="")]))
        self.chamar("conversor_numeros_adicionar", [self._lista(3)])
        excel = self.chamar("conversor_numeros_baixar", "excel")
        self.assertTrue(excel["ok"], excel)
        df = pd.read_excel(__import__("io").BytesIO(self.http.get(excel["url"]).content), dtype=str, keep_default_na=False)
        self.assertEqual(df["Numero_Apac"].tolist(), [BaseNumero.numero("7", 1)])
        sobras = self.chamar("conversor_numeros_baixar", "sobras")
        self.assertEqual(self.http.get(sobras["url"]).text.split(), [BaseNumero.numero("7", s) for s in (2, 3)])

    def test_remover_a_lista(self):
        self.carregar(self.excel([dict(linha_valida(), Numero_Apac="")]))
        self.chamar("conversor_numeros_adicionar", [self._lista()])
        r = self.chamar("conversor_numeros_remover")
        self.assertEqual(r["numeracao"]["total"], 0)

    def test_faltam_numeros_aparece_no_relatorio(self):
        self.carregar(self.excel([dict(linha_valida(), Numero_Apac=""), dict(linha_valida(), Numero_Apac="", Cpf_Paciente="52998224725")]))
        r = self.chamar("conversor_numeros_adicionar", [self._lista(1)])
        self.assertTrue(r["numeracao"]["faltam"], r["numeracao"])


class TestConversorProntuario(BaseConversor):
    def test_excel_de_prontuario_gera_o_pdf(self):
        r = self.carregar(criar_excel(self.dados / "prontuario.xlsx"))
        self.assertTrue(r["ok"], r)
        self.assertTrue(r["prontuario"])
        self.assertEqual(r["prontuarios"]["pacientes"], 3)
        self.assertNotIn("conferencia", r)
        gerado = self.chamar("conversor_prontuarios", False)
        self.assertTrue(gerado["ok"], gerado)
        self.assertEqual(gerado["quantidade"], 3)
        self.assertTrue(self.http.get(gerado["url"]).content.startswith(b"%PDF-"))

    def test_prontuario_nao_gera_txt_nem_aceita_numeracao(self):
        self.carregar(criar_excel(self.dados / "prontuario.xlsx"))
        self.assertFalse(self.chamar("conversor_gerar", True, False)["ok"])
        lista = self.enviar("n.txt", texto_da_secretaria("APAC OCI", "202606", [BaseNumero.numero("7", 1)]).encode())
        self.assertFalse(self.chamar("conversor_numeros_adicionar", [lista])["ok"])


class TestConversorSigtap(BaseConversor):
    def test_competencia_manual_invalida_e_download_que_falha(self):
        self.carregar(self.excel([linha_valida()]))
        self.assertFalse(self.chamar("conversor_sigtap", "junho")["ok"])
        with mock.patch("penna.reference.sigtap.baixar_competencia", return_value=None):
            r = self.chamar("conversor_sigtap_baixar", "202606")
        self.assertFalse(r["ok"])
        self.assertIn("DATASUS", r["erro"])

    def test_estado_diz_que_base_do_mes_falta_quando_nao_esta_em_cache(self):
        with mock.patch("penna.reference.sigtap.listar_competencias_cache", return_value=["202505"]):
            r = self.carregar(self.excel([linha_valida()]))
        self.assertEqual(r["sigtap"]["faltando"], "202606")


if __name__ == "__main__":
    unittest.main()
