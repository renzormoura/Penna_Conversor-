"""Dados da tela do Penna Master: visão do mês, atividade, painel em JSON e conferência."""
from __future__ import annotations

import json
import unittest

from penna.services import dashboard as d
from penna.services import master as m
from penna.services import painel_master as p
from penna.services.master import Entrada
from tests.test_master import SENHA_FINAL, _Base, nada

AGORA_ISO = "2026-07-03T10:15:00-03:00"


def entrada(setor, cmpt, estado, ver=1, quando=AGORA_ISO, publicado=False):
    return Entrada(setor, cmpt, estado, ver, quando, publicado)


class TestVisaoDoMes(unittest.TestCase):
    RES = {("A", "202606"): {"totais": {"apacs": 10, "qtde": 12}, "linhas": []},
           ("A", "202605"): {"totais": {"apacs": 8, "qtde": 9}, "linhas": []},
           ("B", "202606"): {"totais": {"apacs": 5, "qtde": 5}, "linhas": []}}

    def visao(self, entradas, setores=("A", "B", "C"), cmpt="202606"):
        return d.visao_do_mes(entradas, self.RES, list(setores), cmpt)

    def test_uma_linha_por_setor_e_quem_nao_enviou_fica_aguardando(self):
        v = self.visao([entrada("A", "202606", "fechada", publicado=True), entrada("B", "202606", "enviada"),
                        entrada("A", "202605", "fechada")])
        self.assertEqual([(x.setor, x.estado) for x in v.linhas], [("A", "fechada"), ("B", "enviada"), ("C", d.AGUARDANDO)])
        self.assertEqual((v.fechados, v.em_conferencia, v.para_conferir, v.aguardando), (1, 0, 1, 1))
        self.assertEqual(v.anterior, "202605")

    def test_apacs_e_variacao_sobre_o_mes_anterior(self):
        v = self.visao([entrada("A", "202606", "fechada"), entrada("A", "202605", "fechada")])
        a = v.linhas[0]
        self.assertEqual((a.apacs, a.anterior), (10, 8))
        self.assertAlmostEqual(a.variacao, 25.0)
        self.assertIsNone(v.linhas[2].variacao, "sem envio não há variação")

    def test_reaberta_conta_como_aguardando_o_setor(self):
        v = self.visao([entrada("A", "202606", "reaberta"), entrada("B", "202606", "retificada"), entrada("C", "202606", "em_conferencia")])
        self.assertEqual((v.aguardando, v.para_conferir, v.em_conferencia, v.fechados), (1, 1, 1, 0))

    def test_setor_que_enviou_mas_nao_esta_na_lista_aparece(self):
        v = self.visao([entrada("Z", "202606", "enviada")], setores=("A",))
        self.assertEqual([x.setor for x in v.linhas], ["A", "Z"])

    def test_atividade_do_mais_recente_para_o_mais_antigo(self):
        itens = d.atividades([
            entrada("A", "202606", "fechada", quando="2026-07-02T09:00:00Z"),
            entrada("B", "202606", "retificada", quando="2026-07-03T11:30:00Z"),
            entrada("C", "202606", "enviada", quando="2026-07-01T08:00:00Z"),
        ], limite=2)
        self.assertEqual(itens, [("03/07 11:30", "B", "reenviou jun/26 (retificação)"), ("02/07 09:00", "A", "jun/26 fechada")])


class TestPainelDoMaster(_Base):
    def setUp(self):
        super().setUp()
        self.creds = {s: self.cadastrar(s) for s in ("FATURAMENTO", "FARMACIA", "SAMU")}
        for cmpt in ("202605", "202606"):
            for s, cred in self.creds.items():
                if cmpt == "202606" and s == "SAMU":
                    continue
                self.enviar(cred, cmpt, n=6)
                if cmpt == "202605" or s == "FATURAMENTO":
                    m.fechar_e_publicar(self.sessao, s, cmpt, nada, cliente=self.cliente)
        self.dados = m.dados_gerais(self.sessao, nada, cliente=self.cliente)
        self.setores = self.sessao.cofre.setores()

    def painel(self, cmpt=None, analista=True):
        return p.montar_painel(self.dados, self.setores, cmpt, analista=analista)

    def test_o_painel_e_json_puro(self):
        json.dumps(self.painel())

    def test_competencia_padrao_e_a_mais_recente_e_a_lista_vem_ordenada(self):
        t = self.painel()
        self.assertEqual((t["cmpt"], t["rotulo"], t["anterior"]), ("202606", "junho de 2026", "mai/26"))
        self.assertEqual([c["cmpt"] for c in t["competencias"]], ["202606", "202605"])
        self.assertEqual(self.painel("202605")["cmpt"], "202605")
        self.assertEqual(self.painel("209912")["cmpt"], "202606", "competência desconhecida volta para a mais recente")

    def test_kpis_fechamento_e_setores(self):
        t = self.painel()
        self.assertEqual([k["rotulo"] for k in t["kpis"]], ["APACs", "Procedimentos", "Setores que enviaram", "Acumulado de 2026"])
        self.assertEqual(t["kpis"][2]["valor"], "2 de 3")
        self.assertIn("SAMU", t["kpis"][2]["detalhe"])
        self.assertEqual(t["fechamento"], {"total": 3, "fechados": 1, "em_conferencia": 0, "para_conferir": 1, "aguardando": 1, "faltam": ["SAMU"]})
        por_setor = {s["setor"]: s for s in t["setores"]}
        self.assertEqual(por_setor["FATURAMENTO"]["situacao"], "Fechada")
        self.assertEqual(por_setor["SAMU"]["situacao"], "Aguardando envio")
        self.assertEqual(por_setor["SAMU"]["apacs_texto"], "—")
        self.assertEqual(t["kpis"][3]["valor"], "30", "5 meses... soma dos meses do ano até a competência")

    def test_fechados_listam_cada_setor_em_cada_mes(self):
        f = self.painel()["fechados"]
        self.assertEqual([(x["cmpt"], x["setor"]) for x in f],
                         [("202606", "FATURAMENTO"), ("202605", "FARMACIA"), ("202605", "FATURAMENTO"), ("202605", "SAMU")])
        self.assertEqual(f[0]["mes"], "junho de 2026")
        self.assertEqual(f[0]["apacs"], 6)
        # não depende da competência escolhida na tela
        self.assertEqual(self.painel("202605")["fechados"], f)

    def test_acoes_dependem_da_situacao(self):
        por_setor = {s["setor"]: s["acoes"] for s in self.painel()["setores"]}
        self.assertEqual(por_setor["FATURAMENTO"], {"conferir": True, "fechar": True, "reabrir": True})
        self.assertEqual(por_setor["FARMACIA"], {"conferir": True, "fechar": True, "reabrir": False})
        self.assertEqual(por_setor["SAMU"], {"conferir": False, "fechar": False, "reabrir": False})

    def test_final_nao_tem_acoes_e_ve_so_publicados(self):
        m.novo_master(self.sessao, "diretoria", SENHA_FINAL, papel="final", cliente=self.cliente, custo={"t": 1, "m": 64, "p": 1})
        arquivo = self.raiz / "f.json"
        m.exportar_cofre_final(self.sessao, arquivo)
        final = m.restaurar_cofre(arquivo, SENHA_FINAL, self.raiz / "pf")
        from penna.secretaria.rele import ClienteRele
        from tests.test_master import URL
        cliente = ClienteRele(URL, final.cofre.token_de("diretoria"), transporte=self.rele)
        dados = m.dados_do_final(final, nada, cliente=cliente)
        t = p.montar_painel(dados, dados.setores, None, analista=False)
        self.assertFalse(t["analista"])
        self.assertEqual(t["kpis"][2]["rotulo"], "Setores publicados")
        self.assertTrue(all(not any(s["acoes"].values()) for s in t["setores"]))
        self.assertEqual({s["setor"]: s["situacao"] for s in t["setores"]},
                         {"FATURAMENTO": "Publicado", "FARMACIA": "Aguardando publicação", "SAMU": "Aguardando publicação"})

    def test_graficos_e_atividade(self):
        t = self.painel()
        self.assertEqual([s["rotulo"] for s in t["serie"]], ["mai/26", "jun/26"])
        self.assertTrue(t["faixas"] and t["sexos"] and t["procedimentos"])
        self.assertEqual(len(t["atividade"]), 4)
        self.assertFalse(t["vazio"])

    def test_sem_nenhum_envio(self):
        t = p.montar_painel(m.DadosGerais([], {}, [], []), ["A", "B"], None, analista=True)
        self.assertTrue(t["vazio"])
        self.assertEqual((t["cmpt"], t["competencias"]), ("", []))
        self.assertEqual([s["situacao"] for s in t["setores"]], ["Aguardando envio"] * 2)
        json.dumps(t)

    def test_conferencia_em_json_corta_linhas_demais(self):
        linhas = [{"proc": f"{i:010d}", "faixa": "20-39", "sexo": "F", "municipio": "330340", "apacs": 1, "qtde": 1, "extra": "x"}
                  for i in range(205)]
        c = m.Conferencia("FATURAMENTO", "202606", 2, {"apacs": 1500, "qtde": 2400}, linhas, ("A soma difere.",),
                          gerado_em="2026-07-03T10:15:00-03:00", responsavel="Maria")
        j = p.conferencia_para_json(c, "Em conferência")
        self.assertEqual((j["apacs"], j["qtde"], j["rotulo"], j["gerado_em"]), ("1.500", "2.400", "junho de 2026", "2026-07-03 10:15"))
        self.assertEqual((len(j["linhas"]), j["cortadas"], j["total_linhas"]), (200, 5, 205))
        self.assertNotIn("extra", j["linhas"][0])
        json.dumps(j)

    def test_lista_de_masters(self):
        m.novo_master(self.sessao, "diretoria", SENHA_FINAL, papel="final", cliente=self.cliente, custo={"t": 1, "m": 64, "p": 1})
        self.assertEqual(p.nomes_dos_masters(self.sessao.cofre),
                         [{"nome": "ana", "papel": "analista", "voce": True}, {"nome": "diretoria", "papel": "final", "voce": False}])


if __name__ == "__main__":
    unittest.main()
