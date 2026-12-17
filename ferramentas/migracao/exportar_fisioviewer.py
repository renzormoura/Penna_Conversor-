"""Exporta os dados do FisioViewer (Django) para um arquivo JSON que o Penna importa (Fase 9).

SÓ LEITURA: nunca grava no banco do FisioViewer. Não leva as senhas (o hash do Django não serve no Penna).

    python exportar_fisioviewer.py --sqlite C:/Projetos/Fisioviewer/db.sqlite3 --saida fisioviewer.json
    python exportar_fisioviewer.py --postgres "host=localhost dbname=fisio user=fisio password=..." --saida fisioviewer.json

Os horários do Django ficam em UTC no banco (USE_TZ); aqui voltam para o horário de Brasília, que é o que o Penna guarda.
O arquivo tem dados de pacientes: trate como sigiloso e apague depois de importar.
"""
import argparse
import json
import sqlite3
import sys
from datetime import date, datetime, timezone
from zoneinfo import ZoneInfo

FUSO = ZoneInfo("America/Sao_Paulo")

# tabela -> colunas que vão no arquivo (None = todas). A senha e dados de login do Django não saem.
TABELAS = {
    "setor": ("contas_setor", None),
    "usuario": ("contas_usuario", ["id", "username", "first_name", "last_name", "is_active", "is_superuser", "perfil",
                                   "setor_id", "deve_trocar_senha"]),
    "agendas_ocultas": ("contas_usuario_agendas_ocultas", ["from_usuario_id", "to_usuario_id"]),
    "bairro": ("pacientes_bairro", None),
    "unidade_origem": ("pacientes_unidadeorigem", None),
    "diagnostico": ("pacientes_diagnostico", None),
    "motivo_saida": ("pacientes_motivosaida", None),
    "tipo_tratamento": ("pacientes_tipotratamento", None),
    "paciente": ("pacientes_paciente", None),
    "encaminhamento": ("pacientes_encaminhamento", None),
    "tratamento": ("pacientes_tratamentoencaminhamento", None),
    "evento": ("pacientes_evento", None),
    "retrato_fila": ("pacientes_retratofila", None),
    "atendimento": ("agenda_atendimento", None),
}
COLUNAS_DATA_HORA = {"criado_em", "atualizado_em", "registrado_em", "inicio"}


def hora_local(valor):
    """Texto/datetime do banco (UTC) -> texto ISO no horário de Brasília, sem fuso."""
    if valor is None:
        return None
    if isinstance(valor, str):
        valor = datetime.fromisoformat(valor)
    if valor.tzinfo is None:
        valor = valor.replace(tzinfo=timezone.utc)
    return valor.astimezone(FUSO).replace(tzinfo=None).isoformat(timespec="seconds")


def converter(coluna, valor):
    if coluna in COLUNAS_DATA_HORA:
        return hora_local(valor)
    if isinstance(valor, (date, datetime)):
        return valor.isoformat()
    return valor


def ler(conexao, tabela, colunas, parametro):
    lista = ", ".join(colunas) if colunas else "*"
    cursor = conexao.cursor()
    cursor.execute(f"SELECT {lista} FROM {tabela}")
    nomes = [d[0] for d in cursor.description]
    return [{n: converter(n, v) for n, v in zip(nomes, linha)} for linha in cursor.fetchall()]


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    origem = ap.add_mutually_exclusive_group(required=True)
    origem.add_argument("--sqlite", help="arquivo db.sqlite3 do FisioViewer")
    origem.add_argument("--postgres", help="string de conexão do PostgreSQL do FisioViewer")
    ap.add_argument("--saida", required=True, help="arquivo JSON a gerar")
    args = ap.parse_args()

    if args.sqlite:
        conexao = sqlite3.connect(f"file:{args.sqlite}?mode=ro", uri=True)  # só leitura
        parametro = "?"
    else:
        import psycopg
        conexao = psycopg.connect(args.postgres, autocommit=False, options="-c default_transaction_read_only=on")
        parametro = "%s"

    dados = {"formato": "fisioviewer-1", "gerado_em": datetime.now(FUSO).replace(tzinfo=None).isoformat(timespec="seconds")}
    for chave, (tabela, colunas) in TABELAS.items():
        dados[chave] = ler(conexao, tabela, colunas, parametro)
        print(f"{chave:18} {len(dados[chave]):7}", file=sys.stderr)
    conexao.close()
    with open(args.saida, "w", encoding="utf-8") as f:
        json.dump(dados, f, ensure_ascii=False)
    print(f"Gerado: {args.saida}", file=sys.stderr)


if __name__ == "__main__":
    main()
