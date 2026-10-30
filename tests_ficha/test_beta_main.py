"""O Penna Beta abre direto na ficha (tela de login); o Conversor de produção não carrega nada da ficha."""
from __future__ import annotations

import unittest
from pathlib import Path
from unittest import mock

from ficha import beta_main
from ficha.ui import janela

RAIZ = Path(__file__).resolve().parents[1]


class TestBetaAbreDireto(unittest.TestCase):
    def test_abre_a_ficha_sem_passar_pelo_conversor(self):
        with mock.patch.object(janela, "webview2_disponivel", return_value=True), \
                mock.patch.object(beta_main, "_abrir_ficha") as abrir, \
                mock.patch("penna.ui.main.main") as conversor:
            beta_main.main()
        abrir.assert_called_once_with()
        conversor.assert_not_called()

    def test_sem_webview2_avisa_e_nao_abre(self):
        with mock.patch.object(janela, "webview2_disponivel", return_value=False), \
                mock.patch.object(beta_main, "_avisar_sem_webview2") as avisar, \
                mock.patch.object(beta_main, "_abrir_ficha") as abrir:
            beta_main.main()
        avisar.assert_called_once_with(janela.LINK_WEBVIEW2)
        abrir.assert_not_called()

    def test_o_conversor_de_producao_nao_tem_gancho_da_ficha(self):
        texto = (RAIZ / "src" / "penna" / "ui" / "app.py").read_text(encoding="utf-8")
        for marca in ("ficha.entrada", "import_module", "btn_ficha", "_construir_ficha"):
            self.assertNotIn(marca, texto, f"o Conversor ainda tem um gancho da ficha digital: {marca}")


if __name__ == "__main__":
    unittest.main()
