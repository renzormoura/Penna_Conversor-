"""Catálogo de OCIs (SIGTAP local) e numeração de APAC (faixas, reserva, dígito verificador)."""
from __future__ import annotations

import tempfile
import threading
import unittest
from pathlib import Path

from ficha.dados import abrir_banco
from ficha.servicos import catalogo, numeracao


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


def _numeros_validos(algoritmo: str, quantidade: int = 8) -> list:
    return [numeracao.numero_completo("33", "26", "7", seq, algoritmo) for seq in range(100, 100 + quantidade)]


class TestDigitoVerificador(unittest.TestCase):
    def test_calibrar_acha_a_formula_que_gerou_os_numeros(self):
        for nome in ("2a9-direita/11-resto(>9=0)", "1a10-esquerda/resto(10=0)"):
            encontradas = numeracao.calibrar(_numeros_validos(nome))
            self.assertIn(nome, encontradas)

    def test_formula_confirmada_com_numeros_reais_e_o_inteiro_modulo_11(self):
        """721 numerações reais da Secretaria bateram com esta fórmula; aqui só números inventados."""
        base = "332670058192"
        self.assertEqual(numeracao.numero_completo("33", "26", "7", 58192, numeracao.ALGORITMO_CONFIRMADO), base + str((int(base) % 11) % 10))
        numeros = _numeros_validos(numeracao.ALGORITMO_CONFIRMADO, 30)
        self.assertEqual(numeracao.calibrar(numeros), [numeracao.ALGORITMO_CONFIRMADO])

    def test_calibrar_recusa_poucos_exemplos(self):
        with self.assertRaises(numeracao.ErroNumeracao):
            numeracao.calibrar(_numeros_validos("2a9-direita/11-resto(>9=0)", 3))

    def test_calibrar_sem_formula_que_bata(self):
        numeros = _numeros_validos("2a9-direita/11-resto(>9=0)")
        numeros[0] = numeros[0][:12] + str((int(numeros[0][12]) + 3) % 10)
        numeros[1] = numeros[1][:12] + str((int(numeros[1][12]) + 5) % 10)
        self.assertNotIn("2a9-direita/11-resto(>9=0)", numeracao.calibrar(numeros))

    def test_numero_valido(self):
        nome = "2a9-direita/11-resto(>9=0)"
        numero = numeracao.numero_completo("33", "26", "7", 1, nome)
        self.assertTrue(numeracao.numero_valido(numero, nome))
        errado = numero[:12] + str((int(numero[12]) + 1) % 10)
        self.assertFalse(numeracao.numero_valido(errado, nome))
        self.assertFalse(numeracao.numero_valido("123", nome))


class BaseNumeracao(unittest.TestCase):
    ALGORITMO = "2a9-direita/11-resto(>9=0)"

    def setUp(self):
        self.con = abrir_banco(":memory:")
        numeracao.definir_algoritmo(self.con, self.ALGORITMO, "adm")

    def num(self, sequencia: int) -> str:
        """Número de 13 dígitos (com o dígito verificador certo), como o estado entrega."""
        return numeracao.numero_completo("33", "26", "7", sequencia, self.ALGORITMO)

    def faixa(self, setor="FATURAMENTO", primeiro=1, ultimo=5, mes="202610"):
        return numeracao.cadastrar_faixa(self.con, setor, mes, self.num(primeiro), self.num(ultimo), "adm")


class TestFaixas(BaseNumeracao):
    def test_cadastra_faixa_com_13_ou_12_digitos(self):
        f = numeracao.cadastrar_faixa(self.con, "FATURAMENTO", "202610", self.num(1)[:12], self.num(10)[:12], "adm")
        self.assertEqual((f.uf, f.ano, f.quinto, f.inicio, f.fim, f.total), ("33", "26", "7", 1, 10, 10))
        g = numeracao.cadastrar_faixa(self.con, "SAMU", "202610", self.num(11), self.num(20), "adm")
        self.assertEqual((g.inicio, g.fim), (11, 20), "o dígito verificador do número entregue é ignorado")

    def test_recusa_faixa_invertida_mista_ou_sobreposta(self):
        with self.assertRaises(numeracao.ErroNumeracao):
            self.faixa(primeiro=9, ultimo=1)
        with self.assertRaises(numeracao.ErroNumeracao):
            numeracao.cadastrar_faixa(self.con, "X", "202610", self.num(1), "3326900000005", "adm")
        self.faixa()
        with self.assertRaises(numeracao.ErroNumeracao) as ctx:
            self.faixa(setor="SAMU", primeiro=3, ultimo=9)
        self.assertIn("sobrepõe", str(ctx.exception))

    def test_situacao_mostra_restantes_e_alerta(self):
        self.faixa(primeiro=1, ultimo=40)
        [s] = numeracao.situacao(self.con, "faturamento")
        self.assertEqual((s["total"], s["restantes"], s["alerta"]), (40, 40, False))
        for _ in range(25):
            numeracao.proximo_numero(self.con, None, "FATURAMENTO", "ana")
        [s] = numeracao.situacao(self.con)
        self.assertEqual((s["restantes"], s["alerta"]), (15, True))


class TestReserva(BaseNumeracao):
    def test_sem_formula_calibrada_nao_inventa_numero(self):
        con = abrir_banco(":memory:")
        numeracao.cadastrar_faixa(con, "FATURAMENTO", "202610", self.num(1), self.num(5), "adm")
        with self.assertRaises(numeracao.DvNaoCalibrado):
            numeracao.proximo_numero(con, None, "FATURAMENTO", "ana")

    def test_numeros_em_sequencia_e_com_digito_correto(self):
        self.faixa()
        numeros = [numeracao.proximo_numero(self.con, None, "FATURAMENTO", "ana") for _ in range(3)]
        self.assertEqual(numeros, [self.num(1), self.num(2), self.num(3)])
        self.assertTrue(all(numeracao.numero_valido(n, self.ALGORITMO) for n in numeros))

    def test_faixa_esgotada(self):
        self.faixa(primeiro=1, ultimo=2)
        for _ in range(2):
            numeracao.proximo_numero(self.con, None, "FATURAMENTO", "ana")
        with self.assertRaises(numeracao.FaixaEsgotada):
            numeracao.proximo_numero(self.con, None, "FATURAMENTO", "ana")

    def test_cada_setor_usa_a_sua_faixa(self):
        self.faixa("FATURAMENTO", 1, 5)
        self.faixa("SAMU", 101, 105)
        self.assertEqual(numeracao.proximo_numero(self.con, None, "SAMU", "ana"), self.num(101))
        self.assertEqual(numeracao.proximo_numero(self.con, None, "FATURAMENTO", "ana"), self.num(1))

    def test_numero_devolvido_volta_antes_da_sequencia(self):
        self.faixa()
        a = numeracao.proximo_numero(self.con, None, "FATURAMENTO", "ana")
        numeracao.proximo_numero(self.con, None, "FATURAMENTO", "ana")
        numeracao.liberar(self.con, a, "ana")
        self.assertEqual(numeracao.proximo_numero(self.con, None, "FATURAMENTO", "ana"), a)

    def test_numero_enviado_nunca_volta(self):
        self.faixa()
        a = numeracao.proximo_numero(self.con, None, "FATURAMENTO", "ana")
        numeracao.marcar_enviado(self.con, a, "ana")
        with self.assertRaises(numeracao.ErroNumeracao):
            numeracao.liberar(self.con, a, "ana")
        self.assertEqual(numeracao.estado_do_numero(self.con, a), "enviado")

    def test_faixa_desativada_nao_entrega(self):
        f = self.faixa()
        numeracao.definir_ativa(self.con, f.id, False, "adm")
        with self.assertRaises(numeracao.FaixaEsgotada):
            numeracao.proximo_numero(self.con, None, "FATURAMENTO", "ana")

    def test_fila_pela_faixa_mais_antiga(self):
        self.faixa(primeiro=1, ultimo=1, mes="202609")
        self.faixa(primeiro=11, ultimo=12, mes="202610")
        seq = [numeracao.proximo_numero(self.con, None, "FATURAMENTO", "ana") for _ in range(3)]
        self.assertEqual(seq, [self.num(1), self.num(11), self.num(12)])


class TestConcorrencia(unittest.TestCase):
    def test_varias_conexoes_ao_mesmo_tempo_nunca_repetem_numero(self):
        algoritmo = "2a9-direita/11-resto(>9=0)"
        with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tmp:
            caminho = Path(tmp) / "ficha.db"
            base = abrir_banco(caminho)
            numeracao.definir_algoritmo(base, algoritmo, "adm")
            numeracao.cadastrar_faixa(
                base, "FATURAMENTO", "202610", numeracao.numero_completo("33", "26", "7", 1, algoritmo),
                numeracao.numero_completo("33", "26", "7", 200, algoritmo), "adm")
            base.close()
            recebidos: list = []
            erros: list = []

            def trabalhador():
                con = abrir_banco(caminho)
                try:
                    for _ in range(20):
                        recebidos.append(numeracao.proximo_numero(con, None, "FATURAMENTO", "ana"))
                except Exception as erro:  # noqa: BLE001
                    erros.append(erro)
                finally:
                    con.close()

            threads = [threading.Thread(target=trabalhador) for _ in range(8)]
            for t in threads:
                t.start()
            for t in threads:
                t.join()
        self.assertEqual(erros, [])
        self.assertEqual(len(recebidos), 160)
        self.assertEqual(len(set(recebidos)), 160, "números repetidos")


if __name__ == "__main__":
    unittest.main()
