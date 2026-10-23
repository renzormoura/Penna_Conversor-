"""Tela do envio à Secretaria: botões, fluxo de acesso e diálogos (sem laço modal)."""
from __future__ import annotations

import unittest
from unittest import mock

try:
    import tkinter as tk

    from penna.ui import dialogos
    from penna.ui.app import PennaApp
except ImportError:  # sem tkinter
    tk = None

from penna.secretaria import CredencialSetor, nova_chave, novo_token
from penna.services.secretaria import (
    AcessoNegado,
    ErroEnvio,
    ResultadoEnvio,
    ResumoPronto,
    SituacaoSecretaria,
)

CRED = CredencialSetor("FATURAMENTO", 1, nova_chave(), novo_token(), "https://script.google.com/macros/s/X/exec")
RESUMO = ResumoPronto(cmpt="202606", conteudo=b"{}", apacs=12, qtde=30, linhas=4)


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
        cls.root.destroy()


class TestDialogoSenha(_ComTk):
    def test_senha_certa_devolve_a_credencial(self):
        dialogo = dialogos.DialogoSenha(self.root, "FATURAMENTO", lambda senha: CRED)
        dialogo.entrada.insert(0, "qualquer")
        dialogo.entrar()
        self.assertIs(dialogo.resultado, CRED)

    def test_senha_errada_mostra_o_erro_e_continua_aberto(self):
        def validar(_senha):
            raise AcessoNegado("Senha incorreta.")

        dialogo = dialogos.DialogoSenha(self.root, "FATURAMENTO", validar)
        dialogo.entrada.insert(0, "errada")
        dialogo.entrar()
        self.assertEqual(dialogo.erro.cget("text"), "Senha incorreta.")
        self.assertEqual(dialogo.entrada.get(), "", "a senha errada é apagada")
        self.assertTrue(dialogo.winfo_exists())
        dialogo.destroy()

    def test_senha_vazia_nao_chama_o_servico(self):
        validar = mock.Mock()
        dialogo = dialogos.DialogoSenha(self.root, "FATURAMENTO", validar)
        dialogo.entrar()
        validar.assert_not_called()
        self.assertEqual(dialogo.erro.cget("text"), "Digite a senha.")
        dialogo.destroy()

    def test_outra_credencial_e_cancelar(self):
        dialogo = dialogos.DialogoSenha(self.root, "FATURAMENTO", lambda s: CRED)
        dialogo.trocar()
        self.assertIs(dialogo.resultado, dialogos.TROCAR_CREDENCIAL)
        dialogo = dialogos.DialogoSenha(self.root, "FATURAMENTO", lambda s: CRED)
        dialogo.cancelar()
        self.assertIsNone(dialogo.resultado)


class TestOutrosDialogos(_ComTk):
    def textos(self, janela):
        achados = []

        def varrer(widget):
            try:
                achados.append(str(widget.cget("text")))
            except tk.TclError:
                pass
            for filho in widget.winfo_children():
                varrer(filho)

        varrer(janela)
        return " | ".join(achados)

    def test_confirmacao_mostra_os_numeros_e_a_garantia(self):
        dialogo = dialogos.DialogoConfirmacao(self.root, "FATURAMENTO", RESUMO)
        texto = self.textos(dialogo)
        self.assertIn("2026/06", texto)
        self.assertIn("12 APAC(s)", texto)
        self.assertIn("Nenhum nome, CPF", texto)
        dialogo.destroy()

    def test_status_lista_competencias_mais_recentes_primeiro(self):
        situacao = SituacaoSecretaria(True, [
            {"cmpt": "202605", "estado": "fechada", "ver": 2},
            {"cmpt": "202606", "estado": "enviada", "ver": 1},
        ], reenviados=1, pendentes=0)
        dialogo = dialogos.DialogoStatus(self.root, "FATURAMENTO", situacao)
        texto = self.textos(dialogo)
        self.assertLess(texto.index("2026/06"), texto.index("2026/05"))
        self.assertIn("1 envio(s) pendente(s) foram reenviados", texto)
        dialogo.destroy()

    def test_status_sem_conexao_e_vazio(self):
        sem = dialogos.DialogoStatus(self.root, "FATURAMENTO", SituacaoSecretaria(False, [], 0, 2))
        self.assertIn("Sem conexão", self.textos(sem))
        self.assertIn("2 envio(s) aguardando", self.textos(sem))
        sem.destroy()
        vazio = dialogos.DialogoStatus(self.root, "FATURAMENTO", SituacaoSecretaria(True, []))
        self.assertIn("Nada foi enviado", self.textos(vazio))
        vazio.destroy()


class TestTelaPrincipal(_ComTk):
    def setUp(self):
        with mock.patch("penna.ui.app.envio_secretaria.pendentes", return_value=0):
            self.janela = tk.Toplevel(self.root)
            self.janela.withdraw()
            self.app = PennaApp(self.janela, embed=True)
        self.addCleanup(self.janela.destroy)
        self.status = []
        self.app._set_status = lambda msg, tipo="info": self.status.append((msg, tipo))

    def test_botoes_comecam_desabilitados_para_envio_e_status_livre(self):
        self.assertFalse(self.app.btn_enviar.habilitado)
        self.assertTrue(self.app.btn_status.habilitado)

    def test_enviar_sem_planilha_pronta_nao_pede_acesso(self):
        with mock.patch("penna.ui.app.messagebox.showwarning") as aviso, \
                mock.patch.object(self.app, "_garantir_acesso") as acesso:
            self.app.enviar_para_secretaria()
        aviso.assert_called_once()
        acesso.assert_not_called()

    def _planilha_pronta(self):
        import pandas as pd

        class _V:
            df = pd.DataFrame([{"Cod_Procedimento": "0905010035", "Quantidade": "1"}] * 5)
            competencia = "202606"

        self.app._validada = _V()

    def test_fluxo_de_envio_com_sucesso(self):
        self._planilha_pronta()
        resultado = ResultadoEnvio(True, "202606", 3, {"estado": "enviada"}, 0)

        def tarefa(titulo, detalhe, funcao, ao_concluir):
            ao_concluir({"ok": True, "valor": resultado})

        with mock.patch.object(self.app, "_garantir_acesso", return_value=CRED), \
                mock.patch("penna.ui.app.dialogos.confirmar_envio", return_value=True), \
                mock.patch.object(self.app, "_iniciar_tarefa", side_effect=tarefa), \
                mock.patch("penna.ui.app.messagebox.showinfo") as info:
            self.app.enviar_para_secretaria()
        info.assert_called_once()
        self.assertIn("versão 3", info.call_args.args[1])
        self.assertIn("Recebida", info.call_args.args[1])
        self.assertEqual(self.status[-1][1], "sucesso")

    def test_cancelar_na_confirmacao_nao_envia(self):
        self._planilha_pronta()
        with mock.patch.object(self.app, "_garantir_acesso", return_value=CRED), \
                mock.patch("penna.ui.app.dialogos.confirmar_envio", return_value=False), \
                mock.patch.object(self.app, "_iniciar_tarefa") as tarefa:
            self.app.enviar_para_secretaria()
        tarefa.assert_not_called()

    def test_sem_conexao_avisa_que_ficou_guardado(self):
        resultado = ResultadoEnvio(False, "202606", 1, None, 1)
        with mock.patch("penna.ui.app.messagebox.showwarning") as aviso:
            self.app._ao_enviar({"ok": True, "valor": resultado})
        aviso.assert_called_once()
        self.assertEqual(self.status[-1][1], "erro")

    def test_erro_do_envio_aparece_com_a_mensagem_do_servico(self):
        with mock.patch("penna.ui.app.messagebox.showerror") as erro:
            self.app._ao_enviar({"ok": False, "erro": ErroEnvio("A competência 2026/06 já foi fechada.")})
        self.assertIn("já foi fechada", erro.call_args.args[1])

    def test_acesso_pede_credencial_depois_senha_e_guarda_na_sessao(self):
        with mock.patch("penna.ui.app.envio_secretaria.setor_instalado", side_effect=[None, "FATURAMENTO"]), \
                mock.patch.object(self.app, "_escolher_credencial", return_value=True) as escolher, \
                mock.patch("penna.ui.app.dialogos.pedir_senha", return_value=CRED) as senha:
            self.assertIs(self.app._garantir_acesso(), CRED)
            self.assertIs(self.app._garantir_acesso(), CRED)  # segunda vez: sem pedir de novo
        escolher.assert_called_once()
        senha.assert_called_once()

    def test_acesso_cancelado_nao_guarda_nada(self):
        with mock.patch("penna.ui.app.envio_secretaria.setor_instalado", return_value="FATURAMENTO"), \
                mock.patch("penna.ui.app.dialogos.pedir_senha", return_value=None):
            self.assertIsNone(self.app._garantir_acesso())
        self.assertIsNone(self.app._credencial)

    def test_trocar_credencial_volta_a_escolher_arquivo(self):
        respostas = iter([dialogos.TROCAR_CREDENCIAL, CRED])
        with mock.patch("penna.ui.app.envio_secretaria.setor_instalado", return_value="FATURAMENTO"), \
                mock.patch("penna.ui.app.dialogos.pedir_senha", side_effect=lambda *a: next(respostas)), \
                mock.patch.object(self.app, "_escolher_credencial", return_value=True) as escolher:
            self.assertIs(self.app._garantir_acesso(), CRED)
        escolher.assert_called_once()


if __name__ == "__main__":
    unittest.main()
