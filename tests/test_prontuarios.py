"""Prontuário médico em PDF: reconhece o Excel da LISTAGEM, usa só as linhas visíveis (filtro) e gera duas páginas por paciente.

Todos os pacientes aqui são inventados.
"""
from __future__ import annotations

import re
import sys
import tempfile
import time
import unittest
import zipfile
from pathlib import Path
from unittest import mock

import openpyxl
import pandas as pd

from penna.prontuarios import (Listagem, eh_arquivo_de_prontuario, exportar_prontuarios, ler_listagem, montar_prontuario,
                               nome_arquivo_prontuarios)
from penna.prontuarios.render import achar_modelo, carregar_modelo_prontuario

try:
    import tkinter as tk
    from penna.ui import app as ui_app
    from penna.ui.app import PennaApp
except ImportError:  # sem tkinter: a classe de UI abaixo é pulada
    tk = ui_app = PennaApp = None

CABECALHO = ["CNS", "NOME DO PACIENTE", "NOME DA MÃE", "DIA", "MÊS ", "ANO", "SEXO", "COR", "PRONTUÁRIO", "CPF", "LOGRADOURO",
             "ENDEREÇO", "NUMERO", "BAIRRO", "CIDADE", "CEP", "TELEFONE "]


def paciente(n: int) -> list:
    return [700000000000000 + n, f"PACIENTE INVENTADO {n}", f"MAE INVENTADA {n}", 7, "02", 1980 + n, "F", "03", 1000 + n,
            12345678900 + n, "081", f"RUA DE TESTE {n}", 10 + n, "CENTRO", "MENDES ", "26700000", "24999990000"]


def criar_excel(caminho: Path, quantos: int = 6, ocultas=(3, 4, 6), com_aba: bool = True) -> Path:
    wb = openpyxl.Workbook()
    ws = wb.active
    ws.title = "LISTAGEM" if com_aba else "OUTRA"
    ws.append(CABECALHO)
    for n in range(1, quantos + 1):
        ws.append(paciente(n))
    for linha in ocultas:                                   # o filtro do Excel grava hidden="1" nas linhas que tirou da vista
        ws.row_dimensions[linha].hidden = True
    wb.create_sheet("Planilha1").append(["DATA", "PACIENTE"])
    wb.save(caminho)
    return caminho


class TestDeteccao(unittest.TestCase):
    def test_reconhece_o_excel_de_prontuario_e_nao_confunde_com_o_de_txt(self):
        with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tmp:
            pront = criar_excel(Path(tmp) / "a.xlsx")
            outro = criar_excel(Path(tmp) / "b.xlsx", com_aba=False)
            comum = Path(tmp) / "c.xlsx"
            pd.DataFrame([{"Numero_Apac": "1", "Nome_Paciente": "X"}]).to_excel(comum, index=False)
            self.assertTrue(eh_arquivo_de_prontuario(pront))
            self.assertFalse(eh_arquivo_de_prontuario(outro))
            self.assertFalse(eh_arquivo_de_prontuario(comum))
            self.assertFalse(eh_arquivo_de_prontuario(Path(tmp) / "nao_existe.xlsx"))
            texto = Path(tmp) / "d.xlsx"
            texto.write_text("isto não é um Excel", encoding="utf-8")
            self.assertFalse(eh_arquivo_de_prontuario(texto))
            self.assertFalse(eh_arquivo_de_prontuario(Path(tmp) / "e.xls"))

    def test_aba_sem_as_colunas_do_cadastro_nao_conta(self):
        with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tmp:
            caminho = Path(tmp) / "f.xlsx"
            wb = openpyxl.Workbook()
            wb.active.title = "LISTAGEM"
            wb.active.append(["ALGO", "OUTRA COISA"])
            wb.save(caminho)
            self.assertFalse(eh_arquivo_de_prontuario(caminho))


class TestLeitura(unittest.TestCase):
    def test_so_as_linhas_visiveis_viram_prontuario(self):
        with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tmp:
            lista = ler_listagem(criar_excel(Path(tmp) / "a.xlsx"))
        self.assertIsInstance(lista, Listagem)
        self.assertEqual((lista.total, len(lista.pacientes), lista.ocultos), (6, 3, 3))
        self.assertEqual([p["NOME DO PACIENTE"] for p in lista.pacientes],
                         ["PACIENTE INVENTADO 1", "PACIENTE INVENTADO 4", "PACIENTE INVENTADO 6"])      # linhas 3, 4 e 6 do Excel ocultas

    def test_cabecalho_com_acento_e_espaco_sobrando_e_valores_numericos(self):
        with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tmp:
            lista = ler_listagem(criar_excel(Path(tmp) / "a.xlsx", ocultas=()))
        p = lista.pacientes[0]
        self.assertEqual((p["NOME DA MAE"], p["MES"], p["TELEFONE"], p["PRONTUARIO"]), ("MAE INVENTADA 1", "02", "24999990000", "1001"))
        self.assertEqual(p["CNS"], "700000000000001")

    def test_sem_filtro_todos_ficam_visiveis(self):
        with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tmp:
            lista = ler_listagem(criar_excel(Path(tmp) / "a.xlsx", ocultas=()))
        self.assertEqual((lista.total, len(lista.pacientes), lista.ocultos), (6, 6, 0))

    def test_linhas_vazias_nao_contam(self):
        with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tmp:
            caminho = criar_excel(Path(tmp) / "a.xlsx", ocultas=())
            wb = openpyxl.load_workbook(caminho)
            wb["LISTAGEM"].append([None] * 17)
            wb.save(caminho)
            self.assertEqual(ler_listagem(caminho).total, 6)


class TestConteudo(unittest.TestCase):
    def test_dados_do_paciente_nas_celulas_do_modelo(self):
        lista = [dict(zip(("CNS", "NOME DO PACIENTE", "NOME DA MAE", "DIA", "MES", "ANO", "SEXO", "COR", "PRONTUARIO", "CPF", "LOGRADOURO",
                           "ENDERECO", "NUMERO", "BAIRRO", "CIDADE", "CEP", "TELEFONE"), [str(v).strip() for v in paciente(1)]))][0]
        c = montar_prontuario(lista)["sobrescritas"]
        self.assertEqual(c["A6"], "700000000000001")
        self.assertEqual((c["E6"], c["E9"], c["E12"]), ("07/02/1981", "FEMININO", "PARDO"))
        self.assertEqual(c["A9"], "123.456.789-01")
        self.assertEqual((c["A12"], c["A15"], c["E15"], c["E18"]), ("PACIENTE INVENTADO 1", "MAE INVENTADA 1", "24999990000", "1001"))
        self.assertEqual((c["A18"], c["B18"], c["A19"], c["B19"], c["D19"]), ("RUA", "RUA DE TESTE 1", "11", "CENTRO", "MENDES"))

    def test_zeros_perdidos_no_excel_voltam_e_campo_vazio_fica_em_branco(self):
        c = montar_prontuario({"NOME DO PACIENTE": "X", "CPF": "1234567890", "CNS": "7000000001", "DIA": "", "MES": "", "ANO": "",
                               "LOGRADOURO": "999"})["sobrescritas"]
        self.assertEqual(c["A9"], "012.345.678-90")
        self.assertEqual(c["A6"], "007000000001"[:0] + "000007000000001")
        self.assertNotIn("E6", c)                    # sem data de nascimento completa, nada é escrito
        self.assertEqual(c["A18"], "999")            # tipo de via desconhecido: o código como veio

    def test_campos_que_o_medico_preenche_nao_recebem_nada(self):
        c = montar_prontuario({"NOME DO PACIENTE": "X"})["sobrescritas"]
        self.assertEqual(set(c), {"A12"})


class TestModelo(unittest.TestCase):
    def test_modelo_nao_tem_nenhum_dado_de_paciente_nem_nome_de_pessoa(self):
        with zipfile.ZipFile(achar_modelo()) as zf:
            texto = " ".join(zf.read(n).decode("utf-8", "ignore") for n in zf.namelist())
        sem_estilo = re.sub(r'(?:xmlns|uri|Id|id|width|ht|val)="[^"]*"|\d+\.\d+', "", texto)
        self.assertEqual(re.findall(r"(?<![\w.])\d{9,}(?![\w.])", sem_estilo), [], "sobrou número de documento no modelo")
        for proibido in ("LISTAGEM", "VLOOKUP", "DANIELE", "Eyetec", "FATURAMENTO"):
            self.assertNotIn(proibido, texto)

    def test_as_duas_paginas_cabem_em_a4(self):
        from penna.prontuarios.render import _escala

        modelo = carregar_modelo_prontuario()
        self.assertEqual(len(modelo.paginas), 2)
        self.assertGreater(_escala(modelo), 0.9)


class TestPdf(unittest.TestCase):
    def test_duas_paginas_por_paciente_na_ordem_recebida(self):
        with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tmp:
            lista = ler_listagem(criar_excel(Path(tmp) / "a.xlsx"))
            saida, total = exportar_prontuarios(lista.pacientes, Path(tmp) / "sub" / "p.pdf")
            self.assertEqual(total, 3)
            dados = saida.read_bytes()
            self.assertTrue(dados.startswith(b"%PDF"))
            self.assertEqual(len(re.findall(rb"/Type\s*/Page\b", dados)), 6)
            try:
                import pymupdf
            except ImportError:
                return
            doc = pymupdf.open(saida)
            try:
                paginas = [p.get_text() for p in doc]
            finally:
                doc.close()
        self.assertIn("PACIENTE INVENTADO 1", paginas[0])
        self.assertIn("PACIENTE INVENTADO 6", paginas[4])
        self.assertIn("PRONTUARIO MEDICO", paginas[0])
        self.assertIn("ANOTAÇÕES DE ENFERMAGEM", paginas[1])
        for escondido in ("2", "3", "5"):
            self.assertNotIn(f"PACIENTE INVENTADO {escondido}", "".join(paginas))      # linhas escondidas pelo filtro

    def test_sem_pacientes_recusa(self):
        with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tmp:
            with self.assertRaises(ValueError):
                exportar_prontuarios([], Path(tmp) / "p.pdf")

    def test_nome_do_arquivo_e_seguro(self):
        self.assertRegex(nome_arquivo_prontuarios(r"C:\x\PRONTUARIO: a|b.xlsx"), r"^Prontuarios_PRONTUARIO a b_\d{8}\.pdf$")


@unittest.skipIf(tk is None, "tkinter indisponível")
class TestTela(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        try:
            cls.root = tk.Tk()
        except Exception as exc:  # sem display (servidor/CI)
            raise unittest.SkipTest(f"sem display gráfico: {exc}")
        cls.root.withdraw()
        cls._argv = list(sys.argv)
        sys.argv = sys.argv[:1]
        cls.app = PennaApp(cls.root)

    @classmethod
    def tearDownClass(cls):
        sys.argv = cls._argv
        try:
            cls.root.destroy()
        except Exception:
            pass

    def _esperar(self, condicao, timeout: float = 30.0) -> bool:
        limite = time.time() + timeout
        while time.time() < limite:
            self.root.update()
            if condicao():
                return True
            time.sleep(0.02)
        return condicao()

    def test_excel_de_prontuario_muda_a_tela_e_gera_o_pdf(self):
        app = self.app
        with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tmp:
            excel = criar_excel(Path(tmp) / "a.xlsx")
            destino = Path(tmp) / "saida.pdf"
            app.set_file(str(excel))
            self.assertTrue(self._esperar(lambda: app._listagem is not None))
            self.assertTrue(app._modo_prontuario)
            self.assertFalse(app._painel_numeracao.winfo_manager())          # painel de numerações some
            self.assertFalse(app._bloco_exportacao.winfo_manager())          # "O que gerar" some
            self.assertTrue(app.btn_executar.habilitado)
            self.assertIn("3 paciente(s)", app.status_var.get())
            with mock.patch.object(ui_app, "messagebox") as mensagem, \
                    mock.patch.object(ui_app.filedialog, "asksaveasfilename", return_value=str(destino)):
                app.run_conversion()
                self.assertTrue(self._esperar(lambda: mensagem.showinfo.called))
            self.assertTrue(destino.exists())
            # carregar um Excel comum traz tudo de volta
            comum = Path(tmp) / "c.xlsx"
            pd.DataFrame([{"Numero_Apac": "1"}]).to_excel(comum, index=False)
            with mock.patch.object(app, "test_load") as validar:
                app.set_file(str(comum))
                validar.assert_called_once()
            self.assertFalse(app._modo_prontuario)
            self.assertTrue(app._painel_numeracao.winfo_manager())
            self.assertTrue(app._bloco_exportacao.winfo_manager())

    def test_lista_inteira_pergunta_antes_de_gerar(self):
        app = self.app
        pacientes = [{"NOME DO PACIENTE": f"P{n}"} for n in range(ui_app.LIMITE_PRONTUARIOS + 1)]
        app._modo_prontuario, app._listagem = True, Listagem(pacientes, len(pacientes))
        try:
            with mock.patch.object(ui_app, "messagebox") as mensagem, \
                    mock.patch.object(ui_app.filedialog, "asksaveasfilename") as salvar:
                mensagem.askyesno.return_value = False
                app._gerar_prontuarios()
                mensagem.askyesno.assert_called_once()
                salvar.assert_not_called()
        finally:
            app._modo_prontuario, app._listagem = False, None


if __name__ == "__main__":
    unittest.main()
