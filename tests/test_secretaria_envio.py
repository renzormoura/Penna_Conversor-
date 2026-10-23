"""Envio à Secretaria: cliente do relé, fila local e caso de uso (com um relé de mentira em memória)."""
from __future__ import annotations

import base64
import json
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path

import pandas as pd

from penna.secretaria import Cabecalho, CredencialSetor, abrir, ler_cabecalho, nova_chave, novo_token
from penna.secretaria import credencial as arquivo_credencial
from penna.secretaria.fila import FilaEnvio
from penna.secretaria.rele import ClienteRele, ErroRele, transporte_urllib
from penna.services import secretaria as servico
from penna.services.secretaria import AcessoNegado, ErroEnvio, ResumoPronto

CUSTO = {"t": 1, "m": 64, "p": 1}
SENHA = "senha do faturamento 1"
URL = "https://script.google.com/macros/s/EXEMPLO/exec"
CMPT = "202606"


def nada(*_args):
    return None


class ReleDeMentira:
    """Imita o contrato do relé: autenticação por token, versões crescentes e competência fechada."""

    def __init__(self):
        self.online = True
        self.tokens = {}
        self.estado = {}      # (setor, cmpt) -> {"estado", "ver", "dados"}
        self.chamadas = []

    def __call__(self, url, corpo, timeout):
        if not self.online:
            raise ErroRele("sem_conexao", "teste")
        req = json.loads(corpo)
        self.chamadas.append(req["op"])
        setor = self.tokens.get(req["token"])
        if setor is None:
            return self._erro("nao_autorizado")
        if req["op"] == "status":
            return self._ok(competencias=[
                {"setor": s, "cmpt": c, "estado": v["estado"], "ver": v["ver"], "recebido_em": "t", "publicado": False}
                for (s, c), v in sorted(self.estado.items()) if s == setor
            ])
        if req["op"] == "enviar":
            atual = self.estado.get((setor, req["cmpt"]))
            if atual and atual["estado"] == "fechada":
                return self._erro("competencia_fechada")
            if atual and req["ver"] <= atual["ver"]:
                return self._erro("versao_antiga")
            dados = base64.b64decode(req["dados"])
            self.estado[(setor, req["cmpt"])] = {"estado": "enviada", "ver": req["ver"], "dados": dados}
            return self._ok(cmpt=req["cmpt"], ver=req["ver"], estado="enviada", recebido_em="2026-07-03T10:00:00Z",
                            sha256="x" * 64)
        return self._erro("operacao_invalida")

    @staticmethod
    def _ok(**campos):
        return json.dumps({"ok": True, **campos})

    @staticmethod
    def _erro(codigo):
        return json.dumps({"ok": False, "erro": codigo})


class TestClienteRele(unittest.TestCase):
    def test_url_precisa_ser_https_ou_local(self):
        ClienteRele(URL, "t" * 30)
        ClienteRele("http://127.0.0.1:8787/", "t" * 30)
        for ruim in ("http://script.google.com/x", "ftp://x.test/", "script.google.com", ""):
            with self.subTest(ruim), self.assertRaises(ValueError):
                ClienteRele(ruim, "t" * 30)

    def test_corpo_da_requisicao_e_resposta(self):
        vistos = []

        def transporte(url, corpo, timeout):
            vistos.append(json.loads(corpo))
            return json.dumps({"ok": True, "perfil": "setor"})

        cliente = ClienteRele(URL, "token-de-teste-" + "x" * 20, transporte=transporte, relogio_ms=lambda: 1234)
        self.assertEqual(cliente.ping()["perfil"], "setor")
        self.assertEqual(vistos[0], {"v": 1, "op": "ping", "token": "token-de-teste-" + "x" * 20, "ts": 1234})

    def test_recusa_do_rele_vira_erro_com_codigo(self):
        cliente = ClienteRele(URL, "t" * 30, transporte=lambda *_: json.dumps({"ok": False, "erro": "versao_antiga"}))
        with self.assertRaises(ErroRele) as ctx:
            cliente.status()
        self.assertEqual(ctx.exception.codigo, "versao_antiga")
        self.assertFalse(ctx.exception.transitorio)

    def test_resposta_que_nao_e_json_e_transitoria(self):
        for lixo in ("<html>login do Google</html>", "[]", "123"):
            cliente = ClienteRele(URL, "t" * 30, transporte=lambda *_a, lixo=lixo: lixo)
            with self.subTest(lixo), self.assertRaises(ErroRele) as ctx:
                cliente.ping()
            self.assertEqual(ctx.exception.codigo, "resposta_invalida")
            self.assertTrue(ctx.exception.transitorio)

    def test_codigos_transitorios(self):
        for codigo in ("sem_conexao", "ocupado", "erro_interno", "resposta_invalida"):
            self.assertTrue(ErroRele(codigo).transitorio)
        for codigo in ("nao_autorizado", "competencia_fechada", "versao_antiga", "parametro_invalido"):
            self.assertFalse(ErroRele(codigo).transitorio)

    def test_painel_decodifica(self):
        dados = base64.b64encode(b"PENNA1abc").decode()
        cliente = ClienteRele(URL, "t" * 30, transporte=lambda *_: json.dumps({"ok": True, "dados": dados}))
        self.assertEqual(cliente.painel(CMPT), b"PENNA1abc")

    def test_urllib_segue_o_redirecionamento_do_apps_script(self):
        """O Apps Script responde ao POST com 302 e a resposta vem num GET: o transporte padrão precisa disso."""
        corpos = []

        class Manipulador(BaseHTTPRequestHandler):
            def do_POST(self):
                corpos.append(self.rfile.read(int(self.headers["Content-Length"])))
                self.send_response(302)
                self.send_header("Location", "/resultado")
                self.end_headers()

            def do_GET(self):
                self.send_response(200)
                self.send_header("Content-Type", "application/json")
                self.end_headers()
                self.wfile.write(json.dumps({"ok": True, "servico": "teste"}).encode())

            def log_message(self, *_):
                pass

        servidor = HTTPServer(("127.0.0.1", 0), Manipulador)
        threading.Thread(target=servidor.serve_forever, daemon=True).start()
        try:
            cliente = ClienteRele(f"http://127.0.0.1:{servidor.server_port}/exec", "t" * 30, timeout=10)
            self.assertTrue(cliente.ping()["ok"])
            self.assertEqual(json.loads(corpos[0])["op"], "ping")
        finally:
            servidor.shutdown()
            servidor.server_close()

    def test_sem_servidor_e_sem_conexao(self):
        with self.assertRaises(ErroRele) as ctx:
            transporte_urllib("http://127.0.0.1:9/", b"{}", 2)
        self.assertEqual(ctx.exception.codigo, "sem_conexao")


class _ComPasta(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.pasta = Path(self._tmp.name)


class TestFila(_ComPasta):
    def test_adicionar_listar_ler_remover(self):
        fila = FilaEnvio(self.pasta)
        self.assertEqual(fila.pendentes(), [])
        item = fila.adicionar("FATURAMENTO", CMPT, 1, b"PENNA1-conteudo")
        self.assertEqual([(i.cmpt, i.ver, i.setor) for i in fila.pendentes()], [(CMPT, 1, "FATURAMENTO")])
        self.assertEqual(fila.ler_pacote(item), b"PENNA1-conteudo")
        fila.remover(item)
        self.assertEqual(fila.pendentes(), [])
        self.assertEqual(sorted(p.name for p in self.pasta.iterdir()), ["estado.json"])

    def test_versao_nova_substitui_a_antiga_da_mesma_competencia(self):
        fila = FilaEnvio(self.pasta)
        fila.adicionar("FATURAMENTO", CMPT, 1, b"a")
        fila.adicionar("FATURAMENTO", "202605", 3, b"b")
        fila.adicionar("FATURAMENTO", CMPT, 2, b"c")
        self.assertEqual([(i.cmpt, i.ver) for i in fila.pendentes()], [("202605", 3), (CMPT, 2)])

    def test_ultima_versao_sobrevive_ao_envio(self):
        fila = FilaEnvio(self.pasta)
        self.assertEqual(fila.ultima_versao(CMPT), 0)
        fila.remover(fila.adicionar("FATURAMENTO", CMPT, 4, b"a"))
        self.assertEqual(FilaEnvio(self.pasta).ultima_versao(CMPT), 4)

    def test_falhas_contam_tentativas(self):
        fila = FilaEnvio(self.pasta)
        item = fila.adicionar("FATURAMENTO", CMPT, 1, b"a")
        item = fila.registrar_falha(item, "sem_conexao")
        fila.registrar_falha(item, "ocupado")
        guardado = fila.pendentes()[0]
        self.assertEqual((guardado.tentativas, guardado.ultimo_erro), (2, "ocupado"))

    def test_falha_de_item_ja_substituido_nao_deixa_lixo(self):
        fila = FilaEnvio(self.pasta)
        velho = fila.adicionar("FATURAMENTO", CMPT, 1, b"a")
        fila.adicionar("FATURAMENTO", CMPT, 2, b"b")
        fila.registrar_falha(velho, "sem_conexao")
        self.assertFalse((self.pasta / f"{CMPT}_v1.json").exists())

    def test_arquivos_corrompidos_sao_ignorados(self):
        fila = FilaEnvio(self.pasta)
        fila.adicionar("FATURAMENTO", CMPT, 1, b"a")
        (self.pasta / "202607_v1.json").write_text("{nao e json", encoding="utf-8")
        (self.pasta / "202608_v1.json").write_text(json.dumps({"cmpt": "202608"}), encoding="utf-8")
        (self.pasta / "estado.json").write_text("lixo", encoding="utf-8")
        self.assertEqual([i.cmpt for i in fila.pendentes()], [CMPT])
        self.assertEqual(fila.ultima_versao(CMPT), 0)
        fila.registrar_recibo({"cmpt": CMPT})
        self.assertEqual(fila.recibos(), [{"cmpt": CMPT}])

    def test_recibos_ficam_limitados(self):
        fila = FilaEnvio(self.pasta)
        for i in range(130):
            fila.registrar_recibo({"n": i})
        recibos = fila.recibos()
        self.assertEqual((len(recibos), recibos[0]["n"], recibos[-1]["n"]), (100, 30, 129))


class TestAcesso(_ComPasta):
    def arquivo_cred(self, setor="FATURAMENTO", senha=SENHA) -> Path:
        cred = CredencialSetor(setor, 1, nova_chave(), novo_token(), URL)
        caminho = self.pasta / "entregue.cred"
        caminho.write_bytes(arquivo_credencial.criar(cred, senha, custo=CUSTO))
        return caminho

    def test_instalar_e_desbloquear(self):
        destino = self.pasta / "app"
        self.assertIsNone(servico.setor_instalado(destino))
        self.assertEqual(servico.instalar_credencial(self.arquivo_cred(), destino), "FATURAMENTO")
        self.assertEqual(servico.setor_instalado(destino), "FATURAMENTO")
        cred = servico.desbloquear(SENHA, destino)
        self.assertEqual((cred.setor, cred.url), ("FATURAMENTO", URL))

    def test_senha_errada_e_sem_credencial(self):
        destino = self.pasta / "app"
        with self.assertRaises(ErroEnvio):
            servico.desbloquear(SENHA, destino)
        servico.instalar_credencial(self.arquivo_cred(), destino)
        with self.assertRaises(AcessoNegado):
            servico.desbloquear("senha errada, mas comprida", destino)

    def test_arquivo_que_nao_e_credencial(self):
        lixo = self.pasta / "lixo.cred"
        lixo.write_bytes(b"nao e uma credencial")
        with self.assertRaises(ErroEnvio):
            servico.instalar_credencial(lixo, self.pasta / "app")
        with self.assertRaises(ErroEnvio):
            servico.instalar_credencial(self.pasta / "nao_existe.cred", self.pasta / "app")
        self.assertIsNone(servico.setor_instalado(self.pasta / "app"))

    def test_trocar_credencial_substitui_a_anterior(self):
        destino = self.pasta / "app"
        servico.instalar_credencial(self.arquivo_cred("FATURAMENTO"), destino)
        servico.instalar_credencial(self.arquivo_cred("FARMACIA"), destino)
        self.assertEqual(servico.setor_instalado(destino), "FARMACIA")


def planilha(n=6):
    return pd.DataFrame([{
        "Cod_Procedimento": "0905010035", "Quantidade": "1", "Data_Nascimento": "19900315", "Sexo": "F",
        "IBGE": "3303401", "Cpf_Paciente": "99988877766", "Nome_Paciente": "FULANO SENTINELA",
    }] * n)


class TestEnvio(_ComPasta):
    def setUp(self):
        super().setUp()
        self.cred = CredencialSetor("FATURAMENTO", 1, nova_chave(), novo_token(), URL)
        self.rele = ReleDeMentira()
        self.rele.tokens[self.cred.token] = "FATURAMENTO"
        self.cliente = ClienteRele(URL, self.cred.token, transporte=self.rele)
        self.resumo = servico.preparar_resumo(planilha(), CMPT)

    def enviar(self, resumo=None):
        return servico.enviar_resumo(self.cred, resumo or self.resumo, nada, pasta=self.pasta, cliente=self.cliente)

    def test_resumo_pronto(self):
        self.assertEqual((self.resumo.cmpt, self.resumo.apacs, self.resumo.qtde, self.resumo.linhas), (CMPT, 6, 6, 1))
        self.assertNotIn(b"SENTINELA", self.resumo.conteudo)
        self.assertNotIn(b"99988877766", self.resumo.conteudo)

    def test_resumo_recusa_competencia_ruim_e_planilha_sem_procedimento(self):
        with self.assertRaises(ErroEnvio):
            servico.preparar_resumo(planilha(), "")
        with self.assertRaises(ErroEnvio):
            servico.preparar_resumo(pd.DataFrame([{"Nome_Paciente": "X"}]), CMPT)

    def test_envio_online_chega_cifrado_e_a_fila_fica_vazia(self):
        r = self.enviar()
        self.assertTrue(r.enviado)
        self.assertEqual((r.cmpt, r.ver, r.pendentes), (CMPT, 1, 0))
        recebido = self.rele.estado[("FATURAMENTO", CMPT)]["dados"]
        cabecalho = ler_cabecalho(recebido)
        self.assertEqual((cabecalho.tipo, cabecalho.setor, cabecalho.cmpt, cabecalho.ver, cabecalho.kid),
                         ("resumo", "FATURAMENTO", CMPT, 1, 1))
        self.assertEqual(abrir(self.cred.chave, recebido)[1], self.resumo.conteudo)
        self.assertNotIn(b"proc", recebido, "o conteúdo vai cifrado")
        self.assertEqual(servico.pendentes(self.pasta), 0)

    def test_reenvio_usa_versao_maior(self):
        self.enviar()
        r = self.enviar()
        self.assertEqual(r.ver, 2)
        self.assertEqual(self.rele.estado[("FATURAMENTO", CMPT)]["ver"], 2)

    def test_versao_continua_a_da_secretaria_mesmo_sem_historico_local(self):
        self.rele.estado[("FATURAMENTO", CMPT)] = {"estado": "em_conferencia", "ver": 7, "dados": b""}
        self.assertEqual(self.enviar().ver, 8)

    def test_sem_conexao_guarda_na_fila_e_sincronizar_envia(self):
        self.rele.online = False
        r = self.enviar()
        self.assertFalse(r.enviado)
        self.assertEqual(r.pendentes, 1)
        self.assertEqual(servico.pendentes(self.pasta), 1)
        self.assertEqual(self.rele.estado, {})

        situacao = servico.sincronizar(self.cred, nada, pasta=self.pasta, cliente=self.cliente)
        self.assertFalse(situacao.online)
        self.assertEqual(situacao.pendentes, 1)

        self.rele.online = True
        situacao = servico.sincronizar(self.cred, nada, pasta=self.pasta, cliente=self.cliente)
        self.assertTrue(situacao.online)
        self.assertEqual((situacao.reenviados, situacao.pendentes), (1, 0))
        self.assertEqual([c["cmpt"] for c in situacao.competencias], [CMPT])
        self.assertEqual(self.rele.estado[("FATURAMENTO", CMPT)]["ver"], 1)

    def test_pendencia_antiga_segue_junto_com_o_proximo_envio(self):
        self.rele.online = False
        self.enviar(servico.preparar_resumo(planilha(), "202605"))
        self.rele.online = True
        r = self.enviar()
        self.assertTrue(r.enviado)
        self.assertEqual({c for _, c in self.rele.estado}, {"202605", CMPT})
        self.assertEqual(servico.pendentes(self.pasta), 0)

    def test_conflito_de_versao_regrava_o_pacote_com_a_proxima(self):
        self.rele.online = False
        self.enviar()                        # v1 na fila
        self.rele.estado[("FATURAMENTO", CMPT)] = {"estado": "enviada", "ver": 1, "dados": b"de outro computador"}
        self.rele.online = True
        situacao = servico.sincronizar(self.cred, nada, pasta=self.pasta, cliente=self.cliente)
        self.assertEqual((situacao.reenviados, situacao.pendentes), (1, 0))
        recebido = self.rele.estado[("FATURAMENTO", CMPT)]
        self.assertEqual(recebido["ver"], 2)
        cabecalho, conteudo = abrir(self.cred.chave, recebido["dados"])
        self.assertEqual(cabecalho.ver, 2, "o cabeçalho autenticado acompanha a nova versão")
        self.assertEqual(conteudo, self.resumo.conteudo)

    def test_competencia_fechada_e_recusa_definitiva(self):
        self.rele.estado[("FATURAMENTO", CMPT)] = {"estado": "fechada", "ver": 1, "dados": b""}
        with self.assertRaises(ErroEnvio) as ctx:
            self.enviar()
        self.assertIn("2026/06", str(ctx.exception))
        self.assertEqual(servico.pendentes(self.pasta), 0, "recusa definitiva não fica na fila")

    def test_credencial_revogada(self):
        self.rele.tokens.clear()
        with self.assertRaises(ErroEnvio) as ctx:
            self.enviar()
        self.assertIn("credencial", str(ctx.exception))
        self.assertEqual(servico.pendentes(self.pasta), 0)

    def test_pendencia_descartada_vira_aviso(self):
        self.rele.online = False
        self.enviar(servico.preparar_resumo(planilha(), "202605"))
        self.rele.estado[("FATURAMENTO", "202605")] = {"estado": "fechada", "ver": 1, "dados": b""}
        self.rele.online = True
        r = self.enviar()
        self.assertTrue(r.enviado)
        self.assertEqual(len(r.avisos), 1)
        self.assertIn("2026/05", r.avisos[0])
        self.assertEqual(servico.pendentes(self.pasta), 0)

    def test_falha_do_rele_no_meio_deixa_o_envio_na_fila(self):
        original = self.rele.__call__

        def instavel(url, corpo, timeout):
            if json.loads(corpo)["op"] == "enviar":
                return json.dumps({"ok": False, "erro": "ocupado"})
            return original(url, corpo, timeout)

        cliente = ClienteRele(URL, self.cred.token, transporte=instavel)
        r = servico.enviar_resumo(self.cred, self.resumo, nada, pasta=self.pasta, cliente=cliente)
        self.assertFalse(r.enviado)
        self.assertEqual(servico.pendentes(self.pasta), 1)

    def test_o_que_sai_do_computador_nao_tem_dado_pessoal(self):
        self.enviar()
        pacote = self.rele.estado[("FATURAMENTO", CMPT)]["dados"]
        for segredo in (b"SENTINELA", b"99988877766", b"19900315", b"3303401"):
            self.assertNotIn(segredo, pacote)
        for arquivo in (self.pasta / "fila").rglob("*"):
            if arquivo.is_file():
                self.assertNotIn(b"SENTINELA", arquivo.read_bytes())

    def test_tipos(self):
        self.assertIsInstance(self.resumo, ResumoPronto)
        self.assertEqual(Cabecalho("resumo", "FATURAMENTO", CMPT, 1, 1).setor, "FATURAMENTO")


if __name__ == "__main__":
    unittest.main()
