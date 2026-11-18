"""Ponte (o que a tela chama) e a página montada."""
from __future__ import annotations

import re
import shutil
import subprocess
import tempfile
import os
import unittest
from pathlib import Path

import pandas as pd

from ficha.dados import abrir_banco
from ficha.servicos import catalogo
from ficha.ui import pagina
from ficha.ui.ponte import Ponte
from tests_ficha.amostras import paciente_ficticio
from tests_ficha.base import COMPETENCIA, BaseFicha

PASTA = pagina.pasta_web()
JS = (PASTA / "app.js").read_text(encoding="utf-8")
HTML = (PASTA / "pagina.html").read_text(encoding="utf-8")


class TestPagina(unittest.TestCase):
    def test_monta_uma_pagina_unica_sem_marcadores(self):
        texto = pagina.montar()
        for marca in ("/*ESTILO*/", "/*SCRIPT*/", "/*LOGO*/"):
            self.assertNotIn(marca, texto)
        self.assertIn("Penna Ficha", texto)
        self.assertIn("pywebviewready", texto)

    def test_politica_de_seguranca_proibe_carga_externa(self):
        texto = pagina.montar()
        self.assertIn("default-src 'none'", texto)
        # Penna Web: a página só fala com o próprio servidor ('self'); nunca com outra origem
        self.assertEqual(re.findall(r"connect-src [^;\"]*", texto), ["connect-src 'self'"])
        self.assertIsNone(re.search(r"https?://", texto), "nenhum endereço externo na página")

    def test_o_script_nao_usa_apis_perigosas(self):
        for proibido in ("eval(", "new Function", "document.write", "XMLHttpRequest", "WebSocket", "innerHTML", "outerHTML",
                         "insertAdjacentHTML", "localStorage"):
            self.assertNotIn(proibido, JS, proibido)

    def test_o_fetch_so_vai_para_o_proprio_servidor(self):
        # Penna Web: toda chamada de rede usa caminho relativo ('/api/...'), nunca endereço completo
        chamadas = re.findall(r"fetch\(([^,)]*)", JS)
        self.assertTrue(chamadas)
        for alvo in chamadas:
            self.assertRegex(alvo.strip(), r"^'/api/", alvo)

    def test_ids_usados_pelo_script_existem(self):
        usados = set(re.findall(r"\$\('#([A-Za-z][\w-]*)'", JS))
        definidos = set(re.findall(r'id="([\w-]+)"', HTML)) | set(re.findall(r"\bid: '([\w-]+)'", JS))
        self.assertEqual({i for i in usados if i not in definidos}, set())

    def test_icones_usados_existem(self):
        usados = set(re.findall(r"'(i-[a-z]+)'", JS))
        definidos = set(re.findall(r'<symbol id="(i-[a-z]+)"', HTML))
        self.assertEqual(usados - definidos, set())

    def test_nomes_chamados_na_ponte_existem(self):
        chamados = set(re.findall(r"(?:chamar|ok)\('(\w+)'", JS))
        self.assertTrue(chamados)
        from ficha.web.ponte_web import PonteWeb        # as chamadas do Conversor Excel só existem no navegador (Penna Web)
        self.assertEqual({c for c in chamados if not hasattr(PonteWeb, c)}, set())
        self.assertEqual({c for c in chamados if not hasattr(Ponte, c) and not c.startswith("conversor_") and c != "importar_profissionais"}, set())

    def test_todos_os_metodos_publicos_da_ponte_sao_usados_pela_tela(self):
        publicos = {n for n in dir(Ponte) if not n.startswith("_") and callable(getattr(Ponte, n))}
        chamados = set(re.findall(r"(?:chamar|ok)\('(\w+)'", JS))
        self.assertEqual(publicos - chamados, set(), "método da ponte que ninguém chama")

    def test_mensagem_de_grafico_vazio_fica_presa_ao_seu_quadro(self):
        """``.sem-dados`` é absoluta: se o quadro não for posicionado, ela cobre a tela toda e engole os cliques."""
        css = (PASTA / "estilo.css").read_text(encoding="utf-8")
        self.assertIn(".sem-dados{position:absolute", css)
        for quadro in re.findall(r"el\.append\(h\('div', \{ class: 'sem-dados' \}", JS):
            self.assertTrue(quadro)
        for classe in ("graf", "rosca"):
            regra = re.search(r"\." + classe + r"\{([^}]*)\}", css)
            self.assertIsNotNone(regra, classe)
            self.assertIn("position:relative", regra.group(1), f".{classe} precisa de position:relative")

    @unittest.skipIf(shutil.which("node") is None, "node não instalado")
    def test_sintaxe_do_javascript(self):
        with tempfile.TemporaryDirectory() as tmp:
            arquivo = Path(tmp) / "app.js"
            arquivo.write_text(JS, encoding="utf-8")
            r = subprocess.run(["node", "--check", str(arquivo)], capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stderr)


class BasePonte(unittest.TestCase):
    def setUp(self):
        self.con = abrir_banco(":memory:")
        self.addCleanup(self.con.close)
        self.pasta = Path(tempfile.mkdtemp())
        self.addCleanup(lambda: shutil.rmtree(self.pasta, ignore_errors=True))
        self.escolhas: dict = {}
        self.ponte = Ponte(banco=self.con, dialogo=lambda modo, sugestao, tipo, ext: self.escolhas.get(modo))


class TestSessao(BasePonte):
    def test_primeiro_acesso_cria_o_administrador_uma_vez(self):
        self.assertFalse(self.ponte.estado()["tem_usuarios"])
        r = self.ponte.criar_administrador("adm", "Administrador", "senha-segura-1", "senha-segura-1")
        self.assertTrue(r["ok"] and r["usuario"]["administra"])
        self.assertFalse(Ponte(banco=self.con).criar_administrador("outro", "Outro", "senha-segura-1", "senha-segura-1")["ok"])

    def test_senhas_diferentes_no_primeiro_acesso(self):
        self.assertFalse(self.ponte.criar_administrador("adm", "Adm", "senha-segura-1", "outra-coisa-22")["ok"])

    def test_entrar_sair_e_exigir_login(self):
        self.ponte.criar_administrador("adm", "Adm", "senha-segura-1", "senha-segura-1")
        self.ponte.sair()
        self.assertFalse(self.ponte.buscar_paciente("x")["ok"])
        self.assertFalse(self.ponte.entrar("adm", "errada")["ok"])
        r = self.ponte.entrar("adm", "senha-segura-1")
        self.assertTrue(r["ok"])
        self.assertEqual(self.ponte.estado()["usuario"]["login"], "adm")

    def test_excesso_de_senhas_erradas_bloqueia_por_um_tempo(self):
        self.ponte.criar_administrador("adm", "Adm", "senha-segura-1", "senha-segura-1")
        self.ponte.sair()
        for _ in range(5):
            self.ponte.entrar("adm", "errada")
        r = self.ponte.entrar("adm", "senha-segura-1")
        self.assertFalse(r["ok"])
        self.assertIn("Aguarde", r["erro"])

    def test_erro_inesperado_vira_mensagem_sem_traceback(self):
        self.ponte.criar_administrador("adm", "Adm", "senha-segura-1", "senha-segura-1")
        self.ponte._con = None
        self.ponte._banco = "\0invalido"
        with self.assertLogs("penna.ficha", "ERROR"):
            r = self.ponte.estado()
        self.assertFalse(r["ok"])
        self.assertNotIn("Traceback", r["erro"])


class TestFluxoPelaPonte(BaseFicha):
    """O caminho inteiro como a tela faz: busca, confirma, salva e gera (sempre pela ponte)."""

    def setUp(self):
        super().setUp()
        self.pasta = Path(tempfile.mkdtemp())
        self.addCleanup(lambda: shutil.rmtree(self.pasta, ignore_errors=True))
        self.escolhas = {"pasta": str(self.pasta)}
        self.ponte = Ponte(banco=self.con, dialogo=lambda modo, sugestao, tipo, ext: self.escolhas.get(modo))
        self.ponte._usuario = self.ana

    def test_fluxo_completo(self):
        paciente = paciente_ficticio(nome="MARIA DA PONTE", nascimento="19800101", sexo="F")
        self.assertTrue(self.ponte.salvar_paciente(paciente)["ok"])
        achado = self.ponte.buscar_paciente("maria da ponte")["pacientes"][0]
        self.assertEqual(achado["nome"], "MARIA DA PONTE")
        obtido = self.ponte.obter_paciente(achado["id"])["paciente"]
        self.assertEqual(obtido["nascimento_br"], "01/01/1980")
        self.assertTrue(self.ponte.confirmar_paciente(achado["id"])["ok"])
        pacote = self.ponte.pacote("0905010035")["pacote"]
        self.assertTrue(pacote["secundarios"])
        self.assertTrue(all({"codigo", "nome", "principal"} <= set(c) for c in pacote["cids"]))
        entrada = self.entrada(achado["id"])
        conferencia = self.ponte.conferir_ficha(entrada)
        self.assertEqual((conferencia["incompleta"], conferencia["contagem"]["erros"]), (False, 0))
        salva = self.ponte.salvar_ficha(entrada)
        self.assertEqual(salva["ficha"]["estado"], "pronta")
        self.assertEqual(self.ponte.listar_fichas()["contagem"]["pronta"], 1)
        self.assertEqual(self.ponte.conferir_lote("FATURAMENTO", COMPETENCIA)["fichas"], 1)
        gerado = self.ponte.gerar_arquivos("FATURAMENTO", COMPETENCIA, True, False)
        self.assertTrue(gerado["ok"], gerado)
        self.assertTrue(Path(gerado["txt"]).exists() and Path(gerado["excel"]).exists())
        self.assertEqual(self.ponte.obter_ficha(salva["ficha"]["id"])["ficha"]["estado"], "enviada")
        self.assertGreaterEqual(len(self.ponte.historico_ficha(salva["ficha"]["id"])["historico"]), 2)

    def test_procedimentos_mais_usados_vem_primeiro_na_lista(self):
        self.assertFalse(any(p.get("recente") for p in self.ponte.procedimentos("")["procedimentos"]))
        self.ponte.salvar_ficha(self.entrada(self.paciente(), procedimento="0905010035"))
        lista = self.ponte.procedimentos("")["procedimentos"]
        self.assertEqual((lista[0]["codigo"], lista[0]["recente"]), ("0905010035", True))
        self.assertEqual([p["codigo"] for p in lista].count("0905010035"), 1)
        self.assertEqual(self.ponte.procedimentos("estrabismo")["procedimentos"][0].get("recente"), None)

    def test_paciente_novo_com_erro_devolve_a_lista_de_problemas(self):
        r = self.ponte.salvar_paciente({"cpf": "123", "nome": "", "mae": "", "nascimento": "", "sexo": ""})
        self.assertFalse(r["ok"])
        self.assertGreaterEqual(len(r["problemas"]), 3)

    def test_gerar_com_erro_devolve_as_ocorrencias(self):
        self.ponte.salvar_ficha(self.entrada(self.paciente()))
        self.con.execute("UPDATE ficha SET dados = REPLACE(dados, '\"Raca\": \"03\"', '\"Raca\": \"77\"')")
        r = self.ponte.gerar_arquivos("FATURAMENTO", COMPETENCIA, True, False)
        self.assertFalse(r["ok"])
        self.assertTrue(r["ocorrencias"])

    def test_cancelar_a_escolha_da_pasta_nao_gera_nada(self):
        self.ponte.salvar_ficha(self.entrada(self.paciente()))
        self.escolhas["pasta"] = None
        self.assertTrue(self.ponte.gerar_arquivos("FATURAMENTO", COMPETENCIA)["cancelado"])
        self.assertEqual(self.ponte.listar_fichas()["contagem"]["pronta"], 1)

    def test_digitador_nao_faz_o_que_e_do_administrador(self):
        for chamada in (lambda: self.ponte.criar_usuario("x", "X", "senha-segura-1", "analista", ""), lambda: self.ponte.numeros_importar([]),
                        lambda: self.ponte.salvar_profissional({"nome": "A", "cbo": "225265"}), lambda: self.ponte.importar_excel(), lambda: self.ponte.backup(),
                        lambda: self.ponte.usuarios(), lambda: self.ponte.salvar_configuracao({}), lambda: self.ponte.numeros_baixar(COMPETENCIA, "sobras")):
            self.assertFalse(chamada()["ok"])
        self.assertFalse(self.ponte.auditoria()["ok"], "digitador não vê a auditoria")

    def test_setores_do_digitador_e_do_analista(self):
        self.assertEqual(self.ponte.setores()["setores"], ["FATURAMENTO"])
        self.ponte._usuario = self.analista
        self.assertEqual(set(self.ponte.setores()["setores"]), {"FATURAMENTO", "SAMU"})

    def test_painel_conta_as_fichas_do_mes(self):
        self.ponte.definir_competencia(COMPETENCIA)
        self.ponte.salvar_ficha(self.entrada(self.paciente(), segundos=120))
        p = self.ponte.painel()
        self.assertEqual((p["total"], p["contagem"]["pronta"], p["media_segundos"]), (1, 1, 120))
        self.assertEqual(p["numeros_restantes"], 99, "todos os setores tiram do mesmo estoque do mês")

    def test_competencia_de_trabalho(self):
        self.assertFalse(self.ponte.definir_competencia("202613")["ok"])
        self.assertTrue(self.ponte.definir_competencia("202607")["ok"])
        self.assertEqual(self.ponte.estado()["competencia"], "202607")


class TestAdministracaoPelaPonte(BaseFicha):
    def setUp(self):
        super().setUp()
        self.pasta = Path(tempfile.mkdtemp())
        self.addCleanup(lambda: shutil.rmtree(self.pasta, ignore_errors=True))
        self.escolhas: dict = {"pasta": str(self.pasta)}
        self.ponte = Ponte(banco=self.con, dialogo=lambda modo, sugestao, tipo, ext: self.escolhas.get(modo))
        self.ponte._usuario = self.adm

    def test_usuarios_profissionais_e_configuracao(self):
        self.assertTrue(self.ponte.criar_usuario("dani", "Dani", "senha-segura-1", "digitador", "HOSPITAL")["ok"])
        self.assertFalse(self.ponte.criar_usuario("dani", "Dani", "senha-segura-1", "digitador", "HOSPITAL")["ok"])
        self.assertTrue(self.ponte.ativar_usuario("dani", False)["ok"])
        self.assertFalse(self.ponte.ativar_usuario("adm", False)["ok"], "o último administrador não se revoga")
        self.assertTrue(self.ponte.salvar_profissional({"nome": "Dra Nova", "cbo": "225250"})["ok"])
        self.assertFalse(self.ponte.salvar_profissional({"nome": "Sem CBO", "cbo": "12"})["ok"])
        self.assertFalse(self.ponte.salvar_configuracao({"validade_meses": "20"})["ok"])
        self.assertEqual(self.ponte.salvar_configuracao({"validade_meses": "2", "autorizador_nome": "FULANO"})["valores"]["validade_meses"], "2")

    def test_importar_excel_exportar_e_backup(self):
        excel = self.pasta / "historico.xlsx"
        pd.DataFrame([{"Cpf_Paciente": paciente_ficticio()["cpf"], "Nome_Paciente": "IMPORTADA TESTE", "Nome_Da_Mae": "MAE", "Data_Nascimento": "15031990",
                       "Sexo": "F", "Competencia": "202601"}]).to_excel(excel, index=False)
        self.escolhas["abrir"] = str(excel)
        r = self.ponte.importar_excel()
        self.assertEqual((r["ok"], r["relatorio"]["pacientes_novos"]), (True, 1))
        saida = self.ponte.exportar_pacientes_excel()
        df = pd.read_excel(saida["arquivo"], dtype=str)
        self.assertEqual(df["nome"].tolist(), ["IMPORTADA TESTE"])
        self.assertNotIn("nome_norm", df.columns)
        if os.environ.get("PENNA_TESTE_PG"):
            return                                   # a cópia de segurança do PostgreSQL é o pg_dump do servidor
        copia = self.ponte.backup()
        import sqlite3
        c = sqlite3.connect(copia["arquivo"])
        try:
            self.assertEqual(c.execute("SELECT COUNT(*) FROM paciente").fetchone()[0], 1)
        finally:
            c.close()
        self.assertEqual(self.ponte.auditoria()["eventos"][0]["acao"], "backup")


if __name__ == "__main__":
    unittest.main()
