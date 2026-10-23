"""Dashboards na tela: gráficos em Canvas, janela do dashboard e a integração com o Conversor e o Master."""
from __future__ import annotations

import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest import mock

try:
    import tkinter as tk

    from penna.ui.app import PennaApp
    from penna.ui.dashboard import JanelaDashboard
    from penna.ui.master.app import MasterApp
    from penna.ui.widgets import charts
except ImportError:  # sem tkinter
    tk = None

from penna.secretaria import CredencialSetor, nova_chave, novo_token
from penna.services import dashboard as d
from penna.services import master as servico_master
from penna.services.master import DadosGerais
from penna.services.secretaria import ErroEnvio

CUSTO = {"t": 1, "m": 64, "p": 1}
CRED = CredencialSetor("FATURAMENTO", 1, nova_chave(), novo_token(), "https://script.google.com/macros/s/X/exec")


def linha(proc="0905010035", faixa="20-39", sexo="F", municipio="330340", apacs=6, qtde=12):
    return {"proc": proc, "faixa": faixa, "sexo": sexo, "municipio": municipio, "apacs": apacs, "qtde": qtde}


def resumo(cmpt="202606"):
    linhas = [linha(), linha("0211060100", faixa="60+", sexo="M", apacs=8, qtde=8)]
    return {"esquema": 1, "cmpt": cmpt, "totais": {"apacs": 14, "qtde": 20}, "linhas": linhas}


def painel(cmpt="202606"):
    return {"esquema": 1, "tipo": "painel", "setor": "FATURAMENTO", "cmpt": cmpt, "ver": 1,
            "publicado_em": "2026-07-03T12:00:00-03:00", "resumo": resumo(cmpt),
            "serie": [{"cmpt": "202605", "apacs": 10, "qtde": 15}, {"cmpt": cmpt, "apacs": 14, "qtde": 20}]}


@unittest.skipIf(tk is None, "tkinter indisponível")
class _ComTk(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        try:
            cls.root = tk.Tk()
        except tk.TclError as exc:
            raise unittest.SkipTest(f"sem display gráfico: {exc}")
        cls.root.withdraw()

    @classmethod
    def tearDownClass(cls):
        cls.root.update_idletasks()   # deixa o ttk terminar a troca de tema antes de destruir o Tcl
        cls.root.destroy()

    def textos_do_canvas(self, canvas):
        return [canvas.itemcget(i, "text") for i in canvas.find_all() if canvas.type(i) == "text"]


class TestEscalas(unittest.TestCase):
    @unittest.skipIf(tk is None, "tkinter indisponível")
    def test_teto_do_eixo_e_cores(self):
        for maximo, esperado in ((0, 1), (7, 10), (23, 25), (180, 200), (1234, 2000), (0.4, 0.5)):
            self.assertEqual(charts.teto_do_eixo(maximo), esperado, maximo)
        self.assertEqual(charts.cor_da_categoria(0), charts.PALETA[0])
        self.assertEqual(charts.cor_da_categoria(len(charts.PALETA)), charts.PALETA[0])
        self.assertEqual(charts.cor_da_categoria(1, "Não detalhado"), charts.COR_NEUTRA)


class TestGraficos(_ComTk):
    def setUp(self):
        self.root.deiconify()
        self.root.geometry("720x520+20+20")
        self.addCleanup(self.root.withdraw)
        self.moldura = tk.Frame(self.root)
        self.moldura.pack(fill="both", expand=True)
        self.addCleanup(self.moldura.destroy)

    def montar(self, grafico):
        grafico.pack(fill="both", expand=True)
        self.root.update()
        return grafico

    def test_barras_verticais_desenham_barras_grade_e_rotulos(self):
        grafico = self.montar(charts.BarrasVerticais(self.moldura, altura=230))
        grafico.definir([d.Barra("mai/26", 10), d.Barra("jun/26", 20)])
        self.root.update()
        textos = self.textos_do_canvas(grafico)
        self.assertIn("mai/26", textos)
        self.assertIn("jun/26", textos)
        self.assertIn("20", textos, "valor da última barra")
        self.assertIn("0", textos)
        self.assertEqual(len(grafico._regioes), 2)
        self.assertEqual(len([i for i in grafico.find_all() if grafico.type(i) == "polygon"]), 2)

    def test_barras_verticais_vazio(self):
        grafico = self.montar(charts.BarrasVerticais(self.moldura))
        grafico.definir([])
        self.root.update()
        self.assertIn("Sem dados para mostrar", self.textos_do_canvas(grafico))

    def test_dica_ao_passar_o_mouse_e_some_ao_sair(self):
        grafico = self.montar(charts.BarrasVerticais(self.moldura))
        grafico.definir([d.Barra("mai/26", 1234), d.Barra("jun/26", 2000)])
        self.root.update()
        x0, y0, x1, y1, _ = grafico._regioes[0]
        grafico._mover(SimpleNamespace(x=(x0 + x1) / 2, y=(y0 + y1) / 2))
        self.assertTrue(grafico._dica)
        self.assertIn("mai/26: 1.234", self.textos_do_canvas(grafico))
        grafico._mover(SimpleNamespace(x=1, y=1))
        self.assertEqual(grafico._dica, [])
        self.assertNotIn("mai/26: 1.234", self.textos_do_canvas(grafico))

    def test_rotulo_do_eixo_que_nao_cabe_e_cortado(self):
        grafico = self.montar(charts.BarrasVerticais(self.moldura))
        grafico.definir([d.Barra(f"{'x' * 30}{i}", i + 1) for i in range(12)])
        self.root.update()
        longos = [t for t in self.textos_do_canvas(grafico) if t.startswith("xxx")]
        self.assertTrue(longos and all(len(t) < 33 and t.endswith("…") for t in longos))

    def test_barras_horizontais_altura_acompanha_as_linhas_e_corta_rotulo_longo(self):
        grafico = self.montar(charts.BarrasHorizontais(self.moldura))
        grafico.definir([d.Barra("A" * 200, 10, "5 APAC(s)"), d.Barra("curto", 4)])
        self.root.update()
        self.assertGreaterEqual(int(grafico.cget("height")), 2 * charts.BarrasHorizontais.ALTURA_LINHA)
        textos = self.textos_do_canvas(grafico)
        self.assertTrue(any(t.endswith("…") for t in textos))
        self.assertIn("curto", textos)
        self.assertIn("5 APAC(s)", textos)
        self.assertEqual(len(grafico._regioes), 2)

    def test_barras_horizontais_sem_dados_usa_a_mensagem_pedida(self):
        grafico = self.montar(charts.BarrasHorizontais(self.moldura, vazio="Nada por aqui"))
        grafico.definir([])
        self.root.update()
        self.assertIn("Nada por aqui", self.textos_do_canvas(grafico))

    def test_rosca_um_arco_por_categoria_e_percentuais(self):
        grafico = self.montar(charts.Rosca(self.moldura))
        grafico.definir([d.Barra("Feminino", 75), d.Barra("Masculino", 25), d.Barra("Outro", 0)], centro="100")
        self.root.update()
        arcos = [i for i in grafico.find_all() if grafico.type(i) == "arc"]
        self.assertEqual(len(arcos), 2, "categoria zerada não vira arco")
        textos = self.textos_do_canvas(grafico)
        for esperado in ("100", "75%", "25%", "Feminino", "Masculino"):
            self.assertIn(esperado, textos)

    def test_rosca_com_uma_categoria_fecha_o_anel_e_sem_dados_avisa(self):
        grafico = self.montar(charts.Rosca(self.moldura))
        grafico.definir([d.Barra("Feminino", 10)])
        self.root.update()
        self.assertEqual(len([i for i in grafico.find_all() if grafico.type(i) == "arc"]), 1)
        grafico.definir([])
        self.root.update()
        self.assertIn("Sem dados para mostrar", self.textos_do_canvas(grafico))

    def test_cartao_kpi_mostra_variacao_so_quando_existe(self):
        cartao = charts.CartaoKpi(self.moldura, d.Kpi("APACs", "1.234", 12.5, "vs mai/26"))
        cartao.pack()
        self.root.update()
        self.assertIsNotNone(cartao._chip)
        self.assertEqual(cartao._valor.cget("text"), "1.234")
        cartao.definir(d.Kpi("APACs", "9", None, "sem comparação"))
        self.assertIsNone(cartao._chip)
        self.assertEqual(cartao._detalhe.cget("text"), "sem comparação")

    def test_area_rolavel_acompanha_o_conteudo(self):
        area = charts.AreaRolavel(self.moldura)
        area.pack(fill="both", expand=True)
        tk.Frame(area.interno, height=2000, width=100).pack()
        self.root.update()
        regiao = [int(float(v)) for v in str(area._tela.cget("scrollregion")).split()]
        self.assertGreaterEqual(regiao[3], 2000)


class TestJanela(_ComTk):
    def setUp(self):
        self.janelas = []

    def abrir(self, ind, competencias=(), ao_trocar=None):
        janela = JanelaDashboard(self.root, ind, competencias, ao_trocar)
        self.janelas.append(janela)
        self.addCleanup(janela.destroy)
        janela.update()
        return janela

    def textos(self, janela):
        achados = []

        def varrer(widget):
            try:
                achados.append(str(widget.cget("text")))
            except tk.TclError:
                pass
            if isinstance(widget, tk.Canvas):
                achados.extend(self.textos_do_canvas(widget))
            for filho in widget.winfo_children():
                varrer(filho)

        varrer(janela)
        return " | ".join(achados)

    def test_dashboard_do_setor_mostra_kpis_e_graficos(self):
        janela = self.abrir(d.indicadores_do_setor(painel(), {}), ["202606", "202605"], lambda c: None)
        texto = self.textos(janela)
        for esperado in ("Painel de FATURAMENTO", "junho de 2026", "APACs", "14", "Procedimentos", "20", "Evolução mensal",
                         "Por sexo", "Procedimentos mais realizados", "Faixa etária", "Municípios", "IBGE 330340"):
            self.assertIn(esperado, texto)
        self.assertNotIn("Setores que enviaram", texto)
        self.assertEqual(janela.title(), "Painel de FATURAMENTO")

    def test_painel_geral_mostra_setores_e_avisos(self):
        ind = d.indicadores_geral({("FATURAMENTO", "202606"): resumo(), ("FARMACIA", "202606"): resumo()}, "202606",
                                  ["FATURAMENTO", "FARMACIA", "SAMU"], {}, ["1 envio ainda não fechado."])
        texto = self.textos(self.abrir(ind, ["202606"]))
        for esperado in ("Painel geral da Secretaria", "Setores que enviaram", "2 de 3", "faltam: SAMU", "FARMACIA",
                         "1 envio ainda não fechado."):
            self.assertIn(esperado, texto)

    def test_metrica_alterna_serie_e_botoes(self):
        janela = self.abrir(d.indicadores_do_setor(painel(), {}))
        self.assertIn("Evolução mensal · APACs", self.textos(janela))
        self.assertEqual(janela._botoes_metrica["apacs"]._estilo, "primary")
        janela._definir_metrica("qtde")
        janela.update()
        self.assertIn("Evolução mensal · Procedimentos", self.textos(janela))
        self.assertEqual((janela._botoes_metrica["qtde"]._estilo, janela._botoes_metrica["apacs"]._estilo), ("primary", "secondary"))
        janela._definir_metrica("qtde")  # sem mudança: não redesenha

    def test_trocar_competencia_chama_quem_abriu_e_mostra_o_resultado(self):
        chamadas = []

        def ao_trocar(cmpt):
            chamadas.append(cmpt)
            return d.indicadores_do_setor(painel(cmpt), {})

        janela = self.abrir(d.indicadores_do_setor(painel("202606"), {}), ["202606", "202605"], ao_trocar)
        janela._variavel_competencia.set("maio de 2026")
        janela._competencia_escolhida()
        self.assertEqual(chamadas, ["202605"])
        self.assertEqual(janela._indicadores.cmpt, "202605")
        self.assertIn("maio de 2026", self.textos(janela))

    def test_trocar_para_a_mesma_competencia_ou_sem_resposta_imediata(self):
        chamadas = []
        janela = self.abrir(d.indicadores_do_setor(painel("202606"), {}), ["202606", "202605"],
                            lambda c: chamadas.append(c))  # devolve None: o resultado chega depois
        janela._variavel_competencia.set("junho de 2026")
        janela._competencia_escolhida()
        self.assertEqual(chamadas, [])
        janela._variavel_competencia.set("maio de 2026")
        janela._competencia_escolhida()
        self.assertEqual(chamadas, ["202605"])
        self.assertEqual(janela._indicadores.cmpt, "202606", "nada muda até os dados chegarem")
        janela.desfazer_selecao()
        self.assertEqual(janela._variavel_competencia.get(), "junho de 2026")
        janela.mostrar(d.indicadores_do_setor(painel("202605"), {}))
        self.assertEqual(janela._indicadores.cmpt, "202605")

    def test_competencia_nova_entra_no_seletor(self):
        janela = self.abrir(d.indicadores_do_setor(painel("202606"), {}))
        janela.mostrar(d.indicadores_do_setor(painel("202605"), {}))
        self.assertIn("202605", janela._competencias)


class TestIntegracaoNoConversor(_ComTk):
    def setUp(self):
        with mock.patch("penna.ui.app.envio_secretaria.pendentes", return_value=0):
            self.janela = tk.Toplevel(self.root)
            self.janela.withdraw()
            self.janela.after = lambda *_a, **_k: ""   # sem timers soltos que disparariam depois do teste
            self.app = PennaApp(self.janela, embed=True)
        self.addCleanup(self.janela.destroy)
        self.status = []
        self.app._set_status = lambda msg, tipo="info": self.status.append((msg, tipo))

    @staticmethod
    def sincrona(titulo, detalhe, funcao, ao_concluir):
        try:
            valor = funcao(lambda *_: None)
        except ErroEnvio as erro:
            ao_concluir({"ok": False, "erro": erro})
        else:
            ao_concluir({"ok": True, "valor": valor})

    def test_botao_painel_existe_e_esta_livre(self):
        self.assertTrue(self.app.btn_painel.habilitado)

    def test_abre_o_dashboard_da_competencia_mais_recente(self):
        with mock.patch.object(self.app, "_garantir_acesso", return_value=CRED), \
                mock.patch.object(self.app, "_iniciar_tarefa", side_effect=self.sincrona), \
                mock.patch("penna.ui.app.envio_secretaria.competencias_com_painel", return_value=["202606", "202605"]), \
                mock.patch("penna.ui.app.envio_secretaria.baixar_painel", return_value=painel("202606")) as baixar, \
                mock.patch("penna.ui.app.painel_ui.abrir") as abrir:
            self.app.ver_painel()
        baixar.assert_called_once_with(CRED, "202606")
        ind, competencias = abrir.call_args.args[1], abrir.call_args.args[2]
        self.assertEqual((ind.cmpt, competencias), ("202606", ["202606", "202605"]))
        self.assertEqual(ind.titulo, "Painel de FATURAMENTO")

    def test_trocar_de_competencia_baixa_o_outro_painel_e_guarda(self):
        janela_falsa = mock.Mock()
        with mock.patch.object(self.app, "_garantir_acesso", return_value=CRED), \
                mock.patch.object(self.app, "_iniciar_tarefa", side_effect=self.sincrona), \
                mock.patch("penna.ui.app.envio_secretaria.competencias_com_painel", return_value=["202606", "202605"]), \
                mock.patch("penna.ui.app.envio_secretaria.baixar_painel",
                           side_effect=lambda cred, cmpt: painel(cmpt)) as baixar, \
                mock.patch("penna.ui.app.painel_ui.abrir", return_value=janela_falsa) as abrir:
            self.app.ver_painel()
            trocar = abrir.call_args.args[3]
            self.assertIsNone(trocar("202605"), "o resultado chega depois, pelo mostrar()")
            self.assertEqual(janela_falsa.mostrar.call_args.args[0].cmpt, "202605")
            self.assertEqual(trocar("202605").cmpt, "202605", "segunda vez: do que já foi baixado")
            self.assertEqual(trocar("202606").cmpt, "202606")
        self.assertEqual([c.args[1] for c in baixar.call_args_list], ["202606", "202605"])

    def test_falha_ao_trocar_volta_o_seletor(self):
        janela_falsa = mock.Mock()
        baixar = mock.Mock(side_effect=[painel("202606"), ErroEnvio("Sem conexão com a Secretaria.")])
        with mock.patch.object(self.app, "_garantir_acesso", return_value=CRED), \
                mock.patch.object(self.app, "_iniciar_tarefa", side_effect=self.sincrona), \
                mock.patch("penna.ui.app.envio_secretaria.competencias_com_painel", return_value=["202606", "202605"]), \
                mock.patch("penna.ui.app.envio_secretaria.baixar_painel", baixar), \
                mock.patch("penna.ui.app.painel_ui.abrir", return_value=janela_falsa) as abrir, \
                mock.patch("penna.ui.app.messagebox.showerror") as erro:
            self.app.ver_painel()
            abrir.call_args.args[3]("202605")
        janela_falsa.desfazer_selecao.assert_called_once()
        self.assertIn("Sem conexão", erro.call_args.args[1])

    def test_sem_painel_publicado_explica_o_porque(self):
        with mock.patch.object(self.app, "_garantir_acesso", return_value=CRED), \
                mock.patch.object(self.app, "_iniciar_tarefa", side_effect=self.sincrona), \
                mock.patch("penna.ui.app.envio_secretaria.competencias_com_painel", return_value=[]), \
                mock.patch("penna.ui.app.painel_ui.abrir") as abrir, \
                mock.patch("penna.ui.app.messagebox.showinfo") as info:
            self.app.ver_painel()
        abrir.assert_not_called()
        self.assertIn("fecha uma competência", info.call_args.args[1])

    def test_erro_ao_abrir_vira_mensagem_e_acesso_cancelado_nao_faz_nada(self):
        with mock.patch.object(self.app, "_garantir_acesso", return_value=CRED), \
                mock.patch.object(self.app, "_iniciar_tarefa", side_effect=self.sincrona), \
                mock.patch("penna.ui.app.envio_secretaria.competencias_com_painel", side_effect=ErroEnvio("Sem conexão.")), \
                mock.patch("penna.ui.app.messagebox.showerror") as erro:
            self.app.ver_painel()
        self.assertEqual(erro.call_args.args[1], "Sem conexão.")
        with mock.patch.object(self.app, "_garantir_acesso", return_value=None), \
                mock.patch.object(self.app, "_iniciar_tarefa") as tarefa:
            self.app.ver_painel()
        tarefa.assert_not_called()


class TestIntegracaoNoMaster(_ComTk):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.sessao, _ = servico_master.criar_cofre("ana", "senha da ana bem longa", pasta=Path(self._tmp.name), custo=CUSTO)
        self.janela = tk.Toplevel(self.root)
        self.janela.withdraw()
        self.janela.after = lambda *_a, **_k: ""   # sem timers soltos que disparariam depois do teste
        self.app = MasterApp(self.janela)
        self.addCleanup(self.janela.destroy)
        self.app.sessao = self.sessao
        self.app._set_status = lambda msg, tipo="info": None

    @staticmethod
    def sincrona(titulo, detalhe, funcao, ao_ok):
        ao_ok(funcao(lambda *_: None))

    def test_painel_geral_abre_com_o_mes_mais_recente_e_recalcula_ao_trocar(self):
        dados = DadosGerais([], {("FATURAMENTO", "202605"): resumo("202605"), ("FATURAMENTO", "202606"): resumo()},
                            ["FATURAMENTO", "SAMU"], ["aviso"])
        with mock.patch.object(servico_master, "dados_gerais", return_value=dados), \
                mock.patch.object(self.app, "_tarefa", side_effect=self.sincrona), \
                mock.patch("penna.ui.master.app.painel_ui.abrir") as abrir:
            self.app.painel_geral()
        ind, meses, calcular = abrir.call_args.args[1:4]
        self.assertEqual((ind.cmpt, meses, ind.avisos), ("202606", ["202606", "202605"], ["aviso"]))
        self.assertEqual(ind.pendentes, ["SAMU"])
        self.assertEqual(calcular("202605").cmpt, "202605")

    def test_painel_geral_sem_resumos_avisa(self):
        with mock.patch.object(servico_master, "dados_gerais", return_value=DadosGerais([], {}, [], [])), \
                mock.patch.object(self.app, "_tarefa", side_effect=self.sincrona), \
                mock.patch("penna.ui.master.app.painel_ui.abrir") as abrir, \
                mock.patch("penna.ui.master.app.messagebox.showinfo") as info:
            self.app.painel_geral()
        abrir.assert_not_called()
        info.assert_called_once()


if __name__ == "__main__":
    unittest.main()
