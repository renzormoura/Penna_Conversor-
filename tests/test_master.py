"""Penna Master: cofre, masters, setores, conferência, fechamento e painéis (com um relé de mentira completo)."""
from __future__ import annotations

import json
import tempfile
import unittest
from datetime import datetime, timezone
from pathlib import Path

import pandas as pd

from penna.secretaria import Cabecalho, abrir, hash_do_token, nova_chave, selar
from penna.secretaria import credencial as arquivo_credencial
from penna.secretaria.rele import ClienteRele, ErroRele
from penna.services import master as m
from penna.services import secretaria as envio
from penna.services.master import AcessoNegadoMaster, ErroMaster

CUSTO = {"t": 1, "m": 64, "p": 1}
SENHA = "senha da ana bem longa"
SENHA_SETOR = "senha do faturamento 1"
URL = "https://script.google.com/macros/s/EXEMPLO/exec"
AGORA = datetime(2026, 7, 3, 12, 0, tzinfo=timezone.utc)
TRANSICOES = {
    "em_conferencia": ("enviada", "retificada", "em_conferencia"),
    "fechada": ("em_conferencia", "fechada"),
    "reaberta": ("fechada", "reaberta"),
}
OPS_MASTER = {"listar", "baixar", "estado", "publicar", "cadastrar", "revogar", "tokens"}
OPS_SETOR = {"enviar", "status", "painel"}


class _Falha(Exception):
    def __init__(self, codigo):
        self.codigo = codigo


class ReleCompleto:
    """Imita o contrato do relé inteiro: perfis, tokens por hash, versões, estados e painéis."""

    def __init__(self, hash_master):
        self.online = True
        self.tokens = {hash_master: {"perfil": "master", "setor": None, "nome": "inicial", "ativo": True}}
        self.est, self.pacotes, self.paineis = {}, {}, {}
        self.chamadas = []   # operações recebidas, na ordem

    def __call__(self, url, corpo, timeout):
        if not self.online:
            raise ErroRele("sem_conexao", "teste")
        req = json.loads(corpo)
        reg = self.tokens.get(hash_do_token(req["token"]))
        if not reg or not reg["ativo"]:
            return self._erro("nao_autorizado")
        op = req["op"]
        self.chamadas.append(op)
        permitido = {"master": OPS_MASTER | {"ping"}, "setor": OPS_SETOR | {"ping"}}[reg["perfil"]]
        if op not in permitido:
            return self._erro("proibido")
        try:
            return json.dumps({"ok": True, **getattr(self, "op_" + op)(req, reg)})
        except _Falha as falha:
            return self._erro(falha.codigo)

    @staticmethod
    def _erro(codigo):
        return json.dumps({"ok": False, "erro": codigo})

    @staticmethod
    def _dados(req):
        import base64
        return base64.b64decode(req["dados"])

    def op_ping(self, req, reg):
        return {"perfil": reg["perfil"], "setor": reg["setor"]}

    def op_enviar(self, req, reg):
        chave = (reg["setor"], req["cmpt"])
        atual = self.est.get(chave)
        if atual and atual["estado"] == "fechada":
            raise _Falha("competencia_fechada")
        if atual and req["ver"] <= atual["ver"]:
            raise _Falha("versao_antiga")
        estado = "retificada" if atual and atual["estado"] == "reaberta" else "enviada"
        self.est[chave] = {"estado": estado, "ver": req["ver"], "publicado": False}
        self.pacotes[(*chave, req["ver"])] = self._dados(req)
        return {"cmpt": req["cmpt"], "ver": req["ver"], "estado": estado, "recebido_em": "2026-07-03T10:00:00Z", "sha256": "x" * 64}

    def _linhas(self, setor=None, cmpt=None):
        return [
            {"setor": s, "cmpt": c, "estado": v["estado"], "ver": v["ver"], "recebido_em": "t", "publicado": v["publicado"]}
            for (s, c), v in sorted(self.est.items()) if (setor is None or s == setor) and (cmpt is None or c == cmpt)
        ]

    def op_status(self, req, reg):
        return {"competencias": self._linhas(setor=reg["setor"])}

    def op_listar(self, req, reg):
        return {"competencias": self._linhas(cmpt=req.get("cmpt"))}

    def op_baixar(self, req, reg):
        import base64
        atual = self.est.get((req["setor"], req["cmpt"]))
        if not atual:
            raise _Falha("inexistente")
        ver = req.get("ver") or atual["ver"]
        dados = self.pacotes.get((req["setor"], req["cmpt"], ver))
        if dados is None:
            raise _Falha("inexistente")
        return {"setor": req["setor"], "cmpt": req["cmpt"], "ver": ver, "dados": base64.b64encode(dados).decode(), "sha256": "x" * 64}

    def op_estado(self, req, reg):
        atual = self.est.get((req["setor"], req["cmpt"]))
        if req["estado"] not in TRANSICOES:
            raise _Falha("estado_invalido")
        if not atual:
            raise _Falha("inexistente")
        if atual["estado"] not in TRANSICOES[req["estado"]]:
            raise _Falha("estado_invalido")
        atual["estado"] = req["estado"]
        if req["estado"] != "fechada":
            atual["publicado"] = False
            self.paineis.pop((req["setor"], req["cmpt"]), None)
        return {"setor": req["setor"], "cmpt": req["cmpt"], "estado": req["estado"]}

    def op_publicar(self, req, reg):
        atual = self.est.get((req["setor"], req["cmpt"]))
        if not atual:
            raise _Falha("inexistente")
        if atual["estado"] != "fechada":
            raise _Falha("competencia_nao_fechada")
        self.paineis[(req["setor"], req["cmpt"])] = self._dados(req)
        atual["publicado"] = True
        return {"setor": req["setor"], "cmpt": req["cmpt"], "sha256": "y" * 64, "publicado_em": "t"}

    def op_painel(self, req, reg):
        import base64
        atual = self.est.get((reg["setor"], req["cmpt"]))
        if not atual:
            raise _Falha("inexistente")
        if atual["estado"] != "fechada":
            raise _Falha("competencia_nao_fechada")
        if (reg["setor"], req["cmpt"]) not in self.paineis:
            raise _Falha("nao_publicado")
        return {"cmpt": req["cmpt"], "dados": base64.b64encode(self.paineis[(reg["setor"], req["cmpt"])]).decode(), "sha256": "y" * 64}

    def op_cadastrar(self, req, reg):
        if req["hash"] in self.tokens:
            raise _Falha("ja_existe")
        self.tokens[req["hash"]] = {"perfil": req["perfil"], "setor": req.get("setor"), "nome": req.get("nome", ""), "ativo": True}
        return {}

    def op_revogar(self, req, reg):
        if req["hash"] not in self.tokens:
            raise _Falha("inexistente")
        if req["hash"] == hash_do_token(req["token"]):
            raise _Falha("proibido")
        self.tokens[req["hash"]]["ativo"] = False
        return {}

    def op_tokens(self, req, reg):
        return {"tokens": [{"hash8": h[:8], **v} for h, v in self.tokens.items()]}


def nada(*_args):
    return None


def planilha(n=6, procedimento="0905010035"):
    return pd.DataFrame([{
        "Cod_Procedimento": procedimento, "Quantidade": "1", "Data_Nascimento": "19900315", "Sexo": "F",
        "IBGE": "3303401", "Cpf_Paciente": "99988877766", "Nome_Paciente": "FULANO SENTINELA",
    }] * n)


class _Base(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.raiz = Path(self._tmp.name)
        self.pasta = self.raiz / "master"
        self.sessao, hash_master = m.criar_cofre("ana", SENHA, url=URL, pasta=self.pasta, custo=CUSTO)
        self.rele = ReleCompleto(hash_master)
        self.cliente = ClienteRele(URL, self.sessao.cofre.token_de("ana"), transporte=self.rele)

    def cadastrar(self, setor="FATURAMENTO"):
        """Cadastra o setor e devolve a credencial já aberta, como o setor a veria."""
        destino = self.raiz / f"{setor}.cred"
        m.cadastrar_setor(self.sessao, setor, SENHA_SETOR, destino, cliente=self.cliente, custo=CUSTO)
        return arquivo_credencial.abrir(destino.read_bytes(), SENHA_SETOR)

    def enviar(self, cred, cmpt="202606", n=6, pasta=None):
        cliente = ClienteRele(URL, cred.token, transporte=self.rele)
        resumo = envio.preparar_resumo(planilha(n), cmpt)
        return envio.enviar_resumo(cred, resumo, nada, pasta=pasta or self.raiz / f"setor_{cred.setor}", cliente=cliente)


class TestCofre(_Base):
    def test_criar_e_abrir(self):
        sessao = m.abrir_cofre(SENHA, self.pasta)
        self.assertEqual((sessao.nome, sessao.cofre.url), ("ana", URL))
        self.assertTrue(m.cofre_existe(self.pasta))
        self.assertEqual(m.hash_do_master(sessao), hash_do_token(sessao.cofre.token_de("ana")))

    def test_senha_errada_sem_cofre_e_cofre_repetido(self):
        with self.assertRaises(AcessoNegadoMaster):
            m.abrir_cofre("senha errada bem longa", self.pasta)
        with self.assertRaises(ErroMaster):
            m.abrir_cofre(SENHA, self.raiz / "outro")
        with self.assertRaises(ErroMaster):
            m.criar_cofre("bia", "outra senha bem longa", pasta=self.pasta, custo=CUSTO)
        self.assertEqual(m.abrir_cofre(SENHA, self.pasta).nome, "ana", "o cofre existente não foi sobrescrito")

    def test_primeiro_acesso_valida_nome_senha_e_url(self):
        pasta = self.raiz / "novo"
        for nome, senha, url in (("", SENHA, ""), ("bia", "curta", ""), ("bia", SENHA, "http://x.test/exec")):
            with self.subTest((nome, senha, url)), self.assertRaises(ErroMaster):
                m.criar_cofre(nome, senha, url=url, pasta=pasta, custo=CUSTO)
        self.assertFalse(m.cofre_existe(pasta))

    def test_configurar_url_e_persistir(self):
        sessao, _ = m.criar_cofre("bia", SENHA, pasta=self.raiz / "b", custo=CUSTO)
        with self.assertRaises(ErroMaster):
            m.listar_entradas(sessao)  # sem URL configurada
        with self.assertRaises(ErroMaster):
            m.configurar_url(sessao, "script.google.com/x")
        m.configurar_url(sessao, " " + URL + " ")
        self.assertEqual(m.abrir_cofre(SENHA, self.raiz / "b").cofre.url, URL)

    def test_testar_rele(self):
        self.assertIn("reconheceu", m.testar_rele(self.sessao, cliente=self.cliente))
        self.rele.tokens.clear()
        with self.assertRaises(ErroMaster) as erro:
            m.testar_rele(self.sessao, cliente=self.cliente)
        self.assertIn("não reconheceu", str(erro.exception))

    def test_sem_conexao_vira_mensagem_de_usuario(self):
        self.rele.online = False
        with self.assertRaises(ErroMaster) as erro:
            m.listar_entradas(self.sessao, cliente=self.cliente)
        self.assertIn("Sem conexão", str(erro.exception))


class TestBackup(_Base):
    def test_backup_abre_com_as_senhas_dos_masters_e_traz_os_setores(self):
        self.cadastrar()
        m.novo_master(self.sessao, "bia", "senha da bia bem longa", cliente=self.cliente, custo=CUSTO)
        destino = self.raiz / "cofres" / "backup.json"
        self.assertEqual(m.copiar_cofre(self.sessao, destino), destino)
        for senha, nome in ((SENHA, "ana"), ("senha da bia bem longa", "bia")):
            restaurado = m.restaurar_cofre(destino, senha, self.raiz / f"novo_{nome}")
            self.assertEqual(restaurado.nome, nome)
            self.assertEqual(restaurado.cofre.setores(), ["FATURAMENTO"])
            self.assertEqual(restaurado.cofre.chave_do_setor("FATURAMENTO"), self.sessao.cofre.chave_do_setor("FATURAMENTO"))
            self.assertTrue(m.cofre_existe(self.raiz / f"novo_{nome}"))
        self.assertNotIn(b"FATURAMENTO", destino.read_bytes())
        self.assertEqual(list(destino.parent.glob("*.tmp")), [])

    def test_restaurar_nao_sobrescreve_cofre_existente_nem_aceita_lixo_ou_senha_errada(self):
        destino = self.raiz / "backup.json"
        m.copiar_cofre(self.sessao, destino)
        with self.assertRaises(ErroMaster):
            m.restaurar_cofre(destino, SENHA, self.pasta)      # já existe cofre aqui
        with self.assertRaises(AcessoNegadoMaster):
            m.restaurar_cofre(destino, "senha errada bem longa", self.raiz / "novo")
        lixo = self.raiz / "lixo.json"
        lixo.write_bytes(b"nao e um cofre")
        with self.assertRaises(AcessoNegadoMaster):
            m.restaurar_cofre(lixo, SENHA, self.raiz / "novo")
        with self.assertRaises(ErroMaster):
            m.restaurar_cofre(self.raiz / "nao_existe.json", SENHA, self.raiz / "novo")
        self.assertFalse(m.cofre_existe(self.raiz / "novo"))

    def test_backup_em_local_invalido_vira_mensagem(self):
        bloqueio = self.raiz / "arquivo"
        bloqueio.write_text("x")
        with self.assertRaises(ErroMaster):
            m.copiar_cofre(self.sessao, bloqueio / "dentro" / "backup.json")


class TestSetores(_Base):
    def test_cadastrar_setor_gera_credencial_que_abre_com_a_senha_do_setor(self):
        cred = self.cadastrar()
        self.assertEqual((cred.setor, cred.kid, cred.url), ("FATURAMENTO", 1, URL))
        self.assertEqual(cred.chave, self.sessao.cofre.chave_do_setor("FATURAMENTO"))
        self.assertEqual(self.rele.tokens[hash_do_token(cred.token)]["setor"], "FATURAMENTO")
        self.assertEqual(self.sessao.cofre.hash_do_setor("FATURAMENTO"), hash_do_token(cred.token))
        self.assertIn("FATURAMENTO", m.abrir_cofre(SENHA, self.pasta).cofre.setores(), "o cofre foi gravado")
        self.assertNotIn(cred.token.encode(), (self.raiz / "FATURAMENTO.cred").read_bytes())

    def test_validacoes_antes_de_tocar_no_rele(self):
        antes = len(self.rele.tokens)
        destino = self.raiz / "x.cred"
        for setor, senha in (("faturamento com espaço", SENHA_SETOR), ("A", SENHA_SETOR), ("FATURAMENTO", "curta")):
            with self.subTest(setor), self.assertRaises(ErroMaster):
                m.cadastrar_setor(self.sessao, setor, senha, destino, cliente=self.cliente, custo=CUSTO)
        self.assertEqual(len(self.rele.tokens), antes)
        self.assertEqual(self.sessao.cofre.setores(), [])
        self.assertFalse(destino.exists())

    def test_codigo_do_setor_aceita_minusculas_e_espacos_nas_pontas(self):
        m.cadastrar_setor(self.sessao, "  farmacia ", SENHA_SETOR, self.raiz / "f.cred", cliente=self.cliente, custo=CUSTO)
        self.assertEqual(self.sessao.cofre.setores(), ["FARMACIA"])

    def test_setor_repetido(self):
        self.cadastrar()
        with self.assertRaises(ErroMaster):
            self.cadastrar()

    def test_falha_do_rele_nao_deixa_setor_pela_metade(self):
        self.rele.online = False
        with self.assertRaises(ErroMaster):
            self.cadastrar()
        self.assertEqual(self.sessao.cofre.setores(), [])

    def test_nova_credencial_revoga_o_token_antigo(self):
        antiga = self.cadastrar()
        destino = self.raiz / "nova.cred"
        m.nova_credencial(self.sessao, "FATURAMENTO", "outra senha do setor 2", destino, cliente=self.cliente, custo=CUSTO)
        nova = arquivo_credencial.abrir(destino.read_bytes(), "outra senha do setor 2")
        self.assertEqual(nova.chave, antiga.chave, "sem girar a chave, ela continua a mesma")
        self.assertNotEqual(nova.token, antiga.token)
        self.assertFalse(self.rele.tokens[hash_do_token(antiga.token)]["ativo"])
        self.assertTrue(self.rele.tokens[hash_do_token(nova.token)]["ativo"])
        with self.assertRaises(arquivo_credencial.CredencialInvalida):
            arquivo_credencial.abrir(destino.read_bytes(), SENHA_SETOR)

    def test_girar_a_chave_mantem_a_leitura_dos_pacotes_antigos(self):
        antiga = self.cadastrar()
        self.enviar(antiga, "202605")
        destino = self.raiz / "nova.cred"
        m.nova_credencial(self.sessao, "FATURAMENTO", "outra senha do setor 2", destino, girar_chave=True,
                          cliente=self.cliente, custo=CUSTO)
        nova = arquivo_credencial.abrir(destino.read_bytes(), "outra senha do setor 2")
        self.assertEqual(nova.kid, 2)
        self.assertNotEqual(nova.chave, antiga.chave)
        self.enviar(nova, "202606")
        self.assertEqual(m.conferir(self.sessao, "FATURAMENTO", "202605", cliente=self.cliente).totais["apacs"], 6)
        self.assertEqual(m.conferir(self.sessao, "FATURAMENTO", "202606", cliente=self.cliente).totais["apacs"], 6)

    def test_nova_credencial_de_setor_desconhecido(self):
        with self.assertRaises(ErroMaster):
            m.nova_credencial(self.sessao, "FARMACIA", SENHA_SETOR, self.raiz / "x.cred", cliente=self.cliente)


class TestMasters(_Base):
    def test_novo_master_tem_token_no_rele_e_senha_propria(self):
        m.novo_master(self.sessao, "bia", "senha da bia bem longa", cliente=self.cliente, custo=CUSTO)
        bia = m.abrir_cofre("senha da bia bem longa", self.pasta)
        self.assertEqual(bia.nome, "bia")
        cliente_bia = ClienteRele(URL, bia.cofre.token_de("bia"), transporte=self.rele)
        self.assertIn("reconheceu", m.testar_rele(bia, cliente=cliente_bia))
        self.assertEqual(m.abrir_cofre(SENHA, self.pasta).nome, "ana")

    def test_validacoes_do_novo_master(self):
        for nome, senha in (("", SENHA), ("ana", "outra senha bem longa"), ("bia", "curta")):
            with self.subTest(nome), self.assertRaises(ErroMaster):
                m.novo_master(self.sessao, nome, senha, cliente=self.cliente, custo=CUSTO)
        self.assertEqual(len(self.rele.tokens), 1)

    def test_remover_master_revoga_o_token(self):
        m.novo_master(self.sessao, "bia", "senha da bia bem longa", cliente=self.cliente, custo=CUSTO)
        token_bia = self.sessao.cofre.token_de("bia")
        m.remover_master(self.sessao, "bia", cliente=self.cliente)
        self.assertEqual(self.sessao.cofre.masters, ["ana"])
        self.assertFalse(self.rele.tokens[hash_do_token(token_bia)]["ativo"])
        with self.assertRaises(AcessoNegadoMaster):
            m.abrir_cofre("senha da bia bem longa", self.pasta)

    def test_nao_remove_a_si_mesmo_nem_inexistente(self):
        with self.assertRaises(ErroMaster):
            m.remover_master(self.sessao, "ana", cliente=self.cliente)
        with self.assertRaises(ErroMaster):
            m.remover_master(self.sessao, "ninguem", cliente=self.cliente)

    def test_trocar_senha_de_master(self):
        m.trocar_senha_master(self.sessao, "ana", "senha nova da ana longa", custo=CUSTO)
        with self.assertRaises(AcessoNegadoMaster):
            m.abrir_cofre(SENHA, self.pasta)
        m.abrir_cofre("senha nova da ana longa", self.pasta)
        with self.assertRaises(ErroMaster):
            m.trocar_senha_master(self.sessao, "ana", "curta")
        with self.assertRaises(ErroMaster):
            m.trocar_senha_master(self.sessao, "ninguem", "senha nova da ana longa")


class TestCompetencias(_Base):
    def setUp(self):
        super().setUp()
        self.cred = self.cadastrar()

    def entradas(self):
        return m.listar_entradas(self.sessao, cliente=self.cliente)

    def test_listar_do_mais_recente_para_o_mais_antigo(self):
        self.enviar(self.cred, "202605")
        self.enviar(self.cred, "202606")
        outra = self.cadastrar("FARMACIA")
        self.enviar(outra, "202606")
        self.assertEqual([(e.cmpt, e.setor) for e in self.entradas()],
                         [("202606", "FARMACIA"), ("202606", "FATURAMENTO"), ("202605", "FATURAMENTO")])
        self.assertEqual(self.entradas()[0].situacao, "Recebida")

    def test_entradas_fora_do_contrato_sao_ignoradas(self):
        """Um relé comprometido não pode injetar nome de setor/mês que vire caminho de arquivo."""
        self.enviar(self.cred)
        original = self.rele.op_listar

        def malicioso(req, reg):
            resposta = original(req, reg)
            ruim = dict(resposta["competencias"][0])
            resposta["competencias"] += [
                dict(ruim, setor=r"..\..\fora"), dict(ruim, setor="a/b"), dict(ruim, cmpt="2026-06"),
                dict(ruim, cmpt="20260"), {"setor": 7, "cmpt": "202606", "estado": "enviada"},
                dict(ruim, ver="x"), "lixo",
            ]
            return resposta

        self.rele.op_listar = malicioso
        with self.assertLogs("penna.master", level="WARNING") as registro:
            entradas = self.entradas()
        self.assertEqual([(e.setor, e.cmpt) for e in entradas], [("FATURAMENTO", "202606")])
        self.assertEqual(len(registro.records), 7)

    def test_conferir_mostra_totais_e_linhas_sem_dado_pessoal(self):
        self.enviar(self.cred)
        conferencia = m.conferir(self.sessao, "FATURAMENTO", "202606", cliente=self.cliente)
        self.assertEqual((conferencia.ver, conferencia.totais), (1, {"apacs": 6, "qtde": 6}))
        self.assertEqual(conferencia.linhas[0]["proc"], "0905010035")
        self.assertEqual(conferencia.problemas, ())
        self.assertNotIn("SENTINELA", json.dumps(conferencia.linhas))

    def test_conferir_pacote_adulterado_ou_de_outra_chave(self):
        self.enviar(self.cred)
        chave = (("FATURAMENTO", "202606", 1))
        ruim = bytearray(self.rele.pacotes[chave])
        ruim[-1] ^= 1
        self.rele.pacotes[chave] = bytes(ruim)
        with self.assertRaises(ErroMaster) as erro:
            m.conferir(self.sessao, "FATURAMENTO", "202606", cliente=self.cliente)
        self.assertIn("adulterado", str(erro.exception))

        estranho = selar(nova_chave(), Cabecalho("resumo", "FATURAMENTO", "202606", 1, 1), b"{}")
        self.rele.pacotes[chave] = estranho
        with self.assertRaises(ErroMaster):
            m.conferir(self.sessao, "FATURAMENTO", "202606", cliente=self.cliente)

    def test_conferir_pacote_de_outro_setor_ou_mes_e_descartado(self):
        self.enviar(self.cred)
        chave = ("FATURAMENTO", "202606", 1)
        conteudo = json.dumps({"esquema": 1, "linhas": [], "totais": {}}).encode()
        for cabecalho in (Cabecalho("resumo", "FATURAMENTO", "202605", 1, 1), Cabecalho("resumo", "FATURAMENTO", "202606", 3, 1),
                          Cabecalho("painel", "FATURAMENTO", "202606", 1, 1)):
            self.rele.pacotes[chave] = selar(self.cred.chave, cabecalho, conteudo)
            with self.subTest(cabecalho), self.assertRaises(ErroMaster) as erro:
                m.conferir(self.sessao, "FATURAMENTO", "202606", cliente=self.cliente)
            self.assertIn("não corresponde", str(erro.exception))

    def test_conferir_aponta_inconsistencias_sem_bloquear(self):
        self.enviar(self.cred)
        corpo = {"esquema": 1, "cmpt": "202601", "totais": {"apacs": 2, "qtde": 99},
                 "linhas": [{"proc": "0905010035", "faixa": "*", "sexo": "*", "municipio": "*", "apacs": 2, "qtde": 2}]}
        self.rele.pacotes[("FATURAMENTO", "202606", 1)] = selar(
            self.cred.chave, Cabecalho("resumo", "FATURAMENTO", "202606", 1, 1), json.dumps(corpo).encode())
        conferencia = m.conferir(self.sessao, "FATURAMENTO", "202606", cliente=self.cliente)
        self.assertEqual(len(conferencia.problemas), 2)

    def test_conteudo_ilegivel_ou_de_formato_desconhecido(self):
        self.enviar(self.cred)
        for conteudo in (b"nao e json", json.dumps({"esquema": 9, "linhas": []}).encode(), b"[]"):
            self.rele.pacotes[("FATURAMENTO", "202606", 1)] = selar(
                self.cred.chave, Cabecalho("resumo", "FATURAMENTO", "202606", 1, 1), conteudo)
            with self.subTest(conteudo), self.assertRaises(ErroMaster):
                m.conferir(self.sessao, "FATURAMENTO", "202606", cliente=self.cliente)

    def test_fechar_e_publicar_passa_pela_conferencia_e_o_setor_le_o_painel(self):
        self.enviar(self.cred, "202605")
        self.enviar(self.cred, "202606", n=8)
        m.fechar_e_publicar(self.sessao, "FATURAMENTO", "202605", nada, cliente=self.cliente, agora=AGORA)
        etapas = []
        resposta = m.fechar_e_publicar(self.sessao, "FATURAMENTO", "202606", lambda t, d="": etapas.append(t),
                                       cliente=self.cliente, agora=AGORA)
        self.assertEqual(resposta["setor"], "FATURAMENTO")
        self.assertIn("Colocando em conferência…", etapas)
        self.assertIn("Fechando a competência…", etapas)
        self.assertEqual(self.rele.est[("FATURAMENTO", "202606")]["estado"], "fechada")

        painel_cifrado = ClienteRele(URL, self.cred.token, transporte=self.rele).painel("202606")
        cabecalho, conteudo = abrir(self.cred.chave, painel_cifrado)
        self.assertEqual((cabecalho.tipo, cabecalho.setor, cabecalho.cmpt), ("painel", "FATURAMENTO", "202606"))
        painel = json.loads(conteudo)
        self.assertEqual(painel["publicado_em"], "2026-07-03T12:00:00+00:00")
        self.assertEqual(painel["resumo"]["totais"], {"apacs": 8, "qtde": 8})
        self.assertEqual(painel["serie"], [{"cmpt": "202605", "apacs": 6, "qtde": 6}, {"cmpt": "202606", "apacs": 8, "qtde": 8}])

    def test_serie_do_painel_so_tem_meses_fechados_ate_o_publicado(self):
        self.enviar(self.cred, "202604")          # enviada, nunca fechada
        self.enviar(self.cred, "202605")
        self.enviar(self.cred, "202606")
        self.enviar(self.cred, "202607")
        m.fechar_e_publicar(self.sessao, "FATURAMENTO", "202605", nada, cliente=self.cliente)
        m.fechar_e_publicar(self.sessao, "FATURAMENTO", "202607", nada, cliente=self.cliente)
        m.fechar_e_publicar(self.sessao, "FATURAMENTO", "202606", nada, cliente=self.cliente)
        painel = json.loads(abrir(self.cred.chave, ClienteRele(URL, self.cred.token, transporte=self.rele).painel("202606"))[1])
        self.assertEqual([p["cmpt"] for p in painel["serie"]], ["202605", "202606"])

    def test_publicar_de_novo_uma_competencia_ja_fechada(self):
        self.enviar(self.cred)
        m.fechar_e_publicar(self.sessao, "FATURAMENTO", "202606", nada, cliente=self.cliente)
        m.fechar_e_publicar(self.sessao, "FATURAMENTO", "202606", nada, cliente=self.cliente)
        self.assertTrue(self.entradas()[0].publicado)

    def test_fechar_competencia_inexistente_ou_reaberta(self):
        with self.assertRaises(ErroMaster):
            m.fechar_e_publicar(self.sessao, "FATURAMENTO", "202606", nada, cliente=self.cliente)
        self.enviar(self.cred)
        m.fechar_e_publicar(self.sessao, "FATURAMENTO", "202606", nada, cliente=self.cliente)
        m.reabrir(self.sessao, "FATURAMENTO", "202606", cliente=self.cliente)
        with self.assertRaises(ErroMaster) as erro:
            m.fechar_e_publicar(self.sessao, "FATURAMENTO", "202606", nada, cliente=self.cliente)
        self.assertIn("reaberta", str(erro.exception))

    def test_reabrir_o_setor_corrige_e_o_master_fecha_de_novo(self):
        self.enviar(self.cred)
        m.fechar_e_publicar(self.sessao, "FATURAMENTO", "202606", nada, cliente=self.cliente)
        m.reabrir(self.sessao, "FATURAMENTO", "202606", cliente=self.cliente)
        self.assertFalse(self.entradas()[0].publicado, "o painel antigo some ao reabrir")
        self.assertEqual(self.enviar(self.cred, n=9).ver, 2)
        self.assertEqual(self.entradas()[0].estado, "retificada")
        m.fechar_e_publicar(self.sessao, "FATURAMENTO", "202606", nada, cliente=self.cliente)
        painel = json.loads(abrir(self.cred.chave, ClienteRele(URL, self.cred.token, transporte=self.rele).painel("202606"))[1])
        self.assertEqual(painel["resumo"]["totais"]["apacs"], 9)

    def test_so_se_reabre_o_que_esta_fechado_e_so_se_fecha_apos_conferencia(self):
        self.enviar(self.cred)
        with self.assertRaises(ErroMaster):
            m.reabrir(self.sessao, "FATURAMENTO", "202606", cliente=self.cliente)
        m.colocar_em_conferencia(self.sessao, "FATURAMENTO", "202606", cliente=self.cliente)
        self.assertEqual(self.entradas()[0].estado, "em_conferencia")

    def test_conferir_competencia_inexistente(self):
        with self.assertRaises(ErroMaster):
            m.conferir(self.sessao, "FATURAMENTO", "202606", cliente=self.cliente)


if __name__ == "__main__":
    unittest.main()
