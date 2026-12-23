# Plano: um Penna só, com cinco tipos de usuário e envio de faturamento

Data: 19/12/2026. **Proposta para aprovação; nenhum código foi escrito.** Os tipos estão em `usuarios.txt`.

## 1. Avaliação

Dá para fazer, em cima do que já existe. O que muda em relação ao que está pronto:

| Hoje | Passa a ser |
|---|---|
| Duas telas de login (Penna e Atendimento) | Uma só |
| Dois conjuntos de perfis (4 do Penna, 3 do Atendimento) | 5 tipos, um por pessoa |
| Faturamento vê o "Atendido" na hora | Só vê o que foi **enviado** |
| Master vê apenas totais | Vê tudo, sem alterar (menos o administrador) |
| Coordenação vê auditoria | Não vê mais |
| Setor é texto solto na ficha | Cadastro único de setores (CEOF, Fisioterapia, CI), dizendo quem usa APAC |

### Três pontos de atenção

1. **APAC por consulta.** No SUS a APAC costuma valer para um paciente e um procedimento por um período (até 3 meses), e não
   para cada consulta. Um número por consulta gasta a numeração rápido e pode dar glosa. Além disso, fisioterapia
   ambulatorial normalmente é faturada por **BPA**. Preciso da resposta das perguntas 1 e 2 antes de programar essa parte.
2. **Comparação com o Python (F6).** Mudar perfis e telas antes do corte faz o Java deixar de ser igual ao Python. A
   comparação passaria a valer só para TXT e importação. Ver pergunta 3.
3. **Conta escondida.** É viável, mas ela acessa dados de saúde. Recomendo registrar o que ela faz (visível só para ela) e
   que o responsável do município saiba que existe uma conta técnica (LGPD).

## 2. Desenho

- **Tipo de usuário** numa tabela nova, fora das tabelas do Penna antigo. A coluna `perfil` atual é mantida e preenchida de
  forma compatível, para dar para voltar ao Python até o fim da convivência.
- **Permissões num lugar só**, conferidas no servidor em toda chamada (telas do Atendimento e `/api` do Penna). Master:
  qualquer gravação é recusada, menos sair e trocar a própria senha.
- **Administrador escondido:** um filtro único usado por listas de usuários, equipe, agendas, filtros, auditoria,
  histórico, relatórios e exportações, com um teste que percorre todas as telas procurando o nome dele. Mensagens como
  "login já existe" não podem denunciá-lo.
- **Envio de faturamento:** cada envio guarda uma cópia dos dados (setor, mês, quem, quando, atendimentos). Enviar de novo
  no mesmo mês manda só o que falta. Atendimento enviado fica travado; o faturamento pode devolver para correção.
- **Número de APAC:** reservado no "Atendido" e devolvido ao estoque se o "Atendido" for desfeito. Sem número disponível,
  o atendimento é gravado mesmo assim e aparece como pendente.
- **Setor sem APAC:** tem a aba de faturamento e envia a produção sem número (o BPA entra depois).
- **Auditoria:** uma tela só, juntando Penna e Atendimento, com filtro por setor, funcionário e período.
- **Tempo real:** as telas da coordenação se atualizam sozinhas a cada poucos segundos.

## 3. Etapas

Cada uma termina com testes e uma demonstração no link de teste. Commit só quando você pedir.

| Etapa | Entrega |
|---|---|
| 1 | Os 5 tipos, permissões no servidor, administrador escondido |
| 2 | Login único e destino de cada tipo; menu conforme o tipo |
| 3 | Cadastro de usuários (faturamento e coordenação, com os limites de cada um) |
| 4 | Visão da coordenação em tempo real |
| 5 | "Enviar faturamento", caixa de recebidos do faturamento e meses anteriores |
| 6 | APAC no "Atendido" (depende das perguntas 1 e 2) |
| 7 | Gerar arquivos separado por setor |
| 8 | Auditoria e histórico únicos, com filtros |

## 4. Respostas do responsável (19/12/2026)

1. **APAC:** fazer só o que for realmente de APAC; o que não se enquadrar não se faz.
2. **Setores:** o CEOF usa APAC. CI e Fisioterapia usam só BPA (**a confirmar**). O envio de APAC ao faturamento **espera**.
3. **Digitador atual** vira funcionário (do CEOF).
4. **Hierarquia:** administrador; faturamento e master; coordenação; funcionário. Quem está acima cria e apaga quem está
   abaixo (o master continua só olhando). Proposta: "apagar" desativa a conta, para o histórico não perder o autor.
5. **Histórico do paciente** continua visível; a coordenação tem, do faturamento, só os dados de faturamento.
6. **Administrador escondido:** conta nova.

Consequência nas etapas: fazer 1, 2, 3, 4, 7 e 8. **Adiar 5 e 6** (envio e número de APAC) até a confirmação sobre o BPA;
a aba "Faturamento" já aparece.

## 5. Ainda em aberto

- **Ordem:** fazer isto agora (a comparação com o Python passa a valer só para TXT e importação) ou só depois do corte?
- **Administradores atuais** do Penna passam a ser o quê? Proposta: faturamento.

## 6. Situação (19/12/2026)

Feitas as etapas 1, 2, 3, 4, 7 (a geração por setor já existia no Penna) e 8, na branch `integracao-atendimento`,
sem commit. CI e Fisioterapia confirmados como só BPA: etapas 5 e 6 feitas para o CEOF. O número só é reservado em tratamentos
que a coordenação do CEOF marcar como APAC (Configurações, "Tratamentos e listas"); de início nenhum é.

**Um número só (decidido em 19/12/2026):** a ficha do Penna no CEOF usa o número reservado no "Atendido", e o "Atendido"
usa o da ficha se ela for digitada antes. O casamento exige o mesmo CPF ou CNS, o mesmo mês de competência e o mesmo
tipo de número; se algum diferir, cada lado reserva o seu. Cada atendimento casa com uma ficha.

Criar o administrador escondido, no servidor (a senha é digitada no terminal):
`docker compose exec -it penna-web java -jar penna-web.jar criar-admin-oculto`

Atenção: quem tem acesso direto ao banco de dados ou aos registros do servidor continua podendo ver a conta.

**Numeração APAC (21/12/2026):** aba do faturamento (e do administrador) para entregar números a um setor: um por linha, com setor e mês.
Linha errada cancela tudo. O destino fica em `atendimento.numero_destino`; o setor usa primeiro os números dele e depois os de qualquer setor.
