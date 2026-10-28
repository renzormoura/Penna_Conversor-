"""Ambiente comum dos testes da ficha: banco em memória, usuários, faixa, profissional e config de exemplo."""
from __future__ import annotations

import contextlib
import unittest
from unittest import mock

from penna.services import export as exportacao_conversor
from tests.test_config_seguro import EXEMPLO, config_em

from ficha.dados import abrir_banco
from ficha.servicos import catalogo, numeracao, pacientes, profissionais, usuarios
from tests_ficha.amostras import paciente_ficticio

ALGORITMO = "2a9-direita/11-resto(>9=0)"
COMPETENCIA = "202606"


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
        numeracao.definir_algoritmo(self.con, ALGORITMO, "adm")
        self.faixa("FATURAMENTO", 1, 50)
        self.faixa("SAMU", 101, 150)
        self.profissional_id = profissionais.salvar(
            self.con, {"nome": "Dr Teste", "cbo": "225265", "cnes": "1234567"}, "adm")
        self.pacote = catalogo.carregar(COMPETENCIA).pacote("0905010035")

    def num(self, sequencia: int) -> str:
        return numeracao.numero_completo("33", "26", "7", sequencia, ALGORITMO)

    def faixa(self, setor: str, primeiro: int, ultimo: int):
        return numeracao.cadastrar_faixa(self.con, setor, COMPETENCIA, self.num(primeiro), self.num(ultimo), "adm")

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
