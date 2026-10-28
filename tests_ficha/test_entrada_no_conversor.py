"""A entrada da ficha dentro do Conversor: bloco novo, portão de senha e isolamento de falhas."""
from __future__ import annotations

import sys
import unittest
from unittest import mock

try:
    import tkinter as tk
    from penna.ui import dialogos
    from penna.ui.app import PennaApp
    from ficha import acesso, entrada
except ImportError:
    tk = None


@unittest.skipIf(tk is None, "tkinter indisponível")
class TestEntrada(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        try:
            cls.root = tk.Tk()
        except Exception as exc:  # sem display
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

    def setUp(self):
        entrada.PORTAO = acesso.Portao(esperado=acesso.HASH_ESPERADO, relogio=lambda: 0.0)

    def test_o_botao_novo_fica_no_cabecalho_sem_gastar_altura(self):
        self.assertTrue(hasattr(self.app, "btn_ficha"))
        self.assertIs(self.app.btn_ficha.master.master, self.app.header._lado_direito.master, "o botão está no cabeçalho")

    def test_sem_cabecalho_o_acrescimo_vira_um_bloco_na_janela(self):
        quadro = tk.Frame(self.root)
        try:
            app = PennaApp(quadro, embed=True)
            self.assertTrue(hasattr(app, "btn_ficha"))
        finally:
            quadro.destroy()

    def test_o_conversor_continua_com_o_que_ja_tinha(self):
        for nome in ("btn_executar", "btn_enviar", "btn_status", "btn_painel", "sigtap_sel", "drop_label"):
            self.assertTrue(hasattr(self.app, nome), nome)

    def test_sem_a_senha_a_ficha_nao_abre(self):
        with mock.patch.object(dialogos, "pedir_senha", return_value=None) as pedir, \
                mock.patch("ficha.ui.janela.abrir") as abrir:
            entrada.abrir(self.app)
        pedir.assert_called_once()
        abrir.assert_not_called()

    def test_senha_errada_mostra_a_mensagem_e_conta_tentativas(self):
        with self.assertRaises(entrada.AcessoNegado) as ctx:
            entrada._validar_senha("senha-que-nao-e-a-certa")
        self.assertIn("Restam 2", str(ctx.exception))
        for _ in range(2):
            with self.assertRaises(entrada.AcessoNegado):
                entrada._validar_senha("errada")
        with self.assertRaises(entrada.AcessoNegado) as ctx:
            entrada._validar_senha("errada")
        self.assertIn("Aguarde", str(ctx.exception))

    def test_com_a_senha_certa_abre_e_nao_pede_de_novo(self):
        entrada.PORTAO.liberado = True
        with mock.patch.object(dialogos, "pedir_senha") as pedir, mock.patch("ficha.ui.janela.abrir") as abrir:
            entrada.abrir(self.app)
            entrada.abrir(self.app)
        pedir.assert_not_called()
        self.assertEqual(abrir.call_count, 2)

    def test_falha_dentro_da_ficha_vira_mensagem_e_nao_derruba_o_conversor(self):
        entrada.PORTAO.liberado = True
        with mock.patch("ficha.ui.janela.abrir", side_effect=RuntimeError("falha de teste")), \
                mock.patch.object(entrada.messagebox, "showerror") as erro, self.assertLogs("penna.ficha", "ERROR"):
            entrada.abrir(self.app)
        erro.assert_called_once()
        self.assertIn("falha de teste", erro.call_args[0][1])

    def test_sem_o_pacote_da_ficha_o_conversor_fica_identico(self):
        """No executável de produção a ficha não existe: a janela não ganha bloco nenhum e não dá erro."""
        quadro = tk.Frame(self.root)
        try:
            with mock.patch("importlib.import_module", side_effect=ImportError("sem ficha")):
                app = PennaApp(quadro, embed=True)
            self.assertFalse(hasattr(app, "btn_ficha"))
            self.assertTrue(hasattr(app, "btn_enviar"))
        finally:
            quadro.destroy()

    def test_erro_ao_montar_o_bloco_nao_derruba_o_conversor(self):
        quadro = tk.Frame(self.root)
        try:
            with mock.patch.object(entrada, "construir_bloco", side_effect=RuntimeError("falha de teste")), \
                    self.assertLogs("penna.ui", "ERROR"):
                app = PennaApp(quadro, embed=True)
            self.assertTrue(hasattr(app, "btn_enviar"))
        finally:
            quadro.destroy()


if __name__ == "__main__":
    unittest.main()
