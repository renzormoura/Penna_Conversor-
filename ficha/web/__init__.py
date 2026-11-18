"""Penna Web: a mesma ficha digital, no navegador, servida por FastAPI sobre o PostgreSQL.

A tela (``ficha/ui/web``) e os serviços (``ficha/servicos``) são os mesmos do Beta instalado; este pacote só troca o
transporte (HTTP no lugar da janela do pywebview) e o banco. Entra só no servidor (Docker), nunca no executável.
"""
