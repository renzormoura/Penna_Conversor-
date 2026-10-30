# Plano: numerações de APAC dentro do Penna Beta

Versão 2, de 30/10/2026, com as respostas do usuário. **Nada disto foi programado.** Vale só para o **Beta** (a ficha digital, projeto futuro). O Conversor de produção segue como está definido na seção 8.

## 1. O que o usuário pede

1. O **analista** joga os TXT de numerações no programa.
2. O programa **guarda os números dentro dele, separados por mês**.
3. Cada ficha usa **exclusivamente** um número do **mês dela**, conforme a demanda do setor.

## 2. Decisões já tomadas

| Tema | Decisão |
|---|---|
| Quem importa | Analista e administrador. O digitador só vê. |
| Estoque | **Único** para todos os setores: cada setor pega o próximo número do tipo e do mês. O painel mostra o consumo por setor. Cota por setor fica para depois, se precisar. |
| Meses | Os números ficam **separados por mês**, uma aba por mês. O TXT é jogado no mês correspondente (o mês vem do cabeçalho do arquivo). |
| Qual número a ficha recebe | **Só do mês da ficha.** Ficha de 06/2026 usa números de 06/2026; nunca de outro mês. |
| AIH | Guardada e mostrada, **nunca entregue** a uma ficha. |
| Estoque baixo | Aviso automático (ver 5.3). |

## 3. O que já existe e muda

- Hoje a ficha trabalha com **faixas** (início e fim) cadastradas à mão por setor, sem mês. Os TXT reais trazem **cada número pronto**, com o dígito verificador.
- O Beta passa a guardar **os números**, por mês. A leitura do TXT (cabeçalho, quatro números por linha, vários arquivos, "JA UTILIZADA", tipo pelo quinto dígito, dígito verificador) já existe em `src/penna/numeracao/`; o Beta reaproveita esse módulo.
- A fórmula do dígito verificador está confirmada com 721 números reais. A tela de calibração deixa de existir: o programa só **confere** cada número na importação.

## 4. Como funciona

### 4.1 Importar (analista e administrador)
1. Tela **Numerações APAC**, com uma **aba por mês** (06/2026, 07/2026...) e a aba de AIH.
2. Botão "Importar TXT" (um ou vários arquivos). O mês de cada arquivo vem do cabeçalho; se o arquivo não trouxer, o analista escolhe o mês.
3. **Prévia antes de gravar**: por arquivo, tipo, mês, quantidade e avisos (dígito errado, repetidos, quantidade diferente do cabeçalho). Nada entra sem o analista confirmar.
4. Arquivo com "JA UTILIZADA" no nome entra como **já usado**: guardado, nunca entregue.
5. Número que já existe no banco não entra de novo.
6. A importação fica na auditoria (quem, quando, arquivo, quantidade). Os números não vão para o repositório.

### 4.2 Guardar
- Tabela `numero` (migração 3): número (único), tipo (pelo quinto dígito), **mês do número**, estado (`livre`, `reservado`, `enviado`, `usado_fora`, `bloqueado`), setor que recebeu, ficha que recebeu, data, importação de origem.
- Tabela `importacao_numeros`: arquivo, título, mês, total, quem, quando.
- As faixas antigas saem depois que a migração das existentes (se houver) estiver feita.

### 4.3 Entregar conforme a demanda
- A reserva acontece **quando a ficha fica pronta** (como hoje).
- O programa escolhe o **tipo pelo procedimento principal** (OCI usa o 7, comum usa o 2) e o **mês pela competência da ficha**.
- O número entregue é o próximo `livre` daquele tipo e daquele mês, na ordem do arquivo.
- Ficha **descartada** antes de enviar: o número volta para `livre`. **Depois de enviada, nunca volta.**
- Sem número do tipo naquele mês: a ficha fica rascunho e diz, por exemplo, "faltam números de OCI de 06/2026; peça ao analista para importar".
- A reserva roda dentro de uma transação do banco: duas pessoas nunca recebem o mesmo número.

### 4.4 Procedimentos que dependem do faturamento (7 ou 9; 6 ou 9)

O programa não decide sozinho. Ver a seção 6, com a definição para o faturamento confirmar.

## 5. Acompanhar

### 5.1 Painel de numeração (analista)
Por mês e por tipo: quantos `livres`, `reservados`, `enviados`, `usados fora`. Consumo por setor no mês.

### 5.2 Downloads
Em cada mês: TXT dos números **que sobraram** e TXT dos **usados**, em arquivos separados, no mesmo formato que o programa lê.

### 5.3 Aviso de estoque baixo
Quando um tipo, num mês, chega a **menos de 15% do que foi importado ou menos de 20 números** (vale o que for maior), o analista vê um aviso no painel e no início. Serve para importar mais antes de o setor parar de trabalhar. Exemplo: 420 de OCI importados, o aviso vem com 63; 150 comuns, o aviso vem com 22.

## 6. Procedimentos que dependem do faturamento

O SIGTAP diz que o procedimento pode ser pago por **mais de um programa**, e o **quinto dígito do número** é o que diz qual programa paga. Para certos procedimentos a tabela não diz qual série usar. São três grupos (a lista completa, procedimento por procedimento, está em `docs/APAC_TIPOS_POR_PROCEDIMENTO.csv`):

| Grupo | Quantos | O digitador escolhe entre | O que cada opção significa |
|---|---|---|---|
| Imagem e PMAE (exames como ultrassom e ecocardiograma, atributos 053 e 065) | 99 procedimentos | **7** ou **9** | 7 = Programa Mais Acesso a Especialistas; 9 = Agora Tem Especialistas, Créditos Financeiros |
| Cirurgia ambulatorial (atributo 052) | 76 procedimentos | **6** ou **9** | 6 = cirurgia eletiva; 9 = Agora Tem Especialistas, Créditos Financeiros |
| Radioterapia (habilitação 38.07, sem atributo de programa) | 22 procedimentos | **2** ou **9** (a confirmar) | 2 = comum; 9 = Créditos Financeiros |

Como funciona na ficha: ao escolher um procedimento desses, aparece uma lista curta "Programa de pagamento", com as duas opções acima. A ficha lembra a última escolha. Se o procedimento só aceita uma série, o programa escolhe sozinho.

Atenção com o **9**: pelas notas do APAC, a série 9 exige **CPF** do paciente (só indígena pode usar CNS) e o campo **fonte orçamentária**. A ficha precisa pedir esses dados quando o 9 for escolhido. Isso entra na etapa 5.

**O que o faturamento precisa confirmar:** (a) se os três grupos estão certos; (b) se o setor sempre usa a mesma série para cada grupo, ou escolhe a cada paciente; (c) o caso da radioterapia.

## 7. Etapas

1. Migração 3, tabelas e importação por mês (usa o leitor que já existe), com prévia.
2. Reserva pelo tipo e pelo mês no lugar das faixas, com devolução ao descartar e travamento ao enviar.
3. Tela **Numerações APAC**: abas por mês, painel de estoque e consumo por setor, downloads.
4. Aviso de estoque baixo.
5. Escolha de "Programa de pagamento" na ficha, com CPF e fonte orçamentária para a série 9.
6. Migrar as faixas antigas, se houver, e retirar a tela de Faixas e a calibração.

## 8. Como o Conversor segue (já definido, não muda com este plano)

O Conversor de produção **não é alterado** por nada acima. Ele continua assim:
- Duas áreas na primeira tela: o **Excel** e os **TXT de numerações** (um ou vários, um por tipo).
- Distribui número só nas linhas sem `Numero_Apac`, pelo tipo do procedimento principal (OCI e comum automáticos; imagem, PMAE e cirurgia ambulatorial o faturamento digita).
- Guarda os números usados em um arquivo no computador do usuário e só marca como usado quando o TXT do APAC é gerado.
- Permite baixar o Excel preenchido e as listas de números que sobraram e usados.
- **Diferença para o Beta:** o Conversor só **avisa** quando os números são de outro mês que a planilha e continua distribuindo. O Beta só entrega número do mês da ficha. Se o usuário quiser a mesma regra rígida no Conversor, é uma mudança à parte.
- **Antes de qualquer mudança nele, o assistente relembra o usuário e espera a confirmação.**
