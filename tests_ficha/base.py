"""Ambiente comum dos testes da ficha: banco em memória, usuários, faixa, profissional e config de exemplo."""
from __future__ import annotations

import contextlib
import shutil
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from penna.services import export as exportacao_conversor
from tests.test_config_seguro import EXEMPLO, config_em

from ficha.dados import abrir_banco
from ficha.servicos import catalogo, estoque, pacientes, profissionais, usuarios
from tests_ficha.amostras import paciente_ficticio

ALGORITMO = "2a9-direita/11-resto(>9=0)"      # só para os testes da calibração antiga (faixas)
COMPETENCIA = "202606"


def texto_da_secretaria(titulo: str, mes: str, numeros: list) -> str:
    """Conteúdo de um TXT no formato que a Secretaria entrega (cabeçalho e quatro números por linha). Só números inventados."""
    cabecalho = f'"Distribuição de {titulo} (Competência: {mes[4:]}/{mes[:4]} - Quantidade: {len(numeros)})"'
    linhas = [" | ".join(f"{n[:12]}-{n[12]}" for n in numeros[i:i + 4]) for i in range(0, len(numeros), 4)]
    return "\n".join([cabecalho, 'Município: Cidade Inventada(0000000)"', "", *(f'"{linha}"' for linha in linhas)]) + "\n"


class BaseFicha(unittest.TestCase):
    """Cada teste ganha banco novo; o Conversor usa a configuração de exemplo e a remessa não grava histórico."""

    def setUp(self):
        pilha = contextlib.ExitStack()
        self.addCleanup(pilha.close)
        pilha.enter_context(config_em(EXEMPLO.read_text(encoding="utf-8")))
        pilha.enter_context(mock.patch.object(exportacao_conversor, "_registrar_remessa", return_value=(None, None, "")))
        self.con = abrir_banco(":memory:")
        self.addCleanup(self.con.close)
        self.adm = usuarios.criar(self.con, "adm", "Administrador", "senha-segura-1", "administrador")
        self.ana = usuarios.criar(self.con, "ana", "Ana", "senha-segura-1", "digitador", "FATURAMENTO")
        self.samu = usuarios.criar(self.con, "bia", "Bia", "senha-segura-1", "digitador", "SAMU")
        self.analista = usuarios.criar(self.con, "ceci", "Ceci", "senha-segura-1", "analista")
        self.importar_numeros("7", 1, 100)
        self.profissional_id = profissionais.salvar(
            self.con, {"nome": "Dr Teste", "cbo": "225265", "cnes": "1234567"}, "adm")
        self.pacote = catalogo.carregar(COMPETENCIA).pacote("0905010035")

    def num(self, sequencia: int) -> str:
        """O número de OCI (quinto dígito 7) de sequência ``sequencia`` do mês de teste, com o dígito verificador certo."""
        return self.numero("7", sequencia)

    def importar_numeros(self, quinto: str, primeiro: int, ultimo: int, mes: str = COMPETENCIA, titulo: str = "APAC OCI", nome: str = ""):
        """Importa pelo caminho de verdade (um TXT no formato da Secretaria, com números inventados)."""
        pasta = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, pasta, ignore_errors=True)
        arquivo = Path(pasta) / (nome or f"{titulo} - {mes}.txt")
        arquivo.write_text(texto_da_secretaria(titulo, mes, [self.numero(quinto, s, mes) for s in range(primeiro, ultimo + 1)]), encoding="utf-8")
        return estoque.importar(self.con, "adm", [{"caminho": str(arquivo)}])

    @staticmethod
    def numero(quinto: str, sequencia: int, mes: str = COMPETENCIA) -> str:
        base = f"33{mes[2:4]}{quinto}{sequencia:07d}"
        return base + str((int(base) % 11) % 10)

    def paciente(self, **mudancas) -> int:
        dados = paciente_ficticio(nascimento="19800101", sexo="F", **mudancas)
        return pacientes.salvar(self.con, dados, "ana")[0]

    def entrada(self, paciente_id: int, **mudancas) -> dict:
        base = {
            "paciente_id": paciente_id, "procedimento": "0905010035", "data": "20260610", "competencia": COMPETENCIA,
            "profissional_id": self.profissional_id,
            "secundarios": [{"codigo": s["codigo"], "quantidade": 1, "marcado": True} for s in self.pacote["secundarios"]],
        }
        base.update(mudancas)
        return base
