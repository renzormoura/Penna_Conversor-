"""Distribuição dos números da lista pelas linhas da planilha que ainda não têm ``Numero_Apac``."""
from __future__ import annotations

import hashlib
import re
from collections import defaultdict
from dataclasses import dataclass, field
from typing import Any, Dict, List, Optional

from .controle import Controle
from .lista import ListaNumeros
from .tipos import AUTOMATICOS, ROTULOS, tipo_da_numeracao, tipo_do_procedimento


def _digitos(valor: Any) -> str:
    return re.sub(r"\D", "", "" if valor is None else str(valor))


def _numero_da_linha(valor: Any) -> str:
    d = _digitos(valor)
    return "" if not d or set(d) == {"0"} else d


def chave_da_linha(linha: Any, ocorrencia: int) -> str:
    """Impressão digital da APAC (documento do paciente, procedimento, início da validade e a ordem entre iguais).

    Serve para a mesma linha receber o mesmo número se a planilha for gerada de novo. Não guarda nada legível.
    """
    partes = [_digitos(linha.get("Cpf_Paciente")), _digitos(linha.get("Cns_Paciente")), _digitos(linha.get("Cod_Procedimento"))[:9],
              _digitos(linha.get("Inicio_Validade")), str(ocorrencia)]
    return hashlib.sha256("|".join(partes).encode("utf-8")).hexdigest()[:20]


@dataclass
class Distribuicao:
    df: Any
    novos: Dict[int, str] = field(default_factory=dict)             # linha do Excel -> número que o programa colocou
    reaproveitados: List[int] = field(default_factory=list)         # linhas que já tinham recebido número antes
    digitados: List[int] = field(default_factory=list)              # linhas que já vinham com número
    sem_tipo: List[int] = field(default_factory=list)               # procedimento sem tipo definido: digitar o número
    faltaram: Dict[str, List[int]] = field(default_factory=dict)    # tipo -> linhas sem número disponível
    avisos: List[str] = field(default_factory=list)
    chaves: Dict[str, str] = field(default_factory=dict)            # número -> chave (para o controle)
    tipos_das_linhas: Dict[int, str] = field(default_factory=dict)
    sobras: List[str] = field(default_factory=list)
    usados: List[str] = field(default_factory=list)

    @property
    def completa(self) -> bool:
        return not self.sem_tipo and not self.faltaram

    @property
    def distribuidos(self) -> int:
        return len(self.novos)

    def frase(self) -> str:
        """O resumo como frase (primeira letra maiúscula, ponto final)."""
        texto = self.resumo()
        return texto[:1].upper() + texto[1:] + "."

    def resumo(self) -> str:
        partes = []
        if self.novos:
            por_tipo: Dict[str, int] = defaultdict(int)
            for linha in self.novos:
                por_tipo[self.tipos_das_linhas.get(linha, "")] += 1
            detalhe = ", ".join(f"{n} {ROTULOS.get(t, t)}" for t, n in sorted(por_tipo.items()))
            partes.append(f"{len(self.novos)} número(s) distribuído(s) ({detalhe})")
        if self.digitados:
            partes.append(f"{len(self.digitados)} já vinham com número")
        for tipo, linhas in self.faltaram.items():
            partes.append(f"faltam números de {ROTULOS.get(tipo, tipo)} para {len(linhas)} linha(s)")
        if self.sem_tipo:
            partes.append(f"{len(self.sem_tipo)} linha(s) com procedimento sem tipo definido: digite o número")
        return "; ".join(partes) or "nenhuma linha precisa de número"


def distribuir(df: Any, lista: ListaNumeros, controle: Optional[Controle] = None, competencia: str = "") -> Distribuicao:
    """Preenche ``Numero_Apac`` (numa cópia) das linhas sem número, pelo tipo do procedimento principal.

    Primeiro separa os números da lista por tipo; depois percorre as linhas na ordem da planilha. Não grava nada: o controle só
    muda quando o chamador usa :meth:`Controle.registrar` com ``Distribuicao.chaves`` (ao gerar o TXT).

    ``competencia`` (AAAAMM da planilha) serve só para avisar quando os números são de outro mês; não bloqueia nada.
    """
    controle = controle or Controle()
    copia = df.copy()
    resultado = Distribuicao(df=copia)
    if "Numero_Apac" not in copia.columns:
        copia["Numero_Apac"] = ""
    copia["Numero_Apac"] = copia["Numero_Apac"].where(copia["Numero_Apac"].notna(), "").astype(str)

    registros = [(int(pos) + 2, linha) for pos, (_, linha) in zip(copia.index, copia.iterrows())]
    digitados: Dict[int, str] = {}
    for excel, linha in registros:
        numero = _numero_da_linha(linha.get("Numero_Apac"))
        if numero:
            digitados[excel] = numero

    ocupados_antes = set(controle.usados) | lista.ja_utilizados
    ocupados = ocupados_antes | set(digitados.values())
    na_lista = set(lista.numeros)
    piscina: Dict[str, List[str]] = defaultdict(list)
    for numero in lista.numeros:
        if numero not in ocupados:
            piscina[tipo_da_numeracao(numero)].append(numero)

    repetidos = [n for n in set(digitados.values()) if list(digitados.values()).count(n) > 1]
    if repetidos:
        resultado.avisos.append(f"{len(repetidos)} número(s) digitado(s) aparecem em mais de uma linha.")
    fora = [e for e, n in digitados.items() if n not in na_lista]
    if fora and lista.numeros:
        resultado.avisos.append(f"{len(fora)} número(s) digitado(s) não estão na lista de numerações (linhas {_amostra(fora)}).")

    for arquivo in lista.arquivos:
        if (competencia and arquivo.competencia and arquivo.competencia != competencia and not arquivo.ja_utilizado
                and not arquivo.titulo.upper().startswith("AIH")):      # AIH nunca é distribuída: não precisa avisar
            resultado.avisos.append(
                f"Os números de {arquivo.titulo or arquivo.nome} são de {arquivo.competencia[4:]}/{arquivo.competencia[:4]} "
                f"e a planilha é de {competencia[4:]}/{competencia[:4]}.")

    vistos: Dict[str, int] = defaultdict(int)
    for excel, linha in registros:
        base = chave_da_linha(linha, 0)
        vistos[base] += 1
        chave = chave_da_linha(linha, vistos[base])
        if excel in digitados:
            numero = digitados[excel]
            resultado.digitados.append(excel)
            usado_por = controle.usados.get(numero, {}).get("chave")
            if usado_por and usado_por != chave:
                resultado.avisos.append(f"Linha {excel}: o número digitado já foi usado antes por outra APAC.")
            resultado.chaves.setdefault(numero, chave)
            continue
        tipo = tipo_do_procedimento(linha.get("Cod_Procedimento"))
        if tipo is None:
            resultado.sem_tipo.append(excel)
            continue
        resultado.tipos_das_linhas[excel] = tipo
        anterior = controle.numero_da_chave(chave)
        if anterior and tipo_da_numeracao(anterior) == tipo and anterior not in resultado.chaves and anterior not in digitados.values():
            numero = anterior
            resultado.reaproveitados.append(excel)
        elif piscina[tipo]:
            numero = piscina[tipo].pop(0)
        else:
            resultado.faltaram.setdefault(tipo, []).append(excel)
            continue
        ocupados.add(numero)
        resultado.novos[excel] = numero
        resultado.chaves[numero] = chave

    for excel, numero in resultado.novos.items():
        copia.loc[excel - 2, "Numero_Apac"] = numero
    reservados = set(resultado.chaves)
    resultado.sobras = [n for n in lista.numeros if n not in ocupados_antes and n not in reservados and tipo_da_numeracao(n) != "desconhecido"]
    resultado.usados = [n for n in lista.numeros if n in ocupados_antes or n in reservados]
    return resultado


def _amostra(linhas: List[int], limite: int = 5) -> str:
    texto = ", ".join(str(x) for x in sorted(linhas)[:limite])
    return texto + (" …" if len(linhas) > limite else "")
