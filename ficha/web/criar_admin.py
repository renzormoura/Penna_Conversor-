"""Cria o primeiro administrador do Penna Web, no servidor (a tela da internet não oferece isso).

    docker compose exec penna-web python -m ficha.web.criar_admin

Pergunta o login, o nome e a senha (a senha não aparece). Só funciona enquanto não existir nenhum usuário.
"""
from __future__ import annotations

import getpass
import sys

from ..servicos import usuarios
from .servidor import provedor_do_ambiente


def main() -> int:
    provedor = provedor_do_ambiente()
    try:
        with provedor.conexao() as con:
            if usuarios.existe_algum(con):
                print("O sistema já tem usuários; entre pela página e cadastre os outros por lá.")
                return 1
            login = input("Login do administrador: ").strip()
            nome = input("Nome: ").strip()
            senha = getpass.getpass("Senha (mínimo 8 caracteres): ")
            if senha != getpass.getpass("Repita a senha: "):
                print("As senhas não conferem.")
                return 1
            try:
                usuarios.criar(con, login, nome, senha, "administrador", "", por=login)
            except usuarios.ErroUsuario as erro:
                print(erro)
                return 1
            print("Administrador criado. Entre pela página.")
            return 0
    finally:
        provedor.fechar()


if __name__ == "__main__":
    sys.exit(main())
