"""Cliente de teste do rele (Fase 0): cifra, envia e le pacotes FICTICIOS pelo contrato v1.

Ferramenta de teste da ponta a ponta com o Google. A cifragem vem de ``penna.secretaria`` (testada em
``tests/test_secretaria.py``). Nenhum dado real deve passar por aqui.

Uso (a partir da raiz do projeto):
    python relay/cliente_teste.py gerar-token
    python relay/cliente_teste.py --config relay/config_local.json ping
    python relay/cliente_teste.py --config relay/config_local.json cadastrar FATURAMENTO
    python relay/cliente_teste.py --config relay/config_FATURAMENTO.json enviar 202606 1
Os arquivos ``relay/config*.json`` guardam URL, token e chaves e ficam fora do git.
"""
from __future__ import annotations

import argparse
import base64
import hashlib
import json
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any, Dict

from penna.secretaria import Cabecalho, PacoteInvalido, abrir, hash_do_token, nova_chave, novo_token, selar

CONTRATO = 1
PADRAO = Path(__file__).with_name("config_local.json")


class ErroDoRele(RuntimeError):
    def __init__(self, codigo: str):
        super().__init__(codigo)
        self.codigo = codigo


# --- Conteudo ficticio -------------------------------------------------------

def resumo_ficticio(setor: str, competencia: str) -> bytes:
    """Resumo agregado inventado, no formato do contrato (secao 3.1)."""
    linhas = [
        {"proc": "0000000001", "faixa": "20-39", "sexo": "F", "municipio": "000000", "qtde": 12, "valor": 123.45},
        {"proc": "0000000002", "faixa": "*", "sexo": "*", "municipio": "000000", "qtde": 3, "valor": 30.0},
    ]
    corpo = {"esquema": 1, "gerado_em": time.strftime("%Y-%m-%dT%H:%M:%S"), "app": "cliente_teste",
             "responsavel": f"teste {setor} {competencia}", "linhas": linhas}
    return json.dumps(corpo, ensure_ascii=False).encode("utf-8")


# --- Rele --------------------------------------------------------------------

def carregar(caminho: Path) -> Dict[str, Any]:
    try:
        return json.loads(caminho.read_text(encoding="utf-8"))
    except FileNotFoundError:
        sys.exit(f"Config nao encontrada: {caminho}. Crie com {{\"url\": \"...\", \"token\": \"...\"}}.")


def chamar(cfg: Dict[str, Any], op: str, **campos: Any) -> Dict[str, Any]:
    corpo = {"v": CONTRATO, "op": op, "token": cfg["token"], "ts": int(time.time() * 1000), **campos}
    pedido = urllib.request.Request(
        cfg["url"], data=json.dumps(corpo).encode("utf-8"), method="POST",
        headers={"Content-Type": "text/plain;charset=utf-8"},
    )
    try:
        with urllib.request.urlopen(pedido, timeout=60) as resposta:  # Apps Script responde com 302 -> GET
            texto = resposta.read().decode("utf-8", "replace")
    except urllib.error.URLError as erro:
        raise ErroDoRele(f"sem_conexao: {erro.reason}") from None
    try:
        dados = json.loads(texto)
    except ValueError:
        raise ErroDoRele(f"resposta_nao_json: {texto[:120]!r}") from None
    if not dados.get("ok"):
        raise ErroDoRele(str(dados.get("erro", "erro_desconhecido")))
    return dados


def chave_de(cfg: Dict[str, Any], setor: str) -> bytes:
    texto = cfg.get("chave") if cfg.get("setor") == setor else (cfg.get("chaves") or {}).get(setor)
    if not texto:
        sys.exit(f"Sem chave do setor {setor} na config.")
    return base64.b64decode(texto)


# --- Comandos ----------------------------------------------------------------

def cmd_gerar_token(_args, _cfg):
    token = novo_token()
    print("TOKEN (guarde em config_local.json, nunca no git):", token)
    print("HASH  (cole em HASH_MASTER_INICIAL no Codigo.gs):", hash_do_token(token))


def cmd_ping(_args, cfg):
    print(json.dumps(chamar(cfg, "ping"), ensure_ascii=False))


def cmd_cadastrar(args, cfg):
    token, chave = novo_token(), nova_chave()
    chamar(cfg, "cadastrar", hash=hash_do_token(token), perfil="setor", setor=args.setor, nome=args.setor)
    destino = Path(args.config).with_name(f"config_{args.setor}.json")
    destino.write_text(json.dumps({"url": cfg["url"], "token": token, "setor": args.setor,
                                   "chave": base64.b64encode(chave).decode()}, indent=2), encoding="utf-8")
    cfg.setdefault("chaves", {})[args.setor] = base64.b64encode(chave).decode()
    Path(args.config).write_text(json.dumps(cfg, indent=2), encoding="utf-8")
    print(f"Setor {args.setor} cadastrado. Config do setor: {destino}")


def cmd_enviar(args, cfg):
    setor = cfg["setor"]
    cabecalho = Cabecalho("resumo", setor, args.cmpt, args.ver, 1)
    pacote = selar(chave_de(cfg, setor), cabecalho, resumo_ficticio(setor, args.cmpt))
    inicio = time.time()
    recibo = chamar(cfg, "enviar", cmpt=args.cmpt, ver=args.ver, dados=base64.b64encode(pacote).decode())
    esperado = hashlib.sha256(pacote).hexdigest()
    print(json.dumps(recibo, ensure_ascii=False), f"({time.time() - inicio:.1f}s)")
    print("hash confere com o enviado:", recibo["sha256"] == esperado)


def cmd_status(_args, cfg):
    for item in chamar(cfg, "status")["competencias"]:
        print(item)


def cmd_listar(args, cfg):
    campos = {"cmpt": args.cmpt} if args.cmpt else {}
    for item in chamar(cfg, "listar", **campos)["competencias"]:
        print(item)


def cmd_baixar(args, cfg):
    campos = {"ver": args.ver} if args.ver else {}
    resposta = chamar(cfg, "baixar", setor=args.setor, cmpt=args.cmpt, **campos)
    pacote = base64.b64decode(resposta["dados"])
    print("hash confere:", hashlib.sha256(pacote).hexdigest() == resposta["sha256"])
    cabecalho, conteudo = abrir(chave_de(cfg, args.setor), pacote)
    print(cabecalho)
    print(conteudo.decode("utf-8"))


def cmd_estado(args, cfg):
    print(chamar(cfg, "estado", setor=args.setor, cmpt=args.cmpt, estado=args.estado))


def cmd_publicar(args, cfg):
    cabecalho = Cabecalho("painel", args.setor, args.cmpt, 1, 1)
    corpo = json.dumps({"titulo": f"Painel de teste {args.setor} {args.cmpt}", "total_procedimentos": 15}).encode()
    pacote = selar(chave_de(cfg, args.setor), cabecalho, corpo)
    print(chamar(cfg, "publicar", setor=args.setor, cmpt=args.cmpt, dados=base64.b64encode(pacote).decode()))


def cmd_painel(args, cfg):
    resposta = chamar(cfg, "painel", cmpt=args.cmpt)
    pacote = base64.b64decode(resposta["dados"])
    print("hash confere:", hashlib.sha256(pacote).hexdigest() == resposta["sha256"])
    cabecalho, conteudo = abrir(chave_de(cfg, cfg["setor"]), pacote)
    print(cabecalho)
    print(conteudo.decode("utf-8"))


def cmd_revogar(args, cfg):
    """``alvo``: o hash de 64 caracteres ou o caminho do config do setor (de onde sai o token)."""
    alvo = Path(args.alvo)
    hash_alvo = hash_do_token(carregar(alvo)["token"]) if alvo.is_file() else args.alvo
    print(chamar(cfg, "revogar", hash=hash_alvo))


def cmd_tokens(_args, cfg):
    for item in chamar(cfg, "tokens")["tokens"]:
        print(item)


def montar_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--config", default=str(PADRAO), help="arquivo com url, token e chaves")
    sub = parser.add_subparsers(dest="comando", required=True)

    def novo(nome, funcao, *posicionais):
        sp = sub.add_parser(nome)
        for arg, tipo in posicionais:
            sp.add_argument(arg, type=tipo)
        sp.set_defaults(funcao=funcao)
        return sp

    novo("gerar-token", cmd_gerar_token)
    novo("ping", cmd_ping)
    novo("cadastrar", cmd_cadastrar, ("setor", str))
    novo("enviar", cmd_enviar, ("cmpt", str), ("ver", int))
    novo("status", cmd_status)
    novo("listar", cmd_listar).add_argument("--cmpt")
    novo("baixar", cmd_baixar, ("setor", str), ("cmpt", str)).add_argument("--ver", type=int)
    novo("estado", cmd_estado, ("setor", str), ("cmpt", str), ("estado", str))
    novo("publicar", cmd_publicar, ("setor", str), ("cmpt", str))
    novo("painel", cmd_painel, ("cmpt", str))
    novo("revogar", cmd_revogar, ("alvo", str))
    novo("tokens", cmd_tokens)
    return parser


def main(argv=None) -> int:
    args = montar_parser().parse_args(argv)
    cfg = {} if args.comando == "gerar-token" else carregar(Path(args.config))
    try:
        args.funcao(args, cfg)
    except (ErroDoRele, PacoteInvalido) as erro:
        print(f"Falhou: {erro}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
