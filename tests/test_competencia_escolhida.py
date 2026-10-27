"""O mês escolhido pelo usuário manda sobre o da planilha: vale para a validação, o TXT e o nome do arquivo."""
from __future__ import annotations

import tempfile
import unittest
from pathlib import Path
from unittest import mock

import pandas as pd

from penna.layout import aplicar_competencia, carregar_planilha, competencia_da_planilha
from penna.services import export, validation
from tests.test_golden_txt import LINHA_REFERENCIA


def _sem_progresso(_titulo: str, _detalhe: str = "") -> None:
    pass


class TestCompetenciaEscolhida(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(ignore_cleanup_errors=True)
        self.addCleanup(self.tmp.cleanup)
        self.excel = Path(self.tmp.name) / "planilha.xlsx"
        pd.DataFrame([{**LINHA_REFERENCIA, "Competencia": "202607"}]).to_excel(self.excel, index=False)

    def _validar(self, escolha: str):
        with mock.patch.object(validation, "validar_planilha", return_value=[]):
            return validation.validar_arquivo(self.excel, escolha, _sem_progresso)

    def test_aplicar_competencia_nao_altera_a_original(self):
        df = carregar_planilha(self.excel)
        novo = aplicar_competencia(df, "202606")
        self.assertEqual(competencia_da_planilha(novo), "202606")
        self.assertEqual(competencia_da_planilha(df), "202607")

    def test_automatico_usa_o_mes_da_planilha(self):
        validada = self._validar("")
        self.assertEqual((validada.competencia, validada.competencia_planilha), ("202607", "202607"))

    def test_mes_escolhido_vale_mesmo_com_a_planilha_errada(self):
        validada = self._validar("202606")
        self.assertEqual(validada.competencia, "202606")
        self.assertEqual(validada.competencia_planilha, "202607")
        self.assertEqual(competencia_da_planilha(validada.df), "202606")

    def test_txt_sai_no_mes_escolhido(self):
        validada = self._validar("202606")
        destino = Path(self.tmp.name) / "saida.txt"
        txt = export.converter_excel_para_txt(self.excel, destino, validada.df)
        self.assertEqual(txt.suffix.upper(), ".JUN")
        texto = txt.read_bytes().decode("cp1252")
        self.assertTrue(texto.startswith("01#APAC202606"), texto[:20])
        self.assertIn("14202606", texto)
        self.assertNotIn("202607", texto.splitlines()[1][:12])

    def test_sem_df_le_a_planilha_do_disco(self):
        txt = export.converter_excel_para_txt(self.excel, Path(self.tmp.name) / "saida.txt")
        self.assertEqual(txt.suffix.upper(), ".JUL")


if __name__ == "__main__":
    unittest.main()
