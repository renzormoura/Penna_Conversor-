"""Controle dos números já usados: arquivo do usuário, para nunca entregar o mesmo número duas vezes.

Guarda só o número, o código da linha (uma impressão digital, sem nome nem documento) e a data. Um número só entra aqui quando o
TXT do APAC é gerado, nunca na conferência.
"""
from __future__ import annotations

import json
import os
import tempfile
from datetime import datetime
from pathlib import Path
from typing import Dict, Optional

from penna import paths

ARQUIVO = "numeracao_usada.json"


class Controle:
    def __init__(self, caminho: Optional[Path] = None) -> None:
        self.caminho = Path(caminho) if caminho else paths.user_data_dir() / ARQUIVO
        self.usados: Dict[str, Dict[str, str]] = {}
        self._ler()

    def _ler(self) -> None:
        try:
            dados = json.loads(self.caminho.read_text(encoding="utf-8"))
            self.usados = {str(n): dict(v) for n, v in dados.get("usados", {}).items()}
        except (OSError, ValueError, AttributeError):
            self.usados = {}

    def numero_da_chave(self, chave: str) -> Optional[str]:
        for numero, info in self.usados.items():
            if info.get("chave") == chave:
                return numero
        return None

    def registrar(self, atribuicoes: Dict[str, str]) -> None:
        """``{número: chave da linha}``; grava de uma vez (arquivo temporário e troca, para não deixar meio escrito)."""
        agora = datetime.now().isoformat(timespec="seconds")
        for numero, chave in atribuicoes.items():
            self.usados.setdefault(numero, {"chave": chave, "quando": agora})
        self.caminho.parent.mkdir(parents=True, exist_ok=True)
        fd, temporario = tempfile.mkstemp(dir=str(self.caminho.parent), suffix=".tmp")
        try:
            with os.fdopen(fd, "w", encoding="utf-8") as f:
                json.dump({"usados": self.usados}, f, ensure_ascii=False, indent=0)
            os.replace(temporario, self.caminho)
        except OSError:
            try:
                os.unlink(temporario)
            except OSError:
                pass
            raise
