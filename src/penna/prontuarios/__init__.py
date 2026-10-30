"""Prontuário médico em PDF a partir da aba LISTAGEM de um Excel de cadastro de pacientes.

Existem dois tipos de Excel no Conversor: o que gera o TXT e as fichas da OCI e o de prontuário. O de prontuário tem a aba
``LISTAGEM`` (um paciente por linha); só as linhas visíveis (as que o filtro do Excel deixou) viram prontuário, com os dados do
paciente preenchidos e o resto em branco para o médico escrever à mão.

Camadas: :mod:`.leitura` (Excel -> pacientes), :mod:`.conteudo` (paciente -> células do modelo, puro) e :mod:`.render` (PDF,
reaproveitando o desenho das fichas em ``penna.cards``).
"""
from .conteudo import montar_prontuario
from .leitura import Listagem, eh_arquivo_de_prontuario, ler_listagem
from .render import exportar_prontuarios, nome_arquivo_prontuarios

__all__ = ["Listagem", "eh_arquivo_de_prontuario", "exportar_prontuarios", "ler_listagem", "montar_prontuario",
           "nome_arquivo_prontuarios"]
