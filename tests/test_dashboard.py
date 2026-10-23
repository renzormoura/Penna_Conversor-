"""Dashboards: análise dos resumos, indicadores do setor e geral, painel baixado e dados gerais com cache cifrado."""
from __future__ import annotations

import json
import unittest

from penna.resumo import (
    NAO_DETALHADO,
    por_faixa,
    por_municipio,
    por_procedimento,
    por_sexo,
    totais_do_resumo,
    variacao_percentual,
)
from penna.secretaria import Cabecalho, nova_chave, selar
from penna.secretaria.rele import ClienteRele
from penna.services import dashboard as d
from penna.services import master as m
from penna.services import secretaria as envio
from penna.services.master import ErroMaster
from penna.services.secretaria import ErroEnvio
from tests.test_master import SENHA, URL, _Base, nada


def linha(proc="0905010035", faixa="20-39", sexo="F", municipio="330340", apacs=6, qtde=12):
    return {"proc": proc, "faixa": faixa, "sexo": sexo, "municipio": municipio, "apacs": apacs, "qtde": qtde}


def resumo(linhas, apacs=None, qtde=None, cmpt="202606"):
    return {
        "esquema": 1, "cmpt": cmpt, "gerado_em": "2026-07-03T10:00:00-03:00",
        "totais": {"apacs": apacs if apacs is not None else sum(l["apacs"] for l in linhas),
                   "qtde": qtde if qtde is not None else sum(l["qtde"] for l in linhas)},
        "linhas": linhas,
    }


class TestAnalise(unittest.TestCase):
    def test_procedimentos_do_mais_volumoso_para_o_menor(self):
        linhas = [linha("B", qtde=5, apacs=5), linha("A", qtde=9, apacs=3), linha("B", faixa="60+", qtde=5, apacs=5),
                  linha("C", qtde=10, apacs=1)]
        self.assertEqual(por_procedimento(linhas), [("B", 10, 10), ("C", 1, 10), ("A", 3, 9)])

    def test_faixas_na_ordem_natural_com_nao_detalhado_no_fim(self):
        linhas = [linha(faixa="60+", apacs=2), linha(faixa="*", apacs=3), linha(faixa="0-4", apacs=1),
                  linha(faixa="ND", apacs=4), linha(faixa="20-39", apacs=5)]
        self.assertEqual(por_faixa(linhas), [("0-4", 1), ("20-39", 5), ("60+", 2), (NAO_DETALHADO, 7)])

    def test_sexo_com_rotulos_e_sem_zeros(self):
        linhas = [linha(sexo="F", apacs=4), linha(sexo="M", apacs=0), linha(sexo="*", apacs=2), linha(sexo="F", apacs=1)]
        self.assertEqual(por_sexo(linhas), [("Feminino", 5), (NAO_DETALHADO, 2)])

    def test_municipios_maiores_outros_e_nao_detalhado(self):
        linhas = [linha(municipio=f"33000{i}", apacs=10 - i) for i in range(5)] + [linha(municipio="*", apacs=3)]
        r = por_municipio(linhas, limite=2)
        self.assertEqual(r, [("330000", 10), ("330001", 9), ("Outros", 8 + 7 + 6), (NAO_DETALHADO, 3)])
        self.assertEqual(por_municipio([]), [])

    def test_variacao(self):
        self.assertEqual(variacao_percentual(110, 100), 10.0)
        self.assertEqual(variacao_percentual(50, 100), -50.0)
        self.assertIsNone(variacao_percentual(5, 0))

    def test_totais_declarados_ou_somados(self):
        self.assertEqual(totais_do_resumo({"totais": {"apacs": 7, "qtde": 9}, "linhas": []}), (7, 9))
        self.assertEqual(totais_do_resumo({"linhas": [linha(qtde=4), linha(qtde=6)]}), (0, 10))
        self.assertEqual(totais_do_resumo({"totais": {"apacs": "x"}}), (0, 0))


class TestFormatacao(unittest.TestCase):
    def test_numeros_em_ptbr(self):
        self.assertEqual(d.formatar_inteiro(1234567), "1.234.567")
        self.assertEqual(d.formatar_inteiro(0), "0")
        self.assertEqual(d.formatar_decimal(1234.56), "1.234,6")
        self.assertEqual(d.formatar_variacao(12.34), "▲ 12,3%")
        self.assertEqual(d.formatar_variacao(-3), "▼ 3,0%")
        self.assertEqual(d.formatar_variacao(None), "")

    def test_competencia_e_codigo(self):
        self.assertEqual(d.rotulo_competencia("202606"), "jun/26")
        self.assertEqual(d.rotulo_competencia("202612", longo=True), "dezembro de 2026")
        self.assertEqual(d.rotulo_competencia("2026"), "2026")
        self.assertEqual(d.rotulo_competencia("202613"), "202613")
        self.assertEqual(d.codigo_formatado("0905010035"), "09.05.01.003-5")
        self.assertEqual(d.codigo_formatado("123"), "123")


NOMES = {"090501003": "Oci avaliacao inicial"}


def painel(cmpt="202606", serie=None, linhas=None, **extra):
    corpo = {
        "esquema": 1, "tipo": "painel", "setor": "FATURAMENTO", "cmpt": cmpt, "ver": 2,
        "publicado_em": "2026-07-03T12:00:00-03:00",
        "resumo": resumo(linhas if linhas is not None else [linha(apacs=8, qtde=16), linha("0211060100", faixa="60+", sexo="M", apacs=2, qtde=2)], cmpt=cmpt),
        "serie": serie if serie is not None else [{"cmpt": "202605", "apacs": 8, "qtde": 12}, {"cmpt": "202606", "apacs": 10, "qtde": 18}],
    }
    corpo.update(extra)
    return corpo


class TestIndicadoresDoSetor(unittest.TestCase):
    def test_kpis_com_variacao_sobre_o_mes_anterior(self):
        ind = d.indicadores_do_setor(painel(), NOMES)
        apacs, qtde, distintos, media = ind.kpis
        self.assertEqual((apacs.valor, qtde.valor, distintos.valor, media.valor), ("10", "18", "2", "1,8"))
        self.assertAlmostEqual(apacs.variacao, 25.0)
        self.assertAlmostEqual(qtde.variacao, 50.0)
        self.assertEqual(apacs.detalhe, "vs mai/26")
        self.assertEqual((ind.titulo, ind.cmpt), ("Painel de FATURAMENTO", "202606"))
        self.assertEqual(ind.subtitulo, "junho de 2026 · publicado em 03/07/2026")

    def test_primeiro_mes_nao_tem_variacao(self):
        ind = d.indicadores_do_setor(painel(serie=[{"cmpt": "202606", "apacs": 10, "qtde": 18}]), NOMES)
        self.assertIsNone(ind.kpis[0].variacao)
        self.assertEqual(ind.kpis[0].detalhe, "")

    def test_distribuicoes_e_nomes_dos_procedimentos(self):
        ind = d.indicadores_do_setor(painel(), NOMES)
        self.assertEqual(ind.procedimentos[0].rotulo, "09.05.01.003-5 · Oci avaliacao inicial")
        self.assertEqual(ind.procedimentos[0].valor, 16)
        self.assertEqual(ind.procedimentos[1].rotulo, "02.11.06.010-0", "sem nome na base: só o código")
        self.assertEqual([(b.rotulo, b.valor) for b in ind.faixas], [("20-39", 8), ("60+", 2)])
        self.assertEqual([(b.rotulo, b.valor) for b in ind.sexos], [("Feminino", 8), ("Masculino", 2)])
        self.assertEqual([(b.rotulo, b.valor) for b in ind.municipios], [("IBGE 330340", 10)])
        self.assertEqual([(p.cmpt, p.apacs, p.qtde) for p in ind.serie], [("202605", 8, 12), ("202606", 10, 18)])

    def test_serie_longa_fica_com_os_ultimos_doze_meses(self):
        serie = [{"cmpt": f"2026{m:02d}", "apacs": m, "qtde": m} for m in range(1, 13)] + [{"cmpt": "202701", "apacs": 1, "qtde": 1}]
        ind = d.indicadores_do_setor(painel(cmpt="202701", serie=serie), NOMES)
        self.assertEqual(len(ind.serie), 12)
        self.assertEqual(ind.serie[-1].cmpt, "202701")

    def test_painel_sem_data_ou_sem_linhas(self):
        ind = d.indicadores_do_setor(painel(publicado_em="", linhas=[]), NOMES)
        self.assertEqual(ind.subtitulo, "junho de 2026")
        self.assertEqual(ind.procedimentos, [])
        self.assertEqual(ind.kpis[1].valor, "0")


class TestIndicadoresGerais(unittest.TestCase):
    def setUp(self):
        self.resumos = {
            ("FATURAMENTO", "202605"): resumo([linha(apacs=8, qtde=8)], cmpt="202605"),
            ("FATURAMENTO", "202606"): resumo([linha(apacs=10, qtde=20)]),
            ("FARMACIA", "202606"): resumo([linha("0211060100", faixa="60+", sexo="M", apacs=5, qtde=30)]),
        }

    def geral(self, cmpt="202606", setores=("FATURAMENTO", "FARMACIA", "SAMU"), **extra):
        return d.indicadores_geral(self.resumos, cmpt, list(setores), NOMES, **extra)

    def test_totais_somam_os_setores_e_comparam_com_o_mes_anterior(self):
        ind = self.geral()
        self.assertEqual((ind.kpis[0].valor, ind.kpis[1].valor), ("15", "50"))
        self.assertAlmostEqual(ind.kpis[0].variacao, (15 - 8) / 8 * 100)
        self.assertEqual([(p.cmpt, p.apacs, p.qtde) for p in ind.serie], [("202605", 8, 8), ("202606", 15, 50)])

    def test_setores_ordenados_e_pendentes(self):
        ind = self.geral()
        self.assertEqual([(s.setor, s.qtde) for s in ind.setores], [("FARMACIA", 30), ("FATURAMENTO", 20)])
        self.assertEqual(ind.pendentes, ["SAMU"])
        enviaram = ind.kpis[2]
        self.assertEqual((enviaram.rotulo, enviaram.valor, enviaram.detalhe), ("Setores que enviaram", "2 de 3", "faltam: SAMU"))

    def test_todos_enviaram(self):
        ind = self.geral(setores=("FATURAMENTO", "FARMACIA"))
        self.assertEqual((ind.kpis[2].valor, ind.kpis[2].detalhe, ind.pendentes), ("2 de 2", "todos enviaram", []))

    def test_setor_fora_do_cofre_ainda_conta_no_total(self):
        ind = self.geral(setores=("FATURAMENTO",))
        self.assertEqual(ind.kpis[2].valor, "2 de 2")

    def test_mes_anterior_so_considera_meses_ate_o_escolhido(self):
        ind = self.geral(cmpt="202605")
        self.assertEqual([p.cmpt for p in ind.serie], ["202605"])
        self.assertIsNone(ind.kpis[0].variacao)
        self.assertEqual(ind.pendentes, ["FARMACIA", "SAMU"])

    def test_distribuicoes_juntam_os_setores_e_avisos_passam(self):
        ind = self.geral(avisos=["1 envio ainda não fechado."])
        self.assertEqual([(b.rotulo, b.valor) for b in ind.sexos], [("Feminino", 10), ("Masculino", 5)])
        self.assertEqual(ind.procedimentos[0].rotulo, "02.11.06.010-0")
        self.assertEqual(ind.avisos, ["1 envio ainda não fechado."])
        self.assertEqual(ind.titulo, "Painel geral da Secretaria")

    def test_meses_disponiveis_do_mais_novo_para_o_mais_antigo(self):
        self.assertEqual(d.meses_disponiveis(self.resumos), ["202606", "202605"])
        self.assertEqual(d.meses_disponiveis({}), [])

    def test_faixa_sem_detalhe_aparece_como_nd(self):
        resumos = {("FATURAMENTO", "202606"): resumo([linha(faixa="20-39", apacs=6, qtde=6), linha(faixa="*", sexo="*", apacs=3, qtde=3)])}
        ind = d.indicadores_geral(resumos, "202606", ["FATURAMENTO"], {})
        self.assertEqual([(b.rotulo, b.valor) for b in ind.faixas], [("20-39", 6), ("N/D", 3)])

    def test_sem_dados_no_mes(self):
        ind = self.geral(cmpt="202607")
        self.assertEqual((ind.kpis[0].valor, ind.setores, ind.procedimentos), ("0", [], []))


class TestPainelBaixado(_Base):
    def setUp(self):
        super().setUp()
        self.cred = self.cadastrar()
        self.cli_setor = ClienteRele(URL, self.cred.token, transporte=self.rele)

    def fechar(self, cmpt="202606"):
        self.enviar(self.cred, cmpt)
        m.fechar_e_publicar(self.sessao, "FATURAMENTO", cmpt, nada, cliente=self.cliente)

    def test_competencias_com_painel_so_as_fechadas_e_publicadas(self):
        self.enviar(self.cred, "202604")            # só enviada
        self.fechar("202605")
        self.fechar("202606")
        self.assertEqual(envio.competencias_com_painel(self.cred, cliente=self.cli_setor), ["202606", "202605"])

    def test_baixar_painel_decifra_e_alimenta_o_dashboard(self):
        self.fechar("202605")
        self.fechar("202606")
        painel_baixado = envio.baixar_painel(self.cred, "202606", cliente=self.cli_setor)
        self.assertEqual((painel_baixado["setor"], painel_baixado["cmpt"]), ("FATURAMENTO", "202606"))
        ind = d.indicadores_do_setor(painel_baixado, {})
        self.assertEqual(ind.kpis[0].valor, "6")
        self.assertEqual([p.cmpt for p in ind.serie], ["202605", "202606"])
        self.assertNotIn("SENTINELA", json.dumps(painel_baixado))

    def test_painel_ainda_nao_publicado_ou_competencia_aberta(self):
        self.enviar(self.cred, "202606")
        with self.assertRaises(ErroEnvio) as erro:
            envio.baixar_painel(self.cred, "202606", cliente=self.cli_setor)
        self.assertIn("não foi fechada", str(erro.exception))
        m.colocar_em_conferencia(self.sessao, "FATURAMENTO", "202606", cliente=self.cliente)
        self.rele.est[("FATURAMENTO", "202606")]["estado"] = "fechada"   # fechada, mas ninguém publicou
        with self.assertRaises(ErroEnvio) as erro:
            envio.baixar_painel(self.cred, "202606", cliente=self.cli_setor)
        self.assertIn("ainda não publicou", str(erro.exception))

    def test_painel_de_outro_setor_ou_mes_e_descartado(self):
        self.fechar("202606")
        chave = ("FATURAMENTO", "202606")
        conteudo = json.dumps({"esquema": 1, "resumo": {"linhas": []}}).encode()
        for cabecalho in (Cabecalho("painel", "FARMACIA", "202606", 1, 1), Cabecalho("painel", "FATURAMENTO", "202605", 1, 1),
                          Cabecalho("resumo", "FATURAMENTO", "202606", 1, 1)):
            self.rele.paineis[chave] = selar(self.cred.chave, cabecalho, conteudo)
            with self.subTest(cabecalho), self.assertRaises(ErroEnvio) as erro:
                envio.baixar_painel(self.cred, "202606", cliente=self.cli_setor)
            self.assertIn("não corresponde", str(erro.exception))

    def test_painel_adulterado_chave_errada_e_formato_desconhecido(self):
        self.fechar("202606")
        chave = ("FATURAMENTO", "202606")
        original = self.rele.paineis[chave]
        ruim = bytearray(original)
        ruim[-1] ^= 1
        self.rele.paineis[chave] = bytes(ruim)
        with self.assertRaises(ErroEnvio) as erro:
            envio.baixar_painel(self.cred, "202606", cliente=self.cli_setor)
        self.assertIn("credencial nova", str(erro.exception))
        cab = Cabecalho("painel", "FATURAMENTO", "202606", 1, 1)
        self.rele.paineis[chave] = selar(nova_chave(), cab, b"{}")
        with self.assertRaises(ErroEnvio):
            envio.baixar_painel(self.cred, "202606", cliente=self.cli_setor)
        for conteudo in (b"nao e json", json.dumps({"esquema": 9, "resumo": {}}).encode(), b"[]"):
            self.rele.paineis[chave] = selar(self.cred.chave, cab, conteudo)
            with self.subTest(conteudo), self.assertRaises(ErroEnvio):
                envio.baixar_painel(self.cred, "202606", cliente=self.cli_setor)

    def test_sem_conexao(self):
        self.rele.online = False
        with self.assertRaises(ErroEnvio) as erro:
            envio.competencias_com_painel(self.cred, cliente=self.cli_setor)
        self.assertIn("Sem conexão", str(erro.exception))
        with self.assertRaises(ErroEnvio):
            envio.baixar_painel(self.cred, "202606", cliente=self.cli_setor)


class TestDadosGerais(_Base):
    def setUp(self):
        super().setUp()
        self.fat = self.cadastrar("FATURAMENTO")
        self.far = self.cadastrar("FARMACIA")

    def dados(self, **opcoes):
        return m.dados_gerais(self.sessao, nada, cliente=self.cliente, **opcoes)

    def popular(self):
        self.enviar(self.fat, "202605", n=6)
        self.enviar(self.fat, "202606", n=8)
        self.enviar(self.far, "202606", n=5)
        m.fechar_e_publicar(self.sessao, "FATURAMENTO", "202605", nada, cliente=self.cliente)

    def test_resumos_por_setor_e_mes_e_aviso_dos_nao_fechados(self):
        self.popular()
        dados = self.dados()
        self.assertEqual(sorted(dados.resumos), [("FARMACIA", "202606"), ("FATURAMENTO", "202605"), ("FATURAMENTO", "202606")])
        self.assertEqual(dados.resumos[("FATURAMENTO", "202606")]["totais"]["apacs"], 8)
        self.assertEqual(dados.setores, ["FARMACIA", "FATURAMENTO"])
        self.assertEqual(len(dados.avisos), 1)
        self.assertIn("2 envio(s) ainda não fechado(s)", dados.avisos[0])

    def test_alimenta_o_painel_geral(self):
        self.popular()
        dados = self.dados()
        ind = d.indicadores_geral(dados.resumos, "202606", dados.setores, {}, dados.avisos)
        self.assertEqual((ind.kpis[0].valor, ind.kpis[2].valor), ("13", "2 de 2"))
        self.assertAlmostEqual(ind.kpis[0].variacao, (13 - 6) / 6 * 100)

    def test_segunda_leitura_usa_o_cache_e_nao_baixa_de_novo(self):
        self.popular()
        antes = self.rele.chamadas.count("baixar")
        self.dados()
        baixados = self.rele.chamadas.count("baixar")
        self.assertEqual(baixados - antes, 3, "um download por resumo")
        self.dados()
        self.assertEqual(self.rele.chamadas.count("baixar"), baixados, "tudo veio do cache")

    def test_cache_e_cifrado_e_nova_versao_baixa_de_novo(self):
        self.popular()
        self.dados()
        arquivos = list((self.pasta / "cache").glob("*.bin"))
        self.assertEqual(len(arquivos), 3)
        for arquivo in arquivos:
            self.assertNotIn(b"proc", arquivo.read_bytes())
            self.assertNotIn(b"0905010035", arquivo.read_bytes())
        m.reabrir(self.sessao, "FATURAMENTO", "202605", cliente=self.cliente)
        self.enviar(self.fat, "202605", n=9)
        antes = self.rele.chamadas.count("baixar")
        dados = self.dados()
        self.assertEqual(self.rele.chamadas.count("baixar"), antes + 1, "só a versão nova foi baixada")
        self.assertEqual(dados.resumos[("FATURAMENTO", "202605")]["totais"]["apacs"], 9)

    def test_cache_corrompido_ou_de_outro_cofre_e_ignorado(self):
        self.popular()
        self.dados()
        for arquivo in (self.pasta / "cache").glob("*.bin"):
            arquivo.write_bytes(b"lixo" * 10)
        antes = self.rele.chamadas.count("baixar")
        dados = self.dados()
        self.assertEqual(self.rele.chamadas.count("baixar"), antes + 3)
        self.assertEqual(len(dados.resumos), 3)

    def test_envio_adulterado_fica_de_fora_com_aviso_e_o_resto_carrega(self):
        self.popular()
        ruim = bytearray(self.rele.pacotes[("FARMACIA", "202606", 1)])
        ruim[-1] ^= 1
        self.rele.pacotes[("FARMACIA", "202606", 1)] = bytes(ruim)
        dados = self.dados()
        self.assertNotIn(("FARMACIA", "202606"), dados.resumos)
        self.assertEqual(len(dados.resumos), 2)
        self.assertTrue(any("FARMACIA 2026/06 ficou de fora" in a for a in dados.avisos))

    def test_so_os_ultimos_meses_entram(self):
        for mes in ("202601", "202602", "202603"):
            self.enviar(self.fat, mes)
        dados = self.dados(meses=2)
        self.assertEqual(sorted(c for _, c in dados.resumos), ["202602", "202603"])

    def test_progresso_e_sem_conexao(self):
        self.popular()
        etapas = []
        m.dados_gerais(self.sessao, lambda t, det="": etapas.append((t, det)), cliente=self.cliente)
        self.assertEqual(etapas[0][0], "Consultando o relé…")
        self.assertTrue(any("1 de 3" in det for _, det in etapas))
        self.rele.online = False
        with self.assertRaises(ErroMaster):
            self.dados()

    def test_chave_derivada_do_cofre_e_estavel_e_distinta_por_uso(self):
        a = self.sessao.cofre.chave_derivada("cache-resumos")
        self.assertEqual(a, self.sessao.cofre.chave_derivada("cache-resumos"))
        self.assertNotEqual(a, self.sessao.cofre.chave_derivada("outro-uso"))
        self.assertEqual(a, m.abrir_cofre(SENHA, self.pasta).cofre.chave_derivada("cache-resumos"))
        outro, _ = m.criar_cofre("bia", SENHA, pasta=self.raiz / "outro", custo={"t": 1, "m": 64, "p": 1})
        self.assertNotEqual(a, outro.cofre.chave_derivada("cache-resumos"))


if __name__ == "__main__":
    unittest.main()
