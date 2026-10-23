"""Fila local de envios: o pacote já cifrado fica em disco até o relé confirmar o recebimento.

    <pasta>/<AAAAMM>_v<ver>.penna   o pacote
    <pasta>/<AAAAMM>_v<ver>.json    setor, criação, tentativas e último erro
    <pasta>/estado.json             última versão por competência e os últimos recibos

Só guarda o que já iria ao relé (pacote cifrado e metadados): nada de dado de pessoa.
"""
from __future__ import annotations

import json
import os
import re
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path
from typing import Any, Dict, List, Optional

_NOME = re.compile(r"^(\d{6})_v(\d{1,4})$")
MAX_RECIBOS = 100


@dataclass(frozen=True)
class ItemFila:
    cmpt: str
    ver: int
    setor: str
    criado_em: str
    tentativas: int = 0
    ultimo_erro: str = ""


def _gravar_json(caminho: Path, dados: Any) -> None:
    """Escrita atômica: uma queda de energia nunca deixa o arquivo pela metade."""
    temporario = caminho.with_name(caminho.name + ".tmp")
    temporario.write_text(json.dumps(dados, ensure_ascii=False, indent=1), encoding="utf-8")
    os.replace(temporario, caminho)


def _ler_json(caminho: Path, padrao: Any) -> Any:
    try:
        return json.loads(caminho.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return padrao


class FilaEnvio:
    def __init__(self, pasta: Path) -> None:
        self.pasta = Path(pasta)

    def _caminhos(self, cmpt: str, ver: int) -> tuple:
        base = f"{cmpt}_v{ver}"
        return self.pasta / f"{base}.penna", self.pasta / f"{base}.json"

    # --- itens ---------------------------------------------------------------

    def adicionar(self, setor: str, cmpt: str, ver: int, pacote: bytes, agora: Optional[datetime] = None) -> ItemFila:
        """Guarda o pacote. Versões menores da mesma competência saem da fila (a última vale)."""
        self.pasta.mkdir(parents=True, exist_ok=True)
        for antigo in self.pendentes():
            if antigo.cmpt == cmpt and antigo.ver < ver:
                self.remover(antigo)
        item = ItemFila(cmpt, ver, setor, (agora or datetime.now().astimezone()).isoformat(timespec="seconds"))
        arquivo, meta = self._caminhos(cmpt, ver)
        temporario = arquivo.with_name(arquivo.name + ".tmp")
        temporario.write_bytes(pacote)
        os.replace(temporario, arquivo)
        _gravar_json(meta, item.__dict__)
        self._lembrar_versao(cmpt, ver)
        return item

    def pendentes(self) -> List[ItemFila]:
        if not self.pasta.is_dir():
            return []
        itens = []
        for meta in sorted(self.pasta.glob("*_v*.json")):
            dados = _ler_json(meta, None)
            if not (_NOME.match(meta.stem) and isinstance(dados, dict)) or not meta.with_suffix(".penna").is_file():
                continue
            try:
                itens.append(ItemFila(**dados))
            except TypeError:
                continue
        return sorted(itens, key=lambda i: (i.cmpt, i.ver))

    def ler_pacote(self, item: ItemFila) -> bytes:
        return self._caminhos(item.cmpt, item.ver)[0].read_bytes()

    def remover(self, item: ItemFila) -> None:
        for caminho in self._caminhos(item.cmpt, item.ver):
            caminho.unlink(missing_ok=True)

    def registrar_falha(self, item: ItemFila, erro: str) -> ItemFila:
        novo = ItemFila(item.cmpt, item.ver, item.setor, item.criado_em, item.tentativas + 1, erro[:200])
        meta = self._caminhos(item.cmpt, item.ver)[1]
        if meta.exists():  # o item pode ter sido substituído por uma versão nova no meio do envio
            _gravar_json(meta, novo.__dict__)
        return novo

    # --- estado --------------------------------------------------------------

    def _estado(self) -> Dict[str, Any]:
        estado = _ler_json(self.pasta / "estado.json", {})
        if not isinstance(estado, dict):
            estado = {}
        estado.setdefault("ultima_ver", {})
        estado.setdefault("recibos", [])
        return estado

    def _lembrar_versao(self, cmpt: str, ver: int) -> None:
        estado = self._estado()
        estado["ultima_ver"][cmpt] = max(ver, int(estado["ultima_ver"].get(cmpt, 0)))
        _gravar_json(self.pasta / "estado.json", estado)

    def ultima_versao(self, cmpt: str) -> int:
        """Maior versão já criada neste computador para a competência (0 se nenhuma)."""
        try:
            return int(self._estado()["ultima_ver"].get(cmpt, 0))
        except (TypeError, ValueError):
            return 0

    def registrar_recibo(self, recibo: Dict[str, Any]) -> None:
        self.pasta.mkdir(parents=True, exist_ok=True)
        estado = self._estado()
        estado["recibos"] = [*estado["recibos"], recibo][-MAX_RECIBOS:]
        _gravar_json(self.pasta / "estado.json", estado)

    def recibos(self) -> List[Dict[str, Any]]:
        return list(self._estado()["recibos"])
