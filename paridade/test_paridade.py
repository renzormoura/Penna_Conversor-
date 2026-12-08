"""Trava do congelamento (M-02): o Python de hoje ainda gera exatamente as saídas de referência de ``paridade/esperado``.

Se este teste falhar, uma mudança no Python alterou o TXT, um relatório ou a validação. Se a mudança for uma correção
intencional, gere de novo (``python -m paridade.gerar_esperado``), confira o diff e faça a mesma correção no Java.
"""
from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

from paridade import gerar_esperado as g


class TestParidadeEsperado(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls._tmp = tempfile.TemporaryDirectory()
        cls.gerado = Path(cls._tmp.name)
        with g.ambiente_fixo():
            for planilha in sorted(g.CORPUS.glob("*.xlsx")):
                g.gerar_caso(planilha, cls.gerado)
            g.gerar_vetores(cls.gerado)

    @classmethod
    def tearDownClass(cls):
        cls._tmp.cleanup()

    def test_corpus_existe(self):
        self.assertGreaterEqual(len(list(g.CORPUS.glob("*.xlsx"))), 9)

    def test_mesmos_arquivos(self):
        def nomes(base: Path) -> set:
            return {p.relative_to(base).as_posix() for p in base.rglob("*") if p.is_file()} - {"MANIFESTO.json"}
        self.assertEqual(nomes(self.gerado), nomes(g.ESPERADO))

    def test_mesmos_bytes(self):
        for esperado in sorted(g.ESPERADO.rglob("*")):
            if not esperado.is_file() or esperado.name == "MANIFESTO.json":
                continue
            relativo = esperado.relative_to(g.ESPERADO)
            with self.subTest(arquivo=relativo.as_posix()):
                self.assertEqual((self.gerado / relativo).read_bytes(), esperado.read_bytes())


if __name__ == "__main__":
    unittest.main()
