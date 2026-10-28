"""Camada de dados da ficha: esquema e conexão do banco SQLite."""
from .banco import abrir_banco, transacao

__all__ = ["abrir_banco", "transacao"]
