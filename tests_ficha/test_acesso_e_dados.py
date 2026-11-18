"""Banco, auditoria e usuários."""
from __future__ import annotations

import os
import sqlite3
import tempfile
import unittest
from pathlib import Path

from ficha.dados import abrir_banco, esquema, esquema_pg, transacao
from ficha.servicos import auditoria, usuarios

NO_POSTGRES = bool(os.environ.get("PENNA_TESTE_PG"))      # a mesma bateria roda também no PostgreSQL
ERRO_DO_BANCO = (sqlite3.DatabaseError, ) if not NO_POSTGRES else (Exception, )


class TestBanco(unittest.TestCase):
    def test_migracao_cria_as_tabelas_e_a_versao(self):
        con = abrir_banco(":memory:")
        if NO_POSTGRES:
            tabelas = {r[0] for r in con.execute("SELECT table_name FROM information_schema.tables WHERE table_schema = current_schema()")}
            versao = con.execute("SELECT MAX(versao) FROM esquema_versao").fetchone()[0]
        else:
            tabelas = {r[0] for r in con.execute("SELECT name FROM sqlite_master WHERE type = 'table'")}
            versao = con.execute("PRAGMA user_version").fetchone()[0]
        self.assertTrue({"paciente", "ficha", "faixa", "numero_apac", "auditoria", "usuario", "lote", "resumo_master"} <= tabelas)
        self.assertEqual(versao, len(esquema_pg.MIGRACOES_PG if NO_POSTGRES else esquema.MIGRACOES))

    @unittest.skipIf(NO_POSTGRES, "arquivo SQLite")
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
        with self.assertRaises(ERRO_DO_BANCO):
            con.execute("UPDATE auditoria SET acao = 'x'")
        with self.assertRaises(ERRO_DO_BANCO):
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
