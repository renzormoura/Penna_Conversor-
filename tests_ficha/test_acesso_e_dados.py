"""Portão de senha, banco, auditoria e usuários."""
from __future__ import annotations

import hashlib
import sqlite3
import tempfile
import unittest
from pathlib import Path

from ficha import acesso
from ficha.dados import abrir_banco, esquema, transacao
from ficha.servicos import auditoria, usuarios


class TestPortao(unittest.TestCase):
    def _portao(self, relogio=None, **extra):
        sal = b"sal-de-teste-123"
        esperado = hashlib.pbkdf2_hmac("sha256", b"senha-de-teste", sal, 1000)
        return acesso.Portao(esperado=esperado, sal=sal, iteracoes=1000, relogio=relogio or (lambda: 0.0), **extra)

    def test_senha_certa_libera_e_continua_liberado(self):
        portao = self._portao()
        self.assertEqual(portao.tentar("senha-de-teste"), acesso.LIBERADO)
        self.assertTrue(portao.liberado)
        self.assertEqual(portao.tentar("qualquer"), acesso.LIBERADO)

    def test_senha_errada_nao_libera(self):
        portao = self._portao()
        self.assertEqual(portao.tentar("errada"), acesso.ERRADA)
        self.assertFalse(portao.liberado)
        self.assertEqual(portao.tentar(""), acesso.ERRADA)

    def test_excesso_de_erros_bloqueia_por_um_tempo(self):
        agora = [0.0]
        portao = self._portao(relogio=lambda: agora[0], max_tentativas=3, bloqueio=60)
        self.assertEqual([portao.tentar("x") for _ in range(3)], [acesso.ERRADA, acesso.ERRADA, acesso.BLOQUEADO])
        self.assertEqual(portao.tentar("senha-de-teste"), acesso.BLOQUEADO, "bloqueado até a senha certa é recusada")
        self.assertGreater(portao.segundos_de_espera(), 0)
        agora[0] = 61
        self.assertEqual(portao.tentar("senha-de-teste"), acesso.LIBERADO)

    def test_o_codigo_nao_guarda_a_senha_em_texto(self):
        fonte = Path(acesso.__file__).read_text(encoding="utf-8")
        self.assertNotRegex(fonte, r"[\"']\d{6}[\"']", "nenhum número de 6 dígitos escrito como texto no código")
        self.assertEqual(len(acesso.SAL), 16)
        self.assertEqual(len(acesso.HASH_ESPERADO), 32)


class TestBanco(unittest.TestCase):
    def test_migracao_cria_as_tabelas_e_a_versao(self):
        con = abrir_banco(":memory:")
        tabelas = {r[0] for r in con.execute("SELECT name FROM sqlite_master WHERE type = 'table'")}
        self.assertTrue({"paciente", "ficha", "faixa", "numero_apac", "auditoria", "usuario", "lote", "resumo_master"} <= tabelas)
        self.assertEqual(con.execute("PRAGMA user_version").fetchone()[0], len(esquema.MIGRACOES))

    def test_abrir_de_novo_nao_refaz_a_migracao(self):
        with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tmp:
            caminho = Path(tmp) / "ficha.db"
            abrir_banco(caminho).close()
            con = abrir_banco(caminho)
            try:
                self.assertEqual(con.execute("PRAGMA user_version").fetchone()[0], len(esquema.MIGRACOES))
            finally:
                con.close()

    def test_transacao_desfaz_tudo_se_der_erro(self):
        con = abrir_banco(":memory:")
        with self.assertRaises(RuntimeError):
            with transacao(con):
                con.execute("INSERT INTO configuracao (chave, valor) VALUES ('a', '1')")
                raise RuntimeError("falha")
        self.assertIsNone(con.execute("SELECT 1 FROM configuracao").fetchone())

    def test_transacao_aninhada_participa_da_externa(self):
        con = abrir_banco(":memory:")
        with self.assertRaises(RuntimeError):
            with transacao(con):
                with transacao(con):
                    con.execute("INSERT INTO configuracao (chave, valor) VALUES ('a', '1')")
                raise RuntimeError("falha na externa")
        self.assertIsNone(con.execute("SELECT 1 FROM configuracao").fetchone())


class TestAuditoria(unittest.TestCase):
    def test_registra_e_lista_do_mais_novo_para_o_mais_antigo(self):
        con = abrir_banco(":memory:")
        auditoria.registrar(con, "ana", "ficha", 1, "criar", depois={"a": 1})
        auditoria.registrar(con, "ana", "ficha", 1, "alterar", antes={"a": 1}, depois={"a": 2})
        historico = auditoria.historico(con, "ficha", 1)
        self.assertEqual([h["acao"] for h in historico], ["alterar", "criar"])
        self.assertIn('"a": 2', historico[0]["depois"])

    def test_nunca_altera_nem_apaga(self):
        con = abrir_banco(":memory:")
        auditoria.registrar(con, "ana", "ficha", 1, "criar")
        with self.assertRaises(sqlite3.DatabaseError):
            con.execute("UPDATE auditoria SET acao = 'x'")
        with self.assertRaises(sqlite3.DatabaseError):
            con.execute("DELETE FROM auditoria")

    def test_diferencas_so_mostram_o_que_mudou(self):
        self.assertEqual(auditoria.diferencas({"a": "1", "b": "2"}, {"a": "1", "b": "3"}), {"b": {"de": "2", "para": "3"}})


class TestUsuarios(unittest.TestCase):
    def setUp(self):
        self.con = abrir_banco(":memory:")

    def test_cria_e_entra(self):
        usuarios.criar(self.con, "Ana", "Ana Souza", "senha-segura-1", "digitador", "faturamento")
        u = usuarios.entrar(self.con, "ana", "senha-segura-1")
        self.assertEqual((u.login, u.perfil, u.setor), ("ana", "digitador", "FATURAMENTO"))
        self.assertFalse(u.ve_todos_os_setores)

    def test_senha_errada_e_login_inexistente_dao_a_mesma_resposta(self):
        usuarios.criar(self.con, "ana", "Ana", "senha-segura-1", "analista")
        for login, senha in (("ana", "outra-senha-1"), ("fulano", "senha-segura-1")):
            with self.assertRaises(usuarios.AcessoRecusado) as ctx:
                usuarios.entrar(self.con, login, senha)
            self.assertEqual(str(ctx.exception), "Login ou senha incorretos.")

    def test_senha_curta_e_login_repetido(self):
        with self.assertRaises(usuarios.ErroUsuario):
            usuarios.criar(self.con, "ana", "Ana", "curta", "analista")
        usuarios.criar(self.con, "ana", "Ana", "senha-segura-1", "analista")
        with self.assertRaises(usuarios.ErroUsuario):
            usuarios.criar(self.con, "ANA", "Outra", "senha-segura-2", "analista")

    def test_digitador_precisa_de_setor(self):
        with self.assertRaises(usuarios.ErroUsuario):
            usuarios.criar(self.con, "ana", "Ana", "senha-segura-1", "digitador")

    def test_revogar_bloqueia_o_acesso(self):
        usuarios.criar(self.con, "adm", "Adm", "senha-segura-1", "administrador")
        usuarios.criar(self.con, "ana", "Ana", "senha-segura-1", "analista")
        usuarios.definir_ativo(self.con, "ana", False, "adm")
        with self.assertRaises(usuarios.AcessoRecusado):
            usuarios.entrar(self.con, "ana", "senha-segura-1")
        usuarios.definir_ativo(self.con, "ana", True, "adm")
        self.assertEqual(usuarios.entrar(self.con, "ana", "senha-segura-1").login, "ana")

    def test_nunca_revoga_o_ultimo_administrador(self):
        usuarios.criar(self.con, "adm", "Adm", "senha-segura-1", "administrador")
        with self.assertRaises(usuarios.ErroUsuario):
            usuarios.definir_ativo(self.con, "adm", False, "adm")

    def test_trocar_e_redefinir_senha(self):
        usuarios.criar(self.con, "adm", "Adm", "senha-segura-1", "administrador")
        usuarios.trocar_senha(self.con, "adm", "senha-segura-1", "senha-nova-22")
        self.assertEqual(usuarios.entrar(self.con, "adm", "senha-nova-22").login, "adm")
        usuarios.redefinir_senha(self.con, "adm", "senha-do-adm-33", "adm")
        self.assertEqual(usuarios.entrar(self.con, "adm", "senha-do-adm-33").login, "adm")

    def test_senha_nunca_fica_em_texto_nem_na_auditoria(self):
        usuarios.criar(self.con, "adm", "Adm", "senha-segura-1", "administrador")
        linha = self.con.execute("SELECT * FROM usuario").fetchone()
        self.assertNotIn("senha-segura-1", " ".join(str(v) for v in tuple(linha)))
        texto = " ".join(str(tuple(r)) for r in self.con.execute("SELECT * FROM auditoria"))
        self.assertNotIn("senha-segura-1", texto)


if __name__ == "__main__":
    unittest.main()
