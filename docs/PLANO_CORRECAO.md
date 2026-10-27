# Plano: correção automática e correção no programa (Conversor)

Status: planejado, não iniciado. Antes de começar, conferir o layout atual do TXT APAC-MAG (houve atualização).

## Decisões do usuário
1. Oferecer baixar uma **cópia da planilha com as correções**; o original nunca é alterado.
2. **Qualquer** informação que o programa detecte como erro deve poder ser alterada.
3. A tela de correção mostra **só os problemas** (não a planilha inteira).
4. Dois botões lado a lado: **Correção automática** e **Corrigir no programa**.

## Achados no código
- `Ocorrencia` (`validation/model.py`) só tem cmpt, num_apac, tipo, seq, cod, descricao: não diz linha nem coluna da planilha.
- `exportar` / `converter_excel_para_txt` (`services/export.py`) relêem o Excel do disco; precisam aceitar a tabela em memória.
- Cerca de 23 códigos de erro em `validation/rules/` (apac, cid, dates, patient, procedures, text) a ligar a campos editáveis.
- O preenchimento de CEP curto com zeros à esquerda (`layout/body.py`, `pad_left(..., 8, "0")`) é silencioso: `2710000` vira `02710000`.

## Fases
1. **Ligar cada erro ao campo**: acrescentar linha e coluna(s) à ocorrência e ajustar as regras. Erros de vários campos apontam para todos.
2. **Núcleo de correção** (`services/correcao.py`, sem tela):
   - automática só com resposta única (tirar pontuação de CEP/CPF/CNS/telefone, devolver zero à esquerda do Excel, tirar espaços extras);
   - sugestões (ex.: CEP de 7 dígitos cruzado com o município), nunca aplicadas sozinhas;
   - edição manual com revalidação; lista do que mudou (campo, de, para).
3. **Exportação com a tabela corrigida** e "Salvar cópia corrigida" (.xlsx novo).
4. **Tela no Conversor (Tkinter)**: botões ao lado do painel de pendências; janela só com os problemas (linha, campo, valor atual, mensagem, caixa de edição, botão de sugestão); cada edição revalida; ao zerar os erros bloqueantes habilita "Gerar arquivos"; botão "Baixar cópia corrigida".
5. **Fechamento**: relatório do que foi corrigido (só na máquina do usuário), guia, testes, reconstruir `dist\PennaConversor.exe`, commit sem coautor.

## Riscos
- Regras que ficam desativadas por base ausente (CEP, SIGTAP): a edição não pode fingir que corrigiu.
- Uma edição pode criar erro novo em outra regra: sempre revalidar.
- Dados de teste sempre fictícios (repositório público).
