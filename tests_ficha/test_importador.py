"""Importação do Excel gigante (planilha fictícia com todos os defeitos que a base real costuma ter)."""
from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

import pandas as pd

from ficha.dados import abrir_banco
from ficha.servicos import auditoria, importador, pacientes
from tests_ficha.amostras import cns_provisorio, cpf_com_digitos


def _linha(cpf, nome, competencia="202601", **extra):
    base = {
        "Competencia": competencia, "Cpf_Paciente": cpf, "Nome_Paciente": nome, "Nome_Da_Mae": "MAE DE TESTE",
        "Data_Nascimento": "15031990", "Sexo": "F", "Raca": "03", "Cep": "26700000", "Rua": "RUA UM", "Logradouro": "081",
        "Numero_Endereco": "10", "Bairro": "CENTRO", "Codigo_Municipio": "330280", "Telefone": "24999990000",
    }
    base.update(extra)
    return base


class TestImportador(unittest.TestCase):
    def setUp(self):
        self.con = abrir_banco(":memory:")
        self.addCleanup(self.con.close)
        self.pasta = Path(tempfile.mkdtemp())
        self.addCleanup(lambda: __import__("shutil").rmtree(self.pasta, ignore_errors=True))
        self.cpf_a, self.cpf_b, self.cpf_c = (cpf_com_digitos(f"{n:09d}") for n in (111111112, 222222223, 333333334))

    def _excel(self, linhas):
        caminho = self.pasta / "historico.xlsx"
        pd.DataFrame(linhas).to_excel(caminho, index=False)
        return caminho

    def test_importa_pacientes_unicos(self):
        relatorio = importador.importar(self.con, self._excel([_linha(self.cpf_a, "ANA UM"), _linha(self.cpf_b, "BIA DOIS")]))
        self.assertEqual((relatorio.linhas, relatorio.pacientes_novos, relatorio.pacientes_atualizados), (2, 2, 0))
        achado = pacientes.por_cpf(self.con, self.cpf_a)
        self.assertEqual((achado["nome"], achado["nascimento"], achado["origem"]), ("ANA UM", "19900315", "importacao"))
        self.assertEqual(achado["cod_logradouro"], "081")

    def test_mesma_pessoa_varias_vezes_vale_a_mais_recente(self):
        relatorio = importador.importar(self.con, self._excel([
            _linha(self.cpf_a, "ANA ANTIGA", "202501", Bairro="BAIRRO VELHO"),
            _linha(self.cpf_a, "ANA RECENTE", "202606", Bairro="BAIRRO NOVO"),
            _linha(self.cpf_a, "ANA DO MEIO", "202603", Bairro="BAIRRO MEIO"),
        ]))
        self.assertEqual((relatorio.pacientes_novos, relatorio.repetidos_unidos), (1, 2))
        achado = pacientes.por_cpf(self.con, self.cpf_a)
        self.assertEqual((achado["nome"], achado["bairro"]), ("ANA RECENTE", "BAIRRO NOVO"))

    def test_sem_cpf_e_cpf_invalido_sao_pulados_e_contados(self):
        relatorio = importador.importar(self.con, self._excel([
            _linha(self.cpf_a, "ANA UM"), _linha("", "SEM CPF"), _linha("12345678900", "CPF RUIM"),
        ]))
        self.assertEqual((relatorio.pacientes_novos, relatorio.sem_cpf, relatorio.cpf_invalido), (1, 1, 1))
        self.assertEqual(relatorio.linhas_puladas, [3, 4], "números de linha do Excel (cabeçalho = 1)")
        self.assertEqual(pacientes.total(self.con), 1)

    def test_cpf_que_o_excel_comeu_o_zero_e_recuperado(self):
        cpf = cpf_com_digitos("012345678")
        importador.importar(self.con, self._excel([_linha(cpf.lstrip("0"), "ZERO COMIDO")]))
        self.assertEqual(pacientes.por_cpf(self.con, cpf)["nome"], "ZERO COMIDO")

    def test_dados_sujos_sao_limpos_e_contados(self):
        cns_ok = cns_provisorio("70000000000003")
        relatorio = importador.importar(self.con, self._excel([
            _linha(self.cpf_a, "CNS RUIM", Cns_Paciente="123456789012345", Cep="123", Data_Nascimento="31/02/1990"),
            _linha(self.cpf_b, "CNS BOM", Cns_Paciente=cns_ok),
            _linha(self.cpf_c, "SEM MAE", Nome_Da_Mae=""),
        ]))
        self.assertEqual((relatorio.cns_invalido_removido, relatorio.cep_invalido_removido, relatorio.data_invalida, relatorio.sem_mae),
                         (1, 1, 1, 1))
        ruim = pacientes.por_cpf(self.con, self.cpf_a)
        self.assertEqual((ruim["cns"], ruim["cep"], ruim["nascimento"]), ("", "", ""))
        self.assertEqual(pacientes.por_cpf(self.con, self.cpf_b)["cns"], cns_ok)

    def test_importar_de_novo_so_atualiza(self):
        caminho = self._excel([_linha(self.cpf_a, "ANA UM")])
        importador.importar(self.con, caminho)
        relatorio = importador.importar(self.con, caminho)
        self.assertEqual((relatorio.pacientes_novos, relatorio.pacientes_atualizados), (0, 1))
        self.assertEqual(pacientes.total(self.con), 1)

    def test_relatorio_so_tem_numeros_e_a_auditoria_nao_guarda_nome_nem_cpf(self):
        importador.importar(self.con, self._excel([_linha(self.cpf_a, "ANA SIGILOSA")]))
        relatorio = importador.importar(self.con, self._excel([_linha(self.cpf_a, "ANA SIGILOSA")])).como_dict()
        texto = str(relatorio) + " ".join(str(tuple(r)) for r in self.con.execute("SELECT * FROM auditoria"))
        self.assertNotIn("SIGILOSA", texto)
        self.assertNotIn(self.cpf_a, texto)
        self.assertEqual(auditoria.ultimos(self.con, 1, "importacao")[0]["acao"], "importar")

    def test_aceita_nomes_de_coluna_alternativos(self):
        caminho = self.pasta / "outro.xlsx"
        pd.DataFrame([{"CPF": self.cpf_a, "Nome": "ANA ALTERNATIVA", "Mae": "MAE", "Nascimento": "1990-03-15", "Sexo": "F"}]).to_excel(caminho, index=False)
        importador.importar(self.con, caminho)
        achado = pacientes.por_cpf(self.con, self.cpf_a)
        self.assertEqual((achado["nome"], achado["mae"], achado["nascimento"]), ("ANA ALTERNATIVA", "MAE", "19900315"))

    def test_volume_de_20_mil_linhas_em_tempo_razoavel(self):
        import time

        linhas = [_linha(cpf_com_digitos(f"{100000000 + i:09d}"), f"PESSOA FICTICIA {i}") for i in range(20_000)]
        inicio = time.time()
        relatorio = importador.importar(self.con, self._excel(linhas))
        self.assertEqual(relatorio.pacientes_novos, 20_000)
        self.assertLess(time.time() - inicio, 120)
        t0 = time.time()
        self.assertEqual(len(pacientes.buscar(self.con, "pessoa ficticia 19999")), 1)
        self.assertLess(time.time() - t0, 1.0, "a busca por nome precisa ser instantânea")
        self.assertLess(time.time() - t0, 1.0)


if __name__ == "__main__":
    unittest.main()
