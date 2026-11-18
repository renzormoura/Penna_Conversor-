"""A ponte da ficha para o navegador: uma por sessão (login), com envio e download de arquivos no lugar das janelas de escolha.

Na janela instalada a ponte abre "escolher arquivo/pasta" no computador da pessoa. No servidor isso não existe: o navegador
envia o arquivo antes (``/api/enviar``) e a chamada recebe só o código do envio; o que o programa gera sai como link de
download. O servidor nunca lê um caminho que veio da página: só arquivos que ele mesmo recebeu nesta sessão.
"""
from __future__ import annotations

import inspect
import re
import secrets
import shutil
from pathlib import Path
from typing import Any, Dict, List, Optional

from ..servicos import estoque, importador, importador_banco, importador_profissionais, usuarios
from ..ui.ponte import Ponte, resposta
from .conversor import ConversorWeb

CHAMADAS_DO_PROGRAMA = frozenset({"numeros_escolher"})      # abrem janela no computador: no navegador a página envia o arquivo
PREFIXO_DOWNLOAD = "/api/arquivo/"


def _nome_seguro(nome: str, padrao: str = "arquivo") -> str:
    limpo = re.sub(r"[^\w.\- ]+", "_", Path(nome or "").name, flags=re.UNICODE).strip(" .")
    return limpo[:120] or padrao


class PonteWeb(Ponte):
    def __init__(self, pasta: Path, erros_de_login: Dict[str, List[float]], permitir_primeiro_acesso: bool = False) -> None:
        super().__init__(banco=None, dialogo=None)
        self._pasta = Path(pasta)
        self._erros_login = erros_de_login                  # compartilhado: a trava de senha errada vale para todas as sessões
        self._permitir_primeiro_acesso = permitir_primeiro_acesso
        self._enviados: Dict[str, Path] = {}                # código do envio -> arquivo recebido
        self._saidas: Dict[str, Path] = {}                  # código do download -> arquivo gerado
        self._ultimo_salvo: Optional[Path] = None
        self._conversor: Optional[ConversorWeb] = None

    # ------------------------------------------------------------------ conexão e chamada

    def _db(self) -> Any:
        if self._con is None:
            raise RuntimeError("chamada fora do servidor")
        return self._con

    def chamar(self, metodo: str, argumentos: List[Any], con: Any) -> Dict[str, Any]:
        """Roda um método público da ponte com a conexão desta requisição (uma chamada por sessão de cada vez)."""
        funcao = getattr(self, metodo)
        try:
            inspect.signature(funcao).bind(*argumentos)         # número de argumentos que a página mandou
        except TypeError:
            return {"ok": False, "erro": "Pedido inválido."}
        with self._trava:
            self._con = con
            try:
                return funcao(*argumentos)
            finally:
                self._con = None

    @property
    def entrou(self) -> bool:
        return self._usuario is not None

    # ------------------------------------------------------------------ arquivos

    def receber(self, nome: str, origem: Any, limite: int) -> Dict[str, str]:
        """Guarda um arquivo enviado pela página. ``origem`` é um arquivo aberto (lido em partes)."""
        if self._usuario is None:
            raise usuarios.AcessoRecusado("Entre com o seu login primeiro.")
        codigo = secrets.token_urlsafe(12)
        pasta = self._pasta / "enviados" / codigo
        pasta.mkdir(parents=True, exist_ok=True)
        destino = pasta / _nome_seguro(nome)
        tamanho = 0
        with destino.open("wb") as saida:
            while bloco := origem.read(1024 * 1024):
                tamanho += len(bloco)
                if tamanho > limite:
                    saida.close()
                    shutil.rmtree(pasta, ignore_errors=True)
                    raise usuarios.ErroUsuario(f"Arquivo grande demais (o limite é {limite // (1024 * 1024)} MB).")
                saida.write(bloco)
        self._enviados[codigo] = destino
        return {"codigo": codigo, "nome": destino.name}

    def arquivo_gerado(self, codigo: str) -> Optional[Path]:
        caminho = self._saidas.get(codigo)
        return caminho if caminho is not None and caminho.is_file() else None

    def _enviado(self, codigo: Any) -> Path:
        caminho = self._enviados.get(str(codigo or ""))
        if caminho is None or not caminho.is_file():
            raise estoque.ErroEstoque("O arquivo não foi encontrado no servidor. Envie de novo.")
        return caminho

    def _itens_enviados(self, itens: List[Dict[str, Any]]) -> List[Dict[str, Any]]:
        return [{**item, "caminho": str(self._enviado(item.get("caminho")))} for item in itens or []]

    def _escolher(self, modo: str, sugestao: str, tipo: str, extensao: str) -> Any:
        """No lugar da janela de escolha: uma pasta (ou arquivo) nova só desta sessão, de onde sai o download."""
        pasta = self._pasta / "saidas" / secrets.token_urlsafe(8)
        pasta.mkdir(parents=True, exist_ok=True)
        if modo == "pasta":
            return str(pasta)
        if modo == "salvar":
            self._ultimo_salvo = pasta / _nome_seguro(sugestao, "arquivo.txt")
            return str(self._ultimo_salvo)
        raise usuarios.AcessoRecusado("Esta escolha é feita pelo envio de arquivo da página.")

    def _link(self, caminho: Any) -> str:
        """O endereço de download de um arquivo gerado (vazio quando não houve arquivo)."""
        if not caminho:
            return ""
        arquivo = Path(str(caminho))
        codigo = secrets.token_urlsafe(16)
        self._saidas[codigo] = arquivo
        return f"{PREFIXO_DOWNLOAD}{codigo}/{arquivo.name}"

    def encerrar(self) -> None:
        shutil.rmtree(self._pasta, ignore_errors=True)

    # ------------------------------------------------------------------ o que muda no servidor

    def estado(self) -> Dict[str, Any]:
        r = super().estado()
        if r.get("ok") and not r["tem_usuarios"] and not self._permitir_primeiro_acesso:
            r["tem_usuarios"] = True            # sem tela de "criar administrador" aberta na internet (veja criar_admin.py)
        return r

    @resposta
    def criar_administrador(self, login: str, nome: str, senha: str, confirmar: str) -> Dict[str, Any]:
        if not self._permitir_primeiro_acesso:
            raise usuarios.AcessoRecusado(
                "O primeiro administrador é criado no servidor: docker compose exec penna-web python -m ficha.web.criar_admin")
        return Ponte.criar_administrador.__wrapped__(self, login, nome, senha, confirmar)

    @resposta
    def numeros_escolher(self) -> Dict[str, Any]:
        raise usuarios.AcessoRecusado("No navegador, escolha os arquivos pela própria página.")

    @resposta
    def numeros_previa(self, itens: List[Dict[str, Any]]) -> Dict[str, Any]:
        self._gestor()
        return {"previa": estoque.previa(self._db(), self._itens_enviados(itens))}

    @resposta
    def numeros_importar(self, itens: List[Dict[str, Any]]) -> Dict[str, Any]:
        eu = self._gestor()
        return estoque.importar(self._db(), eu.login, self._itens_enviados(itens))

    def numeros_baixar(self, competencia: str, quais: str) -> Dict[str, Any]:
        r = super().numeros_baixar(competencia, quais)
        if r.get("ok") and not r.get("cancelado"):
            r["url"] = self._link(self._ultimo_salvo)
        return r

    @resposta
    def importar_excel(self, codigo: str = "", so_previa: bool = False) -> Dict[str, Any]:
        eu = self._admin()
        caminho = self._enviado(codigo)
        if importador_banco.eh_banco_de_dados(caminho):      # aba "BANCO DE DADOS" da Secretaria (linhas sem CPF entram)
            relatorio = importador_banco.importar(self._db(), caminho, eu.login, so_previa=bool(so_previa))
            return {"relatorio": relatorio.como_dict(), "arquivo": caminho.name}
        relatorio = importador.importar(self._db(), caminho, eu.login)
        return {"relatorio": relatorio.como_dict(), "arquivo": caminho.name}

    @resposta
    def importar_profissionais(self, codigo: str = "", so_previa: bool = False) -> Dict[str, Any]:
        eu = self._admin()
        caminho = self._enviado(codigo)
        relatorio = importador_profissionais.importar(self._db(), caminho, eu.login, so_previa=bool(so_previa))
        return {"relatorio": relatorio.como_dict(), "arquivo": caminho.name}

    def exportar_pacientes_excel(self) -> Dict[str, Any]:
        r = super().exportar_pacientes_excel()
        if r.get("ok") and not r.get("cancelado"):
            r["url"] = self._link(r.get("arquivo"))
            r["arquivo"] = Path(str(r["arquivo"])).name
        return r

    def gerar_arquivos(self, setor: str, competencia: str, txt: bool = True, fichas_pdf: bool = True) -> Dict[str, Any]:
        r = super().gerar_arquivos(setor, competencia, txt, fichas_pdf)
        if r.get("ok") and not r.get("cancelado"):
            for chave in ("txt", "excel", "fichas_pdf", "comprovante", "demonstrativo"):
                r[chave] = self._link(r.get(chave))
        return r

    # ------------------------------------------------------------------ Conversor (Excel para TXT)

    def _nova_saida(self) -> Path:
        pasta = self._pasta / "saidas" / secrets.token_urlsafe(8)
        pasta.mkdir(parents=True, exist_ok=True)
        return pasta

    def _conv(self) -> ConversorWeb:
        """O Conversor desta sessão (só analista e administrador, como a geração dos arquivos da ficha)."""
        self._gestor()
        if self._conversor is None:
            self._conversor = ConversorWeb(self._nova_saida)
        return self._conversor

    @resposta
    def conversor_estado(self) -> Dict[str, Any]:
        return self._conv().estado()

    @resposta
    def conversor_planilha(self, codigo: str) -> Dict[str, Any]:
        conv = self._conv()
        return conv.carregar(self._enviado(codigo))

    @resposta
    def conversor_conferir(self) -> Dict[str, Any]:
        return self._conv().conferir_de_novo()

    @resposta
    def conversor_limpar(self) -> Dict[str, Any]:
        return self._conv().limpar()

    @resposta
    def conversor_sigtap(self, competencia: str) -> Dict[str, Any]:
        return self._conv().escolher_sigtap(competencia)

    @resposta
    def conversor_sigtap_baixar(self, competencia: str) -> Dict[str, Any]:
        return self._conv().baixar_sigtap(competencia)

    @resposta
    def conversor_numeros_adicionar(self, codigos: List[str]) -> Dict[str, Any]:
        conv = self._conv()
        return conv.adicionar_numeros([self._enviado(c) for c in codigos or []])

    @resposta
    def conversor_numeros_remover(self) -> Dict[str, Any]:
        return self._conv().remover_numeros()

    @resposta
    def conversor_numeros_baixar(self, quais: str) -> Dict[str, Any]:
        arquivo = self._conv().baixar_numeros(quais)
        return {"url": self._link(arquivo), "arquivo": arquivo.name}

    @resposta
    def conversor_gerar(self, txt: bool = True, fichas: bool = False) -> Dict[str, Any]:
        r = self._conv().gerar(bool(txt), bool(fichas))
        for chave in ("txt", "comprovante", "demonstrativo", "fichas"):
            if chave in r:
                r[chave] = self._link(r[chave])
        return r

    @resposta
    def conversor_prontuarios(self, confirmar: bool = False) -> Dict[str, Any]:
        r = self._conv().gerar_prontuarios(bool(confirmar))
        if r.get("arquivo"):
            r["url"] = self._link(r.pop("arquivo"))
        return r

    @resposta
    def backup(self) -> Dict[str, Any]:
        raise usuarios.ErroUsuario("No servidor, a cópia de segurança do banco é feita com o pg_dump (veja docs/PENNA_WEB.md).")
