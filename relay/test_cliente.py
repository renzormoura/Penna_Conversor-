"""Testes do formato do pacote (contrato v1, secao 3). Rodar: python -m unittest relay.test_cliente -v"""
import json
import os
import struct
import unittest

from relay.cliente_teste import MAGIA, PacoteInvalido, abrir, hash_do_token, resumo_ficticio, selar

CABECALHO = {"f": 1, "tipo": "resumo", "setor": "FATURAMENTO", "cmpt": "202606", "ver": 1, "kid": 1}


class TestPacote(unittest.TestCase):
    def setUp(self):
        self.chave = os.urandom(32)
        self.conteudo = resumo_ficticio("FATURAMENTO", "202606")
        self.pacote = selar(self.chave, CABECALHO, self.conteudo)

    def test_ida_e_volta(self):
        cabecalho, conteudo = abrir(self.chave, self.pacote)
        self.assertEqual(cabecalho, CABECALHO)
        self.assertEqual(conteudo, self.conteudo)

    def test_layout_do_contrato(self):
        self.assertTrue(self.pacote.startswith(MAGIA))
        (tamanho,) = struct.unpack(">H", self.pacote[6:8])
        self.assertEqual(json.loads(self.pacote[8 : 8 + tamanho]), CABECALHO)
        self.assertEqual(len(self.pacote), 8 + tamanho + 12 + len(self.conteudo) + 16)

    def test_conteudo_nao_aparece_em_claro(self):
        self.assertNotIn(b"proc", self.pacote)

    def test_nonce_novo_a_cada_pacote(self):
        outro = selar(self.chave, CABECALHO, self.conteudo)
        self.assertNotEqual(self.pacote, outro)

    def test_chave_errada(self):
        with self.assertRaises(PacoteInvalido):
            abrir(os.urandom(32), self.pacote)

    def test_byte_alterado_no_texto_cifrado(self):
        adulterado = bytearray(self.pacote)
        adulterado[-1] ^= 1
        with self.assertRaises(PacoteInvalido):
            abrir(self.chave, bytes(adulterado))

    def test_cabecalho_trocado_e_recusado(self):
        """Trocar o setor no cabecalho (para reaproveitar o pacote em outro setor) invalida a etiqueta."""
        outro = dict(CABECALHO, setor="FARMACIA")
        bruto = json.dumps(outro, separators=(",", ":"), sort_keys=True).encode()
        (tamanho,) = struct.unpack(">H", self.pacote[6:8])
        corpo = self.pacote[8 + tamanho :]
        remontado = MAGIA + struct.pack(">H", len(bruto)) + bruto + corpo
        with self.assertRaises(PacoteInvalido):
            abrir(self.chave, remontado)

    def test_formatos_invalidos(self):
        for lixo in (b"", b"PENNA1", b"OUTRO1" + bytes(40), self.pacote[:20]):
            with self.assertRaises(PacoteInvalido):
                abrir(self.chave, lixo)

    def test_versao_de_formato_desconhecida(self):
        futuro = selar(self.chave, dict(CABECALHO, f=2), self.conteudo)
        with self.assertRaises(PacoteInvalido):
            abrir(self.chave, futuro)


class TestToken(unittest.TestCase):
    def test_hash_e_sha256_hexadecimal_de_64_caracteres(self):
        h = hash_do_token("abc")
        self.assertEqual(len(h), 64)
        self.assertEqual(h, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")


if __name__ == "__main__":
    unittest.main()
