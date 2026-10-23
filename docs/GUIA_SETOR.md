# Guia do setor: enviar o resumo do mês à Secretaria

Para quem faz o faturamento de um setor (posto, hospital, farmácia, SAMU, vigilância...) e usa o **Penna Conversor**.

## O que acontece no envio

O programa lê a planilha do mês e manda à Secretaria **só totais**: quantos procedimentos de cada tipo, por faixa etária, sexo e município. **Nome, CPF, CNS, endereço e número de APAC não saem do seu computador.** O arquivo vai cifrado, e só a Secretaria consegue abri-lo.

## Primeiro uso (uma vez)

A Secretaria entrega a você duas coisas, por caminhos diferentes:

1. um arquivo `NOME_DO_SETOR.cred` (credencial do setor);
2. uma senha (combinada em separado: pessoalmente ou por telefone, nunca junto do arquivo).

No Conversor, clique em **Enviar à Secretaria**. Na primeira vez o programa pede o arquivo `.cred`: selecione-o. Depois digite a senha do setor. A credencial fica guardada neste computador; a senha é pedida de novo cada vez que o programa é aberto.

## Rotina do mês

1. Abra o Conversor e arraste a planilha do mês.
2. Corrija o que estiver em vermelho (erros bloqueiam o envio; avisos não).
3. Clique em **Enviar à Secretaria**.
4. Confira o resumo na tela (APACs e procedimentos) e confirme.
5. Aparece o aviso de recebimento com a versão enviada. Para acompanhar, use **Status**.

Situações no Status:

| Situação | Significa |
|---|---|
| Recebida | A Secretaria recebeu e ainda vai conferir |
| Em conferência | A Secretaria está conferindo |
| Fechada | Conferida e encerrada: o painel do mês fica disponível |
| Reaberta para correção | A Secretaria liberou para você corrigir e reenviar |
| Retificada, aguardando conferência | Você reenviou depois da correção |

## Errei algo: como corrigir

- **Antes de a Secretaria fechar:** corrija a planilha e envie de novo. Vale sempre o último envio; nada fica duplicado.
- **Depois de fechada:** o programa avisa que a competência está fechada. Peça à Secretaria para **reabrir**, corrija e reenvie.

## Sem internet

O envio fica guardado no computador e o programa avisa. Quando a internet voltar, abra o **Status**: ele reenvia sozinho o que estava pendente. Você também pode simplesmente enviar de novo.

## Painel do setor

O botão **Painel** mostra o dashboard do setor: totais do mês, evolução dos últimos 12 meses, procedimentos mais realizados, faixa etária, sexo e municípios. Ele aparece depois que a Secretaria **fecha** a competência. O seletor no alto troca o mês; os botões APACs e Procedimentos trocam a medida do gráfico.

Os números pequenos aparecem como "N/D" ou "Não detalhado": combinações com menos de 5 APACs são agrupadas de propósito, para ninguém ser identificado.

## Problemas comuns

| Mensagem | O que fazer |
|---|---|
| "Senha incorreta" | Digite de novo. Se esqueceu, peça uma nova credencial à Secretaria |
| "A Secretaria não reconheceu esta credencial" | A credencial foi trocada ou cancelada: peça o novo arquivo `.cred` |
| "A competência ... já foi fechada" | Peça à Secretaria para reabrir |
| "A data e a hora deste computador estão incorretas" | Acerte o relógio do Windows |
| "Sem conexão com a Secretaria" | Veja a internet; o envio fica na fila e segue depois |
| "A Secretaria ainda não publicou o painel" | O mês ainda não foi fechado pela Secretaria |
| "Este arquivo não é uma credencial de setor" | Selecione o arquivo `.cred` que a Secretaria enviou |

## Cuidados

- A senha é do setor. Não anote na tela nem envie por mensagem.
- Se alguém sair do setor, avise a Secretaria: ela troca a senha e cancela a credencial antiga.
- Não envie o arquivo `.cred` a outras pessoas: ele só serve ao seu setor.
