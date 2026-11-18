"""Estoque de números de APAC do Beta: importar os TXT por mês, entregar por tipo e mês, devolver, travar e avisar. Só números inventados."""
from __future__ import annotations

import shutil
import tempfile
import threading
import unittest
from pathlib import Path

from ficha.servicos import estoque, usuarios
from ficha.ui.ponte import Ponte
from tests_ficha.base import COMPETENCIA, BaseFicha, texto_da_secretaria


class BaseEstoque(BaseFicha):
    def setUp(self):
        super().setUp()
        self.con.execute("DELETE FROM numero")           # cada teste monta o estoque que precisa
        self.pasta = Path(tempfile.mkdtemp())
        self.addCleanup(lambda: shutil.rmtree(self.pasta, ignore_errors=True))

    def arquivo(self, nome: str, titulo: str, mes: str, quinto: str, primeiro: int, ultimo: int, com_cabecalho: bool = True) -> dict:
        numeros = [self.numero(quinto, s, mes) for s in range(primeiro, ultimo + 1)]
        texto = texto_da_secretaria(titulo, mes, numeros) if com_cabecalho else "\n".join(numeros) + "\n"
        caminho = self.pasta / nome
        caminho.write_text(texto, encoding="utf-8")
        return {"caminho": str(caminho)}


class TestImportar(BaseEstoque):
    def test_previa_nao_grava_e_importar_grava_no_mes_do_cabecalho(self):
        item = self.arquivo("oci.txt", "APAC OCI", "202606", "7", 1, 10)
        [p] = estoque.previa(self.con, [item])
        self.assertEqual((p["mes"], p["lidos"], p["novos"], p["importavel"]), ("202606", 10, 10, True))
        self.assertEqual(self.con.execute("SELECT COUNT(*) FROM numero").fetchone()[0], 0)
        r = estoque.importar(self.con, "ceci", [item])
        self.assertEqual(r["total"], 10)
        self.assertEqual([m["competencia"] for m in estoque.meses(self.con)], ["202606"])
        self.assertEqual(estoque.livres(self.con, "202606", "oci"), 10)

    def test_numero_que_ja_existe_nao_entra_de_novo(self):
        estoque.importar(self.con, "ceci", [self.arquivo("a.txt", "APAC OCI", "202606", "7", 1, 10)])
        [p] = estoque.previa(self.con, [self.arquivo("b.txt", "APAC OCI", "202606", "7", 6, 15)])
        self.assertEqual((p["novos"], p["existentes"]), (5, 5))
        estoque.importar(self.con, "ceci", [self.arquivo("b.txt", "APAC OCI", "202606", "7", 6, 15)])
        self.assertEqual(estoque.livres(self.con, "202606", "oci"), 15)

    def test_arquivo_ja_utilizada_entra_como_usado(self):
        estoque.importar(self.con, "ceci", [self.arquivo("APAC OCI - JA UTILIZADA.txt", "APAC OCI", "202602", "7", 1, 5)])
        sit = estoque.situacao(self.con, "202602")
        [oci] = sit["tipos"]
        self.assertEqual((oci["livres"], oci["usados_fora"]), (0, 5))
        with self.assertRaises(estoque.SemNumero):
            estoque.reservar(self.con, None, "SAMU", "202602", "oci", "bia")

    def test_arquivo_sem_mes_exige_que_o_mes_seja_escolhido(self):
        item = self.arquivo("solto.txt", "", "202606", "7", 1, 3, com_cabecalho=False)
        [p] = estoque.previa(self.con, [item])
        self.assertFalse(p["importavel"])
        self.assertIn("não diz o mês", p["motivo"])
        with self.assertRaises(estoque.ErroEstoque):
            estoque.importar(self.con, "ceci", [item])
        estoque.importar(self.con, "ceci", [{**item, "mes": "202606"}])
        self.assertEqual(estoque.livres(self.con, "202606", "oci"), 3)

    def test_mes_escolhido_diferente_do_cabecalho_e_recusado(self):
        item = {**self.arquivo("x.txt", "APAC OCI", "202606", "7", 1, 3), "mes": "202607"}
        [p] = estoque.previa(self.con, [item])
        self.assertIn("06/2026", p["motivo"])
        with self.assertRaises(estoque.ErroEstoque):
            estoque.importar(self.con, "ceci", [item])
        self.assertEqual(self.con.execute("SELECT COUNT(*) FROM numero").fetchone()[0], 0)

    def test_numeros_de_varios_tipos_ficam_cada_um_no_seu(self):
        estoque.importar(self.con, "ceci", [
            self.arquivo("oci.txt", "APAC OCI", "202606", "7", 1, 3),
            self.arquivo("comum.txt", "APAC Comum", "202606", "2", 1, 4),
            self.arquivo("aih.txt", "AIH Eletiva", "202606", "5", 1, 1)])
        por = {t["tipo"]: t for t in estoque.situacao(self.con, "202606")["tipos"]}
        self.assertEqual((por["oci"]["livres"], por["comum"]["livres"]), (3, 4))
        self.assertFalse(por["aih_cirurgia"]["entregue"])
        with self.assertRaises(estoque.ErroEstoque):
            estoque.reservar(self.con, None, "SAMU", "202606", "aih_cirurgia", "bia")

    def test_a_importacao_fica_na_auditoria(self):
        estoque.importar(self.con, "ceci", [self.arquivo("oci.txt", "APAC OCI", "202606", "7", 1, 3)])
        linha = self.con.execute("SELECT usuario, entidade, acao FROM auditoria WHERE entidade = 'numeros' ORDER BY id DESC").fetchone()
        self.assertEqual((linha["usuario"], linha["acao"]), ("ceci", "importar"))


class TestReservar(BaseEstoque):
    def setUp(self):
        super().setUp()
        estoque.importar(self.con, "ceci", [
            self.arquivo("jun.txt", "APAC OCI", "202606", "7", 1, 5), self.arquivo("jul.txt", "APAC OCI", "202607", "7", 100, 102)])

    def test_entrega_na_ordem_e_so_do_mes_pedido(self):
        a = estoque.reservar(self.con, None, "faturamento", "202606", "oci", "ana")
        b = estoque.reservar(self.con, None, "SAMU", "202606", "oci", "bia")
        self.assertEqual((a, b), (self.numero("7", 1), self.numero("7", 2)))
        self.assertEqual(estoque.reservar(self.con, None, "SAMU", "202607", "oci", "bia"), self.numero("7", 100, "202607"))

    def test_mes_sem_numero_nao_pega_de_outro_mes(self):
        with self.assertRaises(estoque.SemNumero) as ctx:
            estoque.reservar(self.con, None, "SAMU", "202608", "oci", "bia")
        self.assertIn("08/2026", str(ctx.exception))

    def test_devolver_antes_de_enviar_e_travar_depois(self):
        a = estoque.reservar(self.con, None, "ANA", "202606", "oci", "ana")
        estoque.liberar(self.con, a, "ana")
        self.assertEqual(estoque.estado_do_numero(self.con, a), "livre")
        self.assertEqual(estoque.reservar(self.con, None, "ANA", "202606", "oci", "ana"), a)
        estoque.marcar_enviado(self.con, a, "ana")
        with self.assertRaises(estoque.ErroEstoque):
            estoque.liberar(self.con, a, "ana")
        self.assertEqual(estoque.estado_do_numero(self.con, a), "enviado")

    def test_baixar_sobras_e_usados(self):
        a = estoque.reservar(self.con, None, "ANA", "202606", "oci", "ana")
        usados = estoque.numeros_para_baixar(self.con, "202606", "usados")
        sobras = estoque.numeros_para_baixar(self.con, "202606", "sobras")
        self.assertEqual(usados, [a])
        self.assertEqual(sobras, [self.numero("7", s) for s in range(2, 6)])
        with self.assertRaises(estoque.ErroEstoque):
            estoque.numeros_para_baixar(self.con, "202606", "outra")


class TestAvisos(BaseEstoque):
    def test_aviso_de_estoque_baixo_pelo_maior_entre_20_e_15_por_cento(self):
        estoque.importar(self.con, "ceci", [self.arquivo("oci.txt", "APAC OCI", "202606", "7", 1, 420)])
        [oci] = estoque.situacao(self.con, "202606")["tipos"]
        self.assertEqual(oci["limite"], 63)
        self.con.execute("UPDATE numero SET estado = 'enviado' WHERE rowid <= (SELECT MIN(rowid) + 356 FROM numero)")      # sobram 63: ainda não avisa
        self.assertFalse(estoque.situacao(self.con, "202606")["tipos"][0]["alerta"])
        self.con.execute("UPDATE numero SET estado = 'enviado' WHERE rowid = (SELECT MIN(rowid) + 357 FROM numero)")       # sobram 62
        sit = estoque.situacao(self.con, "202606")
        self.assertTrue(sit["tipos"][0]["alerta"])
        self.assertIn("Estoque baixo de OCI (7) em 06/2026", sit["mensagens"][0])

    def test_poucos_importados_usam_o_minimo_de_20(self):
        estoque.importar(self.con, "ceci", [self.arquivo("c.txt", "APAC Comum", "202606", "2", 1, 150)])
        self.assertEqual(estoque.situacao(self.con, "202606")["tipos"][0]["limite"], 23)
        estoque.importar(self.con, "ceci", [self.arquivo("d.txt", "APAC OCI", "202606", "7", 1, 40)])
        por = {t["tipo"]: t for t in estoque.situacao(self.con, "202606")["tipos"]}
        self.assertEqual(por["oci"]["limite"], 20)

    def test_mes_sem_nenhum_numero_avisa(self):
        self.assertIn("Nenhum número de APAC de 06/2026", estoque.mensagens(self.con, "202606")[0])


class TestPelaPonte(BaseEstoque):
    def setUp(self):
        super().setUp()
        self.escolhas = {}
        self.ponte = Ponte(banco=self.con, dialogo=lambda modo, sugestao, tipo, ext: self.escolhas.get(modo))
        self.ponte._usuario = self.analista

    def test_escolher_previa_e_importar(self):
        item = self.arquivo("oci.txt", "APAC OCI", "202606", "7", 1, 8)
        self.escolhas["abrir_varios"] = [item["caminho"]]
        r = self.ponte.numeros_escolher()
        self.assertTrue(r["ok"])
        self.assertEqual(r["previa"][0]["novos"], 8)
        self.assertEqual(self.ponte.numeros_importar(r["itens"])["total"], 8)
        resumo = self.ponte.numeros_resumo("202606")
        self.assertEqual(resumo["situacao"]["tipos"][0]["livres"], 8)
        self.assertTrue(resumo["pode_importar"])

    def test_cancelar_a_escolha_nao_faz_nada(self):
        self.assertTrue(self.ponte.numeros_escolher()["cancelado"])

    def test_baixar_grava_um_numero_por_linha(self):
        estoque.importar(self.con, "ceci", [self.arquivo("oci.txt", "APAC OCI", "202606", "7", 1, 3)])
        destino = self.pasta / "sobras.txt"
        self.escolhas["salvar"] = str(destino)
        self.assertEqual(self.ponte.numeros_baixar("202606", "sobras")["total"], 3)
        self.assertEqual(destino.read_text(encoding="utf-8").split(), [self.numero("7", s) for s in (1, 2, 3)])

    def test_digitador_ve_mas_nao_importa_e_master_nao_ve(self):
        self.ponte._usuario = self.ana
        self.assertTrue(self.ponte.numeros_resumo()["ok"])
        self.assertFalse(self.ponte.numeros_resumo()["pode_importar"])
        for chamada in (self.ponte.numeros_escolher, lambda: self.ponte.numeros_importar([]), lambda: self.ponte.numeros_baixar("202606", "sobras")):
            self.assertFalse(chamada()["ok"])
        self.ponte._usuario = usuarios.criar(self.con, "mestre", "Mestre", "senha-segura-1", "master")
        self.assertFalse(self.ponte.numeros_resumo()["ok"])

    def test_painel_avisa_so_o_analista(self):
        from ficha.servicos import painel

        self.assertTrue(painel.montar(self.con, self.analista, COMPETENCIA)["avisos_numeracao"])
        self.assertEqual(painel.montar(self.con, self.ana, COMPETENCIA)["avisos_numeracao"], [])


class TestConcorrencia(unittest.TestCase):
    def test_varias_conexoes_ao_mesmo_tempo_nunca_repetem_numero(self):
        from ficha.dados import abrir_banco

        with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tmp:
            caminho = Path(tmp) / "ficha.db"
            base = abrir_banco(caminho)
            numeros = []
            for sequencia in range(1, 201):
                b = f"3326{'7'}{sequencia:07d}"
                numeros.append(b + str((int(b) % 11) % 10))
            arquivo = Path(tmp) / "oci.txt"
            arquivo.write_text(texto_da_secretaria("APAC OCI", COMPETENCIA, numeros), encoding="utf-8")
            estoque.importar(base, "adm", [{"caminho": str(arquivo)}])
            base.close()
            recebidos: list = []
            erros: list = []

            def trabalhador():
                con = abrir_banco(caminho)
                try:
                    for _ in range(20):
                        recebidos.append(estoque.reservar(con, None, "FATURAMENTO", COMPETENCIA, "oci", "ana"))
                except Exception as erro:  # noqa: BLE001
                    erros.append(erro)
                finally:
                    con.close()

            threads = [threading.Thread(target=trabalhador) for _ in range(8)]
            for t in threads:
                t.start()
            for t in threads:
                t.join()
        self.assertEqual(erros, [])
        self.assertEqual(len(recebidos), 160)
        self.assertEqual(len(set(recebidos)), 160, "números repetidos")


if __name__ == "__main__":
    unittest.main()
