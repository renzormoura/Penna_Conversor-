"""Penna Master (tela e diálogos): entrada, tabela, botões por situação e formulários, sem laço modal."""
from __future__ import annotations

import tempfile
import unittest
from pathlib import Path
from unittest import mock

try:
    import tkinter as tk

    from penna.ui.master import dialogos
    from penna.ui.master.app import MasterApp
except ImportError:  # sem tkinter
    tk = None

from penna.services import master as servico
from penna.services.master import Conferencia, Entrada, ErroMaster

CUSTO = {"t": 1, "m": 64, "p": 1}
SUBTITULO_ESPERADO = "Secretaria Municipal de Saúde · recebimento e fechamento"
SENHA = "senha da ana bem longa"
URL = "https://script.google.com/macros/s/EXEMPLO/exec"


def entrada(setor="FATURAMENTO", cmpt="202606", estado="enviada", ver=1, publicado=False):
    return Entrada(setor, cmpt, estado, ver, "2026-07-03T10:00:00Z", publicado)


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
        cls.root.update_idletasks()   # deixa o ttk terminar a troca de tema antes de destruir o Tcl
        cls.root.destroy()

    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.pasta = Path(self._tmp.name)
        self.sessao, _ = servico.criar_cofre("ana", SENHA, url=URL, pasta=self.pasta, custo=CUSTO)

    def textos(self, janela):
        achados = []

        def varrer(widget):
            try:
                achados.append(str(widget.cget("text")))
            except tk.TclError:
                pass
            if isinstance(widget, tk.Canvas):  # chips e botões desenham o texto como item do canvas
                for item in widget.find_all():
                    try:
                        achados.append(str(widget.itemcget(item, "text")))
                    except tk.TclError:
                        pass
            for filho in widget.winfo_children():
                varrer(filho)

        varrer(janela)
        return " | ".join(achados)


class TestDialogoFormulario(_ComTk):
    def formulario(self, executar):
        return dialogos.DialogoFormulario(
            self.root, "Titulo", "sub",
            [dialogos.Campo("nome", "Nome"), dialogos.Campo("senha", "Senha", secreto=True),
             dialogos.Campo("girar", "Girar", marcar=True)], "Ok", executar)

    def test_sucesso_fecha_com_o_resultado(self):
        dialogo = self.formulario(lambda v: v)
        dialogo.entradas["nome"].insert(0, "  Bia  ")
        dialogo.entradas["senha"].insert(0, " segredo ")
        dialogo.confirmar()
        self.assertEqual(dialogo.resultado, {"nome": "Bia", "senha": " segredo ", "girar": False},
                         "o nome perde os espaços das pontas; a senha, não")

    def test_erro_do_servico_mantem_aberto_e_mostra_o_motivo(self):
        def executar(_v):
            raise ErroMaster("As senhas não conferem.")

        dialogo = self.formulario(executar)
        dialogo.confirmar()
        self.assertEqual(dialogo.erro.cget("text"), "As senhas não conferem.")
        self.assertTrue(dialogo.winfo_exists())
        dialogo.destroy()

    def test_caixa_de_selecao(self):
        dialogo = self.formulario(lambda v: v)
        dialogo._marcas["girar"].set(True)
        dialogo.confirmar()
        self.assertTrue(dialogo.resultado["girar"])

    def test_cancelar(self):
        dialogo = self.formulario(lambda v: v)
        dialogo.cancelar()
        self.assertIsNone(dialogo.resultado)

    def test_senhas_que_nao_conferem(self):
        with self.assertRaises(ErroMaster):
            dialogos._conferem({"senha": "a", "confirmar": "b"})
        dialogos._conferem({"senha": "a", "confirmar": "a"})


class TestOutrosDialogos(_ComTk):
    def test_conferencia_mostra_totais_problemas_e_linhas(self):
        conferencia = Conferencia(
            "FATURAMENTO", "202606", 2, {"apacs": 42, "qtde": 118},
            [{"proc": "0905010035", "faixa": "20-39", "sexo": "F", "municipio": "330340", "apacs": 6, "qtde": 12}],
            ("A soma difere.",), gerado_em="2026-07-03T10:15:00-03:00", responsavel="Maria",
        )
        dialogo = dialogos.DialogoConferencia(self.root, conferencia, "Recebida")
        texto = self.textos(dialogo)
        for esperado in ("FATURAMENTO · 2026/06", "Versão 2", "Maria", "42", "118", "Atenção: A soma difere.", "Recebida"):
            self.assertIn(esperado, texto)
        self.assertEqual(len(dialogo.arvore.get_children()), 1)
        dialogo.destroy()

    def test_conferencia_limita_as_linhas_mostradas(self):
        linhas = [{"proc": f"{i:010d}", "faixa": "*", "sexo": "*", "municipio": "*", "apacs": 5, "qtde": 5} for i in range(300)]
        dialogo = dialogos.DialogoConferencia(self.root, Conferencia("S1", "202606", 1, {}, linhas, ()))
        self.assertEqual(len(dialogo.arvore.get_children()), dialogos.MAX_LINHAS_NA_CONFERENCIA)
        dialogo.destroy()

    def test_hash_do_master_e_copiar(self):
        dialogo = dialogos.DialogoHash(self.root, "ab" * 32)
        self.assertEqual(dialogo.campo.get(), "ab" * 32)
        dialogo.copiar()
        self.assertEqual(self.root.clipboard_get(), "ab" * 32)
        self.assertIn("copiado", dialogo.aviso.cget("text"))
        dialogo.destroy()

    def test_rele_salva_e_testa(self):
        dialogo = dialogos.DialogoRele(self.root, self.sessao)
        self.assertEqual(dialogo.url.get(), URL)
        with mock.patch.object(servico, "testar_rele", return_value="Relé respondeu e reconheceu este master."):
            dialogo.url.delete(0, "end")
            dialogo.url.insert(0, URL + "x")
            dialogo.salvar_e_testar()
        self.assertEqual(self.sessao.cofre.url, URL + "x")
        self.assertIn("reconheceu", dialogo.resultado_teste.cget("text"))
        dialogo.url.delete(0, "end")
        dialogo.url.insert(0, "http://sem-https.test/exec")
        dialogo.salvar_e_testar()
        self.assertIn("https", dialogo.resultado_teste.cget("text"))
        dialogo.destroy()

    def test_masters_lista_e_nao_remove_a_si_mesmo(self):
        dialogo = dialogos.DialogoMasters(self.root, self.sessao)
        self.assertEqual(dialogo.lista.get(0), "ana · analista  (você)")
        dialogo.remover()
        self.assertIn("não pode remover", dialogo.aviso.cget("text"))
        self.assertEqual(self.sessao.cofre.masters, ["ana"])
        dialogo.destroy()


class TestMastersPorPapel(_ComTk):
    def final(self):
        """Sessão de um master final, aberta a partir do arquivo que o analista exporta."""
        self.sessao.cofre.adicionar_master("diretoria", "senha da diretoria 1", "t" * 40, papel="final", custo=CUSTO)
        arquivo = self.pasta / "entrega" / "cofre.json"
        servico.exportar_cofre_final(self.sessao, arquivo)
        return servico.restaurar_cofre(arquivo, "senha da diretoria 1", self.pasta / "final")

    def test_lista_mostra_o_papel_de_cada_master_e_o_analista_ve_as_acoes_de_gestao(self):
        self.sessao.cofre.adicionar_master("diretoria", "senha da diretoria 1", "t" * 40, papel="final", custo=CUSTO)
        dialogo = dialogos.DialogoMasters(self.root, self.sessao)
        self.assertEqual([dialogo.lista.get(i) for i in range(2)], ["ana · analista  (você)", "diretoria · final"])
        textos = self.textos(dialogo)
        for esperado in ("Adicionar…", "Remover", "Cofre do final…", "Backup do cofre…"):
            self.assertIn(esperado, textos)
        dialogo.destroy()

    def test_adicionar_master_final_marca_o_papel(self):
        dialogo = dialogos.DialogoMasters(self.root, self.sessao)
        with mock.patch.object(servico, "novo_master") as novo, \
                mock.patch.object(dialogos.DialogoFormulario, "exibir", autospec=True) as exibir:
            exibir.side_effect = lambda form: form._executar(
                {"nome": "diretoria", "senha": "s" * 10, "confirmar": "s" * 10, "final": True}) or True
            dialogo.adicionar()
        self.assertEqual(novo.call_args.kwargs["papel"], "final")
        dialogo.destroy()

    def test_entregar_o_cofre_do_final(self):
        self.sessao.cofre.adicionar_master("diretoria", "senha da diretoria 1", "t" * 40, papel="final", custo=CUSTO)
        dialogo = dialogos.DialogoMasters(self.root, self.sessao)
        destino = self.pasta / "para_diretoria.json"
        with mock.patch("penna.ui.master.dialogos.filedialog.asksaveasfilename", return_value=str(destino)):
            dialogo.entregar_final()
        self.assertTrue(destino.exists())
        self.assertIn("Salvo em", dialogo.aviso.cget("text"))
        self.assertNotIn("setores", destino.read_text())
        dialogo.destroy()

    def test_final_so_ve_a_propria_senha_no_dialogo_de_masters(self):
        sessao = self.final()
        dialogo = dialogos.DialogoMasters(self.root, sessao)
        textos = self.textos(dialogo)
        self.assertIn("Trocar senha…", textos)
        for ausente in ("Adicionar…", "Remover", "Cofre do final…", "Backup do cofre…"):
            self.assertNotIn(ausente, textos)
        dialogo.destroy()


class TestBackupNaTela(_ComTk):
    def test_botao_de_backup_grava_e_avisa(self):
        dialogo = dialogos.DialogoMasters(self.root, self.sessao)
        destino = self.pasta / "meu_backup.json"
        with mock.patch("penna.ui.master.dialogos.filedialog.asksaveasfilename", return_value=str(destino)):
            dialogo.backup()
        self.assertTrue(destino.exists())
        self.assertIn("Backup salvo", dialogo.aviso.cget("text"))
        with mock.patch("penna.ui.master.dialogos.filedialog.asksaveasfilename", return_value=""):
            dialogo.aviso.configure(text="")
            dialogo.backup()
        self.assertEqual(dialogo.aviso.cget("text"), "")
        dialogo.destroy()

    def test_primeiro_acesso_oferece_restaurar_backup(self):
        dialogo = dialogos.DialogoFormulario(
            self.root, "Primeiro acesso", "x", [dialogos.Campo("nome", "Nome")], "Criar", lambda v: v,
            extra=("Restaurar backup…", dialogos.RESTAURAR_BACKUP))
        self.assertIn("Restaurar backup…", self.textos(dialogo))
        dialogo.fechar(dialogos.RESTAURAR_BACKUP)
        self.assertIs(dialogo.resultado, dialogos.RESTAURAR_BACKUP)


class TestTela(_ComTk):
    def setUp(self):
        super().setUp()
        self.janela = tk.Toplevel(self.root)
        self.janela.withdraw()
        self.app = MasterApp(self.janela)
        self.addCleanup(self.janela.destroy)
        self.app.sessao = self.sessao
        self.status = []
        self.app._set_status = lambda msg, tipo="info": self.status.append((msg, tipo))

    def selecionar(self, indice):
        self.app.tree.selection_set(str(indice))
        self.app.tree.event_generate("<<TreeviewSelect>>")
        self.janela.update_idletasks()
        self.app._atualizar_botoes()

    def test_botoes_dependem_da_situacao_da_competencia(self):
        self.app._preencher([entrada(estado="enviada"), entrada(estado="fechada", cmpt="202605"),
                             entrada(estado="reaberta", cmpt="202604")])
        for esperado, indice in (((True, True, False), 0), ((True, True, True), 1), ((True, False, False), 2)):
            self.selecionar(indice)
            self.assertEqual((self.app.btn_conferir.habilitado, self.app.btn_fechar.habilitado, self.app.btn_reabrir.habilitado),
                             esperado, indice)

    def test_sem_selecao_nada_habilitado_e_lista_vazia_avisa(self):
        self.app._preencher([])
        self.assertFalse(self.app.btn_conferir.habilitado)
        self.assertIn("Nenhum setor", self.app.vazio.cget("text"))
        self.app._preencher([entrada()])
        self.assertEqual(len(self.app.tree.get_children()), 1)

    def test_tabela_mostra_competencia_versao_e_painel(self):
        self.app._preencher([entrada(estado="fechada", ver=3, publicado=True)])
        valores = self.app.tree.item("0", "values")
        self.assertEqual(tuple(valores[:4]), ("FATURAMENTO", "2026/06", "v3", "Fechada"))
        self.assertEqual(valores[5], "Publicado")

    def test_entrar_sem_cofre_e_cancelar_fecha_a_janela(self):
        with mock.patch("penna.ui.master.app.servico.cofre_existe", return_value=False), \
                mock.patch("penna.ui.master.app.dialogos.primeiro_acesso", return_value=None), \
                mock.patch.object(self.app.root, "destroy") as fechar:
            self.app.sessao = None
            self.app._entrar()
        fechar.assert_called_once()

    def test_entrar_com_cofre_mostra_o_master_e_atualiza(self):
        with mock.patch("penna.ui.master.app.servico.cofre_existe", return_value=True), \
                mock.patch("penna.ui.master.app.dialogos_comuns.pedir_senha", return_value=self.sessao), \
                mock.patch.object(self.app, "atualizar") as atualizar:
            self.app.sessao = None
            self.app._entrar()
        atualizar.assert_called_once()
        self.assertIs(self.app.sessao, self.sessao)

    def test_restaurar_backup_no_primeiro_acesso(self):
        with mock.patch("penna.ui.master.app.servico.cofre_existe", return_value=False),                 mock.patch("penna.ui.master.app.dialogos.primeiro_acesso", return_value=dialogos.RESTAURAR_BACKUP),                 mock.patch("penna.ui.master.app.filedialog.askopenfilename", return_value="backup.json"),                 mock.patch("penna.ui.master.app.dialogos_comuns.pedir_senha", return_value=self.sessao) as senha,                 mock.patch.object(self.app, "atualizar"):
            self.app.sessao = None
            self.app._entrar()
        self.assertIs(self.app.sessao, self.sessao)
        self.assertEqual(senha.call_args.kwargs["titulo"], "Restaurar o cofre")

    def test_restaurar_cancelado_fecha_a_janela(self):
        with mock.patch("penna.ui.master.app.servico.cofre_existe", return_value=False),                 mock.patch("penna.ui.master.app.dialogos.primeiro_acesso", return_value=dialogos.RESTAURAR_BACKUP),                 mock.patch("penna.ui.master.app.filedialog.askopenfilename", return_value=""),                 mock.patch.object(self.app.root, "destroy") as fechar:
            self.app.sessao = None
            self.app._entrar()
        fechar.assert_called_once()

    def test_ao_entrar_o_master_e_saudado_pelo_primeiro_nome(self):
        sessao, _ = servico.criar_cofre("Bruno Lima", SENHA, url=URL, pasta=self.pasta / "bruno", custo=CUSTO)
        with mock.patch("penna.ui.master.app.servico.cofre_existe", return_value=True),                 mock.patch("penna.ui.master.app.dialogos_comuns.pedir_senha", return_value=sessao),                 mock.patch.object(self.app, "atualizar"):
            self.app.sessao = None
            self.app._entrar()
        subtitulo = self.app.header._subtitulo.cget("text")
        self.assertIn("Bruno", subtitulo)
        self.assertNotIn("Lima", subtitulo)
        self.assertTrue(subtitulo.endswith(SUBTITULO_ESPERADO), subtitulo)

    def test_primeiro_acesso_mostra_o_hash_para_o_rele(self):
        with mock.patch("penna.ui.master.app.servico.cofre_existe", return_value=False), \
                mock.patch("penna.ui.master.app.dialogos.primeiro_acesso", return_value=(self.sessao, "h" * 64)), \
                mock.patch("penna.ui.master.app.dialogos.mostrar_hash") as mostrar, \
                mock.patch.object(self.app, "atualizar"):
            self.app.sessao = None
            self.app._entrar()
        mostrar.assert_called_once()
        self.assertEqual(mostrar.call_args.args[1], "h" * 64)

    def test_sem_url_pede_para_configurar_o_rele(self):
        sessao, _ = servico.criar_cofre("bia", SENHA, pasta=self.pasta / "b", custo=CUSTO)
        with mock.patch("penna.ui.master.app.servico.cofre_existe", return_value=True), \
                mock.patch("penna.ui.master.app.dialogos_comuns.pedir_senha", return_value=sessao), \
                mock.patch.object(self.app, "atualizar") as atualizar:
            self.app._entrar()
        atualizar.assert_not_called()
        self.assertIn("Relé", self.status[-1][0])

    def test_tela_do_master_final_mostra_so_o_consolidado(self):
        sessao = TestMastersPorPapel.final(self)
        self.app.sessao = sessao
        self.app._aplicar_papel()
        self.janela.update_idletasks()
        self.assertEqual(self.app.secao.cget("text"), "CONSOLIDADO PUBLICADO")
        self.assertIn("Master final: diretoria", self.textos(self.app.header))
        self.assertIn("consolidado publicado", self.app.header._subtitulo.cget("text"))
        for oculto in (self.app._botoes["setor"], self.app._botoes["credencial"], self.app._linha_acoes):
            self.assertEqual(oculto.winfo_manager(), "", "ação do analista não aparece para o final")
        self.assertEqual(self.app._botoes["masters"].winfo_manager(), "pack")
        self.app._preencher([Entrada("FATURAMENTO", "202606", "fechada", 2, "2026-07-03T12:00:00Z", True)])
        valores = self.app.tree.item("0", "values")
        self.assertEqual((valores[3], valores[5]), ("Publicado", "Disponível"))
        self.app._preencher([])
        self.assertIn("analista ainda não publicou", self.app.vazio.cget("text"))

    def test_atualizar_do_final_le_o_consolidado_e_nao_a_lista_dos_setores(self):
        sessao = TestMastersPorPapel.final(self)
        self.app.sessao = sessao
        self.app._aplicar_papel()
        dados = servico.DadosGerais([Entrada("FATURAMENTO", "202606", "fechada", 1, "2026-07-03T12:00:00Z", True)], {}, ["FATURAMENTO"], [])
        self.app._tarefa = self._tarefa_sincrona(None)
        with mock.patch.object(servico, "dados_do_final", return_value=dados) as final, \
                mock.patch.object(servico, "listar_entradas") as setores:
            self.app.atualizar()
        final.assert_called_once()
        setores.assert_not_called()
        self.assertEqual(len(self.app.tree.get_children()), 1)
        self.assertIn("1 publicação", self.status[-1][0])

    def test_final_nao_confere_nem_fecha(self):
        sessao = TestMastersPorPapel.final(self)
        self.app.sessao = sessao
        self.app._preencher([entrada(estado="fechada", publicado=True)])
        self.selecionar(0)
        with mock.patch.object(servico, "conferir") as conferir:
            self.app.conferir()
        conferir.assert_not_called()

    def _tarefa_sincrona(self, resultado):
        def tarefa(titulo, detalhe, funcao, ao_ok):
            ao_ok(funcao(lambda *_: None) if resultado is None else resultado)
        return tarefa

    def test_fechar_e_publicar_confirma_e_atualiza(self):
        self.app._preencher([entrada(estado="em_conferencia")])
        self.selecionar(0)
        with mock.patch("penna.ui.master.app.messagebox.askyesno", return_value=True) as pergunta, \
                mock.patch.object(servico, "fechar_e_publicar", return_value={}) as fechar, \
                mock.patch.object(self.app, "_tarefa", side_effect=self._tarefa_sincrona(None)), \
                mock.patch.object(self.app, "atualizar") as atualizar:
            self.app.fechar_e_publicar()
        pergunta.assert_called_once()
        self.assertEqual(fechar.call_args.args[1:3], ("FATURAMENTO", "202606"))
        atualizar.assert_called_once()
        self.assertEqual(self.status[-1][1], "sucesso")

    def test_fechar_recusado_na_confirmacao_nao_faz_nada(self):
        self.app._preencher([entrada()])
        self.selecionar(0)
        with mock.patch("penna.ui.master.app.messagebox.askyesno", return_value=False), \
                mock.patch.object(self.app, "_tarefa") as tarefa:
            self.app.fechar_e_publicar()
            self.app.reabrir()
        tarefa.assert_not_called()

    def test_reabrir_confirma_e_chama_o_servico(self):
        self.app._preencher([entrada(estado="fechada")])
        self.selecionar(0)
        with mock.patch("penna.ui.master.app.messagebox.askyesno", return_value=True), \
                mock.patch.object(servico, "reabrir") as reabrir, \
                mock.patch.object(self.app, "_tarefa", side_effect=self._tarefa_sincrona(None)), \
                mock.patch.object(self.app, "atualizar"):
            self.app.reabrir()
        self.assertEqual(reabrir.call_args.args[1:3], ("FATURAMENTO", "202606"))

    def test_conferir_abre_o_dialogo_com_a_situacao(self):
        self.app._preencher([entrada(estado="retificada")])
        self.selecionar(0)
        conferencia = Conferencia("FATURAMENTO", "202606", 2, {"apacs": 1, "qtde": 1}, [], ())
        with mock.patch.object(servico, "conferir", return_value=conferencia), \
                mock.patch.object(self.app, "_tarefa", side_effect=self._tarefa_sincrona(None)), \
                mock.patch("penna.ui.master.app.dialogos.conferir") as abrir:
            self.app.conferir()
        self.assertEqual(abrir.call_args.args[2:], ("Retificada, aguardando conferência", "warning"))

    def test_erro_de_tarefa_vira_mensagem_de_usuario(self):
        capturado = {}

        def iniciar(titulo, detalhe, funcao, concluir):
            capturado["concluir"] = concluir

        self.app._tasks.iniciar = iniciar
        self.app._tarefa("t", "d", lambda p: None, lambda v: None)
        with mock.patch("penna.ui.master.app.messagebox.showerror") as erro:
            capturado["concluir"]({"ok": False, "erro": ErroMaster("Sem conexão com o relé.")})
            capturado["concluir"]({"ok": False, "erro": ValueError("bug")})
        self.assertEqual(erro.call_args_list[0].args[1], "Sem conexão com o relé.")
        self.assertIn("Erro inesperado", erro.call_args_list[1].args[1])

    def test_nova_credencial_exige_um_setor_conhecido(self):
        with mock.patch("penna.ui.master.app.messagebox.showinfo") as aviso:
            self.app.nova_credencial()
        aviso.assert_called_once()
        self.sessao.cofre.cadastrar_setor("FATURAMENTO")
        with mock.patch("penna.ui.master.app.dialogos.nova_credencial", return_value=Path("x.cred")) as dialogo:
            self.app.nova_credencial()  # um único setor no cofre: usa esse
        self.assertEqual(dialogo.call_args.args[2], "FATURAMENTO")


if __name__ == "__main__":
    unittest.main()
