"""Programa de pagamento: a série do número quando o SIGTAP não decide (7 ou 9, 6 ou 9, 2 ou 9) e as exigências da série 9."""
from __future__ import annotations

import unittest

from ficha.servicos import estoque, fichas, programas
from ficha.ui.ponte import Ponte
from tests_ficha.base import COMPETENCIA, BaseFicha

IMAGEM = "0205010032"            # atributos 053 e 065: série 7 ou 9
CIRURGIA = "0401020088"          # atributo 052: série 6 ou 9


class TestOpcoes(unittest.TestCase):
    def test_cada_grupo_tem_as_suas_duas_series(self):
        self.assertEqual([o["serie"] for o in programas.opcoes(IMAGEM)], ["7", "9"])
        self.assertEqual([o["serie"] for o in programas.opcoes(CIRURGIA)], ["6", "9"])
        self.assertEqual(programas.opcoes("0905010035"), [])          # OCI: o programa decide
        self.assertEqual(programas.opcoes("0304020036"), [])          # comum
        self.assertEqual(programas.opcoes(""), [])

    def test_serie_9_exige_fonte_e_cpf(self):
        com_cpf = {"cpf": "11144477735", "raca": "01"}
        self.assertEqual(programas.problemas_da_serie("7", "", {"cpf": ""}), [])
        self.assertEqual(programas.problemas_da_serie("9", "01", com_cpf), [])
        self.assertIn("fonte orçamentária", programas.problemas_da_serie("9", "", com_cpf)[0])
        self.assertIn("CPF", programas.problemas_da_serie("9", "01", {"cpf": "", "raca": "01"})[0])
        self.assertEqual(programas.problemas_da_serie("9", "01", {"cpf": "", "raca": "05"}), [])      # indígena pode usar o CNS


class TestSalvarComPrograma(BaseFicha):
    def setUp(self):
        super().setUp()
        self.importar_numeros("9", 1, 5, titulo="APAC Créditos")
        self.importar_numeros("6", 1, 5, titulo="APAC Eletiva")

    def salvar(self, procedimento=IMAGEM, **mudancas):
        return fichas.salvar(self.con, self.ana, self.entrada(self.paciente(), procedimento=procedimento, secundarios=[], **mudancas))

    def test_sem_escolher_o_programa_a_ficha_fica_rascunho(self):
        r = self.salvar()
        self.assertEqual((r["ficha"]["estado"], r["ficha"]["numero_apac"]), ("rascunho", ""))
        self.assertIn("Escolha o programa de pagamento", r["aviso_numeracao"])

    def test_serie_7_usa_o_estoque_de_oci_e_serie_9_o_de_creditos(self):
        a = self.salvar(serie="7")["ficha"]
        self.assertEqual((a["estado"], a["numero_apac"]), ("pronta", self.num(1)))
        b = self.salvar(serie="9", fonte_orcamentaria="02")["ficha"]
        self.assertEqual((b["estado"], b["numero_apac"]), ("pronta", self.numero("9", 1)))

    def test_serie_9_sem_fonte_fica_rascunho(self):
        r = self.salvar(serie="9")
        self.assertEqual(r["ficha"]["estado"], "rascunho")
        self.assertIn("fonte orçamentária", r["aviso_numeracao"])

    def test_serie_que_nao_vale_para_o_procedimento_e_recusada(self):
        with self.assertRaises(fichas.ErroFicha):
            self.salvar(serie="6")

    def test_cirurgia_ambulatorial_serie_6(self):
        r = self.salvar(procedimento=CIRURGIA, serie="6")["ficha"]
        self.assertIn(r["estado"], ("pronta", "rascunho"))
        if r["estado"] == "pronta":
            self.assertEqual(r["numero_apac"], self.numero("6", 1))

    def test_a_fonte_vai_para_o_txt_so_na_serie_9(self):
        r = self.salvar(serie="9", fonte_orcamentaria="03")["ficha"]
        linha = fichas.obter(self.con, self.ana, r["id"])["linha"]
        self.assertEqual(linha["Fonte_Orcamentaria"], "03")
        r = self.salvar(serie="7", fonte_orcamentaria="03")["ficha"]
        self.assertNotIn("Fonte_Orcamentaria", fichas.obter(self.con, self.ana, r["id"])["linha"])

    def test_mudar_o_programa_troca_o_numero_e_devolve_o_antigo(self):
        a = self.salvar(serie="7")["ficha"]
        paciente_id = a["paciente_id"]
        b = fichas.salvar(self.con, self.ana, self.entrada(paciente_id, procedimento=IMAGEM, secundarios=[], serie="9", fonte_orcamentaria="01"),
                          ficha_id=a["id"])["ficha"]
        self.assertEqual(b["numero_apac"], self.numero("9", 1))
        self.assertEqual(estoque.estado_do_numero(self.con, a["numero_apac"]), "livre")

    def test_mudar_o_mes_da_ficha_troca_o_numero(self):
        self.importar_numeros("7", 700, 705, mes="202607")
        a = fichas.salvar(self.con, self.ana, self.entrada(self.paciente()))["ficha"]
        self.assertEqual(a["numero_apac"], self.num(1))
        b = fichas.salvar(self.con, self.ana, self.entrada(a["paciente_id"], competencia="202607", data="20260710"), ficha_id=a["id"])["ficha"]
        self.assertEqual(b["numero_apac"], self.numero("7", 700, "202607"))
        self.assertEqual(estoque.estado_do_numero(self.con, a["numero_apac"]), "livre")

    def test_a_conferencia_ao_vivo_avisa_o_que_falta(self):
        entrada = self.entrada(self.paciente(), procedimento=IMAGEM, secundarios=[], serie="9")
        r = fichas.conferir_entrada(self.con, self.ana, entrada)
        self.assertTrue(any("fonte orçamentária" in a for a in r["avisos_numeracao"]))


class TestPacotePelaPonte(BaseFicha):
    def test_pacote_traz_as_opcoes_so_quando_ha_escolha(self):
        ponte = Ponte(banco=self.con, dialogo=lambda *a: None)
        ponte._usuario = self.ana
        com = ponte.pacote(IMAGEM)["pacote"]
        self.assertEqual([o["serie"] for o in com["programas"]], ["7", "9"])
        self.assertEqual(len(com["fontes"]), 4)
        sem = ponte.pacote("0905010035")["pacote"]
        self.assertEqual((sem["programas"], sem["fontes"]), ([], []))


if __name__ == "__main__":
    unittest.main()
