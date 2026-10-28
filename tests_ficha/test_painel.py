"""Números da tela inicial."""
from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

from ficha.servicos import exportacao, fichas, painel, pacientes, usuarios
from tests_ficha.base import COMPETENCIA, BaseFicha


class TestMeses(unittest.TestCase):
    def test_mes_anterior_e_rotulo(self):
        self.assertEqual(painel.mes_anterior("202601"), "202512")
        self.assertEqual(painel.mes_anterior("202606", 3), "202603")
        self.assertEqual(painel.rotulo_do_mes("202606"), "jun/26")


class TestPainel(BaseFicha):
    def _fichas(self, quantidade, usuario=None, competencia=COMPETENCIA):
        for i in range(quantidade):
            fichas.salvar(self.con, usuario or self.ana, self.entrada(self.paciente(nome=f"PESSOA PAINEL {competencia} {i}"), competencia=competencia, segundos=60 + i))

    def test_totais_estados_e_tempo_medio(self):
        self._fichas(3)
        p = painel.montar(self.con, self.ana, COMPETENCIA)
        self.assertEqual((p["total"], p["contagem"]["pronta"], p["media_segundos"]), (3, 3, 61))
        self.assertEqual({e["estado"]: e["valor"] for e in p["estados"]}["pronta"], 3)
        self.assertEqual((p["numeros_restantes"], p["numeros_total"]), (47, 50))

    def test_comparacao_com_o_mes_anterior_e_serie_de_seis_meses(self):
        self._fichas(2, competencia="202605")
        self._fichas(3)
        p = painel.montar(self.con, self.ana, COMPETENCIA)
        self.assertEqual((p["total"], p["anterior"]), (3, 2))
        self.assertEqual([s["rotulo"] for s in p["serie"]], ["jan/26", "fev/26", "mar/26", "abr/26", "mai/26", "jun/26"])
        self.assertEqual([s["total"] for s in p["serie"]], [0, 0, 0, 0, 2, 3])

    def test_procedimentos_mais_realizados_com_nome(self):
        self._fichas(2)
        p = painel.montar(self.con, self.ana, COMPETENCIA, {"0905010035": "OCI AVALIACAO INICIAL EM OFTALMOLOGIA"})
        self.assertEqual(p["procedimentos"], [{"codigo": "0905010035", "nome": "OCI AVALIACAO INICIAL EM OFTALMOLOGIA", "total": 2}])

    def test_digitador_so_conta_o_proprio_setor(self):
        self._fichas(2)
        self._fichas(1, usuario=self.samu)
        self.assertEqual(painel.montar(self.con, self.ana, COMPETENCIA)["total"], 2)
        self.assertEqual(painel.montar(self.con, self.analista, COMPETENCIA)["total"], 3)

    def test_atividade_recente_em_linguagem_simples(self):
        self._fichas(1)
        exportacao.gerar(self.con, self.ana, "FATURAMENTO", COMPETENCIA, Path(tempfile.mkdtemp()), fichas_pdf=False)
        atividade = painel.montar(self.con, self.analista, COMPETENCIA)["atividade"]
        textos = [(a["quem"], a["texto"]) for a in atividade]
        self.assertIn(("Ana", "gerou os arquivos"), textos)
        self.assertIn(("Ana", "criou uma ficha"), textos)
        self.assertNotIn("entrou no sistema", [t for _, t in textos])
        self.assertRegex(atividade[0]["quando"], r"^\d\d/\d\d \d\d:\d\d$")

    def test_digitador_so_ve_a_propria_atividade(self):
        self._fichas(1)
        self._fichas(1, usuario=self.samu)
        quem = {a["quem"] for a in painel.montar(self.con, self.ana, COMPETENCIA)["atividade"]}
        self.assertEqual(quem, {"Ana"})

    def test_lista_para_fazer_so_para_o_administrador(self):
        self.assertEqual(painel.montar(self.con, self.ana, COMPETENCIA)["para_fazer"], [])
        itens = {i["id"]: i["feito"] for i in painel.montar(self.con, self.adm, COMPETENCIA)["para_fazer"]}
        self.assertEqual(itens, {"dv": True, "faixa": True, "profissionais": True, "pacientes": False, "usuarios": True})
        pacientes.salvar(self.con, __import__("tests_ficha.amostras", fromlist=["x"]).paciente_ficticio(), "adm")
        self.assertTrue({i["id"]: i["feito"] for i in painel.montar(self.con, self.adm, COMPETENCIA)["para_fazer"]}["pacientes"])

    def test_sem_nada_nao_quebra(self):
        p = painel.montar(self.con, self.analista, "202701")
        self.assertEqual((p["total"], p["anterior"], p["media_segundos"], p["procedimentos"]), (0, 0, 0, []))


if __name__ == "__main__":
    unittest.main()
