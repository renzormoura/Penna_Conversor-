"""Importação dos profissionais de uma planilha do Conversor (aba base). Planilha 100% inventada."""
from __future__ import annotations

import shutil
import tempfile
import unittest
from pathlib import Path

import openpyxl

from ficha.dados import abrir_banco
from ficha.servicos import auditoria, importador_profissionais, profissionais
from tests_ficha.amostras import cns_provisorio, cpf_com_digitos

CABECALHO = ["Cnes_Executante", "Nome_Profissional", "Cbo", "Cns_Executante", "Equipe", "Equipe_Area", "Medico_Cns", "Medico_Cpf", "Medico_Nome"]


def linha(nome="DRA FICTICIA UM", cbo="225265", cns="", cnes="1234567", equipe="", area="", med_cns=None, med_cpf="", med_nome=None):
    return [cnes, nome, cbo, cns, equipe, area, cns if med_cns is None else med_cns, med_cpf, nome if med_nome is None else med_nome]


class TestImportadorProfissionais(unittest.TestCase):
    def setUp(self):
        self.con = abrir_banco(":memory:")
        self.addCleanup(self.con.close)
        self.pasta = Path(tempfile.mkdtemp())
        self.addCleanup(lambda: shutil.rmtree(self.pasta, ignore_errors=True))
        self.cns_a, self.cns_b = (cns_provisorio(f"7{n * 10:013d}") for n in (1, 2))
        self.cpf_a = cpf_com_digitos("111111112")

    def excel(self, linhas, aba="base", cabecalho=CABECALHO, nome="planilha.xlsx"):
        wb = openpyxl.Workbook()
        wb.active.title = "outra"
        wb.active.append(["X", "Y"])
        ws = wb.create_sheet(aba)
        ws.append(cabecalho)
        for l in linhas:
            ws.append(l)
        caminho = self.pasta / nome
        wb.save(caminho)
        return caminho

    def test_reconhece_a_planilha(self):
        self.assertTrue(importador_profissionais.tem_profissionais(self.excel([linha()])))
        self.assertFalse(importador_profissionais.tem_profissionais(self.excel([linha()], cabecalho=["A"] * 9, nome="b.xlsx")))

    def test_importa_e_une_as_linhas_repetidas(self):
        r = importador_profissionais.importar(self.con, self.excel([
            linha(cns=self.cns_a, equipe="0001234567", area="1234"), linha(cns=self.cns_a), linha(nome="DR FICTICIO DOIS", cbo="225125", cns=self.cns_b),
        ]))
        self.assertEqual((r.linhas, r.novos, r.repetidos_unidos), (3, 2, 1))
        lista = profissionais.listar(self.con)
        self.assertEqual([p["nome"] for p in lista], ["DR FICTICIO DOIS", "DRA FICTICIA UM"])
        um = lista[1]
        self.assertEqual((um["cbo"], um["cns"], um["cnes"], um["equipe"], um["area"], um["ativo"]), ("225265", self.cns_a, "1234567", "0001234567", "1234", 1))

    def test_cpf_so_vem_do_proprio_medico(self):
        importador_profissionais.importar(self.con, self.excel([linha(cns=self.cns_a, med_cpf=self.cpf_a)]))
        self.assertEqual(profissionais.listar(self.con)[0]["cpf"], self.cpf_a)

    def test_sem_cbo_ou_sem_nome_nao_entra(self):
        r = importador_profissionais.importar(self.con, self.excel([linha(cbo=""), linha(cbo="2252"), linha(nome="", cns=self.cns_a)]))
        self.assertEqual((r.novos, r.sem_cbo, r.sem_nome), (0, 2, 1))
        self.assertEqual(profissionais.listar(self.con, so_ativos=False), [])

    def test_cns_e_cpf_invalidos_sao_removidos_e_contados(self):
        r = importador_profissionais.importar(self.con, self.excel([linha(cns="123456789012345", med_cns="123456789012345", med_cpf="12345678900")]))
        self.assertEqual((r.novos, r.cns_invalido_removido), (1, 1))
        self.assertEqual(profissionais.listar(self.con)[0]["cns"], "")

    def test_medico_solicitante_diferente_e_contado_e_nao_entra(self):
        r = importador_profissionais.importar(self.con, self.excel([linha(cns=self.cns_a, med_cns=self.cns_b, med_nome="OUTRO MEDICO")]))
        self.assertEqual((r.novos, r.solicitantes_diferentes), (1, 1))
        self.assertEqual(len(profissionais.listar(self.con)), 1)

    def test_repetir_nao_duplica_e_nao_apaga_nem_reativa(self):
        caminho = self.excel([linha(cns=self.cns_a), linha(nome="SEM CNS", cbo="225125")])
        importador_profissionais.importar(self.con, caminho)
        primeiro = profissionais.listar(self.con)[0]
        profissionais.definir_ativo(self.con, primeiro["id"], False, "adm")
        con = self.con
        con.execute("UPDATE profissional SET equipe = 'MANUAL' WHERE id = ?", (primeiro["id"],))
        r = importador_profissionais.importar(self.con, caminho)
        self.assertEqual((r.novos, r.atualizados), (0, 2))
        todos = profissionais.listar(self.con, so_ativos=False)
        self.assertEqual(len(todos), 2)
        igual = next(p for p in todos if p["id"] == primeiro["id"])
        self.assertEqual((igual["ativo"], igual["equipe"]), (0, "MANUAL"))

    def test_previa_nao_grava(self):
        caminho = self.excel([linha(cns=self.cns_a)])
        previa = importador_profissionais.importar(self.con, caminho, so_previa=True)
        self.assertEqual((previa.previa, previa.novos), (True, 1))
        self.assertEqual(profissionais.listar(self.con, so_ativos=False), [])
        self.assertEqual(self.con.execute("SELECT COUNT(*) FROM auditoria WHERE acao = 'importar_profissionais'").fetchone()[0], 0)
        importador_profissionais.importar(self.con, caminho)
        self.assertEqual(importador_profissionais.importar(self.con, caminho, so_previa=True).atualizados, 1)

    def test_aba_com_outro_nome(self):
        r = importador_profissionais.importar(self.con, self.excel([linha(cns=self.cns_a)], aba="Janeiro"))
        self.assertEqual(r.novos, 1)

    def test_planilha_sem_as_colunas_da_erro_claro(self):
        with self.assertRaises(profissionais.ErroProfissional):
            importador_profissionais.importar(self.con, self.excel([linha()], cabecalho=["A"] * 9))

    def test_relatorio_da_auditoria_so_tem_numeros(self):
        importador_profissionais.importar(self.con, self.excel([linha(cns=self.cns_a)]))
        ultimo = auditoria.ultimos(self.con, 1, "importacao")[0]
        self.assertEqual(ultimo["acao"], "importar_profissionais")
        self.assertNotIn("FICTICIA", str(ultimo))


class TestImportadorProfissionaisPeloSite(unittest.TestCase):
    def test_previa_gravacao_e_permissao(self):
        from fastapi.testclient import TestClient

        from tests_ficha.test_web import CABECALHO as CAB, BaseWeb

        class _Caso(BaseWeb):
            def runTest(self):  # pragma: no cover
                pass

        caso = _Caso()
        caso.setUp()
        base = TestImportadorProfissionais("test_reconhece_a_planilha")
        base.setUp()
        try:
            caso.entrar("adm")
            caminho = base.excel([linha(cns=base.cns_a)])
            enviado = caso.http.post("/api/enviar", files={"arquivo": ("p.xlsx", caminho.read_bytes())}, headers=CAB).json()
            previa = caso.chamar("importar_profissionais", enviado["codigo"], True)
            self.assertTrue(previa["ok"], previa)
            self.assertEqual((previa["relatorio"]["previa"], previa["relatorio"]["novos"]), (True, 1))
            self.assertEqual(caso.chamar("profissionais", True)["profissionais"], [])
            self.assertEqual(caso.chamar("importar_profissionais", enviado["codigo"], False)["relatorio"]["novos"], 1)
            self.assertEqual(len(caso.chamar("profissionais", True)["profissionais"]), 1)
            digitadora = TestClient(caso.app)
            caso.entrar("ana", cliente=digitadora)
            self.assertFalse(caso.chamar("importar_profissionais", enviado["codigo"], True, cliente=digitadora)["ok"])
            digitadora.close()
            outro = base.pasta / "sem.xlsx"
            wb = openpyxl.Workbook()
            wb.active.append(["A", "B"])
            wb.save(outro)
            env2 = caso.http.post("/api/enviar", files={"arquivo": ("sem.xlsx", outro.read_bytes())}, headers=CAB).json()
            erro = caso.chamar("importar_profissionais", env2["codigo"], True)
            self.assertFalse(erro["ok"])
            self.assertIn("colunas", erro["erro"])
        finally:
            base.doCleanups()
            caso.doCleanups()


if __name__ == "__main__":
    unittest.main()
