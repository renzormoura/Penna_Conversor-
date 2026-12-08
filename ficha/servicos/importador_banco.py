"""Importa a aba "BANCO DE DADOS" do Excel da Secretaria (o cadastro antigo de pacientes) para o banco.

Diferente do Excel de histórico do Conversor (``importador.py``), aqui o nascimento vem em três colunas (DIA, MÊS, ANO),
``LOGRADOURO`` é o tipo de via (081 = rua) e ``ENDEREÇO`` é o nome da rua. Linhas **sem CPF entram** (por decisão do
responsável): a pessoa é reconhecida pelo CPF, depois pelo CNS e, por fim, por nome + mãe + nascimento (iguais), então a importação
pode ser repetida sem duplicar ninguém. Há uma **prévia** que só conta, sem gravar. O relatório traz só números.
"""
from __future__ import annotations

import sqlite3
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional, Tuple

from ..dados import transacao
from . import auditoria, pacientes
from .normalizacao import (
    cep_valido, cns_valido, cpf_valido, normalizar_cep, normalizar_cns, normalizar_cpf, normalizar_data, normalizar_nome,
    sem_acento, so_digitos,
)

Progresso = Callable[[str, str], None]
ABA = "BANCO DE DADOS"
ABA_MUNICIPIOS = "CEP IBGE CIDADE"
LOTE = 500

# campo do banco -> cabeçalhos aceitos (já sem acento e em maiúsculas)
COLUNAS: Dict[str, Tuple[str, ...]] = {
    "cns": ("CNS",), "nome": ("NOME DO PACIENTE", "NOME"), "mae": ("NOME DA MAE", "MAE"), "dia": ("DIA",), "mes": ("MES",),
    "ano": ("ANO",), "sexo": ("SEXO",), "raca": ("COR", "RACA", "RACA/COR"), "prontuario": ("PRONTUARIO",), "cpf": ("CPF",),
    "cod_logradouro": ("LOGRADOURO",), "logradouro": ("ENDERECO", "RUA"), "numero": ("NUMERO",), "bairro": ("BAIRRO",),
    "municipio_nome": ("CIDADE", "MUNICIPIO"), "cep": ("CEP",), "telefone": ("TELEFONE", "FONE"),
}
OBRIGATORIAS = ("nome", "cns", "dia", "mes", "ano")
CAMPOS_FICHA = tuple(c for c in pacientes.CAMPOS)


@dataclass
class Relatorio:
    """Só números: o que entraria ou entrou e a qualidade dos dados."""

    banco: bool = True
    previa: bool = False
    linhas: int = 0
    pacientes_novos: int = 0
    pacientes_atualizados: int = 0
    repetidos_unidos: int = 0
    com_cpf: int = 0
    sem_cpf: int = 0
    sem_cpf_nem_cns: int = 0
    cpf_invalido: int = 0
    cns_invalido_removido: int = 0
    data_invalida: int = 0
    cep_invalido_removido: int = 0
    sem_mae: int = 0
    sem_municipio_ibge: int = 0
    linhas_atencao: List[int] = field(default_factory=list)   # linhas do Excel sem CPF e sem CNS (cabeçalho = linha 1)

    def como_dict(self) -> Dict[str, Any]:
        return {**self.__dict__, "linhas_atencao": self.linhas_atencao[:200], "total_atencao": len(self.linhas_atencao)}


def _chave_coluna(titulo: Any) -> str:
    return " ".join(sem_acento("" if titulo is None else str(titulo)).upper().split())


def _texto(valor: Any) -> str:
    """Célula como texto limpo (tira tabulação e quebra de linha que vêm de colagens)."""
    if valor is None:
        return ""
    if isinstance(valor, float) and valor.is_integer():
        valor = int(valor)
    return " ".join(str(valor).split())


def _abrir_aba(caminho: Path, nome: str, somente_leitura: bool = True):
    import openpyxl

    wb = openpyxl.load_workbook(caminho, read_only=somente_leitura, data_only=True)
    achada = next((ws for ws in wb.worksheets if _chave_coluna(ws.title) == _chave_coluna(nome)), None)
    return wb, achada


def eh_banco_de_dados(caminho: Path) -> bool:
    """Tem a aba "BANCO DE DADOS" com as colunas esperadas?"""
    try:
        wb, ws = _abrir_aba(Path(caminho), ABA)
        try:
            if ws is None:
                return False
            cab = next(ws.iter_rows(min_row=1, max_row=1, values_only=True), ())
            titulos = {_chave_coluna(c) for c in cab}
            return all(any(n in titulos for n in COLUNAS[c]) for c in OBRIGATORIAS)
        finally:
            wb.close()
    except Exception:       # noqa: BLE001 - arquivo ilegível ou que não é Excel: segue o fluxo normal e deixa o erro aparecer lá
        return False


def _ler_linhas(caminho: Path) -> List[Tuple[int, Dict[str, str]]]:
    wb, ws = _abrir_aba(caminho, ABA)
    try:
        cab = [_chave_coluna(c) for c in next(ws.iter_rows(min_row=1, max_row=1, values_only=True))]
        indice = {campo: next((cab.index(n) for n in nomes if n in cab), -1) for campo, nomes in COLUNAS.items()}
        saida = []
        for numero, linha in enumerate(ws.iter_rows(min_row=2, values_only=True), start=2):
            if all(_texto(c) == "" for c in linha):
                continue
            saida.append((numero, {c: (_texto(linha[i]) if 0 <= i < len(linha) else "") for c, i in indice.items()}))
        return saida
    finally:
        wb.close()


def _tabela_municipios(caminho: Path) -> Dict[str, str]:
    """Nome do município -> código IBGE de 6 dígitos, da aba de referência da própria planilha (vazio se não houver)."""
    try:
        wb, ws = _abrir_aba(caminho, ABA_MUNICIPIOS)
    except Exception:       # noqa: BLE001 - sem a aba de municipios, segue sem o mapa
        return {}
    try:
        if ws is None:
            return {}
        linhas = list(ws.iter_rows(values_only=True))
        if not linhas:
            return {}
        cab = [_chave_coluna(c) for c in linhas[0]]
        if "MUNICIPIO" not in cab:
            return {}
        i_nome = cab.index("MUNICIPIO")
        i_cod = next((i for i, c in enumerate(cab) if c.startswith("COD") and i > i_nome), -1)
        if i_cod < 0:
            return {}
        achados: Dict[str, List[str]] = {}
        for linha in linhas[1:]:
            nome = normalizar_nome(linha[i_nome] if i_nome < len(linha) else "")
            cod = so_digitos(linha[i_cod] if i_cod < len(linha) else "")
            if nome and len(cod) >= 6:
                achados.setdefault(nome, []).append(cod[:6])
        # nome repetido em vários estados: vale o do Rio de Janeiro (33), a região da Secretaria
        return {n: next((c for c in cods if c.startswith("33")), cods[0]) for n, cods in achados.items()}
    finally:
        wb.close()


def _nome_municipio(texto: str) -> str:
    nome = texto.upper()
    for sufixo in (" - RJ", "-RJ", " / RJ", "/RJ"):
        if nome.endswith(sufixo):
            nome = nome[: -len(sufixo)]
    return " ".join(nome.split())


def _numero(texto: str) -> str:
    if texto.isdigit():
        return texto.lstrip("0") or "S/N"
    return texto


def _telefone(texto: str) -> str:
    return so_digitos(texto.replace("\\", "/").split("/")[0])


def _converter(bruto: Dict[str, str], relatorio: Relatorio, municipios: Dict[str, str]) -> Dict[str, str]:
    """Uma linha da aba no formato do cadastro, contando o que foi limpo."""
    d: Dict[str, str] = {c: "" for c in CAMPOS_FICHA}
    cpf = normalizar_cpf(bruto["cpf"])
    if cpf and not cpf_valido(cpf):
        relatorio.cpf_invalido += 1
        cpf = ""
    cns = normalizar_cns(bruto["cns"])
    if cns and not cns_valido(cns):
        relatorio.cns_invalido_removido += 1
        cns = ""
    digitos = lambda v: so_digitos(v)  # noqa: E731
    nascimento = ""
    if bruto["dia"] or bruto["mes"] or bruto["ano"]:
        ano = digitos(bruto["ano"])
        nascimento = normalizar_data(f"{ano}{digitos(bruto['mes']).zfill(2)}{digitos(bruto['dia']).zfill(2)}") if len(ano) == 4 else ""
        if not nascimento:
            relatorio.data_invalida += 1
    cep = normalizar_cep(bruto["cep"])
    if cep and not cep_valido(cep):
        relatorio.cep_invalido_removido += 1
        cep = ""
    sexo = bruto["sexo"].upper()[:1]
    raca = digitos(bruto["raca"]).zfill(2) if digitos(bruto["raca"]) else ""
    municipio = _nome_municipio(bruto["municipio_nome"])
    d.update({
        "cpf": cpf, "cns": cns, "nome": bruto["nome"].upper() or "SEM NOME", "mae": bruto["mae"].upper(), "nascimento": nascimento,
        "sexo": sexo if sexo in ("M", "F") else "", "raca": raca, "prontuario": bruto["prontuario"],
        "cod_logradouro": digitos(bruto["cod_logradouro"]).zfill(3) if digitos(bruto["cod_logradouro"]) else "",
        "logradouro": bruto["logradouro"].upper(), "numero": _numero(bruto["numero"]), "bairro": bruto["bairro"].upper(),
        "municipio_nome": municipio, "cep": cep, "telefone": _telefone(bruto["telefone"]),
        "municipio_ibge": municipios.get(normalizar_nome(municipio), ""),
    })
    if not d["mae"]:
        relatorio.sem_mae += 1
    return d


def _chave(d: Dict[str, str], numero: int) -> Tuple:
    if d["cpf"]:
        return ("cpf", d["cpf"])
    if d["cns"]:
        return ("cns", d["cns"])
    return ("nome", normalizar_nome(d["nome"]), normalizar_nome(d["mae"]), d["nascimento"])


def _juntar(antigo: Dict[str, str], novo: Dict[str, str]) -> Dict[str, str]:
    """A linha mais abaixo vale, mas não apaga o que a de cima tinha preenchido."""
    return {c: (novo[c] or antigo[c]) for c in novo}


def _existente(con: sqlite3.Connection, d: Dict[str, str]) -> Optional[Dict[str, Any]]:
    if d["cpf"]:
        achado = pacientes.por_cpf(con, d["cpf"])
        if achado:
            return achado
        if d["cns"]:       # a pessoa pode já estar cadastrada só com o CNS
            linha = con.execute("SELECT * FROM paciente WHERE cns = ? AND cpf IS NULL ORDER BY id LIMIT 1", (d["cns"],)).fetchone()
            return pacientes.obter(con, linha["id"]) if linha else None
        return None
    if d["cns"]:
        return pacientes.por_cns(con, d["cns"])
    linha = con.execute(
        "SELECT id FROM paciente WHERE nome_norm = ? AND mae_norm = ? AND nascimento = ? AND cpf IS NULL ORDER BY id LIMIT 1",
        (normalizar_nome(d["nome"]), normalizar_nome(d["mae"]), d["nascimento"])).fetchone()
    return pacientes.obter(con, linha["id"]) if linha else None


def importar(
    con: sqlite3.Connection, caminho: Path, usuario: str = "importacao", progresso: Optional[Progresso] = None,
    so_previa: bool = False,
) -> Relatorio:
    """Lê a aba e grava os pacientes (ou só conta, com ``so_previa``). Pode ser repetido: quem já existe é só atualizado."""
    progresso = progresso or (lambda titulo, detalhe="": None)
    caminho = Path(caminho)
    progresso("Lendo o Excel…", caminho.name)
    relatorio = Relatorio(previa=so_previa)
    municipios = _tabela_municipios(caminho)
    escolhidos: Dict[Tuple, Dict[str, str]] = {}
    cns_de_quem_tem_cpf: Dict[str, Tuple] = {}
    linhas = _ler_linhas(caminho)
    relatorio.linhas = len(linhas)
    convertidas = [(numero, _converter(bruto, relatorio, municipios)) for numero, bruto in linhas]
    for _, d in convertidas:                       # o mesmo CNS com e sem CPF em linhas diferentes é a mesma pessoa
        if d["cpf"] and d["cns"]:
            cns_de_quem_tem_cpf.setdefault(d["cns"], ("cpf", d["cpf"]))
    for numero, d in convertidas:
        chave = _chave(d, numero)
        if chave[0] == "cns" and chave[1] in cns_de_quem_tem_cpf:
            chave = cns_de_quem_tem_cpf[chave[1]]
        if not d["cpf"] and not d["cns"]:
            relatorio.sem_cpf_nem_cns += 1
            relatorio.linhas_atencao.append(numero)
        if chave in escolhidos:
            relatorio.repetidos_unidos += 1
            escolhidos[chave] = _juntar(escolhidos[chave], d)
        else:
            escolhidos[chave] = d
    itens = list(escolhidos.values())
    for d in itens:
        relatorio.com_cpf += 1 if d["cpf"] else 0
        relatorio.sem_cpf += 0 if d["cpf"] else 1
        relatorio.sem_municipio_ibge += 0 if d["municipio_ibge"] else 1
    total = len(itens)
    for inicio in range(0, total, LOTE):
        progresso("Conferindo os pacientes…" if so_previa else "Gravando os pacientes…", f"{min(inicio + LOTE, total)}/{total}")
        with transacao(con):
            for d in itens[inicio:inicio + LOTE]:
                existente = _existente(con, d)
                if so_previa:
                    relatorio.pacientes_atualizados += 1 if existente else 0
                    relatorio.pacientes_novos += 0 if existente else 1
                    continue
                if existente:
                    d = {c: (d[c] or (existente.get(c) or "")) for c in d}     # não apaga o que já está no cadastro
                _, criado = pacientes.salvar(con, d, usuario, origem="importacao", validar_antes=False, auditar=False,
                                             paciente_id=existente["id"] if existente else None)
                if criado:
                    relatorio.pacientes_novos += 1
                else:
                    relatorio.pacientes_atualizados += 1
    if not so_previa:
        with transacao(con):
            auditoria.registrar(con, usuario, "importacao", caminho.name, "importar_banco", depois=relatorio.como_dict())
    return relatorio
