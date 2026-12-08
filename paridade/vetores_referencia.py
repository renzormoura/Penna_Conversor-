"""Vetores da F2.3 (``penna.reference``): o que o Python lê das bases SIA, dos DBF/ZBF e do ZIP do SIGTAP.

Chamado por ``gerar_esperado.gerar_vetores``; grava em ``paridade/esperado/vetores/referencia/``:

- ``bases/<TABELA>.json``: cada base versionada em ``dados/bases_sia`` (contagem, SHA-256 do conteúdo e amostras);
- ``dbf/<caso>.dbf|.zbf`` e ``dbf/<caso>.json``: arquivos sintéticos com os casos de borda e o que o Python leu
  (``null`` = arquivo recusado);
- ``arvore/``: uma pasta com DBF, ZBF e ``BACKUP/<mês>/`` e ``arvore.json`` com a tabela que o Python escolheu;
- ``vigencia.json`` e ``cnes.json``: seleção por competência e habilitações do CNES;
- ``sigtap/<caso>/TabelaUnificada_202606.zip`` e ``sigtap/<caso>/esperado.json``: o ZIP sintético e as tabelas que o
  cache do SIGTAP montou com ele.

Tudo fictício ou público (as bases SIA já estão no repositório). Os arquivos gerados são determinísticos (data fixa
dentro dos ZIP), para o teste da paridade comparar bytes.
"""
from __future__ import annotations

import hashlib
import json
import shutil
import struct
import tempfile
import zipfile
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple
from unittest import mock

from penna import reference
from penna.reference import tables
from penna.reference.sigtap import store

DATA_ZIP = (2026, 7, 1, 0, 0, 0)
COMP_SIGTAP = "202606"
# Bases com dado de estabelecimento (CNES): só contagem e assinatura, sem amostra de registros.
SEM_AMOSTRA = frozenset({"XUPSHA"})


def _json(dados: Any) -> bytes:
    return (json.dumps(dados, ensure_ascii=False, indent=2) + "\n").encode("utf-8")


def _assinatura(registros: List[Dict[str, str]]) -> str:
    """SHA-256 do conteúdo: um registro por linha, ``CAMPO=valor`` separados por tabulação, em UTF-8."""
    texto = "\n".join("\t".join(f"{k}={v}" for k, v in r.items()) for r in registros)
    return hashlib.sha256(texto.encode("utf-8")).hexdigest()


def _zip(destino: Path, arquivos: List[Tuple[str, bytes]]) -> None:
    """ZIP sem compressão: o deflate muda de uma versão do zlib para outra e a comparação de bytes quebraria.

    A descompressão é coberta pelas bases ZBF reais de ``dados/bases_sia``.
    """
    destino.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(destino, "w") as z:
        for nome, dados in arquivos:
            info = zipfile.ZipInfo(nome, date_time=DATA_ZIP)
            info.compress_type = zipfile.ZIP_STORED
            info.external_attr = 0o644 << 16
            z.writestr(info, dados)


# ---------------------------------------------------------------- DBF sintético

def montar_dbf(campos: List[Tuple[bytes, int]], registros: List[bytes], *, versao: int = 3, nrec: Optional[int] = None,
               hlen: Optional[int] = None, rlen: Optional[int] = None, terminador: bool = True) -> bytes:
    """DBF III em memória: ``campos`` = (nome em bytes, tamanho); ``registros`` = bytes já com o indicador inicial."""
    hlen_real = 32 + 32 * len(campos) + (1 if terminador else 0)
    rlen_real = 1 + sum(t for _, t in campos)
    cab = bytearray([versao, 0x7E, 7, 1])
    cab += struct.pack("<I", len(registros) if nrec is None else nrec)
    cab += struct.pack("<H", hlen_real if hlen is None else hlen)
    cab += struct.pack("<H", rlen_real if rlen is None else rlen)
    cab += b"\0" * 20
    for nome, tamanho in campos:
        cab += nome[:11].ljust(11, b"\0") + b"C" + b"\0" * 4 + bytes([tamanho]) + b"\0" * 15
    if terminador:
        cab += b"\x0D"
    return bytes(cab) + b"".join(registros) + b"\x1A"


def _reg(*valores: Tuple[bytes, int], flag: bytes = b" ") -> bytes:
    return flag + b"".join(v[:t].ljust(t) for v, t in valores)


TODOS_OS_BYTES = b"A" + bytes(range(0x20, 0x100)) + b"Z"


def _casos_dbf() -> Dict[str, bytes]:
    c2 = [(b"PA_ID", 9), (b"PA_DC", 12)]
    return {
        "01_basico": montar_dbf(c2, [_reg((b"090501003", 9), (b"OCI AVAL", 12)),
                                     _reg((b"  12 ", 9), ("AÇÃO".encode("cp850") + b"\xff", 12))]),
        "02_apagado_e_parada": montar_dbf(c2, [_reg((b"1", 9), (b"A", 12)), _reg((b"2", 9), (b"B", 12), flag=b"*"),
                                               _reg((b"3", 9), (b"C", 12), flag=b"X"), _reg((b"4", 9), (b"D", 12))]),
        "03_truncado": montar_dbf(c2, [_reg((b"1", 9), (b"A", 12)), _reg((b"2", 9), (b"B", 12))], nrec=5),
        "04_nome_nao_ascii": montar_dbf([(b"C\xc7D", 3), (b"X", 2)], [_reg((b"abc", 3), (b"xy", 2))]),
        "05_versao_errada": montar_dbf(c2, [_reg((b"1", 9), (b"A", 12))], versao=0x30),
        "06_curto": b"\x03" + b"\0" * 20,
        "07_cabecalho_pequeno": montar_dbf(c2, [_reg((b"1", 9), (b"A", 12))], hlen=20),
        "08_registro_de_1_byte": montar_dbf(c2, [_reg((b"1", 9), (b"A", 12))], rlen=1),
        "09_campo_de_tamanho_zero": montar_dbf([(b"A", 0), (b"B", 2)], [_reg((b"xy", 2))]),
        "10_sem_campos": montar_dbf([], [b" "]),
        "11_sem_terminador": montar_dbf(c2, [_reg((b"1", 9), (b"A", 12))], terminador=False),
        "12_zero_registros": montar_dbf(c2, []),
        "13_campos_maiores_que_o_registro": montar_dbf(c2, [_reg((b"123456789", 9), (b"ABCDEFGHIJKL", 12))], rlen=12),
        "14_cabecalho_alem_do_fim": montar_dbf(c2, [], hlen=400, terminador=False)[:-1],
        "15_todos_os_bytes_cp850": montar_dbf([(b"T", 226)], [_reg((TODOS_OS_BYTES, 226))]),
        "16_nome_repetido": montar_dbf([(b"A", 1), (b"B", 1), (b"A", 1)], [_reg((b"1", 1), (b"2", 1), (b"3", 1))]),
        "17_espacos_python": montar_dbf([(b"V", 6)], [_reg((b"\x09x\x1c\xff ", 6))]),
    }


def _casos_zbf(pasta: Path) -> Dict[str, Path]:
    dbf = montar_dbf([(b"CEP", 8)], [_reg((b"01001000", 8))])
    casos = {
        "20_zbf_bom": [("S_TESTE.DBF", dbf)],
        "21_zbf_dois_arquivos": [("PRIMEIRO.DBF", dbf), ("SEGUNDO.DBF", montar_dbf([(b"X", 1)], [_reg((b"9", 1))]))],
        "22_zbf_vazio": [],
        "23_zbf_com_dbf_ruim": [("RUIM.DBF", b"nao e dbf")],
    }
    caminhos = {}
    for nome, arquivos in casos.items():
        caminhos[nome] = pasta / f"{nome}.zbf"
        _zip(caminhos[nome], arquivos)
    caminhos["24_zbf_que_nao_e_zip"] = pasta / "24_zbf_que_nao_e_zip.zbf"
    caminhos["24_zbf_que_nao_e_zip"].write_bytes(b"PK\x03\x04 isto nao e um zip")
    return caminhos


def _gerar_dbf(pasta: Path) -> None:
    pasta.mkdir(parents=True)
    for nome, dados in _casos_dbf().items():
        (pasta / f"{nome}.dbf").write_bytes(dados)
        (pasta / f"{nome}.json").write_bytes(_json(reference.ler_dbf(dados)))
    for nome, caminho in _casos_zbf(pasta).items():
        (pasta / f"{nome}.json").write_bytes(_json(reference.ler_zbf(caminho)))


# ---------------------------------------------------------------- ordem de busca numa pasta

def _gerar_arvore(pasta: Path) -> None:
    def dbf(valor: bytes) -> bytes:
        return montar_dbf([(b"ORIGEM", 20)], [_reg((valor, 20))])

    arvore = pasta / "arvore"
    _zip(arvore / "BACKUP" / "202601" / "S_SO_BACKUP.ZBF", [("S_SO_BACKUP.DBF", dbf(b"BACKUP 202601"))])
    _zip(arvore / "BACKUP" / "202603" / "S_SO_BACKUP.ZBF", [("S_SO_BACKUP.DBF", dbf(b"BACKUP 202603"))])
    _zip(arvore / "BACKUP" / "202602" / "S_SO_BACKUP.ZBF", [("S_SO_BACKUP.DBF", dbf(b"BACKUP 202602"))])
    _zip(arvore / "BACKUP" / "202603" / "S_AVULSO.ZBF", [("S_AVULSO.DBF", dbf(b"BACKUP 202603"))])
    (arvore / "S_AVULSO.DBF").write_bytes(dbf(b"DBF AVULSO"))
    (arvore / "S_VAZIO.DBF").write_bytes(montar_dbf([(b"ORIGEM", 20)], []))
    _zip(arvore / "S_VAZIO.ZBF", [("S_VAZIO.DBF", dbf(b"ZBF DEPOIS DO VAZIO"))])
    (arvore / "S_RUIM.DBF").write_bytes(b"nao e dbf")
    _zip(arvore / "BACKUP" / "202602" / "S_RUIM.ZBF", [("S_RUIM.DBF", dbf(b"BACKUP DO RUIM"))])
    (arvore / "BACKUP" / "202604").mkdir()
    (arvore / "BACKUP" / "LEIA-ME.txt").write_bytes(b"arquivo solto: nao e mes\n")
    nomes = ["S_SO_BACKUP", "s_so_backup", "S_AVULSO", "S_VAZIO", "S_RUIM", "S_INEXISTENTE"]
    tables._cache.clear()
    tables._caminhos_cache.clear()
    escolhas = {n: reference.carregar_tabela(n, diretorio=arvore) for n in nomes}
    (pasta / "arvore.json").write_bytes(_json(escolhas))


# ---------------------------------------------------------------- vigência e CNES

def _gerar_vigencia(pasta: Path) -> None:
    registros = [
        {"CMP": "202512", "ID": "a"}, {"CMP": "202605", "ID": "b"}, {"CMP": " 202605 ", "ID": "c"},
        {"CMP": "", "ID": "d"}, {"CMP": "202607", "ID": "e"}, {"ID": "f"}, {"CMP": "2026", "ID": "g"},
    ]
    faixas = [
        {"INI": "200801", "FIM": "999999", "ID": "a"}, {"INI": "", "FIM": "", "ID": "b"},
        {"INI": "202601", "FIM": "202603", "ID": "c"}, {"INI": " 202606", "FIM": "202606 ", "ID": "d"}, {"ID": "e"},
    ]
    competencias = ["", "200601", "202512", "202601", "202602", "202605", "202606", "202607", "999999", "2026"]
    saida = {
        "registros": registros,
        "faixas": faixas,
        "por_competencia": {c: [r["ID"] for r in reference.filtrar_por_competencia(registros, "CMP", c)]
                            for c in competencias},
        "por_faixa": {c: [r["ID"] for r in reference.filtrar_por_faixa(faixas, "INI", "FIM", c)] for c in competencias},
    }
    (pasta / "vigencia.json").write_bytes(_json(saida))


def _gerar_cnes(pasta: Path, bases: Path) -> None:
    """Habilitações por CNES e competência.

    O CNES que está dentro da XUPSHA versionada não é escrito aqui (pode ser de um estabelecimento real): ele aparece
    como ``do_arquivo_<n>``, o n-ésimo CNES do arquivo em ordem, e o Java o tira do mesmo arquivo.
    """
    xupsha = reference.ler_arquivo_dbf(bases / "XUPSHA.DBF") or []
    do_arquivo = sorted({r.get("UPSHA_UPS", "") for r in xupsha})
    cnes = {f"do_arquivo_{i}": c for i, c in enumerate(do_arquivo[:3])}
    cnes.update({"vazio": "", "ficticio": "7654321", "com_sinal": "+12"})
    competencias = ["", "202401", "202409", "202602", "202606", "999999"]
    saida = {rotulo: {comp: sorted(h) if (h := reference.carregar_habilitacoes_cnes(c, comp, diretorio=bases)) is not None
                      else None for comp in competencias} for rotulo, c in cnes.items()}
    (pasta / "cnes.json").write_bytes(_json({"cnes_fixos": {"vazio": "", "ficticio": "7654321", "com_sinal": "+12"},
                                             "habilitacoes": saida}))


# ---------------------------------------------------------------- bases versionadas

def _gerar_bases(pasta: Path, bases: Path) -> None:
    pasta.mkdir(parents=True)
    for arquivo in sorted(p for p in bases.iterdir() if p.suffix.upper() in (".DBF", ".ZBF")):
        registros = reference.ler_zbf(arquivo) if arquivo.suffix.upper() == ".ZBF" else reference.ler_arquivo_dbf(arquivo)
        registros = registros or []
        resumo = {"arquivo": arquivo.name, "registros": len(registros), "sha256": _assinatura(registros)}
        if arquivo.stem.upper() not in SEM_AMOSTRA:
            resumo.update(primeiros=registros[:3], ultimo=registros[-1] if registros else None)
        (pasta / f"{arquivo.stem.upper()}.json").write_bytes(_json(resumo))


# ---------------------------------------------------------------- SIGTAP

def _txt(*campos: Tuple[str, int]) -> str:
    return "".join(str(v).ljust(t)[:t] for v, t in campos)


def _procedimento(codigo: str, nome: str, sexo: str, qtmax: str, idmin: str, idmax: str, comp: str = COMP_SIGTAP) -> str:
    return _txt((codigo, 10), (nome, 250), ("2", 1), (sexo, 1), (qtmax, 4), ("0", 4), ("0", 4), (idmin, 4),
                (idmax, 4), ("0", 12), ("0", 12), ("0", 12), ("01", 2), ("", 6), ("0", 4), (comp, 6))


def _cid(cid: str, sexo: str) -> str:
    return _txt((cid, 4), (f"{cid} descricao", 100), ("N", 1), (sexo, 1), ("N", 1), ("0", 4))


def _zip_sigtap_basico() -> List[Tuple[str, bytes]]:
    def txt(linhas: List[str]) -> bytes:
        return ("\r\n".join(linhas) + "\r\n").encode("cp1252")

    return [
        ("tb_procedimento.txt", txt([
            _procedimento("0905010035", "OCI AVALIACAO INICIAL", "I", "0001", "0108", "1560"),
            _procedimento("0301010072", "CONSULTA MÉDICA", "F", "0002", "0000", "9999"),
            _procedimento("0301010080", "SEM QTD", "m", "", "", "12A", comp=""),
            "linha curta demais",
        ])),
        ("tb_cid.txt", txt([_cid("H400", "I"), _cid("H401", "I"), _cid("N400", "M"), _cid("O800", "F"),
                            _cid("Z99", "f"), _cid("h500", "M"), "curta"])),
        ("rl_procedimento_compativel.txt", txt([
            _txt(("0905010035", 10), ("01", 2), ("0211060011", 10), ("01", 2), ("2", 1), ("0001", 4), (COMP_SIGTAP, 6)),
            _txt(("0905010035", 10), ("01", 2), ("021106002", 10), ("01", 2), ("1", 1), ("", 4), ("", 6)),
            "curta",
        ])),
        ("rl_procedimento_habilitacao.txt", txt([
            _txt(("0905010035", 10), ("1706", 4), ("0000", 4), (COMP_SIGTAP, 6)),
            _txt(("0905010035", 10), ("1707", 4)),
        ])),
        ("rl_procedimento_regra_cond.txt", txt([_txt(("0905010035", 10), ("0001", 4)), "curta"])),
        ("leiame/TB_CID_LAYOUT.TXT", b"Coluna,Tamanho,Inicio,Fim,Tipo\r\nCO_CID,4,1,4,VARCHAR2\r\n"
                                     b"TP_SEXO,1,106,106,VARCHAR2\r\nlixo\r\nX,1,a,2,Y\r\n"),
        ("preenchimento.bin", _preenchimento(120_000)),
    ]


def _zip_sigtap_estranho() -> List[Tuple[str, bytes]]:
    r"""Quebras de linha que só o Python reconhece (\f, \v, \x1c, \x1d, \x1e, \r sozinho), bytes sem letra no cp1252
    e layout próprio (o código do procedimento lido em outra posição)."""
    proc = _procedimento("0905010035", "NOME ????? FIM", "F", "0003", "0024", "0036").encode("cp1252")
    proc = proc.replace(b"?????", b"\x81\x8d\x8f\x90\x9d")
    return [
        ("tb_procedimento.txt", proc + b"\x0c" + _procedimento("0301010072", "B", "M", "1", "1", "1").encode()
         + b"\x1c\r" + _procedimento("0301010099", "C", "F", "2", "2", "2").encode() + b"\x1d"
         + _procedimento("0301010100", "D", "I", "3", "3", "3").encode()),
        ("TB_PROCEDIMENTO_LAYOUT.txt", b"Coluna,Tamanho,Inicio,Fim,Tipo\nCO_PROCEDIMENTO,9,2,10,VARCHAR2\n"),
        ("tb_cid.txt", (_cid("A000", "I") + "\x0b" + _cid("A001", "M") + "\x1c" + _cid("B001", "F") + "\x1e"
                        + _cid("C002", "M")).encode("cp1252")),
        ("rl_procedimento_regra_cond.txt", b""),
        ("preenchimento.bin", _preenchimento(120_000)),
    ]


def _preenchimento(tamanho: int) -> bytes:
    """Bytes pseudoaleatórios fixos (não comprimem): fazem o ZIP passar do tamanho mínimo de um ZIP válido."""
    saida = bytearray()
    bloco = b"penna"
    while len(saida) < tamanho:
        bloco = hashlib.sha256(bloco).digest()
        saida += bloco
    return bytes(saida[:tamanho])


def _gerar_sigtap(pasta: Path) -> None:
    casos = {"01_basico": _zip_sigtap_basico(), "02_estranho": _zip_sigtap_estranho(), "03_pequeno_demais": [
        ("tb_cid.txt", _cid("A000", "I").encode())]}
    for nome, arquivos in casos.items():
        destino = pasta / nome
        zip_path = destino / f"TabelaUnificada_{COMP_SIGTAP}.zip"
        _zip(zip_path, arquivos)
        with mock.patch.object(store, "_dir_cache", return_value=destino), \
                mock.patch.object(store.ftp, "nome_arquivo_ftp", return_value=None):
            store.limpar_cache_memoria()
            dados = store.carregar_sigtap_competencia(COMP_SIGTAP)
            competencias = store.listar_competencias_cache()
            store.limpar_cache_memoria()
        (destino / "esperado.json").write_bytes(_json({"tabelas": dados, "competencias_em_cache": competencias}))


# ---------------------------------------------------------------- entrada

def gerar(pasta: Path, bases: Path) -> None:
    # esvazia sem apagar a própria pasta (no Windows ela pode estar aberta num terminal)
    pasta.mkdir(parents=True, exist_ok=True)
    for item in pasta.iterdir():
        shutil.rmtree(item) if item.is_dir() else item.unlink()
    _gerar_bases(pasta / "bases", bases)
    _gerar_dbf(pasta / "dbf")
    _gerar_arvore(pasta)
    _gerar_vigencia(pasta)
    _gerar_cnes(pasta, bases)
    _gerar_sigtap(pasta / "sigtap")


if __name__ == "__main__":  # pragma: no cover - uso manual
    with tempfile.TemporaryDirectory() as td:
        gerar(Path(td) / "referencia", reference.bundled_tables_dir())
        print(sorted(p.name for p in (Path(td) / "referencia").rglob("*")))
