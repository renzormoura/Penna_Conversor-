"""CPF, CNS e raça/cor do paciente (LERNOTAS 02.44, 02.49, 03.00 e 03.07). Só números fictícios."""
from __future__ import annotations

import unittest

from penna.core import cns_valido, cpf_valido
from tests.test_validador_sigtap import codigos, linha_base, validar

CPF_VALIDO = "11144477735"          # número de teste conhecido, sem dono


def _cpf_com_digitos(nove: str) -> str:
    """Completa 9 dígitos com os dois verificadores (cálculo escrito de outro jeito que o do código)."""
    digitos = [int(c) for c in nove]
    for pesos in (range(10, 1, -1), range(11, 1, -1)):
        resto = sum(d * p for d, p in zip(digitos, pesos)) % 11
        digitos.append(0 if resto < 2 else 11 - resto)
    return "".join(map(str, digitos))


def _cns_provisorio(catorze: str) -> str:
    for ultimo in range(10):
        candidato = catorze + str(ultimo)
        if sum(int(c) * p for c, p in zip(candidato, range(15, 0, -1))) % 11 == 0:
            return candidato
    raise AssertionError("sempre existe um dígito que fecha o módulo 11")


def _cns_definitivo(pis: str) -> str:
    soma = sum(int(c) * p for c, p in zip(pis, range(15, 4, -1)))
    resto = soma % 11
    dv = 0 if resto == 0 else 11 - resto
    if dv == 10:
        resto = (soma + 2) % 11
        return pis + "001" + str(11 - resto)
    return pis + "000" + str(dv)


class TestValidadores(unittest.TestCase):
    def test_cpf(self):
        self.assertTrue(cpf_valido(CPF_VALIDO))
        self.assertTrue(cpf_valido("111.444.777-35"))
        self.assertTrue(cpf_valido(_cpf_com_digitos("123456789")))
        self.assertFalse(cpf_valido("11144477736"))
        self.assertFalse(cpf_valido("11111111111"))
        self.assertFalse(cpf_valido("123"))
        self.assertFalse(cpf_valido(""))

    def test_cpf_que_o_excel_perdeu_o_zero(self):
        com_zero = _cpf_com_digitos("012345678")
        self.assertTrue(com_zero.startswith("0"))
        self.assertTrue(cpf_valido(com_zero.lstrip("0")))

    def test_cns_provisorio_e_definitivo(self):
        self.assertTrue(cns_valido(_cns_provisorio("70012345678901")))
        self.assertTrue(cns_valido(_cns_provisorio("89876543210987")))
        for pis in ("12345678901", "22222222221", "10000000021", "28001050004"):
            self.assertTrue(cns_valido(_cns_definitivo(pis)), pis)

    def test_cns_errado(self):
        valido = _cns_provisorio("70012345678901")
        errado = valido[:-1] + str((int(valido[-1]) + 1) % 10)
        self.assertFalse(cns_valido(errado))
        self.assertFalse(cns_valido("30012345678901" + "0"))     # não começa com 1, 2, 7, 8 ou 9
        self.assertFalse(cns_valido("123"))
        self.assertFalse(cns_valido(""))


class TestRacaSemInformacao(unittest.TestCase):
    def test_99_e_vazia_avisam_a_partir_de_04_2023(self):
        for raca in ("99", "", "  "):
            ocs = validar(linha_base(Competencia="202606", Raca=raca))
            alvo = [o for o in ocs if o.cod == "010096"]
            self.assertEqual(len(alvo), 1, repr(raca))
            self.assertEqual((alvo[0].tipo, alvo[0].descricao), ("AVS", "RACA (99) NAO PERMITIDA"))

    def test_raca_informada_nao_avisa(self):
        for raca in ("01", "02", "03", "04", "05"):
            self.assertNotIn("010096", codigos(validar(linha_base(Raca=raca))))

    def test_competencia_antiga_aceita_99(self):
        self.assertNotIn("010096", codigos(validar(linha_base(Competencia="202303", Raca="99"))))
        self.assertIn("010096", codigos(validar(linha_base(Competencia="202304", Raca="99"))))

    def test_valor_fora_da_tabela_continua_erro(self):
        alvo = [o for o in validar(linha_base(Raca="88")) if o.cod == "010027"]
        self.assertEqual([o.tipo for o in alvo], ["ERR"])


class TestCpfECns(unittest.TestCase):
    def test_cpf_valido_nao_avisa(self):
        self.assertNotIn("010093", codigos(validar(linha_base(Cpf_Paciente=CPF_VALIDO))))

    def test_cpf_invalido_avisa_sem_mostrar_o_numero(self):
        ocs = validar(linha_base(Cpf_Paciente="11144477736"))
        alvo = [o for o in ocs if o.cod == "010093"]
        self.assertEqual(len(alvo), 1)
        self.assertEqual((alvo[0].tipo, alvo[0].descricao), ("AVS", "CPF (***.***.***-36) INVALIDO"))
        self.assertNotIn("1114447773", alvo[0].descricao)

    def test_cpf_com_pontuacao_e_sem_zero_inicial(self):
        self.assertNotIn("010093", codigos(validar(linha_base(Cpf_Paciente="111.444.777-35"))))
        sem_zero = _cpf_com_digitos("012345678").lstrip("0")
        self.assertNotIn("010093", codigos(validar(linha_base(Cpf_Paciente=sem_zero))))

    def test_cpf_vazio_ou_zerado_nao_avisa(self):
        for valor in ("", "0", "00000000000"):
            self.assertNotIn("010093", codigos(validar(linha_base(Cpf_Paciente=valor))), repr(valor))

    def test_cns_valido_nao_avisa_e_invalido_avisa(self):
        bom = _cns_provisorio("70012345678901")
        self.assertNotIn("010094", codigos(validar(linha_base(Cns_Paciente=bom))))
        ruim = bom[:-1] + str((int(bom[-1]) + 1) % 10)
        alvo = [o for o in validar(linha_base(Cns_Paciente=ruim)) if o.cod == "010094"]
        self.assertEqual(len(alvo), 1)
        self.assertEqual(alvo[0].descricao, f"CNS (*************{ruim[-2:]}) INVALIDO")

    def test_cpf_e_cns_juntos(self):
        cns = _cns_provisorio("70012345678901")
        alvo = [o for o in validar(linha_base(Cpf_Paciente=CPF_VALIDO, Cns_Paciente=cns)) if o.cod == "010095"]
        self.assertEqual([(o.tipo, o.seq) for o in alvo], [("AVS", "CORPO")])
        self.assertNotIn("010095", codigos(validar(linha_base(Cpf_Paciente=CPF_VALIDO))))
        self.assertNotIn("010095", codigos(validar(linha_base(Cns_Paciente=cns))))
        self.assertNotIn("010095", codigos(validar(linha_base(Cpf_Paciente=CPF_VALIDO, Cns_Paciente="000000000000000"))))

    def test_sao_hipoteses_que_so_avisam_ate_a_confirmacao(self):
        import penna.validation as v

        for cod in ("010093", "010094", "010095", "010096"):
            self.assertEqual(v.SEVERIDADE_PADRAO[cod], v.SEVERIDADE_HIPOTESE)


if __name__ == "__main__":
    unittest.main()
