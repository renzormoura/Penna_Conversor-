"""Roda o ``unittest`` no GitHub e escreve o que falhou no resumo da execução (``::error::``), sem precisar abrir o log.

Uso: ``python ferramentas/testes_ci.py discover -s tests`` (os mesmos argumentos do ``python -m unittest``).
"""
from __future__ import annotations

import sys
import unittest

MAXIMO = 10   # o GitHub mostra no máximo 10 avisos por passo


class _Resultado(unittest.TextTestResult):
    def printErrors(self) -> None:
        super().printErrors()
        for teste, texto in (self.errors + self.failures)[:MAXIMO]:
            ultima = texto.strip().splitlines()[-1]
            print(ascii(f"{teste.id()}: {ultima}")[1:-1][:400].join(("::error::", "")), flush=True)


if __name__ == "__main__":
    sys.path.insert(0, "")          # como o "python -m unittest": a pasta do projeto entra no caminho
    unittest.main(module=None, testRunner=unittest.TextTestRunner(resultclass=_Resultado))
