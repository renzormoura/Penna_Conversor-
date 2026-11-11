"""CIDs aceitos por procedimento (SIGTAP local)."""
from __future__ import annotations

import unittest

from ficha.servicos import catalogo, cids


class TestCids(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        try:
            catalogo.carregar("202606")
        except catalogo.CatalogoIndisponivel:
            raise unittest.SkipTest("SIGTAP local ausente")
        if not cids.do_procedimento("0905010035", "202606"):
            raise unittest.SkipTest("tabela de CIDs por procedimento ausente")

    def test_oci_de_oftalmologia_aceita_cids_de_olho_com_nome(self):
        lista = cids.do_procedimento("0905010035", "202606")
        codigos = {c["codigo"] for c in lista}
        self.assertIn("H00", codigos)
        self.assertTrue(all(c["nome"] for c in lista), "todo CID da lista tem nome")
        self.assertEqual([c["codigo"] for c in lista], sorted(codigos))

    def test_cada_procedimento_tem_a_sua_lista(self):
        a = {c["codigo"] for c in cids.do_procedimento("0905010035", "202606")}
        b = {c["codigo"] for c in cids.do_procedimento("0905010027", "202606")}
        self.assertTrue(a and b and a != b)

    def test_aceita_o_codigo_com_pontuacao_e_procedimento_sem_lista_vem_vazio(self):
        self.assertEqual(cids.do_procedimento("09.05.01.003-5", "202606"), cids.do_procedimento("0905010035", "202606"))
        self.assertEqual(cids.do_procedimento("0000000000", "202606"), [])

    def test_competencia_futura_usa_a_mais_nova_que_existe(self):
        self.assertTrue(cids.do_procedimento("0905010035", "209901"))


if __name__ == "__main__":
    unittest.main()
