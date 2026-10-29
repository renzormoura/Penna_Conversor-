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
4. Botão **Distribuir numeração**: preenche `Numero_Apac` nas linhas sem número. Mostra o relatório (linha do Excel, tipo, número; sem nome nem CPF).
5. **Gerar arquivos** continua como hoje, mas só libera depois que toda linha tiver número válido.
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

## 7. Ainda em aberto

- Qual é a regra exata do tipo 9 e do "especial" citado pelo usuário.
- Se há outras restrições de paciente para receber certo tipo de APAC (por exemplo APAC anterior em OCI). Nada disso está nas notas, então o programa só aplica o que o usuário confirmar.
- Mais de um TXT por mês: se o usuário solta um segundo arquivo, os números se somam ao controle (sem repetir).
