"""Catálogo de OCIs (SIGTAP local)."""
from __future__ import annotations

import unittest

from ficha.servicos import catalogo


class TestCatalogo(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        try:
            cls.catalogo = catalogo.carregar("202606")
        except catalogo.CatalogoIndisponivel:
            raise unittest.SkipTest("SIGTAP local ausente")

    def test_acha_as_ocis(self):
        ocis = self.catalogo.ocis()
        self.assertGreaterEqual(len(ocis), 30)
        self.assertTrue(all(p.oci and p.principal for p in ocis))

    def test_pacote_da_oci_de_oftalmologia(self):
        pacote = self.catalogo.pacote("0905010035")
        self.assertIn("OFTALMOLOGIA", pacote["principal"]["nome"])
        codigos = {s["codigo"] for s in pacote["secundarios"]}
        self.assertIn("0301010072", codigos)       # consulta
        self.assertIn("0211060020", codigos)       # biomicroscopia
        self.assertTrue(all(s["marcado"] and s["quantidade"] == 1 for s in pacote["secundarios"]))

    def test_busca_por_nome_e_por_codigo(self):
        self.assertTrue(any("ESTRABISMO" in p.nome for p in self.catalogo.buscar("estrabismo")))
        self.assertEqual(self.catalogo.buscar("0905010035")[0].codigo, "0905010035")
        self.assertEqual(self.catalogo.obter("090501003").codigo, "0905010035", "aceita o código sem o dígito")

    def test_procedimento_inexistente(self):
        with self.assertRaises(KeyError):
            self.catalogo.pacote("0000000000")


if __name__ == "__main__":
    unittest.main()
