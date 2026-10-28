"""Normalização, validação, cadastro e busca de pacientes (dados fictícios)."""
from __future__ import annotations

import unittest
from datetime import date

from ficha.dados import abrir_banco
from ficha.servicos import normalizacao as n
from ficha.servicos import pacientes
from tests_ficha.amostras import cns_provisorio, cpf_com_digitos, paciente_ficticio


class TestNormalizacao(unittest.TestCase):
    def test_nome_sem_acento_e_sem_pontuacao(self):
        self.assertEqual(n.normalizar_nome("  José  da Conceição-Lima "), "JOSE DA CONCEICAO LIMA")
        self.assertEqual(n.palavras_do_nome("Maria da Silva e Souza"), ["MARIA", "SILVA", "SOUZA"])

    def test_cpf(self):
        valido = cpf_com_digitos("123456789")
        self.assertTrue(n.cpf_valido(valido))
        self.assertTrue(n.cpf_valido(f"{valido[:3]}.{valido[3:6]}.{valido[6:9]}-{valido[9:]}"))
        self.assertFalse(n.cpf_valido(valido[:-1] + str((int(valido[-1]) + 1) % 10)))
        self.assertFalse(n.cpf_valido("11111111111"))
        self.assertFalse(n.cpf_valido(""))

    def test_cpf_com_zero_comido_pelo_excel(self):
        valido = cpf_com_digitos("012345678")
        self.assertEqual(valido[0], "0")
        self.assertTrue(n.cpf_valido(valido.lstrip("0")))
        self.assertEqual(n.normalizar_cpf(valido.lstrip("0")), valido)

    def test_cns_provisorio_e_definitivo(self):
        self.assertTrue(n.cns_valido(cns_provisorio("70000000000001")))
        self.assertFalse(n.cns_valido("700000000000000"))
        self.assertFalse(n.cns_valido("123"))
        pis = "12345678901"
        soma = sum(int(c) * (15 - i) for i, c in enumerate(pis))
        dv = 11 - soma % 11
        if dv == 11:
            dv = 0
        if dv == 10:
            soma += 2
            dv = 11 - soma % 11
            definitivo = pis + "001" + str(dv)
        else:
            definitivo = pis + "000" + str(dv)
        self.assertTrue(n.cns_valido(definitivo))
        self.assertFalse(n.cns_valido(definitivo[:-1] + str((int(definitivo[-1]) + 1) % 10)))

    def test_datas(self):
        for entrada in ("15/03/1990", "1990-03-15", "15031990", "19900315"):
            self.assertEqual(n.normalizar_data(entrada), "19900315", entrada)
        self.assertEqual(n.normalizar_data("31/02/1990"), "")
        self.assertEqual(n.normalizar_data(""), "")
        self.assertEqual(n.data_br("19900315"), "15/03/1990")

    def test_cep(self):
        self.assertEqual(n.normalizar_cep("26.700-000"), "26700000")
        self.assertEqual(n.normalizar_cep("2710000"), "02710000", "CEP curto vira 8 dígitos com zero à esquerda")
        self.assertFalse(n.cep_valido("00000000"))
        self.assertEqual(n.normalizar_cep("123"), "123", "CEP curto demais não é completado")
        self.assertFalse(n.cep_valido("123"))


class TestCadastro(unittest.TestCase):
    def setUp(self):
        self.con = abrir_banco(":memory:")

    def test_salvar_cria_e_depois_atualiza_pelo_cpf(self):
        dados = paciente_ficticio()
        pid, criado = pacientes.salvar(self.con, dados, "ana")
        self.assertTrue(criado)
        mudado = {**dados, "telefone": "24988887777", "bairro": "NOVO BAIRRO"}
        pid2, criado2 = pacientes.salvar(self.con, mudado, "ana")
        self.assertEqual((pid2, criado2), (pid, False))
        self.assertEqual(pacientes.obter(self.con, pid)["bairro"], "NOVO BAIRRO")
        self.assertEqual(pacientes.total(self.con), 1)

    def test_alteracao_vai_para_a_auditoria_sem_o_cpf_inteiro(self):
        from ficha.servicos import auditoria

        dados = paciente_ficticio()
        pid, _ = pacientes.salvar(self.con, dados, "ana")
        pacientes.salvar(self.con, {**dados, "telefone": "24911112222"}, "bia")
        historico = auditoria.historico(self.con, "paciente", pid)
        self.assertEqual([h["acao"] for h in historico], ["alterar", "criar"])
        self.assertIn("24911112222", historico[0]["depois"])
        self.assertNotIn(dados["cpf"], " ".join(h["depois"] for h in historico))

    def test_valida_o_que_falta_e_o_que_esta_errado(self):
        problemas = pacientes.validar({"cpf": "123", "nome": "", "nascimento": "31/02/1990", "sexo": "X", "cep": "000"})
        texto = " ".join(problemas)
        for trecho in ("CPF inválido", "Informe nome", "Informe nome da mãe", "Data de nascimento inválida", "Sexo deve ser", "CEP inválido"):
            self.assertIn(trecho, texto)

    def test_nascimento_no_futuro(self):
        dados = paciente_ficticio(nascimento="20300101")
        self.assertIn("futuro", " ".join(pacientes.validar(dados, hoje=date(2026, 10, 28))))

    def test_sem_cpf_nao_existe(self):
        with self.assertRaises(pacientes.ErroPaciente) as ctx:
            pacientes.salvar(self.con, paciente_ficticio(cpf=""), "ana")
        self.assertIn("CPF", ctx.exception.problemas[0])

    def test_campos_desconhecidos_sao_ignorados(self):
        pid, _ = pacientes.salvar(self.con, {**paciente_ficticio(), "campo_estranho": "x"}, "ana")
        self.assertNotIn("campo_estranho", pacientes.obter(self.con, pid))

    def test_confirmar_atualiza_a_data(self):
        pid, _ = pacientes.salvar(self.con, paciente_ficticio(), "ana")
        self.con.execute("UPDATE paciente SET atualizado_em = '2020-01-01T00:00:00' WHERE id = ?", (pid,))
        pacientes.confirmar(self.con, pid, "bia")
        atual = pacientes.obter(self.con, pid)
        self.assertNotEqual(atual["atualizado_em"], "2020-01-01T00:00:00")
        self.assertEqual(atual["atualizado_por"], "bia")


class TestBusca(unittest.TestCase):
    def setUp(self):
        self.con = abrir_banco(":memory:")
        self.maria = paciente_ficticio(nome="MARIA CLARA DE ALMEIDA", mae="JOANA PEREIRA DE ALMEIDA", cns=cns_provisorio("70000000000002"))
        self.mario = paciente_ficticio(nome="MÁRIO CÉSAR DA SILVA", mae="ROSA DA SILVA")
        self.joana = paciente_ficticio(nome="JOANA SANTOS", mae="MARIA CLARA DE ALMEIDA")
        for p in (self.maria, self.mario, self.joana):
            pacientes.salvar(self.con, p, "ana")

    def test_por_cpf_com_ou_sem_pontuacao(self):
        cpf = self.maria["cpf"]
        for termo in (cpf, f"{cpf[:3]}.{cpf[3:6]}.{cpf[6:9]}-{cpf[9:]}"):
            achados = pacientes.buscar(self.con, termo)
            self.assertEqual([a["nome"] for a in achados], ["MARIA CLARA DE ALMEIDA"])
            self.assertEqual(achados[0]["achado_por"], "cpf")

    def test_por_cns(self):
        achados = pacientes.buscar(self.con, self.maria["cns"])
        self.assertEqual((achados[0]["nome"], achados[0]["achado_por"]), ("MARIA CLARA DE ALMEIDA", "cns"))

    def test_por_nome_sem_acento_e_em_qualquer_ordem(self):
        for termo in ("mario cesar", "silva mario", "MÁRIO"):
            self.assertEqual([a["nome"] for a in pacientes.buscar(self.con, termo)], ["MÁRIO CÉSAR DA SILVA"], termo)

    def test_por_nome_da_mae_tambem_acha(self):
        achados = pacientes.buscar(self.con, "joana almeida")
        self.assertEqual([(a["nome"], a["achado_por"]) for a in achados], [("MARIA CLARA DE ALMEIDA", "mae")])

    def test_o_mais_parecido_vem_primeiro_e_mostra_de_onde_veio(self):
        achados = pacientes.buscar(self.con, "maria clara de almeida")
        self.assertEqual((achados[0]["nome"], achados[0]["achado_por"]), ("MARIA CLARA DE ALMEIDA", "nome"))
        self.assertEqual((achados[1]["nome"], achados[1]["achado_por"]), ("JOANA SANTOS", "mae"))

    def test_nada_achado_e_termo_vazio(self):
        self.assertEqual(pacientes.buscar(self.con, "ZZZZ"), [])
        self.assertEqual(pacientes.buscar(self.con, "   "), [])
        self.assertEqual(pacientes.buscar(self.con, cpf_com_digitos("999999999")), [])

    def test_limite_de_resultados(self):
        for i in range(30):
            pacientes.salvar(self.con, paciente_ficticio(nome=f"PESSOA TESTE {i}"), "ana")
        self.assertEqual(len(pacientes.buscar(self.con, "pessoa teste", limite=10)), 10)


if __name__ == "__main__":
    unittest.main()
