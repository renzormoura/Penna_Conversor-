"""Penna Ficha: a ficha digital que substitui a digitação de cada paciente no Excel.

Este pacote é **só acréscimo** ao Penna Conversor (ver ``docs/ficha_online/``): ele importa
``penna.*`` e nunca o contrário, e só entra no executável beta do Conversor. O Conversor de
produção não leva este pacote.

Camadas: ``dados`` (banco SQLite) -> ``servicos`` (regras) -> ``ui`` (janela HTML).
"""

__version__ = "0.1.0"
