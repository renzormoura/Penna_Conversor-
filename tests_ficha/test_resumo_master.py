"""Perfil Master: só recebe os totais que o analista envia."""
from __future__ import annotations

import json
import sqlite3
import unittest

from ficha.dados import abrir_banco, esquema
from ficha.servicos import fichas, resumo_master, usuarios
from ficha.ui.ponte import MASTER_PODE, Ponte
from tests_ficha.base import COMPETENCIA, BaseFicha


class TestMigracaoDoPerfil(unittest.TestCase):
    def test_banco_antigo_ganha_o_perfil_sem_perder_usuarios(self):
        con = sqlite3.connect(":memory:")
        con.row_factory = sqlite3.Row
        con.executescript("BEGIN;\n" + esquema.MIGRACOES[0] + "\nPRAGMA user_version = 1;\nCOMMIT;")
        con.execute("INSERT INTO usuario (login, nome, perfil, setor, sal, hash, criado_em) VALUES ('ana', 'Ana', 'digitador', 'SAMU', 'aa', 'bb', 'x')")
        con.commit()
        self.assertEqual(esquema.migrar(con), len(esquema.MIGRACOES))
        linha = con.execute("SELECT login, perfil, setor, sal, hash FROM usuario").fetchone()
        self.assertEqual(tuple(linha), ("ana", "digitador", "SAMU", "aa", "bb"))
        con.execute("INSERT INTO usuario (login, nome, perfil, sal, hash, criado_em) VALUES ('mas', 'Mas', 'master', 'a', 'b', 'x')")
        with self.assertRaises(sqlite3.IntegrityError):
            con.execute("INSERT INTO usuario (login, nome, perfil, sal, hash, criado_em) VALUES ('z', 'Z', 'qualquer', 'a', 'b', 'x')")

    def test_login_continua_unico(self):
        con = abrir_banco(":memory:")
        usuarios.criar(con, "mas", "Master", "senha-segura-1", "master")
        with self.assertRaises(usuarios.ErroUsuario):
            usuarios.criar(con, "mas", "Outro", "senha-segura-1", "analista")


class TestResumo(BaseFicha):
    def setUp(self):
        super().setUp()
        self.master = usuarios.criar(self.con, "mas", "Master", "senha-segura-1", "master")
        for i in range(3):
            fichas.salvar(self.con, self.ana, self.entrada(self.paciente(nome=f"PESSOA RESUMO {i}")))
        fichas.salvar(self.con, self.samu, self.entrada(self.paciente(nome="PESSOA RESUMO SAMU")))

    def test_totais_por_setor_e_procedimentos(self):
        r = resumo_master.montar(self.con, COMPETENCIA, {"0905010035": "OCI AVALIACAO INICIAL EM OFTALMOLOGIA"})
        self.assertEqual(r["total_fichas"], 4)
        self.assertEqual({s["setor"]: s["total"] for s in r["setores"]}, {"FATURAMENTO": 3, "SAMU": 1})
        principal = next(p for p in r["procedimentos"] if p["codigo"] == "0905010035")
        self.assertEqual((principal["total"], principal["nome"]), (4, "OCI AVALIACAO INICIAL EM OFTALMOLOGIA"))
        secundarios = sum(1 for s in self.pacote["secundarios"])
        self.assertEqual(r["total_procedimentos"], 4 + 4 * secundarios)
        self.assertEqual(r["serie"][-1]["total"], 4)

    def test_nada_de_paciente_no_resumo(self):
        texto = json.dumps(resumo_master.montar(self.con, COMPETENCIA), ensure_ascii=False)
        self.assertNotIn("PESSOA RESUMO", texto)
        for chave in ("cpf", "cns", "mae", "nascimento", "numero_apac"):
            self.assertNotIn(f'"{chave}"', texto)

    def test_descartada_nao_conta(self):
        outra = fichas.salvar(self.con, self.ana, self.entrada(self.paciente(nome="PESSOA DESCARTADA")))
        fichas.descartar(self.con, self.ana, outra["ficha"]["id"])
        self.assertEqual(resumo_master.montar(self.con, COMPETENCIA)["total_fichas"], 4)

    def test_so_analista_ou_administrador_envia(self):
        for quem in (self.ana, self.master):
            with self.assertRaises(usuarios.AcessoRecusado):
                resumo_master.enviar(self.con, quem, COMPETENCIA)
        resumo_master.enviar(self.con, self.analista, COMPETENCIA)
        resumo_master.enviar(self.con, self.adm, COMPETENCIA)

    def test_master_ve_a_foto_do_envio_e_nao_o_que_mudou_depois(self):
        self.assertIsNone(resumo_master.ultimo(self.con, COMPETENCIA))
        resumo_master.enviar(self.con, self.analista, COMPETENCIA)
        fichas.salvar(self.con, self.ana, self.entrada(self.paciente(nome="PESSOA DEPOIS DO ENVIO")))
        visto = resumo_master.ultimo(self.con, COMPETENCIA)
        self.assertEqual((visto["total_fichas"], visto["enviado_por"]), (4, "ceci"))
        self.assertEqual(resumo_master.montar(self.con, COMPETENCIA)["total_fichas"], 5)
        resumo_master.enviar(self.con, self.analista, COMPETENCIA)
        self.assertEqual(resumo_master.ultimo(self.con, COMPETENCIA)["total_fichas"], 5)
        self.assertEqual(resumo_master.competencias_enviadas(self.con), [COMPETENCIA])
        self.assertEqual(len(resumo_master.envios(self.con)), 2)

    def test_envio_fica_na_auditoria_so_com_totais(self):
        resumo_master.enviar(self.con, self.analista, COMPETENCIA)
        linha = self.con.execute("SELECT * FROM auditoria WHERE entidade = 'resumo'").fetchone()
        self.assertEqual((linha["usuario"], linha["acao"]), ("ceci", "enviar"))
        self.assertNotIn("PESSOA", str(tuple(linha)))


class TestPonteDoMaster(BaseFicha):
    def setUp(self):
        super().setUp()
        usuarios.criar(self.con, "mas", "Master", "senha-segura-1", "master")
        fichas.salvar(self.con, self.ana, self.entrada(self.paciente(nome="PESSOA PONTE MASTER")))
        self.analise = Ponte(banco=self.con)
        self.analise.entrar("ceci", "senha-segura-1")
        self.ponte = Ponte(banco=self.con)
        self.ponte.entrar("mas", "senha-segura-1")

    def test_master_entra_e_a_tela_sabe_quem_ele_e(self):
        usuario = self.ponte.estado()["usuario"]
        self.assertEqual((usuario["perfil"], usuario["master"], usuario["ve_todos"], usuario["administra"], usuario["reabre"]),
                         ("master", True, False, False, False))

    def test_sem_envio_nao_ha_nada_para_ver(self):
        r = self.ponte.resumo_master()
        self.assertTrue(r["ok"])
        self.assertEqual((r["enviado"], r["competencias"]), (None, []))
        self.assertNotIn("previa", r)

    def test_depois_do_envio_ele_ve_so_os_totais(self):
        self.assertTrue(self.analise.enviar_resumo_master(COMPETENCIA)["ok"])
        r = self.ponte.resumo_master()
        self.assertEqual((r["competencia"], r["enviado"]["total_fichas"]), (COMPETENCIA, 1))
        self.assertNotIn("previa", r)
        self.assertNotIn("envios", r)
        self.assertNotIn("PESSOA PONTE MASTER", json.dumps(r, ensure_ascii=False))

    def test_analista_ve_a_previa_e_os_envios(self):
        r = self.analise.resumo_master(COMPETENCIA)
        self.assertEqual((r["previa"]["total_fichas"], r["enviado"], r["envios"]), (1, None, []))

    def test_master_nao_envia_e_nao_chama_mais_nada(self):
        self.assertFalse(self.ponte.enviar_resumo_master(COMPETENCIA)["ok"])
        publicos = [n for n in dir(Ponte) if not n.startswith("_") and callable(getattr(Ponte, n)) and n not in MASTER_PODE]
        self.assertTrue(publicos)
        for nome in publicos:
            r = getattr(self.ponte, nome)()
            self.assertFalse(r["ok"], nome)
            self.assertIn("Master", r["erro"], nome)

    def test_as_chamadas_liberadas_existem(self):
        self.assertEqual({n for n in MASTER_PODE if not hasattr(Ponte, n)}, set())


if __name__ == "__main__":
    unittest.main()
