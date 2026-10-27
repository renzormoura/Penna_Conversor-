"""Página HTML do Penna Master e inicialização da janela (sem abrir janela de verdade)."""
from __future__ import annotations

import importlib.util
import re
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

from penna.ui.master.web import janela, pagina

PASTA = pagina.pasta_web()
JS = (PASTA / "app.js").read_text(encoding="utf-8")
HTML = (PASTA / "pagina.html").read_text(encoding="utf-8")


class TestPagina(unittest.TestCase):
    def test_monta_uma_pagina_unica_sem_marcadores(self):
        texto = pagina.montar()
        for marca in ("/*ESTILO*/", "/*SCRIPT*/"):
            self.assertNotIn(marca, texto)
        self.assertIn("Penna Master", texto)
        self.assertIn(".kpi", texto)
        self.assertIn("window.pywebview", texto)
        self.assertNotIn("/*LOGO*/", texto)
        self.assertIn('class="logo" alt="Penna" src="data:image/png;base64,', texto, "a pena do Penna vai embutida")

    def test_politica_de_seguranca_proibe_carga_externa(self):
        texto = pagina.montar()
        self.assertIn("Content-Security-Policy", texto)
        self.assertIn("default-src 'none'", texto)
        self.assertNotIn("connect-src", texto, "a página não abre conexões; só fala com o Python")
        self.assertIsNone(re.search(r"https?://", texto), "nenhum endereço externo na página")

    def test_o_script_nao_usa_apis_perigosas(self):
        for proibido in ("eval(", "new Function", "document.write", "fetch(", "XMLHttpRequest", "WebSocket", "importScripts", "localStorage"):
            self.assertNotIn(proibido, JS, proibido)

    def test_ids_usados_pelo_script_existem(self):
        usados = set(re.findall(r"\$\$?\('#([A-Za-z][\w-]*)'", JS)) | set(re.findall(r"\$\('#([A-Za-z][\w-]*)',", JS))
        definidos = set(re.findall(r'id="([\w-]+)"', HTML)) | set(re.findall(r'id="([\w-]+)"', JS)) | set(re.findall(r"id=([\w-]+)", JS))
        # ids montados com prefixo (campos dos formulários) e a ponte nunca aparecem como literais
        faltam = {i for i in usados if i not in definidos and not i.startswith(("c_", "e_"))}
        self.assertEqual(faltam, set())

    def test_nomes_chamados_na_ponte_existem(self):
        from penna.ui.master.web.ponte import Ponte

        chamados = set(re.findall(r"chamar\('(\w+)'", JS))
        self.assertTrue(chamados)
        self.assertEqual({c for c in chamados if not hasattr(Ponte, c)}, set())

    @unittest.skipIf(shutil.which("node") is None, "node não instalado")
    def test_sintaxe_do_javascript(self):
        with tempfile.TemporaryDirectory() as tmp:
            arquivo = Path(tmp) / "app.js"
            arquivo.write_text(JS, encoding="utf-8")
            r = subprocess.run(["node", "--check", str(arquivo)], capture_output=True, text=True)
        self.assertEqual(r.returncode, 0, r.stderr)

    def test_estilo_tem_tema_claro_e_escuro(self):
        css = (PASTA / "estilo.css").read_text(encoding="utf-8")
        self.assertIn('[data-tema="claro"]', css)
        self.assertIn('[data-tema="escuro"]', css)


class TestJanela(unittest.TestCase):
    def test_sem_webview2_nao_esta_disponivel(self):
        self.assertFalse(janela.disponivel(lambda: ""))

    def test_com_webview2_depende_da_biblioteca(self):
        esperado = importlib.util.find_spec("webview") is not None
        self.assertEqual(janela.disponivel(lambda: "120.0.2210.91"), esperado)

    @unittest.skipIf(importlib.util.find_spec("webview") is None, "pywebview não instalado")
    def test_caixa_de_arquivo_usa_a_assinatura_do_pywebview(self):
        chamadas = []

        class Falsa:
            def create_file_dialog(self, tipo, directory="", allow_multiple=False, save_filename="", file_types=()):
                chamadas.append((tipo, save_filename, tuple(file_types)))
                return self.devolve

        j = Falsa()
        j.devolve = ("C:/x/cofre",)
        self.assertEqual(janela._escolher_arquivo(j, "salvar", "cofre.json", "Cofre do Penna", "json"), "C:/x/cofre.json",
                         "salvar sem extensão acrescenta a extensão")
        j.devolve = "C:/x/cofre.json"
        self.assertEqual(janela._escolher_arquivo(j, "abrir", "", "Cofre do Penna", "json"), "C:/x/cofre.json")
        j.devolve = None
        self.assertIsNone(janela._escolher_arquivo(j, "abrir", "", "Cofre do Penna", "json"))
        self.assertEqual(chamadas[0][1:], ("cofre.json", ("Cofre do Penna (*.json)", "Todos os arquivos (*.*)")))
        self.assertNotEqual(chamadas[0][0], chamadas[1][0], "salvar e abrir usam tipos de caixa diferentes")

    @unittest.skipIf(importlib.util.find_spec("webview") is None, "pywebview não instalado")
    def test_caixa_de_varios_arquivos(self):
        chamadas = []

        class Falsa:
            def create_file_dialog(self, tipo, directory="", allow_multiple=False, save_filename="", file_types=()):
                chamadas.append((allow_multiple, tuple(file_types)))
                return self.devolve

        j = Falsa()
        j.devolve = ("C:/x/a.xlsx", "C:/x/APAC.JUN")
        self.assertEqual(janela._escolher_arquivo(j, "abrir_varios", "", "Excel ou TXT APAC", "xlsx;txt"), ["C:/x/a.xlsx", "C:/x/APAC.JUN"])
        self.assertEqual(chamadas[0], (True, ("Excel ou TXT APAC (*.xlsx;*.txt)", "Todos os arquivos (*.*)")))
        j.devolve = None
        self.assertEqual(janela._escolher_arquivo(j, "abrir_varios", "", "x", "txt"), [])

    def test_leitura_da_versao_nao_quebra(self):
        self.assertIsInstance(janela.ler_versao_webview2(), str)

    def test_entrada_cai_na_janela_antiga_se_a_nova_nao_inicia(self):
        from unittest import mock

        from penna.ui.master import main as principal

        with mock.patch.object(janela, "disponivel", return_value=False):
            self.assertFalse(principal._abrir_janela_html())
        with mock.patch.object(janela, "disponivel", return_value=True), \
                mock.patch.object(janela, "abrir", side_effect=RuntimeError("sem webview2")), self.assertLogs("penna.master", "ERROR"):
            self.assertFalse(principal._abrir_janela_html())
        with mock.patch.object(janela, "disponivel", return_value=True), mock.patch.object(janela, "abrir") as abrir:
            self.assertTrue(principal._abrir_janela_html())
        abrir.assert_called_once()

    def test_opcao_tk_forca_a_janela_antiga(self):
        import sys
        from unittest import mock

        from penna.ui.master import main as principal

        with mock.patch.object(principal, "configurar_logging"), mock.patch.object(principal, "_abrir_janela_tk") as tk, \
                mock.patch.object(principal, "_abrir_janela_html") as html, mock.patch.object(sys, "argv", ["x", "--tk"]):
            principal.main()
        tk.assert_called_once()
        html.assert_not_called()


if __name__ == "__main__":
    unittest.main()
