# Plano: importar a lista de numerações e escolher a APAC certa para cada paciente

Rascunho de 29/10/2026, para aprovação. **Nada disto foi programado.**

## 1. O que o usuário pede

1. O administrador coloca no programa um **arquivo TXT com todas as numerações** de APAC recebidas.
2. O programa **entende sozinho de que tipo é cada número** (comum, OCI, cirurgia eletiva, especial, AIH).
3. Ao gravar uma ficha, o programa **escolhe o número do tipo certo** para aquele paciente e procedimento.

## 2. O que já existe (e serve de base)

- `ficha/servicos/numeracao.py`: faixas (início a fim) por setor, reserva dentro de transação, devolução, travamento depois de enviado. Cada faixa já guarda o **quinto dígito**.
- `proximo_numero` hoje escolhe só por **setor**. Não olha o tipo.
- O dígito verificador ainda não está calibrado (P-05). **A lista de números reais resolve isso**: com o TXT completo, o programa descobre a fórmula sozinho (`calibrar`).

## 3. Como o programa entende o tipo

O tipo sai do **quinto dígito** do número de 13 dígitos (UF, ano, quinto, sequência de 7, DV). Tabela inicial, editável pelo administrador (fontes em `docs/APAC_REQUISITOS.md` e na pesquisa de 29/10/2026):

| Quinto | Tipo | Documento |
|---|---|---|
| 2 | APAC comum | APAC |
| 6 | Cirurgia eletiva | APAC |
| 7 | OCI (e imagem do Agora Tem Especialistas) | APAC |
| 9 | Agora Tem Especialistas, Créditos Financeiros | APAC |
| 8 | APAC extra de São Paulo | APAC |
| 0 | Parcela única (não permitida desde 12/2025) | APAC, **recusar** |
| 1 | AIH comum | AIH, **fora da ficha** |
| 5 | AIH de cirurgia eletiva | AIH, **fora da ficha** |
| 8 | AIH de Créditos Financeiros | AIH, **fora da ficha** |

O quinto dígito 8 existe em APAC e AIH. Como o TXT mistura os dois, é preciso uma forma de separar (ver pergunta 3).

## 4. Etapas

### Etapa 1: importar o TXT
- Aceitar: um número por linha; faixas escritas como `início a fim`; números com ou sem pontuação e com ou sem o dígito verificador; linhas em branco e comentários ignorados.
- **Conferência antes de gravar** (tela de prévia, nada entra sem o administrador confirmar):
  - quantos números por tipo, por UF e por ano;
  - números repetidos no arquivo;
  - números que **já existem** no banco, e se estão reservados ou enviados;
  - dígito verificador errado (quando a fórmula já estiver calibrada);
  - linhas que não são número;
  - tipos desconhecidos, quintos dígitos fora da tabela.
- Os números seguidos viram **faixas** automaticamente (mesma UF, ano e quinto dígito). Os soltos viram faixas de um número. Não muda o banco de dados no que já existe.
- Setor: ver pergunta 2.
- Cada importação fica na auditoria (quem, quando, quantos), e o arquivo original não é guardado, só o resumo.

### Etapa 2: tipo nas faixas e tela de situação
- A faixa passa a ter o **tipo** (derivado do quinto dígito) e a **origem** (digitada ou importada).
- Migração 3 do banco: coluna `tipo` em `faixa` e tabela `tipo_apac` (quinto dígito, nome, vale para APAC ou AIH, ativo).
- A tela de Faixas mostra quantos números restam **por tipo** e por setor, com alerta quando baixar de 20.

### Etapa 3: regra "qual tipo esse paciente recebe"
O tipo vem do **procedimento principal** da ficha, que já fica gravado:
- procedimento de OCI (grupo 09.01, atributo 053 ou 065): tipo 7;
- cirurgia eletiva (caráter 01 mais atributo do componente cirúrgico): tipo 6;
- atributo 052 de Créditos Financeiros (habilitação 38.05): tipo 9;
- os demais de alta complexidade: tipo 2.

Precisa ler da base SIGTAP os **atributos complementares** de cada procedimento (tabela `S_PADET`), o que o Conversor ainda não usa. Quando mais de um tipo for possível (por exemplo 7 ou 9, que dividem os atributos 052 e 053), o programa **pergunta ao digitador** e guarda a escolha para aquele procedimento.

A regra fica numa **tabela editável** (`regra_tipo_apac`: condição, tipo), para o administrador corrigir quando uma portaria mudar, sem precisar de nova versão do programa.

### Etapa 4: reservar pelo tipo
- `proximo_numero(setor, tipo)`: acha a faixa **ativa**, do **setor**, do **tipo**, da **competência** certa (ano e mês), primeiro os números devolvidos, depois a sequência. É o mesmo mecanismo de hoje, só com mais um filtro.
- Se não houver número do tipo: mensagem clara ("o setor X não tem números de OCI"), e a ficha fica rascunho.
- Se o procedimento principal muda depois da reserva e o tipo muda, o número antigo é **devolvido** (nunca se já foi enviado) e um novo é reservado.
- A ficha mostra de que tipo é o número que recebeu.

### Etapa 5: conferência no Conversor (opcional)
Regra nova de aviso: o quinto dígito do número da APAC não combina com o procedimento (quinto 7 sem atributo 053, quinto 9 sem 052 ou 053, quinto 0). Já está na lista de regras que faltam em `docs/APAC_REQUISITOS.md`. Só mexe no Conversor se você autorizar.

## 5. Riscos

- **Ambiguidade 7 x 9** e eventuais tipos novos de portaria: por isso a tabela de regras editável e a pergunta ao digitador.
- **Dígito verificador**: a lista real de números resolve, mas só funciona se o TXT trouxer o dígito. Sem ele, o programa não consegue inventar os números e para (como hoje).
- **Dados reais**: o arquivo de números fica só no computador do usuário. Os testes usam números inventados. Nada vai para o repositório.
- **Número enviado nunca volta** (P-13): mantido.

## 6. Perguntas que preciso que o usuário responda

1. O TXT vem de onde? É um arquivo por mês, entregue pelo estado ou pelo faturamento? Pode mandar **um exemplo só com o formato** (3 linhas com números trocados), para eu ver se é um por linha, faixa ou outro jeito.
2. O arquivo diz **qual setor** recebe cada número? Se não, o administrador escolhe o setor na hora de importar, ou o arquivo tem uma linha de cabeçalho como "SETOR: ..."?
3. As **AIH** entram no mesmo arquivo? A ficha só emite APAC. Sugiro **guardar e mostrar** as AIH, mas nunca entregá-las a uma ficha.
4. Quais tipos o município realmente usa? E o que é o "especial" que você citou?
5. Na dúvida entre dois tipos (7 ou 9), prefere que o programa **pergunte** ou que use sempre um padrão?

## 7. Ordem sugerida e tamanho

1. Etapas 1 e 2 (importar, conferir, tipo, situação): é o que traz valor imediato e libera a calibração do dígito verificador.
2. Etapa 3 (regra do tipo) depende de ler `S_PADET` da base SIGTAP.
3. Etapa 4 (reserva por tipo) é pequena depois da 3.
4. Etapa 5 só se autorizado.
