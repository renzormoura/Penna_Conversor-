"""Ponte da tela HTML do Penna Master: entrada, painel, ações, cadastros, masters, relé e preferências."""
from __future__ import annotations

import json
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from penna.secretaria.rele import ClienteRele
from penna.services import master as servico
from penna.ui.master.web.ponte import Ponte
from tests.test_master import CUSTO, SENHA, SENHA_FINAL, SENHA_SETOR, URL, ReleCompleto, planilha

SUPERFICIE = {
    "adicionar_master", "backup_cofre", "cadastrar_setor", "conferir", "criar_cofre", "definir_conexao", "descartar_dados_antigos", "definir_tema", "entrar", "escolher_cofre_recebido",
    "estado", "exportar_cofre_final", "fechar_e_publicar", "lancar_dados_antigos", "ler_dados_antigos", "masters", "nova_credencial", "painel", "preferencias", "reabrir", "rele",
    "remover_master", "restaurar_cofre", "sair", "salvar_e_testar_rele", "saudacao", "trocar_senha",
}


class _Base(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.raiz = Path(self._tmp.name)
        self.escolhas = []          # o que a "caixa de arquivo" devolve, na ordem das chamadas
        self.pedidos = []
        self.ponte = Ponte(pasta=self.raiz / "master", dialogo=self.dialogo)
        # o custo baixo só vale nos testes: o serviço usa o padrão se não receber custo
        patcher = mock.patch.object(servico, "criar_cofre", wraps=self._criar_com_custo)
        patcher.start()
        self.addCleanup(patcher.stop)
        self._original_abrir = servico.abrir_cofre

    def _criar_com_custo(self, nome, senha, *, url="", pasta=None, custo=None):
        return _criar_original(nome, senha, url=url, pasta=pasta, custo=CUSTO)

    def dialogo(self, modo, sugestao, tipo, extensao):
        self.pedidos.append((modo, sugestao, tipo, extensao))
        return self.escolhas.pop(0) if self.escolhas else None

    def criar(self, nome="ana"):
        r = self.ponte.criar_cofre(nome, SENHA, SENHA, URL)
        self.assertTrue(r["ok"], r)
        self.rele = ReleCompleto(r["hash"])
        self.ponte._cliente = ClienteRele(URL, self.ponte._sessao.cofre.token_de(nome), transporte=self.rele)
        return r


_criar_original = servico.criar_cofre


class TestSuperficie(unittest.TestCase):
    def test_so_o_combinado_fica_exposto_a_pagina(self):
        publicos = {n for n in dir(Ponte) if not n.startswith("_")}
        self.assertEqual(publicos, SUPERFICIE)
        self.assertEqual({n for n in vars(Ponte(pasta=Path("x"))) if not n.startswith("_")}, set(), "nenhum atributo público: o estado fica privado")


class TestEntrada(_Base):
    def test_primeiro_acesso_e_senhas_diferentes(self):
        self.assertFalse(self.ponte.estado()["tem_cofre"])
        r = self.ponte.criar_cofre("ana", SENHA, "outra", URL)
        self.assertEqual((r["ok"], r["erro"]), (False, "As senhas não conferem."))
        self.assertFalse(self.ponte.estado()["tem_cofre"])
        r = self.criar()
        self.assertEqual((r["usuario"]["nome"], r["usuario"]["papel"], r["usuario"]["tem_url"]), ("ana", "analista", True))
        self.assertEqual(len(r["hash"]), 64)
        estado = self.ponte.estado()
        self.assertTrue(estado["tem_cofre"])
        self.assertEqual(estado["usuario"]["nome"], "ana")

    def test_entrar_sair_e_senha_errada(self):
        self.criar()
        self.ponte.sair()
        self.assertEqual(self.ponte.painel()["erro"], "Entre com a sua senha primeiro.")
        r = self.ponte.entrar("senha errada bem longa")
        self.assertEqual((r["ok"], r["erro"]), (False, "Senha incorreta."))
        self.assertTrue(self.ponte.entrar(SENHA)["ok"])
        self.assertEqual(self.ponte.estado()["usuario"]["nome"], "ana")

    def test_saudacao_leva_o_primeiro_nome_e_nao_repete(self):
        self.criar("Ana Souza")
        vistas = [self.ponte.saudacao()["texto"] for _ in range(6)]
        self.assertTrue(all("Ana" in t and "Souza" not in t for t in vistas))
        self.assertTrue(all(a != b for a, b in zip(vistas, vistas[1:])))

    def test_erro_inesperado_vira_mensagem_sem_traceback(self):
        self.criar()
        with mock.patch.object(servico, "dados_gerais", side_effect=RuntimeError("boom")), self.assertLogs("penna.master", "ERROR"):
            r = self.ponte.painel()
        self.assertEqual((r["ok"], r["erro"]), (False, "Erro inesperado: boom"))

    def test_toda_resposta_e_json(self):
        self.criar()
        for r in (self.ponte.estado(), self.ponte.masters(), self.ponte.rele(), self.ponte.preferencias(), self.ponte.painel()):
            json.dumps(r)


class TestFluxoDoAnalista(_Base):
    def setUp(self):
        super().setUp()
        self.criar()
        self.escolhas += [str(self.raiz / "FATURAMENTO.cred")]
        r = self.ponte.cadastrar_setor("faturamento", SENHA_SETOR, SENHA_SETOR)
        self.assertTrue(r["ok"], r)
        from penna.secretaria import credencial
        from penna.services import secretaria as envio
        self.cred = credencial.abrir((self.raiz / "FATURAMENTO.cred").read_bytes(), SENHA_SETOR)
        envio.enviar_resumo(self.cred, envio.preparar_resumo(planilha(6), "202606"), lambda *_: None, pasta=self.raiz / "s",
                            cliente=ClienteRele(URL, self.cred.token, transporte=self.rele))

    def test_cadastrar_setor_pede_o_destino_e_valida(self):
        self.assertEqual(self.pedidos[-1], ("salvar", "FATURAMENTO.cred", "Credencial do setor", "cred"))
        self.assertEqual(self.ponte.cadastrar_setor("SAMU", SENHA_SETOR, SENHA_SETOR)["erro"], "Escolha onde salvar a credencial do setor.")
        self.assertEqual(self.ponte.cadastrar_setor("SAMU", SENHA_SETOR, "x")["erro"], "As senhas não conferem.")
        self.escolhas.append(str(self.raiz / "S.cred"))
        self.assertIn("código do setor", self.ponte.cadastrar_setor("samu com espaço", SENHA_SETOR, SENHA_SETOR)["erro"])

    def test_painel_conferir_fechar_e_reabrir(self):
        t = self.ponte.painel()["painel"]
        linha = next(s for s in t["setores"] if s["setor"] == "FATURAMENTO")
        self.assertEqual((linha["estado"], linha["acoes"]["fechar"]), ("enviada", True))
        c = self.ponte.conferir("FATURAMENTO", "202606")["conferencia"]
        self.assertEqual((c["setor"], c["apacs"], c["situacao"]), ("FATURAMENTO", "6", "Recebida"))
        self.assertTrue(self.ponte.fechar_e_publicar("FATURAMENTO", "202606")["ok"])
        t = self.ponte.painel()["painel"]
        self.assertEqual(t["fechamento"]["fechados"], 1)
        self.assertTrue(self.ponte.reabrir("FATURAMENTO", "202606")["ok"])
        self.assertEqual(self.ponte.painel()["painel"]["fechamento"]["fechados"], 0)

    def test_dados_antigos_ler_e_lancar_varios_meses(self):
        from tests.test_master import planilha as plan
        a, b = self.raiz / "mar.xlsx", self.raiz / "abr.xlsx"
        plan(10).assign(Competencia="202603").to_excel(a, index=False)
        plan(7).assign(Competencia="202604").to_excel(b, index=False)
        ruim = self.raiz / "ruim.txt"
        ruim.write_text("não é APAC", encoding="utf-8")
        self.escolhas.append([str(a), str(b), str(ruim)])
        r = self.ponte.ler_dados_antigos()
        self.assertTrue(r["ok"], r)
        self.assertEqual(self.pedidos[-1][0], "abrir_varios")
        self.assertEqual(r["setores"], ["FATURAMENTO"])
        bons = [i for i in r["itens"] if not i.get("erro")]
        self.assertEqual([(i["rotulo"], i["apacs"], i["formato"]) for i in bons], [("março de 2026", 10, "Excel"), ("abril de 2026", 7, "Excel")])
        self.assertEqual([i["nome"] for i in r["itens"] if i.get("erro")], ["ruim.txt"])
        self.assertNotIn("conteudo", json.dumps(r), "o resumo fica no Python; a página só vê os números")
        pedido = [{"id": i["id"], "setor": "FATURAMENTO"} for i in bons]
        self.assertFalse(self.ponte.lancar_dados_antigos([{"id": "x9", "setor": "FATURAMENTO"}])["ok"])
        self.assertFalse(self.ponte.lancar_dados_antigos([])["ok"])
        res = self.ponte.lancar_dados_antigos(pedido)
        self.assertTrue(res["ok"], res)
        self.assertEqual([x["ok"] for x in res["resultados"]], [True, True])
        self.assertEqual(self.rele.est[("FATURAMENTO", "202604")]["estado"], "fechada")
        # já lançados: não dá para lançar duas vezes o mesmo item lido
        self.assertFalse(self.ponte.lancar_dados_antigos(pedido)["ok"])
        # entra no painel
        self.assertIn("202604", [x["cmpt"] for x in self.ponte.painel()["painel"]["fechados"]])

    def test_dados_antigos_offline_e_cancelar(self):
        self.escolhas.append(None)
        self.assertEqual(self.ponte.ler_dados_antigos()["itens"], [])
        self.ponte.definir_conexao(False)
        self.assertIn("offline", self.ponte.lancar_dados_antigos([{"id": "a1", "setor": "FATURAMENTO"}])["erro"])

    def test_offline_nao_fala_com_o_rele_e_mantem_o_que_ja_foi_lido(self):
        self.assertTrue(self.ponte.estado()["online"])
        antes_painel = self.ponte.painel()["painel"]
        self.assertEqual(self.ponte.definir_conexao(False)["online"], False)
        self.assertFalse(self.ponte.estado()["online"])
        chamadas = len(self.rele.chamadas)
        # atualizar offline reaproveita a última leitura
        self.assertEqual(self.ponte.painel(atualizar=True)["painel"], antes_painel)
        for r in (self.ponte.conferir("FATURAMENTO", "202606"), self.ponte.fechar_e_publicar("FATURAMENTO", "202606"),
                  self.ponte.reabrir("FATURAMENTO", "202606"), self.ponte.nova_credencial("FATURAMENTO", SENHA_SETOR, SENHA_SETOR),
                  self.ponte.adicionar_master("bia", SENHA_FINAL, SENHA_FINAL), self.ponte.salvar_e_testar_rele(URL)):
            self.assertFalse(r["ok"])
            self.assertIn("offline", r["erro"])
        self.assertEqual(len(self.rele.chamadas), chamadas)
        self.assertTrue(self.ponte.definir_conexao(True)["online"])
        self.assertTrue(self.ponte.fechar_e_publicar("FATURAMENTO", "202606")["ok"])

    def test_offline_sem_nada_lido_explica_e_sair_volta_a_online(self):
        self.ponte.definir_conexao(False)
        self.assertIn("offline", self.ponte.painel()["erro"])
        self.ponte.sair()
        self.assertTrue(self.ponte.estado()["online"])

    def test_troca_de_competencia_nao_volta_ao_rele(self):
        self.ponte.painel()
        antes = len(self.rele.chamadas)
        self.assertEqual(self.ponte.painel("202606", atualizar=False)["painel"]["cmpt"], "202606")
        self.assertEqual(len(self.rele.chamadas), antes)

    def test_erros_do_servico_chegam_como_texto(self):
        self.assertIn("não enviou", self.ponte.fechar_e_publicar("SAMU", "202606")["erro"])
        self.assertIn("relé", self.ponte.conferir("SAMU", "202606")["erro"].lower())
        self.rele.online = False
        self.assertIn("Sem conexão", self.ponte.painel()["erro"])

    def test_nova_credencial(self):
        self.escolhas.append(str(self.raiz / "nova.cred"))
        self.assertTrue(self.ponte.nova_credencial("FATURAMENTO", "outra senha do setor 2", "outra senha do setor 2", True)["ok"])
        self.assertEqual(self.ponte.nova_credencial("FATURAMENTO", "x", "x")["erro"], "Escolha onde salvar a credencial do setor.")

    def test_masters_adicionar_trocar_senha_e_remover(self):
        r = self.ponte.adicionar_master("bia", SENHA_FINAL, SENHA_FINAL)
        self.assertEqual([(m["nome"], m["papel"]) for m in r["masters"]], [("ana", "analista"), ("bia", "analista")])
        self.assertTrue(self.ponte.trocar_senha("bia", "nova senha da bia bem longa", "nova senha da bia bem longa")["ok"])
        self.assertEqual(self.ponte.trocar_senha("bia", "a", "b")["erro"], "As senhas não conferem.")
        r = self.ponte.remover_master("bia")
        self.assertEqual([m["nome"] for m in r["masters"]], ["ana"])
        self.assertIn("não pode remover", self.ponte.remover_master("ana")["erro"])

    def test_rele_mostra_o_hash_e_salva_e_testa(self):
        r = self.ponte.rele()
        self.assertEqual((r["url"], len(r["hash"])), (URL, 64))
        r = self.ponte.salvar_e_testar_rele(URL + "x")
        self.assertIn("reconheceu", r["mensagem"])
        self.assertEqual(self.ponte.salvar_e_testar_rele("http://sem-https.test/exec")["ok"], False)

    def test_backup_pede_o_destino(self):
        self.assertEqual(self.ponte.backup_cofre()["erro"], "Escolha onde salvar o backup.")
        self.escolhas.append(str(self.raiz / "bk" / "cofre.json"))
        self.assertTrue(self.ponte.backup_cofre()["ok"])
        self.assertTrue((self.raiz / "bk" / "cofre.json").exists())


class TestMasterFinalPelaPonte(_Base):
    def setUp(self):
        super().setUp()
        self.criar()
        self.ponte.adicionar_master("diretoria", SENHA_FINAL, SENHA_FINAL, final=True)
        self.escolhas.append(str(self.raiz / "entrega" / "cofre.json"))
        self.assertTrue(self.ponte.exportar_cofre_final()["ok"])
        self.final = Ponte(pasta=self.raiz / "pasta_final", dialogo=self.dialogo)
        self.escolhas.append(str(self.raiz / "entrega" / "cofre.json"))
        self.caminho = self.final.escolher_cofre_recebido()["caminho"]

    def test_final_abre_o_cofre_entregue_e_so_consulta(self):
        self.assertEqual(self.pedidos[-1][0], "abrir")
        r = self.final.restaurar_cofre(self.caminho, SENHA_FINAL)
        self.assertEqual((r["ok"], r["usuario"]["papel"], r["usuario"]["analista"]), (True, "final", False))
        self.final._cliente = ClienteRele(URL, self.final._sessao.cofre.token_de("diretoria"), transporte=self.rele)
        t = self.final.painel()["painel"]
        self.assertFalse(t["analista"])
        self.assertTrue(t["vazio"])
        for chamada in (lambda: self.final.conferir("A", "202606"), lambda: self.final.fechar_e_publicar("A", "202606"),
                        lambda: self.final.reabrir("A", "202606"), lambda: self.final.exportar_cofre_final(),
                        lambda: self.final.adicionar_master("x", SENHA, SENHA), lambda: self.final.backup_cofre(),
                        lambda: self.final.cadastrar_setor("SAMU", SENHA_SETOR, SENHA_SETOR)):
            self.assertEqual(chamada()["erro"], "Esta ação é só do master analista.")
        self.assertTrue(self.final.trocar_senha("diretoria", "senha nova da diretoria", "senha nova da diretoria")["ok"])
        self.assertFalse(self.final.trocar_senha("ana", "senha nova da ana", "senha nova da ana")["ok"], "o arquivo do final nem tem o analista")

    def test_senha_do_analista_nao_abre_o_arquivo_do_final(self):
        self.assertEqual(self.final.restaurar_cofre(self.caminho, SENHA)["ok"], False)


class TestPreferencias(_Base):
    def test_tema_padrao_escuro_grava_e_valida(self):
        self.assertEqual(self.ponte.preferencias()["tema"], "escuro")
        self.assertTrue(self.ponte.definir_tema("claro")["ok"])
        self.assertEqual(Ponte(pasta=self.raiz / "master").preferencias()["tema"], "claro")
        self.assertEqual(self.ponte.definir_tema("roxo")["erro"], "Tema desconhecido.")
        (self.raiz / "master" / "preferencias.json").write_text("{lixo", encoding="utf-8")
        self.assertEqual(self.ponte.preferencias()["tema"], "escuro")


if __name__ == "__main__":
    unittest.main()
