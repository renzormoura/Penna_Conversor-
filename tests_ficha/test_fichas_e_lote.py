"""Ficha: salvar, estados, permissões e “gerar” (TXT idêntico ao do Conversor)."""
from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

import pandas as pd

from penna.services import export as exportacao_conversor

from ficha.servicos import auditoria, estoque, exportacao, fichas, pacientes, usuarios
from tests_ficha.base import COMPETENCIA, BaseFicha


class TestSalvar(BaseFicha):
    def test_ficha_valida_fica_pronta_com_numero_da_faixa(self):
        r = fichas.salvar(self.con, self.ana, self.entrada(self.paciente()))
        self.assertEqual((r["ficha"]["estado"], r["ficha"]["numero_apac"]), ("pronta", self.num(1)))
        self.assertEqual(r["contagem"]["erros"], 0)
        self.assertEqual(r["ficha"]["setor"], "FATURAMENTO")

    def test_a_linha_guardada_tem_as_colunas_do_conversor(self):
        r = fichas.salvar(self.con, self.ana, self.entrada(self.paciente(nome="MARIA TESTE")))
        linha = r["ficha"]["linha"]
        self.assertEqual(linha["Nome_Paciente"], "MARIA TESTE")
        self.assertEqual((linha["Competencia"], linha["Cod_Procedimento"], linha["Cbo"]), (COMPETENCIA, "0905010035", "225265"))
        self.assertEqual((linha["Inicio_Validade"], linha["Fim_Validade"]), ("20260601", "20260831"))
        self.assertIn("Sec1_Cod_Procedimento", linha)
        self.assertEqual(linha["Sec1_Cbo"], "225265")
        self.assertNotIn("Sec9_Cod_Procedimento", linha)

    def test_secundario_desmarcado_nao_entra(self):
        entrada = self.entrada(self.paciente())
        entrada["secundarios"][0]["marcado"] = False
        linha = fichas.salvar(self.con, self.ana, entrada)["ficha"]["linha"]
        codigos = {v for k, v in linha.items() if k.endswith("_Cod_Procedimento")}
        self.assertNotIn(self.pacote["secundarios"][0]["codigo"], codigos)
        self.assertEqual(len([k for k in linha if k.startswith("Sec") and k.endswith("_Cod_Procedimento")]),
                         len(self.pacote["secundarios"]) - 1)

    def test_erro_de_regra_deixa_rascunho_e_nao_gasta_numero(self):
        r = fichas.salvar(self.con, self.ana, self.entrada(self.paciente(raca="77")))
        self.assertEqual(r["ficha"]["estado"], "rascunho")
        self.assertEqual(r["ficha"]["numero_apac"], "")
        self.assertGreaterEqual(r["contagem"]["erros"], 1)
        self.assertEqual(estoque.resumo_do_mes(self.con, COMPETENCIA)["livres"], 100)

    def test_corrigir_o_rascunho_vira_pronta(self):
        rascunho = fichas.salvar(self.con, self.ana, self.entrada(self.paciente(raca="77")))["ficha"]
        paciente = pacientes.obter(self.con, rascunho["paciente_id"])
        pacientes.salvar(self.con, {**paciente, "raca": "03"}, "ana")
        corrigida = fichas.salvar(
            self.con, self.ana, self.entrada(rascunho["paciente_id"]), ficha_id=rascunho["id"])["ficha"]
        self.assertEqual((corrigida["id"], corrigida["estado"], corrigida["numero_apac"]), (rascunho["id"], "pronta", self.num(1)))

    def test_editar_ficha_pronta_mantem_o_mesmo_numero(self):
        pronta = fichas.salvar(self.con, self.ana, self.entrada(self.paciente()))["ficha"]
        editada = fichas.salvar(self.con, self.ana, self.entrada(pronta["paciente_id"], cid="H40"), ficha_id=pronta["id"])["ficha"]
        self.assertEqual(editada["numero_apac"], pronta["numero_apac"])
        self.assertEqual(editada["linha"]["Cid_Princ"], "H40")

    def test_so_rascunho_sem_pedir_para_conferir(self):
        r = fichas.salvar(self.con, self.ana, self.entrada(self.paciente()), pronta=False)
        self.assertEqual((r["ficha"]["estado"], r["ficha"]["numero_apac"]), ("rascunho", ""))

    def test_campos_obrigatorios_da_entrada(self):
        with self.assertRaises(fichas.ErroFicha) as ctx:
            fichas.salvar(self.con, self.ana, {"paciente_id": self.paciente(), "procedimento": "123", "data": "", "secundarios": []})
        texto = " ".join(ctx.exception.problemas)
        for trecho in ("procedimento", "data do atendimento", "profissional"):
            self.assertIn(trecho, texto)

    def test_paciente_inexistente(self):
        with self.assertRaises(fichas.ErroFicha):
            fichas.salvar(self.con, self.ana, self.entrada(99999))

    def test_validade_em_meses(self):
        self.assertEqual(fichas.datas_de_validade("202611", 3), ("20261101", "20270131"))
        self.assertEqual(fichas.datas_de_validade("202606", 1), ("20260601", "20260630"))
        self.assertEqual(fichas.datas_de_validade("202601", 2), ("20260101", "20260228"))

    def test_tempo_de_digitacao_fica_registrado(self):
        r = fichas.salvar(self.con, self.ana, self.entrada(self.paciente(), segundos=95))
        self.assertEqual(r["ficha"]["segundos"], 95)


class TestPermissoesEEstados(BaseFicha):
    def test_digitador_nao_ve_nem_mexe_em_outro_setor(self):
        ficha = fichas.salvar(self.con, self.ana, self.entrada(self.paciente()))["ficha"]
        self.assertEqual(fichas.listar(self.con, self.samu), [])
        with self.assertRaises(fichas.SemPermissao):
            fichas.obter(self.con, self.samu, ficha["id"])
        with self.assertRaises(fichas.SemPermissao):
            fichas.salvar(self.con, self.samu, self.entrada(ficha["paciente_id"]), ficha_id=ficha["id"])
        with self.assertRaises(fichas.SemPermissao):
            fichas.descartar(self.con, self.samu, ficha["id"])

    def test_analista_ve_todos_os_setores(self):
        fichas.salvar(self.con, self.ana, self.entrada(self.paciente()))
        fichas.salvar(self.con, self.samu, self.entrada(self.paciente()))
        self.assertEqual({f["setor"] for f in fichas.listar(self.con, self.analista)}, {"FATURAMENTO", "SAMU"})
        self.assertEqual({f["setor"] for f in fichas.listar(self.con, self.analista, setor="samu")}, {"SAMU"})

    def test_os_setores_tiram_do_mesmo_estoque_na_ordem(self):
        a = fichas.salvar(self.con, self.ana, self.entrada(self.paciente()))["ficha"]
        b = fichas.salvar(self.con, self.samu, self.entrada(self.paciente()))["ficha"]
        self.assertEqual((a["numero_apac"], b["numero_apac"]), (self.num(1), self.num(2)))
        consumo = {s["setor"]: s["reservados"] for s in estoque.situacao(self.con, COMPETENCIA)["setores"]}
        self.assertEqual(consumo, {"FATURAMENTO": 1, "SAMU": 1})

    def test_so_usa_numero_do_mes_da_ficha(self):
        self.importar_numeros("7", 500, 510, mes="202607")                       # só julho tem estes
        r = fichas.salvar(self.con, self.ana, self.entrada(self.paciente(), competencia="202607", data="20260710"))
        self.assertEqual(r["ficha"]["numero_apac"], self.numero("7", 500, "202607"))
        r = fichas.salvar(self.con, self.ana, self.entrada(self.paciente(), competencia="202608", data="20260810"))
        self.assertEqual((r["ficha"]["estado"], r["ficha"]["numero_apac"]), ("rascunho", ""))
        self.assertIn("08/2026", r["aviso_numeracao"])

    def test_sem_numero_do_tipo_a_ficha_fica_rascunho_com_aviso(self):
        pronto = self.con.execute("UPDATE numero SET estado = 'enviado' WHERE competencia = ?", (COMPETENCIA,))
        r = fichas.salvar(self.con, self.ana, self.entrada(self.paciente()))
        self.assertEqual((r["ficha"]["estado"], r["ficha"]["numero_apac"]), ("rascunho", ""))
        self.assertIn("Faltam números de OCI", r["aviso_numeracao"])
        self.assertTrue(pronto.rowcount)

    def test_procedimento_que_depende_do_faturamento_nao_recebe_numero_sozinho(self):
        r = fichas.salvar(self.con, self.ana, self.entrada(self.paciente(), procedimento="0205010032"))
        self.assertEqual((r["ficha"]["estado"], r["ficha"]["numero_apac"]), ("rascunho", ""))
        self.assertIn("programa de pagamento", r["aviso_numeracao"])

    def test_descartar_devolve_o_numero(self):
        ficha = fichas.salvar(self.con, self.ana, self.entrada(self.paciente()))["ficha"]
        fichas.descartar(self.con, self.ana, ficha["id"])
        self.assertEqual(fichas.listar(self.con, self.ana), [])
        nova = fichas.salvar(self.con, self.ana, self.entrada(self.paciente()))["ficha"]
        self.assertEqual(nova["numero_apac"], ficha["numero_apac"], "o número descartado foi reaproveitado")

    def test_busca_por_nome_numero_e_filtros(self):
        pid = self.paciente(nome="ROBERTA ESPECIAL")
        ficha = fichas.salvar(self.con, self.ana, self.entrada(pid))["ficha"]
        self.assertEqual([f["id"] for f in fichas.listar(self.con, self.ana, busca="roberta".upper())], [ficha["id"]])
        self.assertEqual([f["id"] for f in fichas.listar(self.con, self.ana, busca=ficha["numero_apac"])], [ficha["id"]])
        self.assertEqual(fichas.listar(self.con, self.ana, estado="enviada"), [])
        self.assertEqual(fichas.contagem_por_estado(self.con, self.ana)["pronta"], 1)

    def test_reabrir_so_o_analista(self):
        ficha = fichas.salvar(self.con, self.ana, self.entrada(self.paciente()))["ficha"]
        exportacao.gerar(self.con, self.ana, "FATURAMENTO", COMPETENCIA, Path(tempfile.mkdtemp()), fichas_pdf=False)
        self.assertEqual(fichas.obter(self.con, self.ana, ficha["id"])["estado"], "enviada")
        with self.assertRaises(fichas.SemPermissao):
            fichas.reabrir(self.con, self.ana, ficha["id"])
        with self.assertRaises(fichas.ErroFicha):
            fichas.salvar(self.con, self.ana, self.entrada(ficha["paciente_id"]), ficha_id=ficha["id"])
        fichas.reabrir(self.con, self.analista, ficha["id"])
        editada = fichas.salvar(self.con, self.ana, self.entrada(ficha["paciente_id"], cid="H40"), ficha_id=ficha["id"])["ficha"]
        self.assertEqual((editada["estado"], editada["numero_apac"]), ("pronta", ficha["numero_apac"]))
        self.assertEqual(estoque.estado_do_numero(self.con, ficha["numero_apac"]), "enviado", "o número continua travado")

    def test_enviada_nao_pode_ser_descartada(self):
        ficha = fichas.salvar(self.con, self.ana, self.entrada(self.paciente()))["ficha"]
        exportacao.gerar(self.con, self.ana, "FATURAMENTO", COMPETENCIA, Path(tempfile.mkdtemp()), fichas_pdf=False)
        with self.assertRaises(fichas.ErroFicha):
            fichas.descartar(self.con, self.ana, ficha["id"])

    def test_passos_do_analista(self):
        ficha = fichas.salvar(self.con, self.ana, self.entrada(self.paciente()))["ficha"]
        exportacao.gerar(self.con, self.ana, "FATURAMENTO", COMPETENCIA, Path(tempfile.mkdtemp()), fichas_pdf=False)
        with self.assertRaises(fichas.ErroFicha):
            fichas.mudar_estado(self.con, self.analista, ficha["id"], "fechada")   # pula a conferência
        with self.assertRaises(fichas.SemPermissao):
            fichas.mudar_estado(self.con, self.ana, ficha["id"], "em_conferencia")
        fichas.mudar_estado(self.con, self.analista, ficha["id"], "em_conferencia")
        fichas.mudar_estado(self.con, self.analista, ficha["id"], "fechada")
        self.assertEqual(fichas.obter(self.con, self.analista, ficha["id"])["estado"], "fechada")

    def test_tudo_vai_para_a_auditoria(self):
        ficha = fichas.salvar(self.con, self.ana, self.entrada(self.paciente()))["ficha"]
        fichas.descartar(self.con, self.ana, ficha["id"])
        acoes = [h["acao"] for h in auditoria.historico(self.con, "ficha", ficha["id"])]
        self.assertEqual(acoes, ["descartar", "criar"])


class TestGerar(BaseFicha):
    def setUp(self):
        super().setUp()
        self.pasta = Path(tempfile.mkdtemp())
        self.addCleanup(lambda: __import__("shutil").rmtree(self.pasta, ignore_errors=True))

    def _duas_fichas(self):
        return [fichas.salvar(self.con, self.ana, self.entrada(self.paciente(nome=f"PESSOA TESTE {i}")))["ficha"] for i in range(2)]

    def test_gera_txt_excel_e_pdf_unico(self):
        self._duas_fichas()
        r = exportacao.gerar(self.con, self.ana, "FATURAMENTO", COMPETENCIA, self.pasta, destino_txt=self.pasta / "saida.txt")
        self.assertEqual(r.total, 2)
        self.assertEqual(r.txt.suffix.upper(), ".JUN")
        self.assertTrue(r.excel.exists() and r.fichas_pdf.exists())
        self.assertTrue(r.fichas_pdf.read_bytes().startswith(b"%PDF-"))
        conteudo = r.txt.read_bytes().decode("cp1252")
        self.assertTrue(conteudo.startswith("01#APAC202606000002"), conteudo[:20])
        self.assertIn(self.num(1), conteudo)
        self.assertIn(self.num(2), conteudo)

    def test_txt_identico_ao_do_conversor_lendo_o_excel_gerado(self):
        """O ponto central: o que a ficha gera é byte a byte o que o Conversor gera da planilha equivalente."""
        self._duas_fichas()
        r = exportacao.gerar(self.con, self.ana, "FATURAMENTO", COMPETENCIA, self.pasta, fichas_pdf=False,
                             destino_txt=self.pasta / "da_ficha.txt")
        pelo_conversor = exportacao_conversor.converter_excel_para_txt(r.excel, self.pasta / "do_conversor.txt")
        self.assertEqual(r.txt.read_bytes(), pelo_conversor.read_bytes())

    def test_excel_gerado_tem_as_colunas_do_conversor_e_mantem_zeros(self):
        self._duas_fichas()
        r = exportacao.gerar(self.con, self.ana, "FATURAMENTO", COMPETENCIA, self.pasta, fichas_pdf=False)
        df = pd.read_excel(r.excel, dtype=str, keep_default_na=False)
        self.assertEqual(list(df.columns[:3]), ["Numero_Apac", "Numero_Apac_Anterior", "Cnes_Solicitante"])
        self.assertEqual(df["Numero_Apac"].tolist(), [self.num(1), self.num(2)])
        self.assertTrue(all(len(c) == 11 for c in df["Cpf_Paciente"]))

    def test_marca_enviada_trava_numeros_e_cria_lote(self):
        fichas_criadas = self._duas_fichas()
        r = exportacao.gerar(self.con, self.ana, "FATURAMENTO", COMPETENCIA, self.pasta, fichas_pdf=False)
        for ficha in fichas_criadas:
            atual = fichas.obter(self.con, self.ana, ficha["id"])
            self.assertEqual(atual["estado"], "enviada")
            self.assertEqual(estoque.estado_do_numero(self.con, atual["numero_apac"]), "enviado")
        [lote] = exportacao.lotes(self.con, self.ana)
        self.assertEqual((lote["id"], lote["total"]), (r.lote_id, 2))

    def test_segundo_lote_so_leva_as_novas_e_o_excel_acumula(self):
        self._duas_fichas()
        exportacao.gerar(self.con, self.ana, "FATURAMENTO", COMPETENCIA, self.pasta, fichas_pdf=False, destino_txt=self.pasta / "a.txt")
        fichas.salvar(self.con, self.ana, self.entrada(self.paciente(nome="TERCEIRA PESSOA")))
        r = exportacao.gerar(self.con, self.ana, "FATURAMENTO", COMPETENCIA, self.pasta, fichas_pdf=False, destino_txt=self.pasta / "b.txt")
        self.assertEqual(r.total, 1)
        self.assertEqual(len(pd.read_excel(r.excel, dtype=str)), 3, "o Excel do mês tem as 3")
        self.assertIn(self.num(3), r.txt.read_bytes().decode("cp1252"))
        self.assertNotIn(self.num(1), r.txt.read_bytes().decode("cp1252"))

    def test_erro_bloqueante_nao_gera_nada_e_nao_muda_estado(self):
        ficha = fichas.salvar(self.con, self.ana, self.entrada(self.paciente()))["ficha"]
        self.con.execute("UPDATE ficha SET dados = REPLACE(dados, '\"Raca\": \"03\"', '\"Raca\": \"77\"') WHERE id = ?",
                         (ficha["id"],))
        with self.assertRaises(exportacao.LoteComErros) as ctx:
            exportacao.gerar(self.con, self.ana, "FATURAMENTO", COMPETENCIA, self.pasta, fichas_pdf=False)
        self.assertTrue(ctx.exception.ocorrencias)
        self.assertEqual(fichas.obter(self.con, self.ana, ficha["id"])["estado"], "pronta")
        self.assertEqual(list(self.pasta.iterdir()), [], "nenhum arquivo gerado")

    def test_sem_fichas_prontas(self):
        with self.assertRaises(fichas.ErroFicha):
            exportacao.gerar(self.con, self.ana, "FATURAMENTO", COMPETENCIA, self.pasta)

    def test_digitador_nao_gera_de_outro_setor(self):
        self._duas_fichas()
        with self.assertRaises(fichas.SemPermissao):
            exportacao.gerar(self.con, self.samu, "FATURAMENTO", COMPETENCIA, self.pasta)

    def test_conferir_mostra_o_relatorio_sem_gerar(self):
        self._duas_fichas()
        c = exportacao.conferir(self.con, self.ana, "FATURAMENTO", COMPETENCIA)
        self.assertEqual((c["fichas"], c["contagem"]["erros"]), (2, 0))
        self.assertEqual(list(self.pasta.iterdir()), [])


class TestUsuariosSemPermissao(BaseFicha):
    def test_perfis(self):
        self.assertFalse(self.ana.reabre_fichas)
        self.assertTrue(self.analista.reabre_fichas and self.analista.ve_todos_os_setores)
        self.assertTrue(self.adm.administra)
        self.assertEqual(usuarios.entrar(self.con, "ana", "senha-segura-1").setor, "FATURAMENTO")


if __name__ == "__main__":
    unittest.main()
