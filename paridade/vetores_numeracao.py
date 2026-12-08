"""Vetores do pacote numeracao (F2.7 da migração): o que o Python lê, decide e grava, para o Java conferir.

Grava em ``paridade/esperado/vetores/numeracao/``:

- ``tipos.json``: tipo de cada número (quinto dígito), tipo de cada procedimento, ``dv_confere`` e as três listas de
  procedimentos sem tipo definido;
- ``listas.json``: ``ler_texto`` de textos difíceis, ``ler_arquivo`` de arquivos (bytes e nome) e ``juntar`` de pares;
- ``controle.json``: o ``numeracao_usada.json`` lido de conteúdos estranhos e o arquivo que ``registrar`` grava (relógio
  fixo; o fim de linha do sistema trocado por ``\\n``);
- ``distribuicao.json``: cenários de ``distribuir`` (vários passos com o mesmo controle) e o que cada um decide;
- ``salvar_lista.json``: o arquivo de ``salvar_lista``.

Só números inventados (o dígito verificador é calculado aqui).
"""
from __future__ import annotations

import base64
import dataclasses
import datetime as dt
import json
import os
import tempfile
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional
from unittest import mock

import pandas as pd

from penna.numeracao import controle as controle_mod
from penna.numeracao import indefinidos, lista as lista_mod
from penna.numeracao.arquivos import salvar_lista
from penna.numeracao.controle import Controle
from penna.numeracao.distribuir import distribuir
from penna.numeracao.lista import ListaNumeros, dv_confere, ler_arquivo, ler_texto
from penna.numeracao.tipos import tipo_da_numeracao, tipo_do_procedimento


def _erro(e: BaseException) -> str:
    return f"ERRO: {type(e).__name__}"


def _ou_erro(f: Callable[[], Any]) -> Any:
    try:
        return f()
    except Exception as e:  # noqa: BLE001 - a quebra do Python também é referência para o Java
        return _erro(e)


def _b64(dados: bytes) -> str:
    return base64.b64encode(dados).decode("ascii")


def numero(quinto: str, sequencia: int, ano: str = "26", uf: str = "35") -> str:
    base = f"{uf}{ano}{quinto}{sequencia:07d}"
    return base + str((int(base) % 11) % 10)


def _arabe(texto: str) -> str:
    return "".join(chr(0x660 + int(c)) if c.isdigit() else c for c in texto)


def _matematico(texto: str) -> str:
    return "".join(chr(0x1D7CE + int(c)) if c.isdigit() else c for c in texto)


def _secretaria(titulo: str, mes: str, numeros: List[str], quantidade: Optional[int] = None) -> str:
    qtd = len(numeros) if quantidade is None else quantidade
    cab = f'"Distribuição de {titulo} (Competência: {mes} - Quantidade: {qtd})"\nMunicípio: Cidade Inventada(0000000)"\n\n'
    linhas = []
    for i in range(0, len(numeros), 4):
        grupo = " | ".join(f"{n[:12]}-{n[12]}" for n in numeros[i:i + 4])
        linhas.append(f'"{grupo}"' if len(numeros[i:i + 4]) == 4 else f'"{grupo} | ')
    return cab + "\n".join(linhas) + "\n"


# ------------------------------------------------------------------ tipos

def _vetores_tipos() -> Dict[str, Any]:
    numeros = [numero(q, 5) for q in "0123456789"] + ["123", "", "33267000000170", "٣٣٢٦٢٠٠٠٠٠٠٠٠", "3326X00000001",
                                                       _matematico(numero("2", 1))]
    procedimentos: List[Any] = [
        "0901010014", "0304020036", "0205010032", "03.04.02.003-6", "", None, "123", "09", "090101001", "0912",
        "0404010012", "0304010360", "0304010361", "٠٣٠٤٠٢٠٠٣٦", "0²04020036", "0³04020036", "x0901010014",
        "0⁹01010014", "𝟎𝟗𝟎𝟏𝟎𝟏𝟎𝟎𝟏𝟒", "nan", "0", "  0304020036  ", "020403018", "0204030180", "1234567890123",
    ]
    dvs = [numero("2", i) for i in range(1, 12)] + [
        "3326200000010", "332620000001", "33262000000100", "abcdefghijklm", "", _arabe(numero("2", 3)),
        _matematico(numero("2", 3)), "3326200000²10", "+332620000001", " 332620000001",
    ]
    return {
        "numeros": [[n, tipo_da_numeracao(n)] for n in numeros],
        "procedimentos": [[p, tipo_do_procedimento(p)] for p in procedimentos],
        "dv_confere": [[n, _ou_erro(lambda: dv_confere(n))] for n in dvs],
        "indefinidos": {"imagem_e_pmae": sorted(indefinidos.IMAGEM_E_PMAE),
                        "cirurgia_ambulatorial": sorted(indefinidos.CIRURGIA_AMBULATORIAL),
                        "radioterapia": sorted(indefinidos.RADIOTERAPIA)},
    }


# ------------------------------------------------------------------ listas

def _lista(lista: ListaNumeros) -> Dict[str, Any]:
    return {
        "numeros": lista.numeros, "ja_utilizados": sorted(lista.ja_utilizados),
        "arquivos": [dataclasses.asdict(a) for a in lista.arquivos], "repetidos": lista.repetidos,
        "invalidas": lista.invalidas, "dv_errado": lista.dv_errado, "avisos": lista.avisos,
        "contagem": [list(i) for i in lista.contagem().items()], "por_tipo": [list(i) for i in lista.por_tipo().items()],
        "competencias": lista.competencias(), "tamanho": len(lista),
    }


N2 = [numero("2", i) for i in range(1, 6)]
N7 = [numero("7", i) for i in range(1, 6)]

TEXTOS: Dict[str, Any] = {
    "simples": "\n".join([N2[0], "", "# comentário", "12345", "Cabeçalho qualquer", N7[0], N2[0]]),
    "dv_errado": "\n".join([N7[2], N7[2][:-1] + str((int(N7[2][-1]) + 1) % 10)]),
    "anos_e_estados": "\n".join([N2[0], numero("2", 2, ano="27"), numero("2", 3, uf="31")]),
    "secretaria_oci": _secretaria("APAC OCI", "02/2026", N7),
    "quantidade_e_tipo_trocados": _secretaria("APAC OCI", "02/2026", N2[:4], quantidade=9),
    "comum_com_espacos_no_titulo": _secretaria("APAC   Comum", "03/2026", N2[:3]),
    "aih": _secretaria("AIH Eletiva", "04/2026", [numero("5", 1)]),
    "cabecalho_maiusculo": "DISTRIBUIÇÃO DE APAC OCI (COMPETÊNCIA: 05/2026 - QUANTIDADE: 1)\n" + N7[0],
    "cabecalho_mes_de_um_digito": "Distribuição de APAC OCI (Competência: 5/2026 - Quantidade: 1)\n" + N7[0],
    "cabecalho_digitos_arabes": "Distribuição de APAC OCI (Competência: ٠٢/٢٠٢٦ - Quantidade: ٣)\n" + N7[0],
    "cabecalho_sem_acento": "Distribuicao de APAC OCI (Competencia: 02/2026 - Quantidade: 1)\n" + N7[0],
    # espaço não ASCII (NBSP, en quad, ideográfico) é \s no Python: o cabeçalho e o título continuam valendo
    "cabecalho_espacos_unicode": ("Distribuição\u00a0de APAC\u2000OCI\u3000(Competência:\u00a002/2026 - "
                                  "Quantidade: 1)\n" + N2[0]),
    "cabecalho_titulo_vazio": "Distribuição de  (Competência: 02/2026 - Quantidade: 1)\n" + N7[0],
    "cabecalho_duas_vezes": _secretaria("APAC OCI", "02/2026", N7[:1]) + _secretaria("APAC Comum", "03/2026", N2[:1]),
    "bom_e_aspas": "﻿" + N2[0] + "\n\"" + N2[1] + "\"\n ﻿\"" + N2[2] + "\" ",
    "quebras_de_linha": N2[0] + "\r\n" + N2[1] + "\r" + N2[2] + "\x0b" + N2[3] + "\x1c" + N7[0] + " " + N7[1],
    "separadores": N2[0] + ";" + N2[1] + "\n" + N2[2] + "|" + N2[3] + "||" + N7[0] + "\t" + N7[1],
    "digitos_arabes": _arabe(N2[0]) + "\n" + N2[1],
    "digitos_matematicos": _matematico(N2[0]),
    "letras_do_latin1": "×" + N2[0] + "\n" + "Ā" + N2[1] + "\n" + "ß" + N2[2] + "\n" + "÷" + N2[3],
    "quinto_desconhecido": "\n".join([numero("3", 1), numero("4", 1), N2[0]]),
    "so_cabecalho": "Distribuição de APAC OCI (Competência: 02/2026 - Quantidade: 0)\n",
    "vazio": "",
    "nenhum": None,
    "comentario_com_espaco": "  # " + N2[0] + "\n" + N2[1],
    "hifen_e_pontos": "3326.2000.0001-0\n33.26.2.0000001.0",
    "linha_de_espacos_unicode": "　" + N2[0] + " \n\x1f" + N2[1] + "\x1f",
}

ARQUIVOS: Dict[str, Any] = {
    "APAC OCI - 02 - 2026 - JA UTILIZADA.txt": _secretaria("APAC OCI", "02/2026", N7[:2]).encode("utf-8"),
    "APAC Comum - 02 - 2026.txt": _secretaria("APAC Comum", "02/2026", N2[:2]).encode("utf-8"),
    "com_bom.txt": b"\xef\xbb\xbf" + _secretaria("APAC Comum", "02/2026", N2[:1]).encode("utf-8"),
    "cp1252.txt": _secretaria("APAC Comum", "02/2026", N2[:2]).encode("cp1252"),
    # título com travessão e aspas do cp1252 (0x96, 0x93, 0x94): no Latin-1 viram caracteres de controle
    "cp1252_titulo.txt": _secretaria("APAC Comum \u2013 \u201cextra\u201d", "02/2026", N2[:1]).encode("cp1252"),
    "latin1_com_81.txt": b"\x81" + _secretaria("APAC Comum", "02/2026", N2[:1]).encode("cp1252"),
    "Já Utilizádo.TXT": "\n".join(N7[:2]).encode("utf-8"),
    "naoutilizado": N7[0].encode("ascii"),
    "x.utilizada": N7[0].encode("ascii"),
    "UTILIZAD.txt": N7[0].encode("ascii"),
    "util.txt": N7[0].encode("ascii"),
    "UTİLİZADA.txt": N7[0].encode("ascii"),
    "vazio.txt": b"",
    "utf16.txt": N2[0].encode("utf-16"),
}

PARES = [
    ("secretaria_oci", "comum_com_espacos_no_titulo"),
    ("simples", "simples"),
    ("anos_e_estados", "quantidade_e_tipo_trocados"),
    ("vazio", "secretaria_oci"),
    ("dv_errado", "separadores"),
]


def _vetores_listas() -> Dict[str, Any]:
    textos = {nome: _lista(ler_texto(t, nome, nome.startswith("aih"))) for nome, t in TEXTOS.items()}
    arquivos = []
    with tempfile.TemporaryDirectory() as td:
        for nome, dados in ARQUIVOS.items():
            caminho = Path(td) / nome
            caminho.write_bytes(dados)
            arquivos.append({"nome": nome, "bytes": _b64(dados), "lista": _lista(ler_arquivo(caminho))})
        usado = ler_arquivo(Path(td) / "APAC OCI - 02 - 2026 - JA UTILIZADA.txt")
        livre = ler_arquivo(Path(td) / "APAC Comum - 02 - 2026.txt")
    juntas = [{"a": a, "b": b, "lista": _lista(ler_texto(TEXTOS[a], a).juntar(ler_texto(TEXTOS[b], b)))}
              for a, b in PARES]
    juntas.append({"a": "arquivo:usado", "b": "arquivo:livre", "lista": _lista(usado.juntar(livre))})
    tres = ler_texto(TEXTOS["simples"]).juntar(ler_texto(TEXTOS["simples"])).juntar(ler_texto(TEXTOS["secretaria_oci"]))
    juntas.append({"a": "simples+simples", "b": "secretaria_oci", "lista": _lista(tres)})
    return {"textos": {k: v for k, v in TEXTOS.items()}, "ler_texto": textos, "ler_arquivo": arquivos,
            "juntar": juntas}


# ------------------------------------------------------------------ controle

class _Relogio(dt.datetime):
    @classmethod
    def now(cls, tz: Any = None) -> "_Relogio":  # noqa: ARG003
        return cls(2026, 7, 1, 10, 20, 30)


CONTEUDOS: Dict[str, Optional[bytes]] = {
    "ausente": None,
    "normal": json.dumps({"usados": {N7[0]: {"chave": "a1", "quando": "2026-06-01T08:00:00"},
                                     N2[0]: {"chave": "b2", "quando": "2026-06-02T09:00:00"}}}).encode("utf-8"),
    "vazio": b'{"usados": {}}',
    "sem_usados": b'{"outra": 1}',
    "bom": b'\xef\xbb\xbf{"usados": {}}',
    "invalido": b'{"usados": ',
    "lista": b"[]",
    "nulo": b"null",
    "usados_lista": b'{"usados": []}',
    "info_pares": b'{"usados": {"1": [["chave", "x"], ["quando", "y"]]}}',
    "info_par_texto": b'{"usados": {"1": ["ab", "cd"]}}',
    "info_texto": b'{"usados": {"1": "ab"}}',
    "info_numero": b'{"usados": {"1": 5}}',
    "info_nulo": b'{"usados": {"1": null}}',
    "info_mapa_de_dois": b'{"usados": {"1": [{"a": 1, "b": 2}]}}',
    "info_chave_lista": b'{"usados": {"1": [[[1], 2]]}}',
    "info_chaves_nao_texto": b'{"usados": {"1": [[1, "x"], [null, 2], [1.5, true], [false, "f"]]}}',
    "valores_estranhos": ('{"usados": {"1": {"chave": NaN, "quando": 1e20, "x": [1, {"a": true}, []], "y": null, '
                          '"z": -Infinity, "w": 0.1, "v": "ção\\u0001\\"\\\\", "u": {}}}}').encode("utf-8"),
    "chave_repetida": b'{"usados": {"1": {"chave": "a"}, "1": {"chave": "b", "extra": 2}}}',
    "utf8_invalido": b'{"usados": {"\xff": {}}}',
    "lixo_no_fim": b'{"usados": {}} x',
    "numero_grande": b'{"usados": {"1": {"chave": 123456789012345678901234567890, "quando": -0.0}}}',
    # um par ruim depois de um item bom: o ValueError do dict() zera tudo, não só o item
    "bom_e_par_ruim": b'{"usados": {"1": {"chave": "a"}, "2": [["x"]]}}',
    # chave NaN é "verdadeira" no Python: o número digitado conta como usado por outra APAC
    "chave_nan": ('{"usados": {"%s": {"chave": NaN}}}' % N7[0]).encode("utf-8"),
}

CHAVES_PROCURADAS = ["a1", "b2", "x", "b", "a", "zz", "", "f"]


def _dump(usados: Dict[str, Any]) -> str:
    return json.dumps({"usados": usados}, ensure_ascii=False, indent=0)


def _vetores_controle() -> List[Dict[str, Any]]:
    casos = []
    for nome, conteudo in CONTEUDOS.items():
        with tempfile.TemporaryDirectory() as td:
            caminho = Path(td) / "sub" / "numeracao_usada.json"
            if conteudo is not None:
                caminho.parent.mkdir()
                caminho.write_bytes(conteudo)
            try:
                c = Controle(caminho)
            except Exception as e:  # noqa: BLE001
                casos.append({"nome": nome, "conteudo": None if conteudo is None else _b64(conteudo), "lido": _erro(e)})
                continue
            lido = _dump(c.usados)
            achados = {k: c.numero_da_chave(k) for k in CHAVES_PROCURADAS}
            with mock.patch.object(controle_mod, "datetime", _Relogio):
                c.registrar({N7[3]: "nova", "1": "nao_troca", N7[0]: "outra"})
            gravado = caminho.read_bytes().replace(os.linesep.encode("ascii"), b"\n")
            casos.append({"nome": nome, "conteudo": None if conteudo is None else _b64(conteudo), "lido": lido,
                          "achados": achados, "gravado": gravado.decode("utf-8"),
                          "sobras_na_pasta": sorted(p.name for p in caminho.parent.iterdir())})
    return casos


# ------------------------------------------------------------------ distribuição

OCI, COMUM, IMAGEM = "0901010014", "0304020036", "0205010032"


def _linhas(*procedimentos: str, numeros: tuple = (), cpfs: Optional[List[str]] = None) -> List[Dict[str, Any]]:
    n = len(procedimentos)
    numeros = tuple(numeros) + ("",) * (n - len(numeros))
    cpfs = cpfs or [f"{i:011d}" for i in range(1, n + 1)]
    return [{"Numero_Apac": numeros[i], "Cod_Procedimento": procedimentos[i], "Cpf_Paciente": cpfs[i], "Cns_Paciente": "",
             "Inicio_Validade": "20260601"} for i in range(n)]


def _passo(linhas: List[Dict[str, Any]], lista: str, **opcoes: Any) -> Dict[str, Any]:
    return {"linhas": linhas, "lista": lista, **opcoes}


T = TEXTOS
CENARIOS: Dict[str, List[Dict[str, Any]]] = {
    "tipo_depois_ordem": [_passo(_linhas(COMUM, OCI, OCI, COMUM), "\n".join([N7[0], N2[0], N7[1], N2[1]]))],
    "digitado_mantido": [_passo(_linhas(OCI, OCI, numeros=(N7[0],)), "\n".join(N7[:2]))],
    "digitado_fora_da_lista": [_passo(_linhas(OCI, numeros=(N7[4],)), N7[0])],
    # mais de 5 linhas fora da lista: o aviso mostra só as 5 primeiras e reticências
    "muitos_digitados_fora_da_lista": [_passo(_linhas(*[OCI] * 7, numeros=tuple(numero("7", 50 + i) for i in range(7))),
                                              N7[0])],
    "digitado_fora_da_lista_vazia": [_passo(_linhas(OCI, numeros=(N7[4],)), "")],
    "digitados_repetidos": [_passo(_linhas(OCI, OCI, OCI, numeros=(N7[0], N7[0] + " ", "33267-00000017")), N7[1])],
    "digitado_zeros": [_passo(_linhas(OCI, OCI, numeros=("0000000000000", "000")), N7[0])],
    "digitado_com_texto": [_passo(_linhas(OCI, numeros=("APAC " + N7[0],)), N7[0])],
    "sem_tipo": [_passo(_linhas(IMAGEM, OCI), "\n".join([N7[0], numero("9", 1)]))],
    "faltou": [_passo(_linhas(OCI, OCI, OCI, COMUM), N7[0])],
    "outro_mes": [_passo(_linhas(OCI), _secretaria("APAC OCI", "02/2026", [N7[0]]), competencia="202606")],
    "mesmo_mes": [_passo(_linhas(OCI), _secretaria("APAC OCI", "02/2026", [N7[0]]), competencia="202602")],
    "aih_outro_mes": [_passo(_linhas(OCI), _secretaria("AIH Eletiva", "04/2026", [numero("5", 1)]),
                             competencia="202606")],
    "competencia_curta": [_passo(_linhas(OCI), _secretaria("APAC OCI", "02/2026", [N7[0]]), competencia="2026")],
    "ja_utilizado": [_passo(_linhas(OCI, COMUM), "arquivo:usado+livre")],
    "ja_utilizado_outro_mes": [_passo(_linhas(OCI, COMUM), "arquivo:usado+livre", competencia="202606")],
    "reaproveita_e_registra": [
        _passo(_linhas(OCI, OCI), "\n".join(N7[:3]), registrar=True),
        _passo(_linhas(OCI, OCI), "\n".join(N7[:3])),
        _passo(_linhas(OCI, OCI, OCI), "\n".join(N7[:3])),
    ],
    "outra_apac_nao_herda": [
        _passo(_linhas(OCI), "\n".join(N7[:2]), registrar=True),
        _passo(_linhas(OCI, cpfs=["99999999999"]), "\n".join(N7[:2])),
    ],
    "digitado_usado_por_outra": [
        _passo(_linhas(OCI), "\n".join(N7[:2]), registrar=True),
        _passo(_linhas(OCI, cpfs=["99999999999"], numeros=(N7[0],)), "\n".join(N7[:2])),
    ],
    "reaproveitado_de_outro_tipo": [
        _passo(_linhas(COMUM), "\n".join([N2[0], N7[0]]), registrar=True),
        _passo(_linhas(OCI), "\n".join([N2[0], N7[0], N7[1]])),
    ],
    # número comum digitado numa linha OCI e registrado: quando a linha volta sem número, ele não é reaproveitado
    "digitado_de_outro_tipo_nao_volta": [
        _passo(_linhas(OCI, numeros=(N2[0],)), "\n".join([N2[0], N7[0]]), registrar=True),
        _passo(_linhas(OCI), "\n".join([N2[0], N7[0], N7[1]])),
    ],
    "reaproveitado_ja_digitado": [
        _passo(_linhas(OCI, OCI), "\n".join(N7[:3]), registrar=True),
        _passo(_linhas(OCI, OCI, numeros=("", N7[0])), "\n".join(N7[:3])),
    ],
    "linhas_iguais": [_passo(_linhas(OCI, OCI, OCI, cpfs=["1", "1", "1"]), "\n".join(N7[:3]), registrar=True),
                      _passo(_linhas(OCI, OCI, cpfs=["1", "1"]), "\n".join(N7[:3]))],
    "sobras_e_usados": [_passo(_linhas(OCI), "\n".join([N7[0], N7[1], N2[0], numero("3", 1)]))],
    "nenhuma_linha": [_passo([], "\n".join(N7[:2]))],
    "sem_coluna_numero": [_passo([{"Cod_Procedimento": OCI, "Cpf_Paciente": "1"}], N7[0])],
    "valores_faltando": [_passo([{"Numero_Apac": None, "Cod_Procedimento": OCI}, {"Cod_Procedimento": None},
                                 {"Numero_Apac": 3326700000017.0, "Cod_Procedimento": COMUM}], "\n".join([N7[0], N2[0]]))],
    "indice_proprio": [_passo(_linhas(OCI, COMUM, OCI), "\n".join([N7[0], N2[0], N7[1]]), indice=[5, 9, 2])],
    "procedimentos_variados": [_passo(_linhas("09", "0", " 0901010014", "0²01010014", "٠٩٠١٠١٠٠١٤", "1234567890"),
                                      "\n".join(N7[:3] + N2[:3]))],
    "controle_previo": [_passo(_linhas(OCI, OCI), "\n".join(N7[:3]), controle="normal")],
    "digitado_com_chave_nan": [_passo(_linhas(OCI, numeros=(N7[0],)), "\n".join(N7[:2]), controle="chave_nan")],
    "controle_estranho": [_passo(_linhas(OCI), "\n".join(N7[:2]), controle="valores_estranhos", registrar=True)],
}


def _lista_do_passo(texto: str, td: Path) -> ListaNumeros:
    if texto == "arquivo:usado+livre":
        usado = Path(td) / "APAC OCI - 02 - 2026 - JA UTILIZADA.txt"
        livre = Path(td) / "APAC Comum - 02 - 2026.txt"
        usado.write_bytes(ARQUIVOS[usado.name])
        livre.write_bytes(ARQUIVOS[livre.name])
        return ler_arquivo(usado).juntar(ler_arquivo(livre))
    return ler_texto(texto)


def _resultado(d: Any) -> Dict[str, Any]:
    return {
        "numero_apac": d.df["Numero_Apac"].tolist(), "colunas": list(d.df.columns),
        "novos": [list(i) for i in d.novos.items()], "reaproveitados": d.reaproveitados, "digitados": d.digitados,
        "sem_tipo": d.sem_tipo, "faltaram": [list(i) for i in d.faltaram.items()], "avisos": d.avisos,
        "chaves": [list(i) for i in d.chaves.items()], "tipos_das_linhas": [list(i) for i in d.tipos_das_linhas.items()],
        "sobras": d.sobras, "usados": d.usados, "completa": d.completa, "distribuidos": d.distribuidos,
        "resumo": d.resumo(), "frase": d.frase(),
    }


def _vetores_distribuicao() -> List[Dict[str, Any]]:
    casos = []
    for nome, passos in CENARIOS.items():
        with tempfile.TemporaryDirectory() as td:
            caminho = Path(td) / "numeracao_usada.json"
            inicial = passos[0].get("controle")
            if inicial:
                caminho.write_bytes(CONTEUDOS[inicial])
            controle = Controle(caminho)
            saida = []
            for passo in passos:
                df = pd.DataFrame(passo["linhas"])
                if "indice" in passo:
                    df.index = passo["indice"]
                antes = df.copy()
                d = distribuir(df, _lista_do_passo(passo["lista"], Path(td)), controle, passo.get("competencia", ""))
                assert df.equals(antes), nome  # o original não muda
                r = _resultado(d)
                if passo.get("registrar"):
                    with mock.patch.object(controle_mod, "datetime", _Relogio):
                        controle.registrar(d.chaves)
                    r["gravado"] = caminho.read_bytes().replace(os.linesep.encode("ascii"), b"\n").decode("utf-8")
                saida.append(r)
            casos.append({"nome": nome, "passos": [{k: v for k, v in p.items()} for p in passos], "resultados": saida})
    return casos


# ------------------------------------------------------------------ gravação

def _json(dados: Any) -> bytes:
    return (json.dumps(dados, ensure_ascii=False, indent=1) + "\n").encode("utf-8")


def gerar(pasta: Path) -> None:
    pasta.mkdir(parents=True, exist_ok=True)
    for antigo in pasta.glob("*.json"):
        antigo.unlink()
    assert lista_mod.dv_confere(N2[0])
    (pasta / "tipos.json").write_bytes(_json(_vetores_tipos()))
    (pasta / "listas.json").write_bytes(_json(_vetores_listas()))
    (pasta / "controle.json").write_bytes(_json(_vetores_controle()))
    (pasta / "distribuicao.json").write_bytes(_json(_vetores_distribuicao()))
    with tempfile.TemporaryDirectory() as td:
        destino = Path(td) / "sobras.txt"
        quantos = salvar_lista(N7[:3] + ["x"], destino)
        vazio = Path(td) / "vazio.txt"
        salvar_lista([], vazio)
        (pasta / "salvar_lista.json").write_bytes(_json({
            "numeros": N7[:3] + ["x"], "quantos": quantos,
            "bytes": destino.read_bytes().replace(os.linesep.encode("ascii"), b"\n").decode("utf-8"),
            "vazio": vazio.read_bytes().decode("utf-8")}))
