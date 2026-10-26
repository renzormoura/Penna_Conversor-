"""Saudação do master: nome na frase, período do dia, sem repetir a anterior."""
from __future__ import annotations

import random
import unittest
from datetime import datetime

from penna.services import saudacao as s


def as_(hora):
    return datetime(2026, 7, 3, hora, 30)


class TestPrimeiroNome(unittest.TestCase):
    def test_pega_o_primeiro_nome_e_arruma_a_caixa(self):
        casos = {"Ana Souza": "Ana", "ana": "Ana", "BRUNO LIMA": "Bruno", "  Carla   Nogueira ": "Carla", "McDonald Silva": "McDonald",
                 "Dra. ana souza": "Ana", "Prof Bruno": "Bruno", "Dr. João Pedro": "João"}
        for nome, esperado in casos.items():
            with self.subTest(nome):
                self.assertEqual(s.primeiro_nome(nome), esperado)

    def test_sem_nome(self):
        for vazio in ("", "   ", "Dr.", "Dra"):
            self.assertEqual(s.primeiro_nome(vazio), "")


class TestPeriodo(unittest.TestCase):
    def test_limites(self):
        casos = {0: s.MANHA, 5: s.MANHA, 11: s.MANHA, 12: s.TARDE, 17: s.TARDE, 18: s.NOITE, 23: s.NOITE}
        for hora, esperado in casos.items():
            with self.subTest(hora):
                self.assertEqual(s.periodo_do_dia(as_(hora)), esperado)


class TestSorteio(unittest.TestCase):
    def test_toda_frase_leva_o_nome(self):
        for hora in (8, 14, 21):
            for semente in range(60):
                texto, _ = s.sortear("Ana Souza", as_(hora), rng=random.Random(semente))
                self.assertIn("Ana", texto)
                self.assertNotIn("{n}", texto)

    def test_so_frases_do_periodo_certo(self):
        def todas(hora):
            return {s.sortear("Ana", as_(hora), rng=random.Random(i))[0] for i in range(400)}

        manha, tarde, noite = todas(9), todas(15), todas(21)
        self.assertIn("Bom dia, Ana", manha)
        self.assertTrue(manha.isdisjoint({"Boa tarde, Ana", "Boa noite, Ana", "Como foi o dia, Ana?", "Tarde movimentada, Ana?"}))
        self.assertIn("Boa tarde, Ana", tarde)
        self.assertTrue(tarde.isdisjoint({"Bom dia, Ana", "Boa noite, Ana", "Vamos lá, Ana"}))
        self.assertIn("Boa noite, Ana", noite)
        self.assertTrue(noite.isdisjoint({"Bom dia, Ana", "Boa tarde, Ana", "Tarde movimentada, Ana?"}))
        self.assertIn("Olá, Ana", manha & tarde & noite, "as frases sem período valem sempre")

    def test_nunca_repete_a_anterior(self):
        rng = random.Random(1)
        anterior = None
        for _ in range(500):
            texto, indice = s.sortear("Ana", as_(10), anterior, rng)
            self.assertNotEqual(indice, anterior)
            anterior = indice

    def test_varia_de_verdade(self):
        textos = {s.sortear("Ana", as_(10), rng=random.Random(i))[0] for i in range(300)}
        self.assertGreaterEqual(len(textos), 8)

    def test_sem_nome_so_cumprimenta(self):
        self.assertEqual(s.sortear("", as_(10)), ("Olá", -1))
        self.assertEqual(s.saudar("Dr.", as_(10)), "Olá")

    def test_deterministico_com_a_mesma_semente(self):
        a = s.sortear("Bruno Lima", as_(9), rng=random.Random(42))
        b = s.sortear("Bruno Lima", as_(9), rng=random.Random(42))
        self.assertEqual(a, b)

    def test_saudar_devolve_so_o_texto(self):
        self.assertIsInstance(s.saudar("Ana", as_(9)), str)
        self.assertIn("Ana", s.saudar("Ana", as_(9)))

    def test_lista_bem_formada(self):
        self.assertEqual(len({f for f, _ in s.SAUDACOES}), len(s.SAUDACOES), "sem frases repetidas")
        for frase, quando in s.SAUDACOES:
            self.assertEqual(frase.count("{n}"), 1)
            self.assertIn(quando, ("", s.MANHA, s.TARDE, s.NOITE))
        for periodo in (s.MANHA, s.TARDE, s.NOITE):
            elegiveis = [f for f, q in s.SAUDACOES if q in ("", periodo)]
            self.assertGreaterEqual(len(elegiveis), 10, "sobra variedade em qualquer hora")

    def test_nenhuma_frase_depende_do_genero(self):
        proibidas = ("bem-vindo", "bem-vinda", "pronto", "pronta", "obrigado", "obrigada", "cansado", "cansada")
        for frase, _ in s.SAUDACOES:
            self.assertFalse(any(p in frase.lower() for p in proibidas), frase)


if __name__ == "__main__":
    unittest.main()
