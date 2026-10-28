"""Regras do paciente e do endereço: nascimento, CEP, raça e logradouro."""
from __future__ import annotations

from penna.core import cns_valido, cpf_valido, digits, text

from .. import catalog
from ..context import ContextoValidacao
from ..linha import LinhaApac
from ..model import ERR, ROTULO_CORPO, Emissor
from ..regra import Regra

# Raças válidas do campo AP_RACA (01..05 informadas, 99 = sem informação).
RACAS_VALIDAS = frozenset({"01", "02", "03", "04", "05", "99"})


def _nascimento(linha: LinhaApac, ctx: ContextoValidacao, emit: Emissor) -> None:
    """010025: data de nascimento inexistente."""
    if not linha.nascimento_valido:
        emit.emitir(ERR, "010025", "DATA DE NASCIMENTO INVALIDA", ROTULO_CORPO)


def _cep(linha: LinhaApac, ctx: ContextoValidacao, emit: Emissor) -> None:
    """010022: CEP fora da S_CEP (somente com a base presente)."""
    if ctx.base_ceps is None:
        return
    d = digits(linha.valor("Cep"))
    cep8 = d.zfill(8)[:8] if d else "00000000"
    if cep8 not in ctx.base_ceps:
        emit.emitir(ERR, "010022", f"CEP ({cep8}) NAO ENCONTRADO", ROTULO_CORPO)


def _raca(linha: LinhaApac, ctx: ContextoValidacao, emit: Emissor) -> None:
    """010027: raça/cor fora de 01..05 e 99 (vazio vale 99)."""
    d = digits(linha.valor("Raca"))
    raca = d.zfill(2)[:2] if d else "99"
    if raca not in RACAS_VALIDAS:
        emit.emitir(ERR, "010027", f"RACA ({raca}) INVALIDA", ROTULO_CORPO)


# A raça 99 deixou de ser aceita nas APAC iniciadas a partir de 04/2023 (LERNOTAS 02.44, 02.45 e 02.49).
COMPETENCIA_SEM_RACA_99 = "202304"


def _raca_sem_informacao(linha: LinhaApac, ctx: ContextoValidacao, emit: Emissor) -> None:
    """010096 (HIPOTESE): raça 99, ou vazia (o TXT sairia 99), em competência que já não aceita."""
    if linha.cmpt and linha.cmpt < COMPETENCIA_SEM_RACA_99:
        return
    d = digits(linha.valor("Raca"))
    if not d or d.zfill(2)[:2] == "99":
        emit.emitir(catalog.SEVERIDADE_HIPOTESE, "010096", "RACA (99) NAO PERMITIDA", ROTULO_CORPO)


def _informado(valor: str) -> str:
    """Dígitos do campo; zeros à esquerda e campo todo zero valem como não informado."""
    d = digits(valor)
    return d if d.strip("0") else ""


def _cpf_do_paciente(linha: LinhaApac, ctx: ContextoValidacao, emit: Emissor) -> None:
    """010093 (HIPOTESE): CPF informado com dígitos verificadores errados (só os dois últimos números aparecem)."""
    cpf = _informado(linha.valor("Cpf_Paciente"))
    if cpf and not cpf_valido(cpf):
        emit.emitir(catalog.SEVERIDADE_HIPOTESE, "010093", f"CPF (***.***.***-{cpf.zfill(11)[-2:]}) INVALIDO", ROTULO_CORPO)


def _cns_do_paciente(linha: LinhaApac, ctx: ContextoValidacao, emit: Emissor) -> None:
    """010094 (HIPOTESE): CNS informado com dígito verificador errado (só os dois últimos números aparecem)."""
    cns = _informado(linha.valor("Cns_Paciente"))
    if cns and not cns_valido(cns):
        emit.emitir(catalog.SEVERIDADE_HIPOTESE, "010094", f"CNS (*************{cns.zfill(15)[-2:]}) INVALIDO", ROTULO_CORPO)


def _cpf_e_cns_juntos(linha: LinhaApac, ctx: ContextoValidacao, emit: Emissor) -> None:
    """010095 (HIPOTESE): LERNOTAS 03.07, não pode informar CNS e CPF do paciente no mesmo atendimento."""
    if _informado(linha.valor("Cpf_Paciente")) and _informado(linha.valor("Cns_Paciente")):
        emit.emitir(catalog.SEVERIDADE_HIPOTESE, "010095", "NAO E PERMITIDO INFORMAR CNS E CPF DO PACIENTE AO MESMO TEMPO", ROTULO_CORPO)


def _logradouro(linha: LinhaApac, ctx: ContextoValidacao, emit: Emissor) -> None:
    """010032: código do logradouro não numérico ou com mais de 3 dígitos."""
    codigo = text(linha.valor("Codigo_Logradouro", "Cod_Logradouro")).strip() or text(linha.valor("Logradouro")).strip()
    if not codigo or not codigo.isdigit() or len(codigo) > 3:
        emit.emitir(ERR, "010032", f"LOGRADOURO ({codigo}) INVALIDO", ROTULO_CORPO)


NASCIMENTO = Regra("data_nascimento", _nascimento, codigos=("010025",))
CEP = Regra(
    "cep", _cep, codigos=("010022",),
    base_ausente=lambda ctx: ctx.base_ceps is None,
    desativada="CEP inexistente (S_CEP)",
)
RACA = Regra("raca", _raca, codigos=("010027",))
RACA_SEM_INFORMACAO = Regra("raca_sem_informacao", _raca_sem_informacao, codigos=("010096",))
CPF_DO_PACIENTE = Regra("cpf_do_paciente", _cpf_do_paciente, codigos=("010093",))
CNS_DO_PACIENTE = Regra("cns_do_paciente", _cns_do_paciente, codigos=("010094",))
CPF_E_CNS_JUNTOS = Regra("cpf_e_cns_juntos", _cpf_e_cns_juntos, codigos=("010095",))
LOGRADOURO = Regra("logradouro", _logradouro, codigos=("010032",))
