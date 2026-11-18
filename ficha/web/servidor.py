"""O servidor do Penna Web (FastAPI): serve a página da ficha e entrega cada chamada da tela à ponte da sessão.

Variáveis de ambiente (todas opcionais, exceto o banco):

* ``PENNA_DATABASE_URL``: ``postgresql://usuario:senha@host:5432/banco`` (no servidor). Sem ela, ``PENNA_SQLITE`` (arquivo; só para testar).
* ``PENNA_COOKIE_SEGURO``: ``1`` (padrão) marca o cookie de sessão como "só HTTPS"; use ``0`` apenas para testar sem HTTPS.
* ``PENNA_SESSAO_MINUTOS``: tempo sem uso até a sessão cair (padrão 120).
* ``PENNA_LIMITE_ENVIO_MB``: tamanho máximo de cada arquivo enviado (padrão 50).
* ``PENNA_PERMITIR_PRIMEIRO_ACESSO``: ``1`` mostra a tela de criar o primeiro administrador (padrão ``0``: usar ``criar_admin``).
* ``PENNA_TEMP``: pasta dos arquivos enviados e gerados, apagados ao fim da sessão (padrão: temporária do sistema).

As sessões ficam na memória do processo: rode **um** processo (``uvicorn`` sem ``--workers``).
"""
from __future__ import annotations

import inspect
import logging
import os
import secrets
import tempfile
import threading
import time
from contextlib import asynccontextmanager, contextmanager
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Dict, Iterator, List, Optional

from fastapi import FastAPI, File, HTTPException, Request, Response, UploadFile
from fastapi.responses import FileResponse, HTMLResponse, JSONResponse

from ..dados import abrir_banco
from ..ui import pagina
from .ponte_web import PonteWeb

log = logging.getLogger("penna.web")

COOKIE = "penna_sessao"
CABECALHO_DA_PAGINA = "x-penna"            # a página manda este cabeçalho em toda chamada (barra formulários de outros sites)
LIMITE_CORPO_JSON = 5 * 1024 * 1024
METODOS = frozenset(
    nome for nome, funcao in inspect.getmembers(PonteWeb, inspect.isfunction)
    if not nome.startswith("_") and nome not in {"chamar", "receber", "arquivo_gerado", "encerrar", "entrou"})


def _ambiente(nome: str, padrao: str) -> str:
    return os.environ.get(nome, padrao).strip()


@dataclass
class Configuracao:
    cookie_seguro: bool = True
    sessao_minutos: int = 120
    limite_envio_mb: int = 50
    permitir_primeiro_acesso: bool = False
    pasta_temp: Path = field(default_factory=lambda: Path(tempfile.gettempdir()) / "penna_web")

    @classmethod
    def do_ambiente(cls) -> "Configuracao":
        return cls(
            cookie_seguro=_ambiente("PENNA_COOKIE_SEGURO", "1") != "0",
            sessao_minutos=int(_ambiente("PENNA_SESSAO_MINUTOS", "120")),
            limite_envio_mb=int(_ambiente("PENNA_LIMITE_ENVIO_MB", "50")),
            permitir_primeiro_acesso=_ambiente("PENNA_PERMITIR_PRIMEIRO_ACESSO", "0") == "1",
            pasta_temp=Path(_ambiente("PENNA_TEMP", str(Path(tempfile.gettempdir()) / "penna_web"))))


class ProvedorSqlite:
    """Uma conexão só, com trava (para testes e uso local; o servidor de verdade usa o PostgreSQL)."""

    def __init__(self, caminho: Any) -> None:
        self._con = abrir_banco(caminho)
        self._trava = threading.RLock()

    @contextmanager
    def conexao(self) -> Iterator[Any]:
        with self._trava:
            yield self._con

    def saudavel(self) -> bool:
        with self.conexao() as con:
            return con.execute("SELECT 1").fetchone()[0] == 1

    def fechar(self) -> None:
        self._con.close()


def provedor_do_ambiente() -> Any:
    url = _ambiente("PENNA_DATABASE_URL", "")
    if url:
        from ..dados.pg import PoolPg
        return PoolPg(url)
    caminho = _ambiente("PENNA_SQLITE", "")
    if caminho:
        return ProvedorSqlite(caminho)
    raise SystemExit("Defina PENNA_DATABASE_URL (postgresql://...) para o banco do Penna Web.")


@dataclass
class _Sessao:
    ponte: PonteWeb
    ultimo_uso: float
    codigo: str


class Sessoes:
    def __init__(self, configuracao: Configuracao) -> None:
        self._configuracao = configuracao
        self._por_codigo: Dict[str, _Sessao] = {}
        self._erros_de_login: Dict[str, List[float]] = {}
        self._trava = threading.Lock()

    def _nova(self) -> _Sessao:
        codigo = secrets.token_urlsafe(32)
        pasta = self._configuracao.pasta_temp / codigo[:16]
        ponte = PonteWeb(pasta, self._erros_de_login, self._configuracao.permitir_primeiro_acesso)
        sessao = _Sessao(ponte, time.monotonic(), codigo)
        self._por_codigo[codigo] = sessao
        return sessao

    def _expirar(self) -> None:
        limite = time.monotonic() - self._configuracao.sessao_minutos * 60
        for codigo in [c for c, s in self._por_codigo.items() if s.ultimo_uso < limite]:
            self._por_codigo.pop(codigo).ponte.encerrar()

    def obter(self, codigo: Optional[str]) -> tuple:
        """``(codigo, sessão)``; sem sessão válida, cria uma nova (``codigo`` novo)."""
        with self._trava:
            self._expirar()
            sessao = self._por_codigo.get(codigo or "")
            if sessao is None:
                sessao = self._nova()
                codigo = sessao.codigo
            sessao.ultimo_uso = time.monotonic()
            return codigo, sessao

    def trocar_codigo(self, codigo: str) -> str:
        """Depois do login, a sessão ganha um código novo (um código visto antes do login não serve para nada)."""
        with self._trava:
            sessao = self._por_codigo.pop(codigo)
            novo = secrets.token_urlsafe(32)
            sessao.codigo = novo
            self._por_codigo[novo] = sessao
            return novo

    def encerrar(self, codigo: str) -> None:
        with self._trava:
            sessao = self._por_codigo.pop(codigo, None)
        if sessao is not None:
            sessao.ponte.encerrar()

    def encerrar_todas(self) -> None:
        with self._trava:
            sessoes, self._por_codigo = list(self._por_codigo.values()), {}
        for sessao in sessoes:
            sessao.ponte.encerrar()


def criar_app(provedor: Any, configuracao: Optional[Configuracao] = None) -> FastAPI:
    cfg = configuracao or Configuracao.do_ambiente()
    sessoes = Sessoes(cfg)

    @asynccontextmanager
    async def ciclo_de_vida(_: FastAPI):
        yield
        sessoes.encerrar_todas()
        provedor.fechar()

    app = FastAPI(title="Penna Web", docs_url=None, redoc_url=None, openapi_url=None, lifespan=ciclo_de_vida)
    pagina_html = pagina.montar()

    @app.middleware("http")
    async def cabecalhos(request: Request, chamar_proximo):
        resposta = await chamar_proximo(request)
        resposta.headers["X-Content-Type-Options"] = "nosniff"
        resposta.headers["X-Frame-Options"] = "DENY"
        resposta.headers["Referrer-Policy"] = "no-referrer"
        resposta.headers["Cache-Control"] = "no-store"
        return resposta

    def _cookie(resposta: Response, codigo: str) -> None:
        resposta.set_cookie(COOKIE, codigo, httponly=True, samesite="strict", secure=cfg.cookie_seguro, path="/",
                            max_age=None)

    def _exigir_pagina(request: Request) -> None:
        if request.headers.get(CABECALHO_DA_PAGINA) != "1":
            raise HTTPException(403, "Chamada recusada.")

    @app.get("/healthz")
    def saude() -> JSONResponse:
        ok = False
        try:
            ok = provedor.saudavel()
        except Exception:  # noqa: BLE001  (qualquer falha do banco = não saudável)
            log.exception("banco indisponível")
        return JSONResponse({"status": "ok" if ok else "falha"}, status_code=200 if ok else 503)

    @app.get("/", response_class=HTMLResponse)
    def inicio(request: Request) -> HTMLResponse:
        codigo, _ = sessoes.obter(request.cookies.get(COOKIE))
        resposta = HTMLResponse(pagina_html)
        _cookie(resposta, codigo)
        return resposta

    @app.post("/api/enviar")
    async def enviar(request: Request, arquivo: UploadFile = File(...)) -> JSONResponse:
        _exigir_pagina(request)
        _, sessao = sessoes.obter(request.cookies.get(COOKIE))
        if not sessao.ponte.entrou:
            raise HTTPException(401, "Entre com o seu login primeiro.")
        limite = cfg.limite_envio_mb * 1024 * 1024
        try:
            recebido = await _em_thread(sessao.ponte.receber, arquivo.filename or "arquivo", arquivo.file, limite)
        except Exception as erro:  # noqa: BLE001  (erro previsto vira mensagem; o resto, mensagem genérica)
            texto = str(erro) if erro.__class__.__module__.endswith("usuarios") else "Não foi possível receber o arquivo."
            return JSONResponse({"ok": False, "erro": texto})
        return JSONResponse({"ok": True, **recebido})

    @app.post("/api/{metodo}")
    async def chamar(metodo: str, request: Request) -> JSONResponse:
        _exigir_pagina(request)
        if metodo not in METODOS:
            raise HTTPException(404, "Chamada desconhecida.")
        tamanho = int(request.headers.get("content-length") or 0)
        if tamanho > LIMITE_CORPO_JSON:
            raise HTTPException(413, "Pedido grande demais.")
        try:
            corpo = await request.json()
            argumentos = corpo.get("args", []) if isinstance(corpo, dict) else []
            if not isinstance(argumentos, list):
                raise ValueError("args")
        except ValueError:
            raise HTTPException(400, "Pedido inválido.") from None
        codigo, sessao = sessoes.obter(request.cookies.get(COOKIE))
        resultado = await _em_thread(_executar, sessao.ponte, metodo, argumentos)
        if metodo in {"entrar", "criar_administrador"} and resultado.get("ok"):
            codigo = sessoes.trocar_codigo(codigo)
        if metodo == "sair":
            sessoes.encerrar(codigo)
            codigo = sessoes.obter(None)[0]
        resposta = JSONResponse(resultado)
        _cookie(resposta, codigo)
        return resposta

    def _executar(ponte: PonteWeb, metodo: str, argumentos: List[Any]) -> Dict[str, Any]:
        with provedor.conexao() as con:
            return ponte.chamar(metodo, argumentos, con)

    @app.get("/api/arquivo/{codigo}/{nome}")
    def baixar(codigo: str, nome: str, request: Request) -> FileResponse:
        _, sessao = sessoes.obter(request.cookies.get(COOKIE))
        if not sessao.ponte.entrou:
            raise HTTPException(401, "Entre com o seu login primeiro.")
        caminho = sessao.ponte.arquivo_gerado(codigo)
        if caminho is None:
            raise HTTPException(404, "Arquivo não encontrado (ele some quando a sessão termina).")
        return FileResponse(caminho, filename=caminho.name, media_type="application/octet-stream")

    app.state.sessoes = sessoes
    return app


async def _em_thread(funcao: Any, *args: Any) -> Any:
    from starlette.concurrency import run_in_threadpool
    return await run_in_threadpool(funcao, *args)
