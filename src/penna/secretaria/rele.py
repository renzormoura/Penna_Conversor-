"""Cliente do relé (contrato, seção 5): uma chamada JSON por operação, sem depender de nada além da biblioteca padrão."""
from __future__ import annotations

import base64
import json
import time
import urllib.error
import urllib.request
from typing import Any, Callable, Dict, List, Optional
from urllib.parse import urlparse

CONTRATO = 1
HOSTS_LOCAIS = ("127.0.0.1", "localhost", "::1")

# Falhas que podem passar sozinhas: o envio fica na fila e tenta de novo depois.
CODIGOS_TRANSITORIOS = frozenset({"sem_conexao", "ocupado", "resposta_invalida", "erro_interno"})

Transporte = Callable[[str, bytes, float], str]


class ErroRele(RuntimeError):
    """Recusa do relé (``codigo`` do contrato) ou falha de comunicação."""

    def __init__(self, codigo: str, detalhe: str = ""):
        super().__init__(f"{codigo}: {detalhe}" if detalhe else codigo)
        self.codigo = codigo
        self.detalhe = detalhe

    @property
    def transitorio(self) -> bool:
        return self.codigo in CODIGOS_TRANSITORIOS


def transporte_urllib(url: str, corpo: bytes, timeout: float) -> str:
    """POST via urllib. O Apps Script responde com redirecionamento (302) e o urllib o segue com GET."""
    pedido = urllib.request.Request(
        url, data=corpo, method="POST", headers={"Content-Type": "text/plain;charset=utf-8"}
    )
    try:
        with urllib.request.urlopen(pedido, timeout=timeout) as resposta:  # noqa: S310  (esquema validado no cliente)
            return resposta.read().decode("utf-8", "replace")
    except (urllib.error.URLError, OSError) as erro:
        motivo = getattr(erro, "reason", erro)
        raise ErroRele("sem_conexao", str(motivo)) from None


def _validar_url(url: str) -> None:
    partes = urlparse(url)
    seguro = partes.scheme == "https" or (partes.scheme == "http" and partes.hostname in HOSTS_LOCAIS)
    if not seguro or not partes.netloc:
        raise ValueError("a URL do relé deve ser https")


class ClienteRele:
    def __init__(
        self,
        url: str,
        token: str,
        *,
        timeout: float = 60.0,
        transporte: Optional[Transporte] = None,
        relogio_ms: Callable[[], int] = lambda: int(time.time() * 1000),
    ) -> None:
        _validar_url(url)
        self._url, self._token, self._timeout = url, token, timeout
        self._transporte = transporte or transporte_urllib
        self._relogio_ms = relogio_ms

    def chamar(self, op: str, **campos: Any) -> Dict[str, Any]:
        corpo = {"v": CONTRATO, "op": op, "token": self._token, "ts": self._relogio_ms(), **campos}
        texto = self._transporte(self._url, json.dumps(corpo).encode("utf-8"), self._timeout)
        try:
            resposta = json.loads(texto)
        except ValueError:
            raise ErroRele("resposta_invalida", texto[:80]) from None
        if not isinstance(resposta, dict):
            raise ErroRele("resposta_invalida", "formato inesperado")
        if not resposta.get("ok"):
            raise ErroRele(str(resposta.get("erro") or "erro_desconhecido"))
        return resposta

    # --- operações do setor ---------------------------------------------------

    def ping(self) -> Dict[str, Any]:
        return self.chamar("ping")

    def enviar(self, cmpt: str, ver: int, pacote: bytes) -> Dict[str, Any]:
        """Envia o pacote cifrado e devolve o recibo (``estado``, ``recebido_em``, ``sha256``...)."""
        return self.chamar("enviar", cmpt=cmpt, ver=ver, dados=base64.b64encode(pacote).decode("ascii"))

    def status(self) -> List[Dict[str, Any]]:
        return list(self.chamar("status")["competencias"])

    def painel(self, cmpt: str) -> bytes:
        return base64.b64decode(self.chamar("painel", cmpt=cmpt)["dados"])

    # --- operações do master --------------------------------------------------

    def listar(self, cmpt: Optional[str] = None) -> List[Dict[str, Any]]:
        campos = {"cmpt": cmpt} if cmpt else {}
        return list(self.chamar("listar", **campos)["competencias"])

    def baixar(self, setor: str, cmpt: str, ver: Optional[int] = None) -> Dict[str, Any]:
        """Pacote de entrada de um setor: ``{"ver": n, "dados": bytes, "sha256": ...}``."""
        campos = {"ver": ver} if ver else {}
        resposta = self.chamar("baixar", setor=setor, cmpt=cmpt, **campos)
        return {"ver": resposta["ver"], "dados": base64.b64decode(resposta["dados"]), "sha256": resposta["sha256"]}

    def importar(self, setor: str, cmpt: str, ver: int, pacote: bytes) -> Dict[str, Any]:
        """Lança, em nome de ``setor``, o resumo de uma competência antiga (pacote já cifrado com a chave do setor)."""
        return self.chamar("importar", setor=setor, cmpt=cmpt, ver=ver, dados=base64.b64encode(pacote).decode("ascii"))

    def definir_estado(self, setor: str, cmpt: str, estado: str) -> Dict[str, Any]:
        return self.chamar("estado", setor=setor, cmpt=cmpt, estado=estado)

    def publicar(self, setor: str, cmpt: str, pacote: bytes, consolidado: bytes) -> Dict[str, Any]:
        """Publica de uma vez o painel do setor (``pacote``) e o consolidado do master final (``consolidado``)."""
        return self.chamar(
            "publicar", setor=setor, cmpt=cmpt, dados=base64.b64encode(pacote).decode("ascii"),
            final=base64.b64encode(consolidado).decode("ascii"),
        )

    def cadastrar(self, hash_token: str, perfil: str, setor: Optional[str] = None, nome: str = "") -> Dict[str, Any]:
        campos: Dict[str, Any] = {"hash": hash_token, "perfil": perfil, "nome": nome}
        if setor:
            campos["setor"] = setor
        return self.chamar("cadastrar", **campos)

    def revogar(self, hash_token: str) -> Dict[str, Any]:
        return self.chamar("revogar", hash=hash_token)

    def tokens(self) -> List[Dict[str, Any]]:
        return list(self.chamar("tokens")["tokens"])

    # --- operações do master final (o analista também pode consultar) ----------

    def listar_final(self) -> List[Dict[str, Any]]:
        """Competências já publicadas por setor: ``setor``, ``cmpt``, ``publicado_em``."""
        return list(self.chamar("listar_final")["publicados"])

    def baixar_final(self, setor: str, cmpt: str) -> Dict[str, Any]:
        """Consolidado publicado: ``{"dados": bytes, "sha256": ..., "publicado_em": ...}``."""
        resposta = self.chamar("baixar_final", setor=setor, cmpt=cmpt)
        return {"dados": base64.b64decode(resposta["dados"]), "sha256": resposta["sha256"],
                "publicado_em": resposta.get("publicado_em", "")}
