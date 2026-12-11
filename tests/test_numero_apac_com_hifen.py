"""O número da APAC copiado da lista oficial vem com hífen antes do dígito verificador (dado inventado)."""
import unittest

from penna.layout.derived import apac_number


class NumeroApacComHifenTest(unittest.TestCase):
    def test_hifen_sai_e_ficam_13_digitos(self):
        self.assertEqual(apac_number({"Numero_Apac": "332670000003-3"}), "3326700000033")

    def test_numero_sem_hifen_nao_muda(self):
        self.assertEqual(apac_number({"Numero_Apac": "3326700000033"}), "3326700000033")

    def test_vazio_vira_zeros(self):
        self.assertEqual(apac_number({"Numero_Apac": ""}), "0" * 13)
        self.assertEqual(apac_number({}), "0" * 13)


if __name__ == "__main__":
    unittest.main()
