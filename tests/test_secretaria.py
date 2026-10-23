"""Canal seguro setor - Secretaria: pacote cifrado, credencial do setor e cofre do master (contrato v1)."""
from __future__ import annotations

import json
import os
import struct
import unicodedata
import unittest

from penna.secretaria import (
    ArquivoInvalido,
    Cabecalho,
    Cofre,
    CofreErro,
    CofreInvalido,
    CredencialInvalida,
    CredencialSetor,
    PacoteInvalido,
    SenhaFraca,
    abrir,
    hash_do_token,
    ler_cabecalho,
    nova_chave,
    novo_token,
    selar,
)
from penna.secretaria import credencial
from penna.secretaria.pacote import MAGIA

CUSTO = {"t": 1, "m": 64, "p": 1}  # Argon2id barato: só para os testes
SENHA = "uma senha bem longa 1"
URL = "https://script.google.com/macros/s/EXEMPLO/exec"
CAB = Cabecalho(tipo="resumo", setor="FATURAMENTO", cmpt="202606", ver=1, kid=1)
CONTEUDO = json.dumps({"esquema": 1, "linhas": [{"proc": "0000000001", "qtde": 3}]}).encode()


class TestCabecalho(unittest.TestCase):
    def test_campos_invalidos(self):
        casos = [
            dict(tipo="outro"), dict(setor="faturamento"), dict(setor="A"), dict(cmpt="202613"),
            dict(cmpt="2026-06"), dict(ver=0), dict(ver=10000), dict(ver=True and 1.5), dict(kid=0),
        ]
        for troca in casos:
            campos = dict(tipo="resumo", setor="FATURAMENTO", cmpt="202606", ver=1, kid=1)
            campos.update(troca)
            with self.subTest(troca), self.assertRaises(ValueError):
                Cabecalho(**campos)


class TestPacote(unittest.TestCase):
    def setUp(self):
        self.chave = nova_chave()
        self.pacote = selar(self.chave, CAB, CONTEUDO)

    def test_ida_e_volta(self):
        cabecalho, conteudo = abrir(self.chave, self.pacote)
        self.assertEqual(cabecalho, CAB)
        self.assertEqual(conteudo, CONTEUDO)

    def test_layout_do_contrato(self):
        self.assertTrue(self.pacote.startswith(MAGIA))
        (tamanho,) = struct.unpack(">H", self.pacote[6:8])
        self.assertEqual(json.loads(self.pacote[8 : 8 + tamanho])["setor"], "FATURAMENTO")
        self.assertEqual(len(self.pacote), 8 + tamanho + 12 + len(CONTEUDO) + 16)

    def test_conteudo_nao_aparece_em_claro(self):
        self.assertNotIn(b"proc", self.pacote)

    def test_nonce_novo_a_cada_pacote(self):
        self.assertNotEqual(self.pacote, selar(self.chave, CAB, CONTEUDO))

    def test_chave_errada(self):
        with self.assertRaises(PacoteInvalido):
            abrir(nova_chave(), self.pacote)

    def test_byte_alterado(self):
        for posicao in (-1, -20, 12):  # etiqueta, texto cifrado, cabeçalho
            ruim = bytearray(self.pacote)
            ruim[posicao] ^= 1
            with self.subTest(posicao), self.assertRaises(PacoteInvalido):
                abrir(self.chave, bytes(ruim))

    def test_cabecalho_trocado_e_recusado(self):
        """Reaproveitar o pacote de um setor em outro (trocando o cabeçalho) invalida a etiqueta."""
        outro = json.dumps(
            {"f": 1, "tipo": "resumo", "setor": "FARMACIA", "cmpt": "202606", "ver": 1, "kid": 1},
            separators=(",", ":"), sort_keys=True,
        ).encode()
        (tamanho,) = struct.unpack(">H", self.pacote[6:8])
        remontado = MAGIA + struct.pack(">H", len(outro)) + outro + self.pacote[8 + tamanho :]
        self.assertEqual(ler_cabecalho(remontado).setor, "FARMACIA")
        with self.assertRaises(PacoteInvalido):
            abrir(self.chave, remontado)

    def test_ler_cabecalho_serve_para_escolher_a_chave(self):
        self.assertEqual(ler_cabecalho(self.pacote), CAB)

    def test_formatos_invalidos(self):
        for lixo in (b"", b"PENNA1", b"OUTRO1" + bytes(40), self.pacote[:20], MAGIA + b"\xff\xff" + bytes(40)):
            with self.subTest(lixo[:10]), self.assertRaises(PacoteInvalido):
                abrir(self.chave, lixo)
            with self.subTest(("cab", lixo[:10])), self.assertRaises(PacoteInvalido):
                ler_cabecalho(lixo)

    def test_cabecalho_com_campo_invalido_ou_versao_futura(self):
        bruto = json.dumps({"f": 2, "tipo": "resumo"}).encode()
        pacote = MAGIA + struct.pack(">H", len(bruto)) + bruto + bytes(40)
        with self.assertRaises(PacoteInvalido):
            ler_cabecalho(pacote)
        bruto = json.dumps({"f": 1, "tipo": "resumo", "setor": "x", "cmpt": "1", "ver": 1, "kid": 1}).encode()
        pacote = MAGIA + struct.pack(">H", len(bruto)) + bruto + bytes(40)
        with self.assertRaises(PacoteInvalido):
            ler_cabecalho(pacote)

    def test_chave_com_tamanho_errado(self):
        with self.assertRaises(ValueError):
            selar(b"curta", CAB, CONTEUDO)
        with self.assertRaises(ValueError):
            abrir(b"curta", self.pacote)


def _credencial(setor="FATURAMENTO") -> CredencialSetor:
    return CredencialSetor(setor=setor, kid=1, chave=nova_chave(), token=novo_token(), url=URL)


class TestCredencial(unittest.TestCase):
    def test_ida_e_volta(self):
        cred = _credencial()
        dados = credencial.criar(cred, SENHA, custo=CUSTO)
        self.assertEqual(credencial.abrir(dados, SENHA), cred)

    def test_segredos_nao_aparecem_no_arquivo(self):
        cred = _credencial()
        dados = credencial.criar(cred, SENHA, custo=CUSTO)
        texto = dados.decode()
        self.assertNotIn(cred.token, texto)
        self.assertNotIn(cred.url, texto)
        self.assertNotIn(SENHA, texto)
        self.assertEqual(credencial.setor_de(dados), "FATURAMENTO")

    def test_senha_errada_e_adulteracao_dao_a_mesma_mensagem(self):
        dados = credencial.criar(_credencial(), SENHA, custo=CUSTO)
        with self.assertRaises(CredencialInvalida) as errada:
            credencial.abrir(dados, SENHA + "x")
        arquivo = json.loads(dados)
        arquivo["setor"] = "FARMACIA"  # trocar o setor em claro quebra a autenticação
        with self.assertRaises(CredencialInvalida) as trocado:
            credencial.abrir(json.dumps(arquivo).encode(), SENHA)
        self.assertEqual(str(errada.exception), str(trocado.exception))

    def test_parametros_do_kdf_sao_autenticados_e_limitados(self):
        dados = credencial.criar(_credencial(), SENHA, custo=CUSTO)
        arquivo = json.loads(dados)
        arquivo["kdf"]["t"] = 2
        with self.assertRaises(CredencialInvalida):
            credencial.abrir(json.dumps(arquivo).encode(), SENHA)
        arquivo["kdf"]["m"] = 10**9  # exigiria terabytes: recusado antes de derivar
        with self.assertRaises(CredencialInvalida):
            credencial.abrir(json.dumps(arquivo).encode(), SENHA)

    def test_arquivos_invalidos(self):
        for lixo in (b"", b"nao e json", b"[]", b'{"f": 9}', json.dumps({"f": 1, "tipo": "cofre"}).encode()):
            with self.subTest(lixo), self.assertRaises(CredencialInvalida):
                credencial.abrir(lixo, SENHA)
        with self.assertRaises(CredencialInvalida):
            credencial.setor_de(b"nao e json")

    def test_senha_fraca_e_recusada(self):
        with self.assertRaises(SenhaFraca):
            credencial.criar(_credencial(), "curta", custo=CUSTO)

    def test_piso_da_senha_e_de_8_caracteres(self):
        cred = _credencial()
        with self.assertRaises(SenhaFraca):
            credencial.criar(cred, "1234567", custo=CUSTO)
        dados = credencial.criar(cred, "12345678", custo=CUSTO)
        self.assertEqual(credencial.abrir(dados, "12345678"), cred)

    def test_trocar_senha(self):
        cred = _credencial()
        dados = credencial.criar(cred, SENHA, custo=CUSTO)
        novos = credencial.trocar_senha(dados, SENHA, "outra senha bem longa", custo=CUSTO)
        self.assertEqual(credencial.abrir(novos, "outra senha bem longa"), cred)
        with self.assertRaises(CredencialInvalida):
            credencial.abrir(novos, SENHA)

    def test_acentos_equivalentes_valem_como_a_mesma_senha(self):
        composta = unicodedata.normalize("NFC", "açúcar e café bem fortes")
        decomposta = unicodedata.normalize("NFD", composta)
        self.assertNotEqual(composta, decomposta)
        dados = credencial.criar(_credencial(), composta, custo=CUSTO)
        credencial.abrir(dados, decomposta)

    def test_credencial_incompleta(self):
        with self.assertRaises(ValueError):
            CredencialSetor(setor="FATURAMENTO", kid=1, chave=b"curta", token="t", url=URL)
        with self.assertRaises(ValueError):
            CredencialSetor(setor="minusculo", kid=1, chave=nova_chave(), token="t", url=URL)


class TestCofre(unittest.TestCase):
    def novo(self):
        return Cofre.criar("ana", SENHA, URL, novo_token(), custo=CUSTO)

    def test_cada_master_abre_com_a_propria_senha(self):
        cofre = self.novo()
        cofre.adicionar_master("bia", "senha da bia comprida", novo_token(), custo=CUSTO)
        cofre.adicionar_master("caio", "senha do caio comprida", novo_token(), custo=CUSTO)
        dados = cofre.serializar()
        self.assertEqual(Cofre.abrir(dados, SENHA).aberto_por, "ana")
        self.assertEqual(Cofre.abrir(dados, "senha da bia comprida").aberto_por, "bia")
        self.assertEqual(Cofre.abrir(dados, "senha do caio comprida").aberto_por, "caio")
        self.assertEqual(Cofre.abrir(dados, "senha da bia comprida", nome="bia").masters, ["ana", "bia", "caio"])
        with self.assertRaises(CofreInvalido):
            Cofre.abrir(dados, "senha da bia comprida", nome="ana")  # senha de outro master

    def test_senha_errada_e_arquivo_invalido(self):
        dados = self.novo().serializar()
        for ruim in (b"", b"nao e json", b'{"f": 1}', json.dumps({"f": 1, "tipo": "credencial"}).encode()):
            with self.subTest(ruim), self.assertRaises(CofreInvalido):
                Cofre.abrir(ruim, SENHA)
        with self.assertRaises(CofreInvalido):
            Cofre.abrir(dados, "senha errada, mas comprida")

    def test_adulteracao_do_conteudo(self):
        arquivo = json.loads(self.novo().serializar())
        arquivo["ct"] = arquivo["ct"][:-4] + ("AAAA" if not arquivo["ct"].endswith("AAAA") else "BBBB")
        with self.assertRaises(CofreInvalido):
            Cofre.abrir(json.dumps(arquivo).encode(), SENHA)

    def test_nada_sensivel_em_claro(self):
        cofre = self.novo()
        token = novo_token()
        cofre.adicionar_master("bia", "senha da bia comprida", token, custo=CUSTO)
        cofre.cadastrar_setor("FATURAMENTO")
        texto = cofre.serializar().decode()
        for segredo in (token, URL, SENHA, "FATURAMENTO"):
            self.assertNotIn(segredo, texto)

    def test_gravar_de_novo_muda_o_nonce_e_mantem_o_conteudo(self):
        cofre = self.novo()
        cofre.cadastrar_setor("FATURAMENTO")
        a, b = cofre.serializar(), cofre.serializar()
        self.assertNotEqual(a, b)
        self.assertEqual(Cofre.abrir(a, SENHA).chave_do_setor("FATURAMENTO"), Cofre.abrir(b, SENHA).chave_do_setor("FATURAMENTO"))

    def test_remover_master(self):
        cofre = self.novo()
        cofre.adicionar_master("bia", "senha da bia comprida", novo_token(), custo=CUSTO)
        cofre.remover_master("bia")
        depois = cofre.serializar()
        with self.assertRaises(CofreInvalido):
            Cofre.abrir(depois, "senha da bia comprida")
        Cofre.abrir(depois, SENHA)
        with self.assertRaises(CofreErro):
            cofre.remover_master("ana")  # não remove a si mesmo (nem o último)
        with self.assertRaises(CofreErro):
            cofre.remover_master("ninguem")
        with self.assertRaises(CofreErro):
            cofre.token_de("bia")

    def test_trocar_senha_de_um_master_nao_afeta_os_outros(self):
        cofre = self.novo()
        cofre.adicionar_master("bia", "senha da bia comprida", novo_token(), custo=CUSTO)
        cofre.trocar_senha("bia", "nova senha da bia longa", custo=CUSTO)
        dados = cofre.serializar()
        Cofre.abrir(dados, "nova senha da bia longa")
        Cofre.abrir(dados, SENHA)
        with self.assertRaises(CofreInvalido):
            Cofre.abrir(dados, "senha da bia comprida")
        with self.assertRaises(SenhaFraca):
            cofre.trocar_senha("bia", "curta")
        self.assertIn("bia", cofre.masters, "senha fraca não pode apagar o master")

    def test_master_repetido_vazio_e_senha_fraca(self):
        cofre = self.novo()
        with self.assertRaises(CofreErro):
            cofre.adicionar_master("ana", "outra senha comprida x", novo_token(), custo=CUSTO)
        with self.assertRaises(CofreErro):
            cofre.adicionar_master("", "outra senha comprida x", novo_token(), custo=CUSTO)
        with self.assertRaises(SenhaFraca):
            cofre.adicionar_master("bia", "curta", novo_token(), custo=CUSTO)
        self.assertEqual(cofre.masters, ["ana"])
        with self.assertRaises(SenhaFraca):
            Cofre.criar("ana", "curta", URL, novo_token(), custo=CUSTO)

    def test_setores_e_rotacao_de_chaves(self):
        cofre = self.novo()
        self.assertEqual(cofre.cadastrar_setor("FATURAMENTO"), 1)
        antiga = cofre.chave_do_setor("FATURAMENTO")
        self.assertEqual(cofre.rotacionar("FATURAMENTO"), 2)
        self.assertNotEqual(cofre.chave_do_setor("FATURAMENTO"), antiga)
        self.assertEqual(cofre.chave_do_setor("FATURAMENTO", 1), antiga, "a chave antiga abre pacotes antigos")
        with self.assertRaises(CofreErro):
            cofre.cadastrar_setor("FATURAMENTO")
        with self.assertRaises(CofreErro):
            cofre.cadastrar_setor("minusculo")
        with self.assertRaises(CofreErro):
            cofre.chave_do_setor("FARMACIA")
        with self.assertRaises(CofreErro):
            cofre.chave_do_setor("FATURAMENTO", 9)
        cofre.cadastrar_setor("FARMACIA")
        self.assertEqual(cofre.rotacionar_todos(), {"FARMACIA": 2, "FATURAMENTO": 3})
        self.assertEqual(Cofre.abrir(cofre.serializar(), SENHA).kid_atual("FATURAMENTO"), 3)

    def test_url_e_hash_do_token_do_setor_persistem(self):
        cofre = self.novo()
        cofre.cadastrar_setor("FATURAMENTO")
        cofre.definir_url("https://novo.test/exec")
        cofre.definir_hash_do_setor("FATURAMENTO", "a" * 64)
        aberto = Cofre.abrir(cofre.serializar(), SENHA)
        self.assertEqual(aberto.url, "https://novo.test/exec")
        self.assertEqual(aberto.hash_do_setor("FATURAMENTO"), "a" * 64)
        self.assertIsNone(aberto.hash_do_setor("FARMACIA"))
        with self.assertRaises(CofreErro):
            aberto.definir_hash_do_setor("FARMACIA", "b" * 64)

    def test_cofre_gravado_antes_dos_hashes_ainda_abre(self):
        cofre = self.novo()
        cofre._conteudo.pop("hashes")
        aberto = Cofre.abrir(cofre.serializar(), SENHA)
        self.assertIsNone(aberto.hash_do_setor("FATURAMENTO"))

    def test_fluxo_completo_master_cria_setor_setor_envia_master_le(self):
        cofre = self.novo()
        cofre.cadastrar_setor("FATURAMENTO")
        token_setor = novo_token()  # gerado no computador do setor/master; o relé só recebe o hash
        arquivo_cred = credencial.criar(cofre.credencial_do_setor("FATURAMENTO", token_setor), "senha do faturamento", custo=CUSTO)

        # no computador do setor
        cred = credencial.abrir(arquivo_cred, "senha do faturamento")
        self.assertEqual((cred.setor, cred.url, cred.token), ("FATURAMENTO", URL, token_setor))
        pacote = selar(cred.chave, Cabecalho("resumo", cred.setor, "202606", 1, cred.kid), CONTEUDO)

        # na Secretaria, depois de baixar pelo relé
        master = Cofre.abrir(cofre.serializar(), SENHA)
        cabecalho = ler_cabecalho(pacote)
        chave = master.chave_do_setor(cabecalho.setor, cabecalho.kid)
        self.assertEqual(abrir(chave, pacote)[1], CONTEUDO)

        # e o painel de volta para o setor
        painel = selar(chave, Cabecalho("painel", "FATURAMENTO", "202606", 1, cabecalho.kid), b'{"total": 3}')
        self.assertEqual(abrir(cred.chave, painel)[1], b'{"total": 3}')

        # outro setor nunca abre o pacote deste
        master.cadastrar_setor("FARMACIA")
        with self.assertRaises(PacoteInvalido):
            abrir(master.chave_do_setor("FARMACIA"), pacote)

    def test_parametros_absurdos_no_arquivo_sao_recusados(self):
        arquivo = json.loads(self.novo().serializar())
        arquivo["slots"][0]["kdf"]["m"] = 10**9
        with self.assertRaises(CofreInvalido):
            Cofre.abrir(json.dumps(arquivo).encode(), SENHA)
        self.assertTrue(issubclass(ArquivoInvalido, ValueError))


class TestSegredos(unittest.TestCase):
    def test_token_hash_e_chave(self):
        self.assertNotEqual(novo_token(), novo_token())
        self.assertGreaterEqual(len(novo_token()), 40)
        self.assertEqual(hash_do_token("abc"), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        self.assertEqual(len(nova_chave()), 32)
        self.assertNotEqual(nova_chave(), nova_chave())
        self.assertEqual(len(os.urandom(1)), 1)


if __name__ == "__main__":
    unittest.main()
