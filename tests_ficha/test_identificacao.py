"""Identificação do paciente na ficha: raça sem o 99, só CPF no TXT e erro quando falta a raça."""
from __future__ import annotations

import unittest

from ficha.servicos import fichas
from ficha.ui.ponte import RACAS
from tests_ficha.amostras import cns_provisorio
from tests_ficha.base import COMPETENCIA, BaseFicha


class TestIdentificacao(BaseFicha):
    def _salvar(self, **paciente):
        return fichas.salvar(self.con, self.ana, self.entrada(self.paciente(**paciente)))

    def test_lista_de_raca_nao_oferece_99(self):
        self.assertEqual([codigo for codigo, _ in RACAS], ["01", "02", "03", "04", "05"])

    def test_linha_leva_so_o_cpf_quando_o_paciente_tem_os_dois(self):
        cns = cns_provisorio("70012345678901")
        r = self._salvar(cns=cns)
        self.assertEqual(r["ficha"]["estado"], "pronta")
        linha = self.con.execute("SELECT dados FROM ficha WHERE id = ?", (r["ficha"]["id"],)).fetchone()["dados"]
        self.assertIn('"Cpf_Paciente"', linha)
        self.assertNotIn("010095", [o["codigo"] for o in r["ocorrencias"]])
        self.assertNotIn(f'"Cns_Paciente": "{cns}"', linha)

    def test_sem_raca_a_ficha_fica_como_rascunho_com_erro(self):
        r = self._salvar(raca="")
        self.assertEqual(r["ficha"]["estado"], "rascunho")
        alvo = [o for o in r["ocorrencias"] if o["codigo"] == "010096"]
        self.assertEqual([(o["tipo"], o["bloqueia"]) for o in alvo], [("ERR", True)])

    def test_raca_99_tambem_fica_como_rascunho(self):
        self.assertEqual(self._salvar(raca="99")["ficha"]["estado"], "rascunho")

    def test_com_raca_informada_a_ficha_fica_pronta(self):
        r = self._salvar(raca="03")
        self.assertEqual((r["ficha"]["estado"], [o["codigo"] for o in r["ocorrencias"] if o["bloqueia"]]), ("pronta", []))


if __name__ == "__main__":
    unittest.main()
