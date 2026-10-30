# Plano: numerações de APAC dentro do Penna Beta

Rascunho de 30/10/2026, para aprovação. **Nada disto foi programado.** Vale só para o **Beta** (a ficha digital, projeto futuro). O Conversor de produção segue como está definido na seção 7.

## 1. O que o usuário pede

1. O **analista** joga os TXT de numerações no programa.
2. O programa **guarda os números dentro dele**.
3. Os números são **entregues conforme a demanda de cada setor**, quando as fichas ficam prontas.

## 2. O que já existe e muda

- Hoje a ficha trabalha com **faixas** (início e fim) cadastradas à mão, uma por setor. O número só é montado na hora, com o dígito verificador calculado.
- Os TXT reais trazem **cada número já pronto**, com o dígito verificador. Por isso o Beta passa a guardar **os números**, e não faixas.
- O dígito verificador está confirmado com 721 números reais (`ficha/servicos/numeracao.py`, `ALGORITMO_CONFIRMADO`). A tela de calibração deixa de ser necessária: o programa só **confere** cada número na importação.
- A leitura do TXT (cabeçalho, quatro números por linha, vários arquivos, "JA UTILIZADA", tipo pelo quinto dígito) já existe em `src/penna/numeracao/`. O Beta reaproveita esse módulo, sem copiar código.

## 3. Como funciona

### 3.1 Importar (perfil analista, e administrador)
1. Tela nova **Numerações APAC**: botão "Importar TXT" (um ou vários arquivos de uma vez).
2. **Prévia antes de gravar**: por arquivo, o tipo, a competência, quantos números, avisos (dígito errado, repetidos, quantidade diferente do cabeçalho, competências misturadas).
3. Arquivo com "JA UTILIZADA" no nome entra como **já usado** (guardado, nunca entregue).
4. Número que já existe no banco **não entra de novo**; a prévia mostra quantos eram repetidos.
5. A importação fica na **auditoria** (quem, quando, arquivo, quantos). Os números não vão para o repositório.

### 3.2 Guardar
- Tabela nova `numero` (migração 3): número (único), tipo (pelo quinto dígito), competência de origem, importação de origem, estado (`livre`, `reservado`, `enviado`, `usado_fora`), setor que recebeu, ficha que recebeu, data.
- Tabela `importacao_numeros` (arquivo, título, competência, total, quem, quando).
- O que existe de faixas continua funcionando até o fim da migração e depois sai.

### 3.3 Entregar conforme a demanda
- A reserva acontece **quando a ficha fica pronta** (como hoje), e não antes.
- O programa escolhe o **tipo pelo procedimento principal** da ficha (OCI usa o 7, comum usa o 2). O 6, o 9 e os de imagem e PMAE não são escolhidos sozinhos: o digitador informa o tipo na ficha.
- Todos os setores tiram do **mesmo estoque**, o próximo número livre do tipo, do mais antigo para o mais novo. O setor que precisa mais, recebe mais. A ficha guarda o setor, então o programa mostra quanto cada um consumiu.
- Se a ficha for **descartada** antes de enviar, o número volta para `livre`. **Depois de enviada, nunca volta.**
- Sem número do tipo: a ficha fica rascunho e avisa "faltam números de OCI, peça ao analista para importar".

### 3.4 Acompanhar
- Painel de numeração (analista): por tipo, quantos livres, reservados, enviados; consumo por setor no mês; alerta quando o estoque de um tipo baixar de um limite (sugestão: 20).
- Botões para baixar, como no Conversor: TXT dos números **que sobraram** e TXT dos **usados**, em arquivos separados.
- Aviso quando o número entregue é de competência diferente da ficha (só avisa).

## 4. Regras de segurança

- O número nunca é entregue duas vezes: a reserva roda dentro de uma transação do banco, como já acontece hoje.
- Nenhum dado real no repositório nem nos testes: só números inventados com dígito verificador certo.
- Reserva, devolução e envio ficam na auditoria.
- O administrador pode **bloquear** um número (por exemplo, um que foi usado fora do programa depois de importado).

## 5. Etapas

1. Migração 3, tabelas e serviço de importação (usa o leitor que já existe) com prévia.
2. Reserva pelo tipo no lugar das faixas, mantendo devolução ao descartar e travamento ao enviar.
3. Tela **Numerações APAC** (importar, estoque, consumo por setor, downloads).
4. Aviso de estoque baixo e de competência diferente.
5. Migrar as faixas antigas (se houver) e retirar a tela de Faixas e a calibração.

## 6. Perguntas

1. **Quem importa?** Sugiro analista e administrador. O digitador só vê.
2. **"Conforme a demanda"** é o estoque único, em que cada setor pega o próximo, ou o analista define **uma cota por setor**? Sugiro o estoque único com o painel de consumo, e cota opcional depois.
3. **Competência:** usar sempre o número livre mais antigo do tipo, ou preferir o da competência da ficha? Sugiro o mais antigo, com aviso quando for de outro mês.
4. **Tipos que dependem do faturamento** (7 ou 9, 6 ou 9): o digitador escolhe na ficha, ou só o analista libera? Sugiro o digitador escolher, com a lista que você vai confirmar.
5. **AIH:** guardar e mostrar, mas nunca entregar a uma ficha? Sugiro que sim.
6. **Estoque baixo:** o limite de 20 serve, ou prefere um por tipo?

## 7. Como o Conversor segue (já definido, não muda com este plano)

O Conversor de produção **não é alterado** por nada acima. Ele continua assim:
- Duas áreas na primeira tela: o **Excel** e os **TXT de numerações** (um ou vários, um por tipo).
- Distribui número só nas linhas sem `Numero_Apac`, pelo tipo do procedimento principal (OCI e comum automáticos; imagem, PMAE e cirurgia ambulatorial o faturamento digita).
- Guarda os números usados em um arquivo no computador do usuário, e só marca como usado quando o TXT do APAC é gerado.
- Permite baixar o Excel preenchido e as listas de números que sobraram e usados.
- **Antes de qualquer mudança nele, o assistente relembra o usuário e espera a confirmação.**
