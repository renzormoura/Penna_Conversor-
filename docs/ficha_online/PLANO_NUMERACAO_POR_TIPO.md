# Plano: numeração das APAC no Conversor simples (primeira tela)

Rascunho de 29/10/2026, versão 2 (substitui a que falava da ficha). **Nada disto foi programado.** Só o Conversor simples muda; a ficha digital e o Master ficam como estão.

## 1. O que o usuário pede

1. Uma área para soltar o **TXT com todas as numerações** de APAC (um arquivo, todos os tipos misturados), ao lado da área do Excel.
2. O programa descobre o **tipo** de cada número e escolhe **qual número cada APAC recebe**.
3. Poder **baixar a versão do Excel preenchida**, com a coluna `Numero_Apac` completa.
4. Poder **baixar um TXT com os números que sobraram**, para usar em outra sessão.

Hoje o responsável do faturamento escreve `Numero_Apac` à mão, uma linha por APAC. Cada linha recebe um número; se um paciente tem outra APAC, ela vem em outra linha e recebe outro número.

## 2. Como o programa entende o tipo

O quinto dígito do número de 13 dígitos (UF, ano, quinto, sequência de 7, DV). Fontes em `docs/APAC_REQUISITOS.md` e na pesquisa de 29/10/2026:

| Quinto | Tipo | Etapa em que entra |
|---|---|---|
| 2 | APAC comum | 1 |
| 6 | Cirurgia eletiva | 1 |
| 7 | OCI | 1 |
| 9 | Agora Tem Especialistas, Créditos Financeiros | 2 (depende de regra a confirmar) |
| 8 | APAC extra de São Paulo | 2 |
| 0 | Parcela única (não permitida desde 12/2025) | recusado |
| 1, 5 | AIH | guardado, nunca entregue a uma APAC |

O 8 também existe em AIH. O TXT mistura os dois, então o programa avisa na prévia quando houver 8 e pede para o usuário dizer se são APAC.

## 3. Como funciona na tela

1. Uma **segunda área**, "Numerações APAC (TXT)", abaixo da do Excel. As duas aceitam arrastar ou escolher o arquivo, em qualquer ordem.
2. Ao soltar o TXT: resumo por tipo ("320 números: 200 comuns, 80 OCI, 40 cirurgia, 12 já usados"), com avisos de repetidos, linhas inválidas, tipos desconhecidos e dígito verificador errado.
3. Ao soltar o Excel: a conferência de sempre, mais uma linha de resumo da distribuição ("37 APAC sem número, 35 com número disponível, 2 sem número do tipo OCI").
4. **Gerar arquivos** faz a distribuição sozinho: preenche `Numero_Apac` nas linhas sem número, **avisa** ("distribuí 35 números: 20 comuns, 15 OCI") e gera o TXT. Quem quiser conferir antes usa o botão **Distribuir numeração**, que só mostra a prévia (linha do Excel, tipo, número; sem nome nem CPF) e deixa baixar o Excel preenchido, sem gastar nenhum número.
5. Se faltar número de algum tipo, o programa **avisa quais linhas ficaram sem** e bloqueia a geração.
6. Dois botões novos de download:
   - **Baixar Excel preenchido**: cópia da planilha com `Numero_Apac` completo; o original nunca é alterado.
   - **Baixar números que sobraram**: TXT no mesmo formato do que foi recebido (um número por linha, só os livres), para soltar em outra sessão.

## 4. Regras da distribuição

- O **tipo** vem do procedimento principal da linha (OCI, cirurgia, comum), por uma tabela visível e editável.
- Para cada linha sem número, entra o **próximo número livre do tipo**, na ordem do Excel.
- Linha que **já tem número**: mantém. O programa confere se existe no TXT, se o tipo combina e se não repete em outra linha. Se não estiver no TXT, avisa, mas não troca.
- Sem número do tipo ou tipo que não dá para decidir: a linha fica com **erro**, e o TXT não sai.
- **Controle de usados**: arquivo local no computador. O número só vira "usado" quando o TXT do APAC é **gerado**, não na conferência; assim quem testa e descarta não gasta números.
- **Mesmo Excel, mesmos números**: se o usuário corrige um erro e gera de novo, cada linha reconhece a si mesma (paciente, procedimento e data) e reaproveita o número que já recebeu.
- Número **já enviado** nunca volta.
- Competência e ano do número precisam combinar com a APAC.

## 5. Etapas

1. **Ler o TXT**: formatos aceitos (um por linha, com ou sem pontuação, com ou sem DV, faixas `início a fim`), prévia com avisos, tipo pelo quinto dígito. Tela com a segunda área e o resumo.
2. **Distribuir** para os tipos sem dúvida (2, 6, 7), controle de usados, reaproveitamento ao refazer, erro quando faltar número.
3. **Downloads**: Excel preenchido e TXT dos números que sobraram.
4. **Tipos delicados** (9, 8): só depois de o usuário confirmar a regra, com exemplos reais do município.
5. **Aviso extra de conferência**: quinto dígito que não combina com o procedimento (regra que falta em `APAC_REQUISITOS.md`).

Os números reais também alimentam a **calibração do dígito verificador** (P-05), que continua pendente.

## 6. Cuidados

- Dados reais ficam só no computador do usuário; os testes usam números inventados. Nada no repositório.
- O arquivo de controle é a "memória" da numeração: se for apagado, o programa perde o que já usou. Por isso a tela avisa e oferece **exportar o controle** junto com os números que sobraram.
- Muda o código do Conversor simples (`src/penna/ui`, módulo novo de numeração). Os testes de guarda precisam ser liberados para isso, como foi feito para a janela adaptável.

## 7. Decisões do usuário (29/10/2026)

- O TXT traz **um número de APAC por linha**, de **um mês só**, todos os tipos misturados. Um segundo arquivo substitui o anterior (um de cada vez).
- O tipo vem **só do procedimento principal**. A lista de procedimentos por tipo está em `docs/APAC_TIPOS_POR_PROCEDIMENTO.csv`; o usuário confere com o faturamento e devolve a coluna "Confirmado".
- O campo "APAC anterior" **fica sempre vazio**. Nenhuma restrição extra por paciente.
- Ordem: **primeiro identifica o tipo** de cada número e de cada linha, **depois** distribui na ordem das linhas do Excel.
- Número digitado que não está no TXT: **só avisa**.
- Falta de número de um tipo: **bloqueia e avisa** quais linhas.
- Excel preenchido: pergunta onde salvar. Números que sobraram e números usados: **dois arquivos separados** (o usuário corta depois).
- O controle de usados é do usuário, no computador dele; **nada além do pedido**.
- Testes só com Excel e TXT inventados; o primeiro teste real é do usuário.

## 8. Ainda em aberto

- Tipos 7 ou 9 (imagem e PMAE) e 6 ou 9 (cirurgia ambulatorial): o SIGTAP não diz qual série usar. Até o faturamento confirmar, **o programa não escolhe sozinho** esses procedimentos: a linha fica com aviso e o usuário informa o tipo. Os 36 de OCI (grupo 09) e os 626 comuns são claros.
