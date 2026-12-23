"""Camadas da ficha e a guarda de não-interferência com o Conversor (D-01, D-02, R-10).

A guarda confere, pelo git, que o trabalho da ficha só **acrescentou** ao que existia: nenhum arquivo do Conversor, do Master ou
do relé foi alterado, e o único arquivo existente tocado é ``src/penna/ui/app.py``, só com linhas novas.
"""
from __future__ import annotations

import ast
import re
import shutil
import subprocess
import unittest
from pathlib import Path

RAIZ = Path(__file__).resolve().parents[1]
FICHA = RAIZ / "ficha"

# o que as camadas da ficha podem importar de dentro do próprio pacote
PERMITIDO = {
    "dados": {"dados"},
    "servicos": {"dados", "servicos"},
    "ui": {"dados", "servicos", "ui"},
}
CAMINHOS_LIVRES = ("ficha/", "tests_ficha/", "docs/ficha_online/", "ConversorBeta.spec", "build_beta.bat",
                   "src/penna/numeracao/", "src/penna/ui/numeracao_ui.py", "tests/test_numeracao_apac.py",   # numeração das APAC (29/10/2026)
                   "src/penna/prontuarios/", "dados/modelo_prontuario.xlsx", "tests/test_prontuarios.py",   # prontuário em PDF (30/10/2026)
                   # Penna Web (Docker): arquivos novos na raiz e ajustes de .gitignore/.gitattributes para o servidor
                   ".dockerignore", "Dockerfile", "docker-compose.yml", "requirements-web.txt", "atualizar.sh",
                   "LEIA-ME_SERVIDOR.txt", "docs/PENNA_WEB.md", ".gitignore", ".gitattributes",
                   ".github/workflows/deploy.yml",   # deploy automatico do Penna Web (07/12/2026)
                   ".github/workflows/ci.yml",       # passo da paridade no CI (07/12/2026)
                   "docs/migracao_spring/",          # plano da migracao para Java (07/12/2026), so documento
                   "paridade/",                      # F0 da migracao: corpus ficticio, saidas de referencia e inventario
                   "java/",                          # F1 em diante: o codigo Java da migracao
                   "docs/integracao/", "ferramentas/",   # modulo Atendimento e migracao do FisioViewer (12/2026)
                   "docker-compose.java.yml")        # o servidor com a versao Java (23/12/2026)
EXCECAO_SO_ACRESCIMO = "src/penna/ui/app.py"
# mudanças no Conversor pedidas pelo responsável depois do marco (D-79): validação de CPF, CNS e raça/cor do paciente
LIBERADOS_PELO_RESPONSAVEL = (
    "src/penna/core/__init__.py", "src/penna/core/identifiers.py", "src/penna/validation/catalog.py",
    "src/penna/validation/rules/__init__.py", "src/penna/validation/rules/patient.py",
    "tests/test_identificacao_apac.py", "docs/APAC_REQUISITOS.md",
    # 29/10/2026: janela do Conversor que se adapta a qualquer tamanho (rolagem e linhas que empilham)
    "src/penna/ui/app.py", "src/penna/ui/widgets/header.py",
    # 29/10/2026: numeração das APAC no Conversor (lista de números, distribuição pelas linhas)
    "src/penna/services/validation.py", "src/penna/services/files.py", "src/penna/ui/widgets/adaptavel.py", "tests/test_arquitetura.py",
    "docs/APAC_TIPOS_POR_PROCEDIMENTO.csv",
    # 30/10/2026: prontuário em PDF (o desenho das fichas passa a aceitar outro modelo; o da OCI segue igual)
    "src/penna/cards/template.py", "src/penna/cards/page.py", "Conversor.spec",
    # Penna Web (Docker): seção curta no README
    "README.md",
    # 07/12/2026: F0 da migracao para Java - referencia ficticia do teste golden que estava fora do Git (CI verde)
    "tests/fixtures/comprovante_referencia.prn",
    # 12/2026: numero da APAC com hifen antes do digito verificador (commit e4c1bb6)
    "src/penna/layout/derived.py", "tests/test_numero_apac_com_hifen.py",
)
# marco: o último commit do Conversor antes do começo do trabalho da ficha
BASE = "c7bd484"


def _importacoes_internas(arquivo: Path) -> set:
    arvore = ast.parse(arquivo.read_text(encoding="utf-8"))
    achados = set()
    for no in ast.walk(arvore):
        if isinstance(no, ast.ImportFrom) and no.level >= 2:        # from ..x import y
            achados.add((no.module or "").split(".")[0])
        elif isinstance(no, ast.ImportFrom) and no.level == 1 and arquivo.parent.name in PERMITIDO:
            achados.add(arquivo.parent.name)
        elif isinstance(no, ast.ImportFrom) and no.module and no.module.startswith("ficha."):
            achados.add(no.module.split(".")[1])
    return {a for a in achados if a}


class TestCamadas(unittest.TestCase):
    def test_cada_camada_so_importa_as_de_baixo(self):
        for camada, permitidas in PERMITIDO.items():
            for arquivo in (FICHA / camada).rglob("*.py"):
                for destino in _importacoes_internas(arquivo):
                    if destino in PERMITIDO or destino in ("config",):
                        self.assertTrue(destino in permitidas or destino == "config", f"{arquivo.relative_to(RAIZ)} importa {destino}")

    def test_servicos_nao_importam_a_tela(self):
        for arquivo in (FICHA / "servicos").glob("*.py"):
            texto = arquivo.read_text(encoding="utf-8")
            self.assertNotRegex(texto, r"from \.\.ui|import ui\b|tkinter|webview", arquivo.name)

    def test_o_conversor_nao_importa_a_ficha_de_forma_estatica(self):
        """Só o acréscimo em app.py conhece a ficha, e por import dinâmico (assim ela não entra no executável de produção)."""
        for arquivo in (RAIZ / "src" / "penna").rglob("*.py"):
            texto = arquivo.read_text(encoding="utf-8")
            estatico = re.search(r"^\s*(from|import)\s+ficha\b", texto, re.M)
            self.assertIsNone(estatico, f"{arquivo.relative_to(RAIZ)} importa a ficha de forma estática")


@unittest.skipIf(shutil.which("git") is None, "git não instalado")
class TestGuardaDeNaoInterferencia(unittest.TestCase):
    @staticmethod
    def _git(*args: str) -> str:
        return subprocess.run(["git", *args], cwd=RAIZ, capture_output=True, text=True, check=True).stdout

    def setUp(self):
        try:
            self._git("rev-parse", "--verify", BASE)
        except subprocess.CalledProcessError:
            self.skipTest(f"commit {BASE} não encontrado neste clone")

    def test_so_acrescentou_ao_que_existia(self):
        mudados = self._git("diff", "--name-status", BASE).splitlines()
        fora = []
        for linha in mudados:
            status, _, caminho = linha.partition("\t")
            if caminho.startswith(CAMINHOS_LIVRES):
                continue
            if caminho == EXCECAO_SO_ACRESCIMO and status == "M":
                continue
            if caminho in LIBERADOS_PELO_RESPONSAVEL:
                continue
            fora.append(linha)
        self.assertEqual(fora, [], "o trabalho da ficha tocou em arquivos do Conversor, do Master ou do relé")

    def test_app_do_conversor_so_ganhou_linhas(self):
        if EXCECAO_SO_ACRESCIMO in LIBERADOS_PELO_RESPONSAVEL:
            self.skipTest("app.py liberado pelo responsável (janela adaptável, 29/10/2026)")
        numstat = self._git("diff", "--numstat", BASE, "--", EXCECAO_SO_ACRESCIMO).split()
        if not numstat:
            self.skipTest("app.py sem mudanças")
        acrescentadas, removidas = int(numstat[0]), int(numstat[1])
        self.assertEqual(removidas, 0, "app.py perdeu ou alterou linhas existentes")
        self.assertLessEqual(acrescentadas, 20, "o acréscimo em app.py deve continuar pequeno")


if __name__ == "__main__":
    unittest.main()
