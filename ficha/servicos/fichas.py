"""A ficha: guardar, editar, conferir e mudar de estado (D-30 a D-36).

Estados: ``rascunho`` -> ``pronta`` -> ``enviada`` -> ``em_conferencia`` -> ``fechada`` (e ``descartada``).
Só rascunho e pronta se editam; depois de enviada, só o analista reabre (D-32). A ficha guarda uma **cópia** dos dados
do paciente no instante em que ficou pronta, para o TXT de um mês fechado poder ser regerado igual.
"""
from __future__ import annotations

import calendar
import json
import sqlite3
from typing import Any, Dict, List, Optional

from penna.layout.constants import MAX_PROCEDIMENTOS_SECUNDARIOS
from penna.numeracao import tipo_do_procedimento

from ..dados import transacao
from . import auditoria, configuracao, estoque, pacientes, profissionais, programas, validacao
from .normalizacao import normalizar_data, so_digitos
from .usuarios import Usuario

ESTADOS = ("rascunho", "pronta", "enviada", "em_conferencia", "fechada", "descartada")
EDITAVEIS = ("rascunho", "pronta")
ROTULOS = {
    "rascunho": "Rascunho", "pronta": "Pronta", "enviada": "Enviada", "em_conferencia": "Em conferência",
    "fechada": "Fechada", "descartada": "Descartada",
}
NUMERO_PROVISORIO = "0000000000001"   # só para conferir a ficha antes de reservar o número de verdade


class ErroFicha(Exception):
    """A ficha não pôde ser salva ou mudada (``problemas`` traz as mensagens para a tela)."""

    def __init__(self, problemas: List[str] | str) -> None:
        self.problemas = [problemas] if isinstance(problemas, str) else list(problemas)
        super().__init__("; ".join(self.problemas))


class SemPermissao(ErroFicha):
    pass


# ---- montagem da linha do Conversor -----------------------------------------------------------------------------

def datas_de_validade(competencia: str, meses: int) -> tuple:
    """(início, fim) em ``AAAAMMDD``: do dia 1 da competência ao último dia da ``meses``-ésima competência."""
    ano, mes = int(competencia[:4]), int(competencia[4:6])
    total = ano * 12 + (mes - 1) + max(1, meses) - 1
    ano_fim, mes_fim = total // 12, total % 12 + 1
    return f"{competencia}01", f"{ano_fim:04d}{mes_fim:02d}{calendar.monthrange(ano_fim, mes_fim)[1]:02d}"


def _sem_vazios(linha: Dict[str, str]) -> Dict[str, str]:
    """Só o que tem valor: o que fica de fora segue os padrões do ``penna_config.json``, como no Conversor."""
    return {chave: valor for chave, valor in linha.items() if valor != ""}


def montar_linha(
    paciente: Dict[str, Any], entrada: Dict[str, Any], profissional: Optional[Dict[str, Any]],
    cfg: Dict[str, str], competencia: str, numero: str,
) -> Dict[str, str]:
    """A ficha como uma linha da planilha do Conversor (as mesmas colunas, para o TXT sair idêntico)."""
    cbo = profissional["cbo"] if profissional else ""
    data = entrada.get("data") or ""
    inicio, fim = datas_de_validade(competencia, int(cfg.get("validade_meses") or 3))
    linha: Dict[str, str] = {
        "Competencia": competencia, "Numero_Apac": numero,
        "Cpf_Paciente": paciente["cpf"], "Cns_Paciente": "" if paciente["cpf"] else paciente["cns"], "Nome_Paciente": paciente["nome"],
        "Nome_Da_Mae": paciente["mae"], "Data_Nascimento": paciente["nascimento"], "Sexo": paciente["sexo"],
        "Raca": paciente["raca"], "Etnia": paciente["etnia"], "Nacionalidade": paciente["nacionalidade"],
        "Situacao_De_Rua": paciente["situacao_rua"], "Cep": paciente["cep"], "Logradouro": paciente["cod_logradouro"],
        "Rua": paciente["logradouro"], "Numero_Endereco": paciente["numero"], "Complemento": paciente["complemento"],
        "Bairro": paciente["bairro"], "Telefone": paciente["telefone"], "Email": paciente["email"],
        "Codigo_Municipio": paciente["municipio_ibge"], "Nome_Municipio": paciente["municipio_nome"],
        "No_Prontuario": paciente["prontuario"], "Nome_Do_Responsavel": paciente["responsavel"],
        "Cod_Procedimento": so_digitos(entrada.get("procedimento")), "Cbo": cbo, "Quantidade": str(entrada.get("quantidade") or 1),
        "Cid_Princ": (entrada.get("cid") or "").strip().upper(),
        "Inicio_Validade": inicio, "Fim_Validade": fim, "Data_Solicitacao": data, "Data_Autorizacao": data,
        "Autorizador_Nome": cfg.get("autorizador_nome", ""), "Autorizador_Cns": cfg.get("autorizador_cns", ""),
        "Autorizador_Cpf": cfg.get("autorizador_cpf", ""), "Tipo_Apac": cfg.get("tipo_apac", ""),
    }
    if profissional:
        linha.update({
            "Nome_Profissional": profissional["nome"], "Cns_Executante": profissional["cns"],
            "Medico_Cns": profissional["cns"], "Medico_Cpf": profissional["cpf"], "Medico_Nome": profissional["nome"],
            "Cnes_Executante": profissional["cnes"], "Equipe": profissional["equipe"], "Equipe_Area": profissional["area"],
        })
    if entrada.get("serie") == "9" and entrada.get("fonte_orcamentaria"):
        linha["Fonte_Orcamentaria"] = entrada["fonte_orcamentaria"]
    marcados = [s for s in entrada.get("secundarios", []) if s.get("marcado", True) and so_digitos(s.get("codigo"))]
    for indice, sec in enumerate(marcados, start=1):
        linha[f"Sec{indice}_Cod_Procedimento"] = so_digitos(sec["codigo"])
        linha[f"Sec{indice}_Cbo"] = so_digitos(sec.get("cbo")) or cbo
        linha[f"Sec{indice}_Quantidade"] = str(sec.get("quantidade") or 1)
    return _sem_vazios(linha)


# ---- permissões -----------------------------------------------------------------------------------------------

def _setor_da_ficha(usuario: Usuario, entrada: Dict[str, Any]) -> str:
    if usuario.perfil == "digitador":
        return usuario.setor
    setor = (entrada.get("setor") or usuario.setor or "").strip().upper()
    if not setor:
        raise ErroFicha("Escolha o setor da ficha.")
    return setor


def _exigir_acesso(usuario: Usuario, setor: str) -> None:
    if not usuario.ve_todos_os_setores and usuario.setor != setor:
        raise SemPermissao("Você só pode mexer nas fichas do seu setor.")


# ---- leitura ----------------------------------------------------------------------------------------------------

def _para_dict(linha: sqlite3.Row, completo: bool = False) -> Dict[str, Any]:
    dados = json.loads(linha["dados"] or "{}")
    saida = {
        "id": linha["id"], "paciente_id": linha["paciente_id"], "setor": linha["setor"], "estado": linha["estado"],
        "estado_rotulo": ROTULOS.get(linha["estado"], linha["estado"]), "numero_apac": linha["numero_apac"],
        "competencia": linha["competencia"], "criado_em": linha["criado_em"], "criado_por": linha["criado_por"],
        "atualizado_em": linha["atualizado_em"], "atualizado_por": linha["atualizado_por"],
        "paciente_nome": dados.get("linha", {}).get("Nome_Paciente", ""),
        "procedimento": dados.get("entrada", {}).get("procedimento", ""),
        "data": dados.get("entrada", {}).get("data", ""), "segundos": linha["segundos_digitacao"],
    }
    if completo:
        saida["entrada"] = dados.get("entrada", {})
        saida["linha"] = dados.get("linha", {})
    return saida


def obter(con: sqlite3.Connection, usuario: Usuario, ficha_id: int) -> Dict[str, Any]:
    linha = con.execute("SELECT * FROM ficha WHERE id = ?", (ficha_id,)).fetchone()
    if linha is None:
        raise ErroFicha("Ficha não encontrada.")
    _exigir_acesso(usuario, linha["setor"])
    return _para_dict(linha, completo=True)


def listar(
    con: sqlite3.Connection, usuario: Usuario, estado: str = "", competencia: str = "", setor: str = "", busca: str = "",
    limite: int = 500,
) -> List[Dict[str, Any]]:
    """Fichas visíveis ao usuário (o digitador vê só o próprio setor), as mais novas primeiro."""
    condicoes, parametros = ["estado != 'descartada'"] if estado != "descartada" else [], []
    if not usuario.ve_todos_os_setores:
        condicoes.append("setor = ?")
        parametros.append(usuario.setor)
    elif setor:
        condicoes.append("setor = ?")
        parametros.append(setor.strip().upper())
    if estado:
        condicoes.append("estado = ?")
        parametros.append(estado)
    if competencia:
        condicoes.append("competencia = ?")
        parametros.append(competencia)
    if busca.strip():
        condicoes.append("(dados LIKE ? OR numero_apac LIKE ?)")
        parametros.extend([f"%{busca.strip()}%", f"%{so_digitos(busca) or busca.strip()}%"])
    onde = ("WHERE " + " AND ".join(condicoes)) if condicoes else ""
    linhas = con.execute(f"SELECT * FROM ficha {onde} ORDER BY id DESC LIMIT ?", (*parametros, limite)).fetchall()
    return [_para_dict(linha) for linha in linhas]


def procedimentos_recentes(con: sqlite3.Connection, usuario: Usuario, limite: int = 5) -> List[str]:
    """Os procedimentos que o setor mais usa (vão no topo da lista, para quem digita escolher com uma tecla)."""
    filtro, parametros = ("", ()) if usuario.ve_todos_os_setores else ("AND setor = ?", (usuario.setor,))
    linhas = con.execute(
        "SELECT codigo, COUNT(*) AS n, MAX(atualizado_em) AS ultimo FROM ("
        f"SELECT json_extract(dados, '$.entrada.procedimento') AS codigo, atualizado_em FROM ficha WHERE estado != 'descartada' {filtro}) AS f "
        "GROUP BY codigo HAVING codigo IS NOT NULL AND codigo != '' ORDER BY n DESC, ultimo DESC LIMIT ?",
        (*parametros, limite)).fetchall()
    return [linha["codigo"] for linha in linhas]


def contagem_por_estado(con: sqlite3.Connection, usuario: Usuario, competencia: str = "") -> Dict[str, int]:
    condicoes, parametros = ["estado != 'descartada'"], []
    if not usuario.ve_todos_os_setores:
        condicoes.append("setor = ?")
        parametros.append(usuario.setor)
    if competencia:
        condicoes.append("competencia = ?")
        parametros.append(competencia)
    contagens = {estado: 0 for estado in ESTADOS if estado != "descartada"}
    for linha in con.execute(f"SELECT estado, COUNT(*) n FROM ficha WHERE {' AND '.join(condicoes)} GROUP BY estado", parametros):
        contagens[linha["estado"]] = linha["n"]
    return contagens


# ---- gravação ---------------------------------------------------------------------------------------------------

def _entrada_valida(entrada: Dict[str, Any]) -> Dict[str, Any]:
    """Confere o que a pessoa preencheu (antes das regras da APAC) e normaliza."""
    problemas: List[str] = []
    saida = dict(entrada)
    saida["procedimento"] = so_digitos(entrada.get("procedimento"))
    if len(saida["procedimento"]) != 10:
        problemas.append("Escolha o procedimento (código de 10 dígitos).")
    saida["data"] = normalizar_data(entrada.get("data"))
    if not saida["data"]:
        problemas.append("Informe a data do atendimento.")
    secundarios = [
        {"codigo": so_digitos(s.get("codigo")), "quantidade": int(s.get("quantidade") or 1), "marcado": bool(s.get("marcado", True)),
         "cbo": so_digitos(s.get("cbo"))}
        for s in entrada.get("secundarios", []) or []
    ]
    if sum(1 for s in secundarios if s["marcado"]) > MAX_PROCEDIMENTOS_SECUNDARIOS:
        problemas.append(f"Uma APAC aceita no máximo {MAX_PROCEDIMENTOS_SECUNDARIOS} procedimentos secundários.")
    saida["secundarios"] = secundarios
    saida["quantidade"] = int(entrada.get("quantidade") or 1)
    saida["cid"] = (entrada.get("cid") or "").strip().upper()
    saida["serie"] = so_digitos(entrada.get("serie"))[:1]
    saida["fonte_orcamentaria"] = so_digitos(entrada.get("fonte_orcamentaria")).zfill(2) if so_digitos(entrada.get("fonte_orcamentaria")) else ""
    if not entrada.get("profissional_id"):
        problemas.append("Escolha o profissional.")
    if problemas:
        raise ErroFicha(problemas)
    return saida


def _tipo_e_problemas(paciente: Dict[str, Any], dados: Dict[str, Any]) -> tuple:
    """``(tipo do número, problemas)``: o tipo vem do procedimento, ou da série escolhida quando o SIGTAP não decide."""
    opcoes = programas.opcoes(dados["procedimento"])
    serie = dados.get("serie") or ""
    if not opcoes:
        return tipo_do_procedimento(dados["procedimento"]), []
    if serie and serie not in {o["serie"] for o in opcoes}:
        raise ErroFicha("O programa de pagamento escolhido não vale para este procedimento.")
    if not serie:
        return None, ["Escolha o programa de pagamento (a série do número da APAC)."]
    return programas.TIPO_DA_SERIE[serie], programas.problemas_da_serie(serie, dados.get("fonte_orcamentaria", ""), paciente)


def salvar(
    con: sqlite3.Connection, usuario: Usuario, entrada: Dict[str, Any], ficha_id: Optional[int] = None, pronta: bool = True,
) -> Dict[str, Any]:
    """Cria ou atualiza a ficha. Com ``pronta=True`` confere com as regras do Conversor e, se não houver erro, reserva o número.

    Devolve ``{"ficha": {...}, "ocorrencias": [...], "contagem": {"erros": n, "avisos": n}}``. Se houver erro bloqueante, a
    ficha fica **rascunho** (nada se perde) e o número não é reservado.
    """
    anterior = con.execute("SELECT * FROM ficha WHERE id = ?", (ficha_id,)).fetchone() if ficha_id else None
    if ficha_id and anterior is None:
        raise ErroFicha("Ficha não encontrada.")
    if anterior is not None:
        _exigir_acesso(usuario, anterior["setor"])
        if anterior["estado"] not in EDITAVEIS:
            raise ErroFicha("Esta ficha já foi enviada. Só o analista pode reabri-la para editar.")
    setor = anterior["setor"] if anterior is not None else _setor_da_ficha(usuario, entrada)
    _exigir_acesso(usuario, setor)

    dados_entrada = _entrada_valida(entrada)
    paciente = pacientes.obter(con, int(entrada.get("paciente_id") or 0))
    if paciente is None:
        raise ErroFicha("Escolha o paciente.")
    problemas_paciente = pacientes.validar(paciente)
    if problemas_paciente:
        raise ErroFicha([f"Paciente: {p}" for p in problemas_paciente])
    profissional = profissionais.obter(con, int(dados_entrada["profissional_id"]))
    if profissional is None:
        raise ErroFicha("Profissional não encontrado.")
    cfg = configuracao.todas(con)
    competencia = (entrada.get("competencia") or (anterior["competencia"] if anterior is not None else "")
                   or configuracao.competencia_de_trabalho(con))

    numero = anterior["numero_apac"] if anterior is not None else ""
    ocorrencias = []
    estado = "rascunho"
    aviso_numeracao = ""
    if pronta:
        provisoria = montar_linha(paciente, dados_entrada, profissional, cfg, competencia, numero or NUMERO_PROVISORIO)
        ocorrencias = list(validacao.validar([provisoria], competencia))
        if not any(o.bloqueia for o in ocorrencias):
            estado = "pronta"
    tipo_numero, problemas_numeracao = _tipo_e_problemas(paciente, dados_entrada)
    if estado == "pronta" and problemas_numeracao:
        estado, aviso_numeracao = "rascunho", " ".join(problemas_numeracao)
    trocar_numero = estado == "pronta" and bool(numero) and not estoque.confere(con, numero, competencia, tipo_numero)
    agora = auditoria.agora()
    segundos = int(entrada.get("segundos") or 0)
    with transacao(con):
        if anterior is None:
            cursor = con.execute(
                "INSERT INTO ficha (paciente_id, setor, estado, competencia, dados, criado_em, criado_por, atualizado_em, atualizado_por, "
                "segundos_digitacao) VALUES (?, ?, 'rascunho', ?, '{}', ?, ?, ?, ?, ?)",
                (paciente["id"], setor, competencia, agora, usuario.login, agora, usuario.login, segundos))
            novo_id = cursor.lastrowid
            acao = "criar"
        else:
            novo_id, acao = anterior["id"], "alterar"
        if trocar_numero:               # o mês ou o programa de pagamento mudou depois de a ficha receber o número
            estoque.liberar(con, numero, usuario.login)
            numero = ""
        if estado == "pronta" and not numero:
            try:
                numero = estoque.reservar(con, novo_id, setor, competencia, tipo_numero, usuario.login)
            except estoque.SemNumero as erro:
                estado, aviso_numeracao = "rascunho", str(erro)
        linha = montar_linha(paciente, dados_entrada, profissional, cfg, competencia, numero or NUMERO_PROVISORIO)
        if not numero:
            linha.pop("Numero_Apac", None)
        dados = json.dumps({"entrada": dados_entrada, "linha": linha}, ensure_ascii=False, sort_keys=True)
        con.execute(
            "UPDATE ficha SET paciente_id = ?, estado = ?, numero_apac = ?, competencia = ?, dados = ?, atualizado_em = ?, "
            "atualizado_por = ?, segundos_digitacao = segundos_digitacao + ? WHERE id = ?",
            (paciente["id"], estado, numero, competencia, dados, agora, usuario.login, segundos if anterior is not None else 0, novo_id))
        auditoria.registrar(con, usuario.login, "ficha", novo_id, acao, depois={"estado": estado, "numero": numero, "setor": setor})
    ficha = _para_dict(con.execute("SELECT * FROM ficha WHERE id = ?", (novo_id,)).fetchone(), completo=True)
    return {"ficha": ficha, "ocorrencias": validacao.como_dicts(ocorrencias), "contagem": validacao.contagem(ocorrencias),
            "aviso_numeracao": aviso_numeracao}


def conferir_entrada(con: sqlite3.Connection, usuario: Usuario, entrada: Dict[str, Any], ficha_id: Optional[int] = None) -> Dict[str, Any]:
    """Confere o que está sendo digitado com as regras do Conversor, **sem gravar nada** (os erros aparecem ao vivo)."""
    try:
        dados_entrada = _entrada_valida(entrada)
    except ErroFicha as erro:
        return {"incompleta": True, "faltam": erro.problemas, "ocorrencias": [], "contagem": {"erros": 0, "avisos": 0}}
    paciente = pacientes.obter(con, int(entrada.get("paciente_id") or 0))
    profissional = profissionais.obter(con, int(dados_entrada["profissional_id"]))
    if paciente is None or profissional is None:
        return {"incompleta": True, "faltam": ["Escolha o paciente e o profissional."], "ocorrencias": [], "contagem": {"erros": 0, "avisos": 0}}
    problemas = pacientes.validar(paciente)
    if problemas:
        return {"incompleta": True, "faltam": [f"Paciente: {p}" for p in problemas], "ocorrencias": [], "contagem": {"erros": 0, "avisos": 0}}
    anterior = con.execute("SELECT numero_apac, competencia FROM ficha WHERE id = ?", (ficha_id,)).fetchone() if ficha_id else None
    competencia = entrada.get("competencia") or (anterior["competencia"] if anterior else "") or configuracao.competencia_de_trabalho(con)
    numero = (anterior["numero_apac"] if anterior else "") or NUMERO_PROVISORIO
    linha = montar_linha(paciente, dados_entrada, profissional, configuracao.todas(con), competencia, numero)
    ocorrencias = validacao.validar([linha], competencia)
    try:
        _, avisos_numeracao = _tipo_e_problemas(paciente, dados_entrada)
    except ErroFicha as erro:
        avisos_numeracao = list(erro.problemas)
    return {"incompleta": False, "faltam": [], "ocorrencias": validacao.como_dicts(ocorrencias), "contagem": validacao.contagem(ocorrencias),
            "avisos_numeracao": avisos_numeracao}


def descartar(con: sqlite3.Connection, usuario: Usuario, ficha_id: int) -> None:
    """Descarta rascunho ou ficha pronta; o número reservado volta para o estoque (D-42)."""
    linha = con.execute("SELECT * FROM ficha WHERE id = ?", (ficha_id,)).fetchone()
    if linha is None:
        raise ErroFicha("Ficha não encontrada.")
    _exigir_acesso(usuario, linha["setor"])
    if linha["estado"] not in EDITAVEIS:
        raise ErroFicha("Só rascunho e ficha pronta podem ser descartados.")
    with transacao(con):
        if linha["numero_apac"]:
            estoque.liberar(con, linha["numero_apac"], usuario.login)
        con.execute("UPDATE ficha SET estado = 'descartada', numero_apac = '', atualizado_em = ?, atualizado_por = ? WHERE id = ?",
                    (auditoria.agora(), usuario.login, ficha_id))
        auditoria.registrar(con, usuario.login, "ficha", ficha_id, "descartar", antes={"numero": linha["numero_apac"]})


def reabrir(con: sqlite3.Connection, usuario: Usuario, ficha_id: int) -> None:
    """O analista devolve uma ficha enviada para edição (D-32). O número continua dela e travado."""
    if not usuario.reabre_fichas:
        raise SemPermissao("Só o analista pode reabrir uma ficha enviada.")
    linha = con.execute("SELECT * FROM ficha WHERE id = ?", (ficha_id,)).fetchone()
    if linha is None:
        raise ErroFicha("Ficha não encontrada.")
    if linha["estado"] in EDITAVEIS or linha["estado"] == "descartada":
        raise ErroFicha("Esta ficha não está enviada.")
    with transacao(con):
        con.execute("UPDATE ficha SET estado = 'pronta', lote_id = NULL, atualizado_em = ?, atualizado_por = ? WHERE id = ?",
                    (auditoria.agora(), usuario.login, ficha_id))
        auditoria.registrar(con, usuario.login, "ficha", ficha_id, "reabrir", antes={"estado": linha["estado"]}, depois={"estado": "pronta"})


def mudar_estado(con: sqlite3.Connection, usuario: Usuario, ficha_id: int, novo: str) -> None:
    """Passos do analista depois do envio: ``enviada`` -> ``em_conferencia`` -> ``fechada``."""
    permitido = {("enviada", "em_conferencia"), ("em_conferencia", "fechada")}
    if not usuario.reabre_fichas:
        raise SemPermissao("Só o analista conduz a conferência.")
    linha = con.execute("SELECT estado FROM ficha WHERE id = ?", (ficha_id,)).fetchone()
    if linha is None:
        raise ErroFicha("Ficha não encontrada.")
    if (linha["estado"], novo) not in permitido:
        raise ErroFicha(f"Não dá para ir de “{ROTULOS.get(linha['estado'])}” para “{ROTULOS.get(novo, novo)}”.")
    with transacao(con):
        con.execute("UPDATE ficha SET estado = ?, atualizado_em = ?, atualizado_por = ? WHERE id = ?",
                    (novo, auditoria.agora(), usuario.login, ficha_id))
        auditoria.registrar(con, usuario.login, "ficha", ficha_id, "estado", antes=linha["estado"], depois=novo)
