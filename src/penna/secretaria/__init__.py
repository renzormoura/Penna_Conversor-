"""Canal seguro entre os setores e a Secretaria: pacote cifrado, credencial do setor e cofre do master.

Camada de base: usa só a biblioteca padrão e ``cryptography``; não conhece a interface nem o relé.
"""
from .cofre import ANALISTA, FINAL, Cofre, CofreErro, CofreInvalido
from .credencial import CredencialInvalida, CredencialSetor
from .pacote import Cabecalho, PacoteInvalido, abrir, ler_cabecalho, selar
from .segredos import hash_do_token, nova_chave, novo_token
from .senha import ArquivoInvalido, SenhaFraca

__all__ = [
    "ANALISTA", "FINAL", "ArquivoInvalido", "Cabecalho", "Cofre", "CofreErro", "CofreInvalido", "CredencialInvalida",
    "CredencialSetor", "PacoteInvalido", "SenhaFraca", "abrir", "hash_do_token", "ler_cabecalho",
    "nova_chave", "novo_token", "selar",
]
