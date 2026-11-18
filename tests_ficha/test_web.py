"""Penna Web: sessão, chamadas, envio e download de arquivos, e o que a internet não pode fazer."""
from __future__ import annotations

import contextlib
import os
import shutil
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from fastapi.testclient import TestClient
from penna.services import export as exportacao_conversor
from tests.test_config_seguro import EXEMPLO, config_em

from ficha.servicos import usuarios
from ficha.web.servidor import Configuracao, ProvedorSqlite, criar_app
from tests_ficha.amostras import paciente_ficticio
from tests_ficha.base import texto_da_secretaria

CABECALHO = {"X-Penna": "1"}
SENHA = "senha-segura-1"


class BaseWeb(unittest.TestCase):
    permitir_primeiro_acesso = False

    def setUp(self):
        self.pasta = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.pasta, ignore_errors=True)
        url = os.environ.get("PENNA_TESTE_PG")
        if url:
            from ficha.dados.pg import PoolPg
            self.provedor = PoolPg(url + "?options=-csearch_path%3Dpublic")
            with self.provedor.conexao() as con:
                for tabela in ("auditoria", "numero", "importacao_numeros", "ficha", "paciente", "usuario", "configuracao", "profissional",
                               "resumo_master", "lote", "numero_apac", "faixa"):
                    if tabela != "auditoria":
                        con.execute(f"DELETE FROM {tabela}")
                con.execute("ALTER TABLE auditoria DISABLE TRIGGER auditoria_sem_delete")
                con.execute("DELETE FROM auditoria")
                con.execute("ALTER TABLE auditoria ENABLE TRIGGER auditoria_sem_delete")
        else:
            self.provedor = ProvedorSqlite(self.pasta / "web.db")
        self.addCleanup(self.provedor.fechar)
        self.cfg = Configuracao(cookie_seguro=False, permitir_primeiro_acesso=self.permitir_primeiro_acesso, pasta_temp=self.pasta / "temp")
        self.app = criar_app(self.provedor, self.cfg)
        with self.provedor.conexao() as con:
            usuarios.criar(con, "adm", "Administrador", SENHA, "administrador")
            usuarios.criar(con, "ana", "Ana", SENHA, "digitador", "FATURAMENTO")
        self.http = TestClient(self.app)
        self.addCleanup(self.http.close)

    def chamar(self, metodo, *args, cliente=None):
        r = (cliente or self.http).post(f"/api/{metodo}", json={"args": list(args)}, headers=CABECALHO)
        self.assertEqual(r.status_code, 200, r.text)
        return r.json()

    def entrar(self, login="adm", cliente=None):
        r = self.chamar("entrar", login, SENHA, cliente=cliente)
        self.assertTrue(r["ok"], r)
        return r


class TestSessaoEAcesso(BaseWeb):
    def test_saude_e_pagina(self):
        self.assertEqual(self.http.get("/healthz").json(), {"status": "ok"})
        pagina = self.http.get("/")
        self.assertEqual(pagina.status_code, 200)
        self.assertIn("Penna Ficha", pagina.text)
        self.assertEqual(pagina.headers["x-frame-options"], "DENY")
        self.assertEqual(pagina.headers["cache-control"], "no-store")

    def test_cookie_de_sessao_e_so_http_mesmo_site_e_seguro_por_padrao(self):
        app = criar_app(self.provedor, Configuracao(pasta_temp=self.pasta / "t2"))        # padrão: cookie seguro
        cookie = TestClient(app).get("/").headers["set-cookie"].lower()
        self.assertTrue("httponly" in cookie and "samesite=strict" in cookie and "secure" in cookie, cookie)

    def test_chamada_sem_o_cabecalho_da_pagina_e_recusada(self):
        self.assertEqual(self.http.post("/api/estado", json={"args": []}).status_code, 403)

    def test_so_metodos_publicos_da_ponte(self):
        for nome in ("_db", "_escolher", "chamar", "encerrar", "receber", "inexistente"):
            self.assertEqual(self.http.post(f"/api/{nome}", json={"args": []}, headers=CABECALHO).status_code, 404, nome)

    def test_login_errado_e_certo_e_sessao_de_cada_pessoa(self):
        self.assertFalse(self.chamar("entrar", "adm", "errada")["ok"])
        self.assertIsNone(self.chamar("estado")["usuario"])
        antes = self.http.cookies.get("penna_sessao")
        self.entrar("adm")
        self.assertNotEqual(self.http.cookies.get("penna_sessao"), antes, "o código da sessão muda no login")
        self.assertEqual(self.chamar("estado")["usuario"]["login"], "adm")
        outra = TestClient(self.app)
        self.addCleanup(outra.close)
        self.assertFalse(self.chamar("usuarios", cliente=outra)["ok"], "outro navegador não herda o login")
        self.entrar("ana", cliente=outra)
        self.assertEqual(self.chamar("estado", cliente=outra)["usuario"]["login"], "ana")
        self.assertEqual(self.chamar("estado")["usuario"]["login"], "adm")

    def test_trava_de_senha_errada_vale_para_todas_as_sessoes(self):
        for _ in range(5):
            self.chamar("entrar", "ana", "errada")
        outra = TestClient(self.app)
        self.addCleanup(outra.close)
        r = self.chamar("entrar", "ana", SENHA, cliente=outra)
        self.assertFalse(r["ok"])
        self.assertIn("Aguarde", r["erro"])

    def test_sair_derruba_a_sessao(self):
        self.entrar()
        self.assertTrue(self.chamar("sair")["ok"])
        self.assertIsNone(self.chamar("estado")["usuario"])

    def test_sessao_sem_uso_expira(self):
        self.entrar()
        for sessao in self.app.state.sessoes._por_codigo.values():
            sessao.ultimo_uso -= self.cfg.sessao_minutos * 60 + 5
        self.assertIsNone(self.chamar("estado")["usuario"])

    def test_primeiro_administrador_nao_se_cria_pela_internet(self):
        with self.provedor.conexao() as con:
            con.execute("DELETE FROM usuario")
        estado = self.chamar("estado")
        self.assertTrue(estado["tem_usuarios"], "a tela de criar administrador não aparece")
        r = self.chamar("criar_administrador", "intruso", "Intruso", SENHA, SENHA)
        self.assertFalse(r["ok"])
        self.assertIn("criar_admin", r["erro"])
        with self.provedor.conexao() as con:
            self.assertFalse(usuarios.existe_algum(con))

    def test_pedido_com_argumentos_errados_nao_derruba(self):
        r = self.http.post("/api/entrar", json={"args": [1, 2, 3, 4, 5]}, headers=CABECALHO)
        self.assertEqual(r.json(), {"ok": False, "erro": "Pedido inválido."})
        self.assertEqual(self.http.post("/api/estado", content="isto não é json", headers=CABECALHO).status_code, 400)


class TestPrimeiroAcessoPermitido(BaseWeb):
    permitir_primeiro_acesso = True

    def test_com_a_variavel_ligada_a_tela_cria_o_administrador(self):
        with self.provedor.conexao() as con:
            con.execute("DELETE FROM usuario")
        self.assertFalse(self.chamar("estado")["tem_usuarios"])
        self.assertTrue(self.chamar("criar_administrador", "novo", "Novo", SENHA, SENHA)["ok"])
        self.assertEqual(self.chamar("estado")["usuario"]["login"], "novo")


class TestArquivos(BaseWeb):
    def enviar(self, nome, conteudo: bytes, cliente=None):
        r = (cliente or self.http).post("/api/enviar", files={"arquivo": (nome, conteudo)}, headers=CABECALHO)
        return r

    def test_envio_exige_login(self):
        self.assertEqual(self.enviar("a.txt", b"x").status_code, 401)

    def test_numeracoes_pelo_envio_do_navegador(self):
        self.entrar("adm")
        numeros = [BaseNumero.numero("7", s) for s in range(1, 9)]
        recebido = self.enviar("APAC OCI - 202606.txt", texto_da_secretaria("APAC OCI", "202606", numeros).encode("utf-8")).json()
        self.assertTrue(recebido["ok"], recebido)
        itens = [{"caminho": recebido["codigo"]}]
        previa = self.chamar("numeros_previa", itens)
        self.assertTrue(previa["ok"], previa)
        self.assertEqual(previa["previa"][0]["mes"], "202606")
        gravado = self.chamar("numeros_importar", itens)
        self.assertEqual((gravado["ok"], gravado["total"]), (True, 8))
        self.assertEqual(self.chamar("numeros_resumo", "202606")["situacao"]["tipos"][0]["livres"], 8)

    def test_a_pagina_nao_consegue_ler_arquivo_do_servidor(self):
        self.entrar("adm")
        for alvo in (str(Path(__file__)), "/etc/passwd", "C:\\Windows\\win.ini", "../../x"):
            r = self.chamar("numeros_previa", [{"caminho": alvo}])
            self.assertFalse(r["ok"], alvo)
            self.assertIn("não foi encontrado", r["erro"])

    def test_arquivo_enviado_por_uma_sessao_nao_vale_em_outra(self):
        self.entrar("adm")
        codigo = self.enviar("a.txt", b"conteudo").json()["codigo"]
        outra = TestClient(self.app)
        self.addCleanup(outra.close)
        self.entrar("adm", cliente=outra)
        self.assertFalse(self.chamar("numeros_previa", [{"caminho": codigo}], cliente=outra)["ok"])

    def test_envio_grande_demais_e_recusado(self):
        self.entrar("adm")
        self.cfg.limite_envio_mb = 1
        r = self.enviar("grande.txt", b"x" * (1024 * 1024 + 10)).json()
        self.assertFalse(r["ok"])
        self.assertIn("grande demais", r["erro"])

    def test_download_so_na_sessao_que_gerou(self):
        self.entrar("adm")
        paciente = paciente_ficticio(nome="MARIA DO DOWNLOAD", nascimento="19800101", sexo="F")
        self.assertTrue(self.chamar("salvar_paciente", paciente)["ok"])
        r = self.chamar("exportar_pacientes_excel")
        self.assertTrue(r["ok"], r)
        self.assertTrue(r["url"].startswith("/api/arquivo/"))
        self.assertEqual(r["arquivo"], r["url"].rsplit("/", 1)[1], "só o nome do arquivo, sem caminho do servidor")
        baixado = self.http.get(r["url"])
        self.assertEqual(baixado.status_code, 200)
        self.assertGreater(len(baixado.content), 1000)
        outra = TestClient(self.app)
        self.addCleanup(outra.close)
        self.assertEqual(outra.get(r["url"]).status_code, 401)
        self.entrar("adm", cliente=outra)
        self.assertEqual(outra.get(r["url"]).status_code, 404)

    def test_importar_excel_enviado(self):
        import pandas as pd
        self.entrar("adm")
        excel = self.pasta / "historico.xlsx"
        pd.DataFrame([{"Cpf_Paciente": paciente_ficticio()["cpf"], "Nome_Paciente": "IMPORTADA WEB", "Nome_Da_Mae": "MAE",
                       "Data_Nascimento": "15031990", "Sexo": "F", "Competencia": "202601"}]).to_excel(excel, index=False)
        codigo = self.enviar("historico.xlsx", excel.read_bytes()).json()["codigo"]
        r = self.chamar("importar_excel", codigo)
        self.assertEqual((r["ok"], r["relatorio"]["pacientes_novos"]), (True, 1))

    def test_backup_do_servidor_e_o_pg_dump(self):
        self.entrar("adm")
        r = self.chamar("backup")
        self.assertFalse(r["ok"])
        self.assertIn("pg_dump", r["erro"])

    def test_arquivos_somem_quando_a_sessao_termina(self):
        self.entrar("adm")
        codigo = self.enviar("a.txt", b"x").json()["codigo"]
        pasta = next(iter(self.app.state.sessoes._por_codigo.values())).ponte._pasta
        self.assertTrue(any(pasta.rglob("a.txt")), codigo)
        self.chamar("sair")
        self.assertFalse(pasta.exists())


class TestGerarPeloNavegador(BaseWeb):
    def setUp(self):
        super().setUp()
        pilha = contextlib.ExitStack()
        self.addCleanup(pilha.close)
        pilha.enter_context(config_em(EXEMPLO.read_text(encoding="utf-8")))
        pilha.enter_context(mock.patch.object(exportacao_conversor, "_registrar_remessa", return_value=(None, None, "")))

    def test_ficha_do_comeco_ao_fim_e_arquivos_para_baixar(self):
        self.entrar("adm")
        numeros = [BaseNumero.numero("7", s) for s in range(1, 21)]
        codigo = self.http.post("/api/enviar", files={"arquivo": ("APAC OCI - 202606.txt", texto_da_secretaria("APAC OCI", "202606", numeros).encode())},
                                headers=CABECALHO).json()["codigo"]
        self.assertTrue(self.chamar("numeros_importar", [{"caminho": codigo}])["ok"])
        self.assertTrue(self.chamar("definir_competencia", "202606")["ok"])
        profissional = self.chamar("salvar_profissional", {"nome": "Dr Web", "cbo": "225265", "cnes": "1234567"})
        digitadora = TestClient(self.app)
        self.addCleanup(digitadora.close)
        self.entrar("ana", cliente=digitadora)
        paciente = self.chamar("salvar_paciente", paciente_ficticio(nome="MARIA DA WEB", nascimento="19800101", sexo="F"), cliente=digitadora)
        self.assertTrue(paciente["ok"], paciente)
        pacote = self.chamar("pacote", "0905010035", cliente=digitadora)["pacote"]
        entrada = {"paciente_id": paciente["id"], "procedimento": "0905010035", "data": "20260610", "competencia": "202606",
                   "profissional_id": profissional["id"],
                   "secundarios": [{"codigo": x["codigo"], "quantidade": 1, "marcado": True} for x in pacote["secundarios"]]}
        salva = self.chamar("salvar_ficha", entrada, cliente=digitadora)
        self.assertTrue(salva["ok"], salva)
        gerado = self.chamar("gerar_arquivos", "FATURAMENTO", "202606", True, True, cliente=digitadora)
        self.assertTrue(gerado["ok"], gerado)
        self.assertEqual(gerado["total"], 1)
        for chave in ("txt", "excel", "fichas_pdf"):
            self.assertTrue(gerado[chave].startswith("/api/arquivo/"), (chave, gerado[chave]))
            baixado = digitadora.get(gerado[chave])
            self.assertEqual(baixado.status_code, 200, chave)
            self.assertGreater(len(baixado.content), 100, chave)
        self.assertNotIn("\\", gerado["txt"] + gerado["excel"], "nenhum caminho do servidor chega à página")
        self.assertGreater(len(digitadora.get(gerado["txt"]).content.splitlines()), 1)


class BaseNumero:
    @staticmethod
    def numero(quinto: str, sequencia: int, mes: str = "202606") -> str:
        base = f"33{mes[2:4]}{quinto}{sequencia:07d}"
        return base + str((int(base) % 11) % 10)


if __name__ == "__main__":
    unittest.main()
