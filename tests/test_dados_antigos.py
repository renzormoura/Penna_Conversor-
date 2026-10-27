"""Lançamento de dados antigos pelo analista: leitura do Excel e do TXT APAC e o caminho até o painel e o master final."""
from __future__ import annotations

import shutil
import unittest
from datetime import datetime
from pathlib import Path

import pandas as pd

from penna.layout.leitura import TxtInvalido, ler_txt_apac
from penna.services import dados_antigos as da
from penna.services import master as m
from penna.services.master import ErroMaster
from tests.test_master import CUSTO, SENHA_FINAL, _Base, nada, planilha

HOJE = datetime(2026, 10, 27, 9, 0)
TXT_REFERENCIA = Path(__file__).parent / "fixtures" / "apac_referencia.txt"


class TestLeituraDoTxt(unittest.TestCase):
    def test_le_competencia_procedimentos_e_so_o_necessario(self):
        competencia, apacs = ler_txt_apac(TXT_REFERENCIA.read_bytes().decode("cp1252"))
        self.assertEqual((competencia, len(apacs)), ("202606", 1))
        a = apacs[0]
        self.assertEqual((a["Data_Nascimento"], a["Sexo"], a["IBGE"]), ("19550615", "M", "355030"))
        self.assertEqual([(a["Cod_Procedimento"], a["Quantidade"]), (a["Sec1_Cod_Procedimento"], a["Sec1_Quantidade"]),
                          (a["Sec2_Cod_Procedimento"], a["Sec2_Quantidade"])],
                         [("0905010035", "0000001"), ("0211060232", "0000001"), ("0211060100", "0000002")])
        self.assertNotIn("Nome_Paciente", a)
        self.assertNotIn("Cpf_Paciente", a)

    def test_arquivo_que_nao_e_apac(self):
        with self.assertRaises(TxtInvalido):
            ler_txt_apac("isto não é um TXT APAC\r\nlinha qualquer\r\n")


class TestLancamento(_Base):
    def setUp(self):
        super().setUp()
        self.cadastrar("FATURAMENTO")
        self.excel = self.raiz / "faturamento_2026-03.xlsx"
        planilha(12).assign(Competencia="202603").to_excel(self.excel, index=False)
        self.txt = self.raiz / "APAC.JUN"
        shutil.copy(TXT_REFERENCIA, self.txt)

    def test_ler_excel_e_txt(self):
        e = da.ler_arquivo(self.excel, "ana")
        self.assertEqual((e.formato, e.cmpt, e.apacs, e.qtde), ("Excel", "202603", 12, 12))
        t = da.ler_arquivo(self.txt, "ana")
        self.assertEqual((t.formato, t.cmpt, t.apacs, t.qtde), ("TXT APAC", "202606", 1, 4))
        self.assertNotIn(b"99988877766", e.conteudo)
        self.assertNotIn(b"FULANO", e.conteudo)

    def test_arquivos_ruins_viram_mensagem(self):
        ruim = self.raiz / "x.txt"
        ruim.write_text("nada de apac aqui", encoding="utf-8")
        with self.assertRaises(ErroMaster):
            da.ler_arquivo(ruim)
        sem_mes = self.raiz / "sem_mes.xlsx"
        pd.DataFrame([{"Cod_Procedimento": "0905010035", "Quantidade": "1"}]).to_excel(sem_mes, index=False)
        with self.assertRaisesRegex(ErroMaster, "competência"):
            da.ler_arquivo(sem_mes)
        with self.assertRaises(ErroMaster):
            da.ler_arquivo(self.raiz / "nao_existe.txt")

    def test_lanca_fecha_e_publica_para_o_setor_e_o_final(self):
        arquivo = da.ler_arquivo(self.excel, "ana")
        r = da.lancar(self.sessao, "FATURAMENTO", arquivo, nada, cliente=self.cliente, agora=HOJE)
        self.assertEqual((r["cmpt"], r["ver"], r["apacs"]), ("202603", 1, 12))
        self.assertEqual(self.rele.est[("FATURAMENTO", "202603")]["estado"], "fechada")
        self.assertIn(("FATURAMENTO", "202603"), self.rele.paineis)
        self.assertIn(("FATURAMENTO", "202603"), self.rele.finais)
        # aparece no painel, com o responsável que lançou
        dados = m.dados_gerais(self.sessao, nada, cliente=self.cliente)
        self.assertEqual(dados.resumos[("FATURAMENTO", "202603")]["totais"]["apacs"], 12)
        self.assertEqual(dados.resumos[("FATURAMENTO", "202603")]["responsavel"], "ana")

    def test_lancar_de_novo_um_mes_ja_fechado_pede_para_reabrir(self):
        arquivo = da.ler_arquivo(self.excel)
        da.lancar(self.sessao, "FATURAMENTO", arquivo, nada, cliente=self.cliente, agora=HOJE)
        with self.assertRaisesRegex(ErroMaster, "Reabra"):
            da.lancar(self.sessao, "FATURAMENTO", arquivo, nada, cliente=self.cliente, agora=HOJE)
        m.reabrir(self.sessao, "FATURAMENTO", "202603", cliente=self.cliente)
        r = da.lancar(self.sessao, "FATURAMENTO", arquivo, nada, cliente=self.cliente, agora=HOJE)
        self.assertEqual(r["ver"], 2)

    def test_recusa_setor_desconhecido_e_mes_atual_ou_futuro(self):
        arquivo = da.ler_arquivo(self.excel)
        with self.assertRaisesRegex(ErroMaster, "setor cadastrado"):
            da.lancar(self.sessao, "OUTRO", arquivo, nada, cliente=self.cliente, agora=HOJE)
        with self.assertRaisesRegex(ErroMaster, "já passaram"):
            da.lancar(self.sessao, "FATURAMENTO", arquivo, nada, cliente=self.cliente, agora=datetime(2026, 3, 10))
        self.assertEqual(self.rele.chamadas.count("importar"), 0)

    def test_varios_meses_de_uma_vez_e_um_erro_nao_para_os_outros(self):
        itens = [("FATURAMENTO", da.ler_arquivo(self.excel)), ("FATURAMENTO", da.ler_arquivo(self.txt)),
                 ("FANTASMA", da.ler_arquivo(self.txt))]
        r = da.lancar_varios(self.sessao, itens, nada, cliente=self.cliente, agora=HOJE)
        self.assertEqual([x["ok"] for x in r], [True, True, False])
        self.assertIn("setor", r[2]["erro"])
        self.assertEqual(sorted(c for s, c in self.rele.est if s == "FATURAMENTO"), ["202603", "202606"])

    def test_so_o_analista_lanca(self):
        m.novo_master(self.sessao, "diretoria", SENHA_FINAL, papel="final", cliente=self.cliente, custo=CUSTO)
        m.exportar_cofre_final(self.sessao, self.raiz / "f" / "cofre.json")
        final = m.restaurar_cofre(self.raiz / "f" / "cofre.json", SENHA_FINAL, self.raiz / "pf")
        with self.assertRaises(ErroMaster):
            da.lancar(final, "FATURAMENTO", da.ler_arquivo(self.excel), nada, cliente=self.cliente, agora=HOJE)


if __name__ == "__main__":
    unittest.main()
