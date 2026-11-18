"""O Conversor (Excel para TXT, remessa e fichas em PDF) dentro do Penna Web.

É o mesmo caminho do Penna Conversor instalado, chamando o mesmo código (``penna.services``): a pessoa envia a planilha, o
programa confere a consistência, e só sem erro bloqueante gera o TXT, o comprovante, o demonstrativo e as fichas em PDF. A
diferença é só o transporte: o arquivo chega pelo navegador e o que sai é um link de download. Planilha de prontuário (aba
LISTAGEM) gera o PDF dos prontuários, como no Conversor.

O estado (planilha, lista de números) é de cada sessão; o histórico de remessas e o controle de números usados são do servidor.
"""
from __future__ import annotations

import threading
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional

from penna.config import ConfigInvalidaError, verificar_configuracao
from penna.layout import extensao_mes_competencia, nome_saida_sugerido
from penna.numeracao import ROTULOS, Controle, ler_arquivo
from penna.numeracao.arquivos import salvar_lista, salvar_planilha_numerada
from penna.prontuarios import eh_arquivo_de_prontuario, exportar_prontuarios, ler_listagem, nome_arquivo_prontuarios
from penna.reference import sigtap
from penna.services import export as exportacao
from penna.services import validation as validacao
from penna.services.files import EXTENSOES_EXCEL
from penna.services.validation import PlanilhaValidada, texto_regras_desativadas
from penna.validation import resumo as resumo_ocorrencias

from ..servicos import validacao as ocorrencias_da_tela
from ..servicos.usuarios import ErroUsuario

LIMITE_PRONTUARIOS = 200            # acima disso o filtro da LISTAGEM provavelmente não foi aplicado: pede confirmação
TRAVA_CONTROLE = threading.Lock()   # o controle de números usados é um arquivo do servidor, dividido por todas as sessões

Progresso = Callable[[str, str], None]


def _sem_progresso(_titulo: str, _detalhe: str = "") -> None:
    return None


class ConversorWeb:
    def __init__(self, nova_saida: Callable[[], Path]) -> None:
        self._nova_saida = nova_saida           # pasta nova, só desta sessão, de onde saem os downloads
        self.planilha: Optional[Path] = None
        self.prontuario = False
        self._listagem: Any = None
        self.lista: Any = None                  # penna.numeracao.ListaNumeros, ou None
        self.validada: Optional[PlanilhaValidada] = None
        self.escolha_sigtap = ""                # "" = Automático (o mês da planilha)

    # ------------------------------------------------------------------ o que a tela mostra

    def _configuracao(self) -> Dict[str, Any]:
        try:
            verificar_configuracao()
        except ConfigInvalidaError as erro:
            return {"ok": False, "problemas": list(erro.problemas)}
        return {"ok": True, "problemas": []}

    def _numeracao(self) -> Dict[str, Any]:
        d = self.validada.distribuicao if self.validada is not None else None
        contagem = self.lista.contagem() if self.lista is not None else {}
        return {
            "total": len(self.lista) if self.lista is not None else 0,
            "por_tipo": [{"rotulo": ROTULOS.get(t, t), "livres": n} for t, n in sorted(contagem.items())],
            "arquivos": [a.nome for a in self.lista.arquivos] if self.lista is not None else [],
            "avisos": list(self.lista.avisos) if self.lista is not None else [],
            "resumo": (d.frase() if d is not None else ""),
            "avisos_da_distribuicao": list(d.avisos) if d is not None else [],
            "novos": len(d.novos) if d is not None else 0,
            "faltam": [{"rotulo": ROTULOS.get(t, t), "linhas": len(ls)} for t, ls in d.faltaram.items()] if d is not None else [],
            "pode_baixar": bool(d is not None and d.novos),
        }

    def _sigtap(self, competencia: str = "") -> Dict[str, Any]:
        try:
            em_cache = sigtap.listar_competencias_cache()
        except OSError:
            em_cache = []
        alvo = self.escolha_sigtap or competencia
        return {"escolha": self.escolha_sigtap, "em_cache": em_cache, "faltando": alvo if alvo and alvo not in em_cache else ""}

    def estado(self) -> Dict[str, Any]:
        r: Dict[str, Any] = {
            "arquivo": self.planilha.name if self.planilha else "",
            "prontuario": self.prontuario,
            "configuracao": self._configuracao(),
            "numeracao": self._numeracao(),
            "sigtap": self._sigtap(self.validada.competencia if self.validada else ""),
        }
        if self.prontuario and self._listagem is not None:
            r["prontuarios"] = {"pacientes": len(self._listagem.pacientes), "total": self._listagem.total,
                                "ocultos": self._listagem.ocultos, "limite": LIMITE_PRONTUARIOS}
        if self.validada is not None:
            r["conferencia"] = self._conferencia(self.validada)
        return r

    @staticmethod
    def _conferencia(v: PlanilhaValidada) -> Dict[str, Any]:
        n_err, n_avs = resumo_ocorrencias(v.ocorrencias)
        extensao = extensao_mes_competencia(v.competencia)
        return {
            "competencia": v.competencia, "competencia_planilha": v.competencia_planilha, "extensao": extensao,
            "linhas": len(v.df), "erros": n_err, "avisos": n_avs,
            "ocorrencias": ocorrencias_da_tela.como_dicts(v.ocorrencias),
            "regras_desativadas": texto_regras_desativadas(getattr(v.ocorrencias, "regras_desativadas", ())),
        }

    # ------------------------------------------------------------------ planilha

    def carregar(self, caminho: Path, progresso: Progresso = _sem_progresso) -> Dict[str, Any]:
        if caminho.suffix.lower() not in EXTENSOES_EXCEL:
            raise ErroUsuario("Envie uma planilha Excel (.xlsx, .xlsm ou .xls).")
        self.planilha, self.validada, self.prontuario, self._listagem = caminho, None, False, None
        self.escolha_sigtap = ""
        if eh_arquivo_de_prontuario(caminho):
            self.prontuario = True
            self._listagem = ler_listagem(caminho)
        else:
            self._validar(progresso)
        return self.estado()

    def _validar(self, progresso: Progresso = _sem_progresso) -> PlanilhaValidada:
        if self.planilha is None or not self.planilha.is_file():
            raise ErroUsuario("Envie a planilha Excel primeiro.")
        self.validada = validacao.validar_arquivo(self.planilha, self.escolha_sigtap, progresso, self.lista)
        return self.validada

    def conferir_de_novo(self) -> Dict[str, Any]:
        if self.prontuario:
            return self.estado()
        self._validar()
        return self.estado()

    def limpar(self) -> Dict[str, Any]:
        self.planilha, self.validada, self.prontuario, self._listagem = None, None, False, None
        self.escolha_sigtap = ""
        return self.estado()

    # ------------------------------------------------------------------ SIGTAP

    def escolher_sigtap(self, competencia: str) -> Dict[str, Any]:
        competencia = str(competencia or "").strip()
        if competencia and not (len(competencia) == 6 and competencia.isdigit()):
            raise ErroUsuario("Competência inválida.")
        self.escolha_sigtap = competencia
        return self.conferir_de_novo()

    def baixar_sigtap(self, competencia: str) -> Dict[str, Any]:
        competencia = str(competencia or "").strip()
        if not (len(competencia) == 6 and competencia.isdigit()):
            raise ErroUsuario("Competência inválida.")
        destino = sigtap.baixar_competencia(competencia)
        if destino is None:
            raise ErroUsuario(f"Não consegui baixar a base SIGTAP de {competencia[:4]}/{competencia[4:]} do DATASUS agora. Tente de novo mais tarde.")
        sigtap.limpar_cache_memoria()
        return self.conferir_de_novo()

    # ------------------------------------------------------------------ numerações

    def adicionar_numeros(self, caminhos: List[Path]) -> Dict[str, Any]:
        if self.prontuario:
            raise ErroUsuario("O Excel carregado é de prontuário: as numerações de APAC não se aplicam a ele.")
        lista = self.lista
        for caminho in caminhos:
            try:
                nova = ler_arquivo(caminho)
            except OSError as erro:
                raise ErroUsuario(f"Não foi possível ler o arquivo de numeração: {erro}") from erro
            lista = nova if lista is None else lista.juntar(nova)
        self.lista = lista
        if self.planilha is not None and self.planilha.is_file() and lista is not None and len(lista):
            self._validar()
        return self.estado()

    def remover_numeros(self) -> Dict[str, Any]:
        self.lista = None
        if self.planilha is not None and self.planilha.is_file() and not self.prontuario:
            self._validar()
        return self.estado()

    def baixar_numeros(self, quais: str) -> Path:
        """``excel`` (a planilha com a numeração), ``sobras`` ou ``usados``; devolve o arquivo gerado nesta sessão."""
        d = self.validada.distribuicao if self.validada is not None else None
        saida = self._nova_saida()
        if quais == "excel":
            if d is None or not d.novos or self.planilha is None:
                raise ErroUsuario("Não há numeração distribuída para baixar.")
            sufixo = self.planilha.suffix if self.planilha.suffix.lower() in (".xlsx", ".xlsm") else ".xlsx"
            return salvar_planilha_numerada(self.planilha, d, saida / f"{self.planilha.stem}_numerado{sufixo}")
        if quais in ("sobras", "usados"):
            if d is not None:
                numeros = d.sobras if quais == "sobras" else d.usados
            elif self.lista is not None:
                usados = Controle().usados
                numeros = [n for n in self.lista.numeros if (n in usados) == (quais == "usados")]
            else:
                numeros = []
            if not numeros:
                raise ErroUsuario("Não há números para baixar.")
            destino = saida / ("numeros_que_sobraram.txt" if quais == "sobras" else "numeros_usados.txt")
            salvar_lista(numeros, destino)
            return destino
        raise ErroUsuario("Escolha inválida.")

    # ------------------------------------------------------------------ gerar

    def gerar(self, txt: bool, fichas: bool, progresso: Progresso = _sem_progresso) -> Dict[str, Any]:
        """Confere de novo e, sem erro bloqueante, gera o que foi marcado. ``ok=False`` traz o relatório quando reprova."""
        if self.prontuario:
            raise ErroUsuario("A planilha carregada é de prontuário: use \"Gerar prontuários\".")
        if not (txt or fichas):
            raise ErroUsuario("Marque TXT fiscal, Fichas em PDF ou os dois antes de gerar.")
        try:
            verificar_configuracao()
        except ConfigInvalidaError as erro:
            raise ErroUsuario("O penna_config.json do servidor está ausente, corrompido ou com valores de fábrica; sem ele o arquivo sairia "
                              "com a identidade de outro estabelecimento. " + " ".join(erro.problemas)) from erro
        validada = self._validar(progresso)
        conferencia = self._conferencia(validada)
        if conferencia["erros"]:
            return {"reprovada": True, "conferencia": conferencia, "numeracao": self._numeracao()}
        saida = self._nova_saida()
        plano = exportacao.PlanoExportacao(txt, fichas, saida / nome_saida_sugerido(self.planilha, validada.competencia) if txt else None,
                                           saida if fichas else None)
        extensao = extensao_mes_competencia(validada.competencia)
        resultado = exportacao.exportar(validada.df, self.planilha, plano, validada.competencia, extensao, progresso)
        aviso_controle = ""
        d = validada.distribuicao
        if d is not None and txt and d.chaves:
            try:
                with TRAVA_CONTROLE:
                    Controle().registrar(d.chaves)
            except OSError:
                aviso_controle = "O TXT foi gerado, mas não consegui gravar o controle dos números usados."
        return {
            "reprovada": False, "conferencia": conferencia, "numeracao": self._numeracao(), "aviso_controle": aviso_controle,
            "txt": resultado.txt, "comprovante": resultado.comprovante, "demonstrativo": resultado.demonstrativo,
            "aviso_remessa": resultado.aviso_remessa, "fichas": resultado.fichas, "total_fichas": resultado.total_fichas,
        }

    def gerar_prontuarios(self, confirmar: bool, progresso: Progresso = _sem_progresso) -> Dict[str, Any]:
        if not self.prontuario or self._listagem is None or self.planilha is None:
            raise ErroUsuario("Envie uma planilha de prontuário (com a aba LISTAGEM) primeiro.")
        n = len(self._listagem.pacientes)
        if not n:
            raise ErroUsuario("Nenhum paciente visível na LISTAGEM. Aplique o filtro no Excel, salve e envie de novo.")
        if n > LIMITE_PRONTUARIOS and not confirmar:
            return {"confirmar": True, "pacientes": n}
        caminho, quantidade = exportar_prontuarios(self._listagem.pacientes, self._nova_saida() / nome_arquivo_prontuarios(self.planilha),
                                                   progresso)
        return {"confirmar": False, "arquivo": caminho, "quantidade": quantidade}

