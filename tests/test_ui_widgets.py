"""Widgets do design system: cartão, botão, chip, opção, arraste e painel de pendências."""
from __future__ import annotations

import unittest

try:
    import tkinter as tk

    from penna.ui.widgets.dropzone import DropZone
    from penna.ui.widgets.error_panel import PainelErros
    from penna.ui.widgets.option_tile import OptionTile
    from penna.ui.widgets.primitives import Card, Chip, RoundedButton
except ImportError:  # sem tkinter
    tk = None

from penna.validation import Ocorrencia


@unittest.skipIf(tk is None, "tkinter indisponível")
class _ComTk(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        try:
            cls.root = tk.Tk()
        except tk.TclError as exc:  # sem display (CI)
            raise unittest.SkipTest(f"sem display gráfico: {exc}")
        cls.root.withdraw()

    @classmethod
    def tearDownClass(cls):
        cls.root.destroy()

    def atualizar(self):
        for _ in range(4):
            self.root.update()


class TestCard(_ComTk):
    def test_altura_acompanha_o_conteudo(self):
        self.root.deiconify()  # o Tk só calcula geometria de janelas visíveis
        self.root.geometry("420x300+20+20")
        try:
            card = Card(self.root)
            card.pack(fill="x")
            tk.Label(card.body, text="linha 1\nlinha 2\nlinha 3").pack()
            self.atualizar()
            self.assertGreaterEqual(card.winfo_height(), card.body.winfo_reqheight())
            self.assertTrue(card.body.winfo_ismapped())
            card.destroy()
        finally:
            self.root.withdraw()


class TestBotao(_ComTk):
    def test_comando_so_dispara_habilitado(self):
        chamadas = []
        botao = RoundedButton(self.root, "Ok", lambda: chamadas.append(1))
        botao.invocar()
        botao.habilitar(False)
        botao.invocar()
        self.assertEqual(chamadas, [1])
        self.assertFalse(botao.habilitado)
        botao.habilitar(True)
        botao.invocar()
        self.assertEqual(chamadas, [1, 1])


class TestChip(_ComTk):
    def test_largura_cresce_com_o_texto(self):
        curto, longo = Chip(self.root, "ok"), Chip(self.root, "texto bem mais comprido")
        self.assertLess(int(curto.cget("width")), int(longo.cget("width")))
        curto.definir("agora tambem comprido de verdade", "error")
        self.assertGreater(int(curto.cget("width")), int(longo.cget("width")))


class TestOpcao(_ComTk):
    def test_clique_alterna_a_variavel(self):
        var = tk.BooleanVar(value=True)
        tile = OptionTile(self.root, "TXT", "descrição", var)
        tile._alternar()
        self.assertFalse(var.get())
        tile._alternar()
        self.assertTrue(var.get())


class TestDropZone(_ComTk):
    def test_estados_e_validacao(self):
        zona = DropZone(self.root, "Arraste aqui")
        self.assertEqual(zona._state, "idle")
        zona.set_state_dragover()
        self.assertEqual(zona._state, "dragover")
        zona.set_state_loaded("planilha.xlsx", "7 KB")
        self.assertEqual(zona._state, "loaded")
        zona.set_validacao("Pronta para exportar", "success")  # não levanta
        zona.set_state_idle()
        zona.set_validacao("sem cartão de arquivo", "neutral")  # estado vazio: ignora sem erro

    def test_configure_aceita_text_do_codigo_antigo(self):
        zona = DropZone(self.root, "Arraste aqui")
        zona.configure(text="Use o botão", bg="x")  # não levanta
        self.assertEqual(zona._subtexto, "Use o botão")


class TestPainelErros(_ComTk):
    OCS = [
        Ocorrencia("202606", "3326700000001", "AVS", "CORPO", "010092", "aviso A"),
        Ocorrencia("202606", "3326700000002", "ERR", "CORPO", "010025", "erro B"),
    ]

    def _texto(self, painel) -> str:
        return painel.texto.get("1.0", "end")

    def test_erros_vem_antes_dos_avisos(self):
        painel = PainelErros(self.root, self.OCS)
        texto = self._texto(painel)
        self.assertLess(texto.index("erro B"), texto.index("aviso A"))
        self.assertIn("ERRO", texto)

    def test_alternar_avisos(self):
        painel = PainelErros(self.root, self.OCS)
        painel._alternar_avisos()
        self.assertNotIn("aviso A", self._texto(painel))
        self.assertIn("erro B", self._texto(painel))
        painel._alternar_avisos()
        self.assertIn("aviso A", self._texto(painel))

    def test_fonte_e_fechar(self):
        fechou = []
        painel = PainelErros(self.root, self.OCS, ao_fechar=lambda: fechou.append(1))
        inicial = painel._tam_fonte
        painel.alterar_fonte(2)
        self.assertEqual(painel._tam_fonte, inicial + 2)
        painel._fechar()
        self.assertEqual(fechou, [1])


if __name__ == "__main__":
    unittest.main()
