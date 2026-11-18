"""Importação da aba "BANCO DE DADOS" (cadastro antigo da Secretaria). Planilha 100% inventada, no mesmo formato da real."""
from __future__ import annotations

import shutil
import tempfile
import unittest
from pathlib import Path

import openpyxl

from ficha.dados import abrir_banco
from ficha.servicos import auditoria, importador_banco, pacientes
from tests_ficha.amostras import cns_provisorio, cpf_com_digitos

CABECALHO = ["CNS", "NOME DO PACIENTE", "NOME DA MÃE", "DIA", "MÊS ", "ANO", "SEXO", "COR", "PRONTUÁRIO", "CPF", "LOGRADOURO",
             "ENDEREÇO", "NUMERO", "BAIRRO", "CIDADE", "CEP", "TELEFONE "]


def linha(cns="", nome="PESSOA UM", mae="MAE UM", dia=15, mes=3, ano=1990, sexo="F", cor="03", pront="100", cpf="", cod="081",
          rua="RUA UM", numero="00205", bairro="CENTRO", cidade="MENDES ", cep="26700000", fone="24 99999 0000"):
    return [cns, nome, mae, dia, mes, ano, sexo, cor, pront, cpf, cod, rua, numero, bairro, cidade, cep, fone]


class TestImportadorBanco(unittest.TestCase):
    def setUp(self):
        self.con = abrir_banco(":memory:")
        self.addCleanup(self.con.close)
        self.pasta = Path(tempfile.mkdtemp())
        self.addCleanup(lambda: shutil.rmtree(self.pasta, ignore_errors=True))
        self.cpf_a, self.cpf_b = (cpf_com_digitos(f"{n:09d}") for n in (111111112, 222222223))
        self.cns_a, self.cns_b, self.cns_c = (cns_provisorio(f"7{n:013d}") for n in (1, 2, 3))

    def excel(self, linhas, municipios=True, nome="cadastro.xlsx"):
        wb = openpyxl.Workbook()
        ws = wb.active
        ws.title = "BANCO DE DADOS"
        ws.append(CABECALHO)
        for l in linhas:
            ws.append(l)
        if municipios:
            m = wb.create_sheet("CEP IBGE CIDADE")
            m.append(["CEP REFENCIA", "CIDADE REFENCIA", "CEP", "CODIGO", "CIDADE", None, "MUNICIPIO", "Código"])
            m.append([None] * 6 + ["Mendes", "330285"])
            m.append([None] * 6 + ["Bom Jesus", "290000"])
            m.append([None] * 6 + ["Bom Jesus", "330000"])
        caminho = self.pasta / nome
        wb.save(caminho)
        return caminho

    def test_reconhece_a_aba(self):
        self.assertTrue(importador_banco.eh_banco_de_dados(self.excel([linha()])))
        outro = self.pasta / "outro.xlsx"
        wb = openpyxl.Workbook()
        wb.active.append(["Cpf_Paciente", "Nome_Paciente"])
        wb.save(outro)
        self.assertFalse(importador_banco.eh_banco_de_dados(outro))

    def test_converte_os_campos(self):
        r = importador_banco.importar(self.con, self.excel([linha(cns=self.cns_a, cpf=_com_pontos(self.cpf_a))]))
        self.assertEqual((r.linhas, r.pacientes_novos, r.com_cpf), (1, 1, 1))
        p = pacientes.por_cpf(self.con, self.cpf_a)
        self.assertEqual((p["nome"], p["mae"], p["nascimento"], p["sexo"], p["raca"], p["cns"]), ("PESSOA UM", "MAE UM", "19900315", "F", "03", self.cns_a))
        self.assertEqual((p["cod_logradouro"], p["logradouro"], p["numero"], p["bairro"], p["cep"], p["telefone"]),
                         ("081", "RUA UM", "205", "CENTRO", "26700000", "24999990000"))
        self.assertEqual((p["municipio_nome"], p["municipio_ibge"], p["prontuario"], p["origem"]), ("MENDES", "330285", "100", "importacao"))

    def test_municipio_repetido_em_estados_vale_o_do_rio(self):
        importador_banco.importar(self.con, self.excel([linha(cns=self.cns_a, cidade="Bom Jesus - RJ")]))
        self.assertEqual(pacientes.por_cns(self.con, self.cns_a)["municipio_ibge"], "330000")

    def test_sem_cpf_entra_pelo_cns(self):
        r = importador_banco.importar(self.con, self.excel([linha(cns=self.cns_a), linha(cns=self.cns_b, nome="PESSOA DOIS")]))
        self.assertEqual((r.pacientes_novos, r.sem_cpf, r.com_cpf, r.sem_cpf_nem_cns), (2, 2, 0, 0))
        self.assertEqual(pacientes.total(self.con), 2)
        self.assertIsNone(self.con.execute("SELECT cpf FROM paciente WHERE cns = ?", (self.cns_a,)).fetchone()["cpf"])

    def test_varios_sem_cpf_nao_batem_na_regra_de_cpf_unico(self):
        importador_banco.importar(self.con, self.excel([linha(cns=self.cns_a), linha(cns=self.cns_b, nome="OUTRA"), linha(cns=self.cns_c, nome="TERCEIRA")]))
        self.assertEqual(pacientes.total(self.con), 3)

    def test_cpf_invalido_entra_sem_cpf(self):
        r = importador_banco.importar(self.con, self.excel([linha(cns=self.cns_a, cpf="123.456.789-00")]))
        self.assertEqual((r.cpf_invalido, r.pacientes_novos, r.sem_cpf), (1, 1, 1))

    def test_texto_no_lugar_do_cpf_nao_derruba(self):
        r = importador_banco.importar(self.con, self.excel([linha(cns=self.cns_a, cpf="SEM DOCUMENTO")]))
        self.assertEqual(r.pacientes_novos, 1)

    def test_mesma_pessoa_com_e_sem_cpf_vira_uma_so(self):
        r = importador_banco.importar(self.con, self.excel([
            linha(cns=self.cns_a, cpf="", bairro="BAIRRO VELHO", fone=""),
            linha(cns=self.cns_a, cpf=self.cpf_a, bairro="BAIRRO NOVO"),
        ]))
        self.assertEqual((r.pacientes_novos, r.repetidos_unidos), (1, 1))
        p = pacientes.por_cpf(self.con, self.cpf_a)
        self.assertEqual((p["bairro"], p["cns"]), ("BAIRRO NOVO", self.cns_a))

    def test_linha_de_baixo_vale_mas_nao_apaga_o_que_o_de_cima_tinha(self):
        importador_banco.importar(self.con, self.excel([
            linha(cns=self.cns_a, cpf=self.cpf_a, fone="24 98888 1111", bairro="ANTIGO"),
            linha(cns=self.cns_a, cpf=self.cpf_a, fone="", bairro="ATUAL"),
        ]))
        p = pacientes.por_cpf(self.con, self.cpf_a)
        self.assertEqual((p["telefone"], p["bairro"]), ("24988881111", "ATUAL"))

    def test_importar_de_novo_nao_duplica_nem_com_cpf_nem_sem(self):
        caminho = self.excel([linha(cns=self.cns_a, cpf=self.cpf_a), linha(cns=self.cns_b, nome="SEM CPF"),
                              linha(nome="SO NOME", mae="MAE X", cns="")])
        importador_banco.importar(self.con, caminho)
        r = importador_banco.importar(self.con, caminho)
        self.assertEqual((r.pacientes_novos, r.pacientes_atualizados), (0, 3))
        self.assertEqual(pacientes.total(self.con), 3)

    def test_quem_estava_so_com_cns_ganha_o_cpf_sem_duplicar(self):
        importador_banco.importar(self.con, self.excel([linha(cns=self.cns_a)]))
        r = importador_banco.importar(self.con, self.excel([linha(cns=self.cns_a, cpf=self.cpf_a)], nome="b.xlsx"))
        self.assertEqual((r.pacientes_novos, r.pacientes_atualizados), (0, 1))
        self.assertEqual(pacientes.total(self.con), 1)
        self.assertEqual(pacientes.por_cpf(self.con, self.cpf_a)["cns"], self.cns_a)

    def test_nao_apaga_o_que_ja_estava_no_cadastro(self):
        pacientes.salvar(self.con, {"cpf": self.cpf_a, "nome": "PESSOA UM", "mae": "MAE UM", "nascimento": "19900315", "sexo": "F",
                                    "email": "ana@exemplo.invalid"}, "adm")
        importador_banco.importar(self.con, self.excel([linha(cns=self.cns_a, cpf=self.cpf_a)]))
        self.assertEqual(pacientes.por_cpf(self.con, self.cpf_a)["email"], "ana@exemplo.invalid")

    def test_sem_cpf_e_sem_cns_junta_so_se_nome_mae_e_nascimento_forem_iguais(self):
        r = importador_banco.importar(self.con, self.excel([
            linha(nome="IGUAL", mae="MAE", cns=""), linha(nome="IGUAL", mae="MAE", cns=""), linha(nome="IGUAL", mae="OUTRA MAE", cns=""),
        ]))
        self.assertEqual((r.pacientes_novos, r.repetidos_unidos, r.sem_cpf_nem_cns), (2, 1, 3))
        self.assertEqual(r.linhas_atencao, [2, 3, 4])

    def test_dados_sujos(self):
        r = importador_banco.importar(self.con, self.excel([
            linha(cns="123456789012345", cpf=self.cpf_a, dia=31, mes=2, cep="12", sexo="x", cor="", mae=""),
            linha(cns=f"\t{self.cns_b}\n", nome="COM TAB", cpf=self.cpf_b, ano=" 1991 "),
        ]))
        self.assertEqual((r.cns_invalido_removido, r.data_invalida, r.cep_invalido_removido, r.sem_mae), (1, 1, 1, 1))
        a = pacientes.por_cpf(self.con, self.cpf_a)
        self.assertEqual((a["cns"], a["nascimento"], a["cep"], a["sexo"], a["raca"]), ("", "", "", "", ""))
        b = pacientes.por_cpf(self.con, self.cpf_b)
        self.assertEqual((b["cns"], b["nascimento"]), (self.cns_b, "19910315"))

    def test_cep_de_7_digitos_e_numeros_do_excel(self):
        importador_banco.importar(self.con, self.excel([linha(cns=self.cns_a, cep=2670000, numero=0, cor=2)]))
        p = pacientes.por_cns(self.con, self.cns_a)
        self.assertEqual((p["cep"], p["numero"], p["raca"]), ("02670000", "S/N", "02"))

    def test_previa_nao_grava_e_bate_com_a_importacao(self):
        caminho = self.excel([linha(cns=self.cns_a, cpf=self.cpf_a), linha(cns=self.cns_b, nome="SEM CPF")])
        previa = importador_banco.importar(self.con, caminho, so_previa=True)
        self.assertTrue(previa.previa)
        self.assertEqual((previa.pacientes_novos, previa.pacientes_atualizados), (2, 0))
        self.assertEqual(pacientes.total(self.con), 0)
        self.assertEqual(self.con.execute("SELECT COUNT(*) FROM auditoria WHERE acao = 'importar_banco'").fetchone()[0], 0)
        real = importador_banco.importar(self.con, caminho)
        self.assertEqual((real.pacientes_novos, pacientes.total(self.con)), (2, 2))
        de_novo = importador_banco.importar(self.con, caminho, so_previa=True)
        self.assertEqual((de_novo.pacientes_novos, de_novo.pacientes_atualizados), (0, 2))

    def test_relatorio_e_auditoria_so_tem_numeros(self):
        importador_banco.importar(self.con, self.excel([linha(cns=self.cns_a, cpf=self.cpf_a, nome="NOME SIGILOSO")]))
        texto = " ".join(str(tuple(r)) for r in self.con.execute("SELECT * FROM auditoria"))
        self.assertNotIn("SIGILOSO", texto)
        self.assertNotIn(self.cpf_a, texto)
        self.assertEqual(auditoria.ultimos(self.con, 1, "importacao")[0]["acao"], "importar_banco")

    def test_sem_a_aba_de_municipios_importa_sem_ibge(self):
        r = importador_banco.importar(self.con, self.excel([linha(cns=self.cns_a)], municipios=False))
        self.assertEqual((r.pacientes_novos, r.sem_municipio_ibge), (1, 1))

    def test_volume_de_9_mil_linhas(self):
        import time

        linhas = [linha(cns=cns_provisorio(f"7{i * 10:013d}"), nome=f"PESSOA {i}", cpf=cpf_com_digitos(f"{100000000 + i:09d}") if i % 6 else "")
                  for i in range(1, 9001)]
        inicio = time.time()
        r = importador_banco.importar(self.con, self.excel(linhas))
        self.assertEqual(r.pacientes_novos, 9000)
        self.assertLess(time.time() - inicio, 120)


class TestImportadorBancoPeloSite(unittest.TestCase):
    """O mesmo caminho da tela: envia a planilha, vê a prévia e grava (só o administrador)."""

    def test_previa_e_gravacao_pela_ponte(self):
        from fastapi.testclient import TestClient

        from tests_ficha.test_web import CABECALHO, BaseWeb

        class _Caso(BaseWeb):
            def runTest(self):  # pragma: no cover - só para instanciar a base
                pass

        caso = _Caso()
        caso.setUp()
        try:
            caso.entrar("adm")
            base = TestImportadorBanco("test_reconhece_a_aba")
            base.setUp()
            caminho = base.excel([linha(cns=base.cns_a, cpf=base.cpf_a), linha(cns=base.cns_b, nome="SEM CPF")])
            enviado = caso.http.post("/api/enviar", files={"arquivo": ("cad.xlsx", caminho.read_bytes())}, headers=CABECALHO).json()
            previa = caso.chamar("importar_excel", enviado["codigo"], True)
            self.assertTrue(previa["ok"], previa)
            self.assertEqual((previa["relatorio"]["previa"], previa["relatorio"]["pacientes_novos"]), (True, 2))
            with caso.provedor.conexao() as con:
                self.assertEqual(pacientes.total(con), 0)
            gravou = caso.chamar("importar_excel", enviado["codigo"], False)
            self.assertEqual((gravou["relatorio"]["previa"], gravou["relatorio"]["pacientes_novos"]), (False, 2))
            with caso.provedor.conexao() as con:
                self.assertEqual(pacientes.total(con), 2)
            digitadora = TestClient(caso.app)
            caso.entrar("ana", cliente=digitadora)
            recusa = caso.chamar("importar_excel", enviado["codigo"], True, cliente=digitadora)
            self.assertFalse(recusa["ok"])
            digitadora.close()
            base.doCleanups()
        finally:
            caso.doCleanups()


def _com_pontos(cpf: str) -> str:
    return f"{cpf[:3]}.{cpf[3:6]}.{cpf[6:9]}-{cpf[9:]}"


if __name__ == "__main__":
    unittest.main()
