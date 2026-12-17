# Plano: módulo Atendimento dentro do Penna, em Java (Spring Boot)

Data: 2026-12-17. Estado: **proposta para aprovação; nenhum código do módulo foi escrito**.
Substitui as versões anteriores (API entre dois sistemas; módulo Django; módulo Python/FastAPI). O motivo da última troca:
o Penna decidiu em 2026-12-07 aposentar todo o Python e usar só Java (`docs/migracao_spring/PLANO_SPRING_BOOT.md`), com o
Python congelado (M-02). Um módulo novo em Python seria refeito depois. BPA continua fora desta etapa.

## 1. Resultado final

- **Um sistema, um banco, um login, um endereço.** O módulo **Atendimento** (Fisioterapia, CI e os próximos setores) vira parte do
  `penna-web` em Java. Mesmo PostgreSQL, mesma sessão de login, mesmo túnel da Cloudflare, caminho `/atendimento`.
- **Sem API entre os dois.** O atendimento é gravado no mesmo banco, na mesma transação; o faturamento já o enxerga.
- **Fluxo mantido:** Atendido → disponível no Penna → (futuro) conferido e faturado; desfazer o Atendido tira da lista.
  Só atendimentos de **2027-01-01** em diante.
- **Visual do FisioViewer** em todo o Penna (Fase 2b).

```
Cloudflare (túnel, 1 endereço) ──► penna-web (Spring Boot)
                                     ├── Fichas / APAC / faturamento     (existente: F2 a F5 prontas)
                                     └── Atendimento (novo, /atendimento) pacientes, fila, agenda, setores
                                              │
                                     PostgreSQL único (tabelas atd_*)
```

## 2. Estado real do Java hoje (conferido)

| Item | Situação |
|---|---|
| Código | `java/penna-nucleo` (Java puro), `penna-web` (Spring Boot), `penna-paridade`; cerca de 21 mil linhas de código e 13 mil de testes |
| Fases do plano do Penna | F2 (núcleo), F3 (banco), F4 (serviços), F5 (servidor web) **feitas**; F6 (paridade com o banco real) **preparada**, falta a sua janela de ensaio no servidor; F7 (corte) e F8 (aposentadoria) **não começaram** |
| Tecnologia | Java 21, Spring Boot Web MVC, Spring JDBC, **Flyway** (`db/migration/V1__esquema.sql`), PostgreSQL, HikariCP, Testcontainers, ArchUnit, Checkstyle |
| Tela | A tela atual é uma página única (`app.js`) falando com `/api/{metodo}`; não há motor de páginas no servidor |
| Produção | O **Python segue em produção**; o Java ainda não foi ao servidor |
| Build local | Java 21 instalado; `./mvnw verify` rodado agora: **BUILD SUCCESS** em cerca de 4 minutos (compila, roda os testes com PostgreSQL de verdade, ArchUnit e Checkstyle; 1.640 testes só no módulo de paridade, sem falhas) |

Consequência: o Atendimento pode ser construído em Java **em paralelo** com a F6, mas só vai a produção **junto com o corte (F7)**.

## 3. Decisões de projeto

1. **Onde fica o código:** novo pacote `br.com.penna.web.atendimento` (`dados`, `servicos`, `web`) dentro do `penna-web`, sem alterar as classes existentes. Reaproveita sessão, usuários, auditoria e a conexão. Regras novas do ArchUnit cobrem o pacote.
2. **Banco:** tabelas novas com prefixo `atd_`, criadas por uma migração nova do Flyway (`V2__atendimento.sql`). Só acrescenta: nenhuma tabela do Penna é alterada, exceto duas colunas novas em `usuario` (perfil e setor de atendimento).
3. **Setor explícito, sem mágica.** O FisioViewer filtrava por setor de forma automática e isso já vazou dados (pego só pelos testes). Aqui **todo método de repositório recebe um objeto `Escopo` como primeiro parâmetro** (um setor, "todos" para o administrador, ou "nenhum"). Uma regra do ArchUnit falha o build se algum repositório não o receber.
4. **Telas do Atendimento no servidor, com Thymeleaf + HTMX** (as telas do FisioViewer se reaproveitam quase inteiras), em `/atendimento`. A tela atual do Penna (`app.js`) fica como está, só com o visual novo. Adiciona uma dependência (`spring-boot-starter-thymeleaf`), com versão fixada no `pom.xml`.
5. **Usuários:** continua a tabela `usuario`. Entram o perfil de atendimento (Administrador, Coordenação, Funcionário), o setor e a lista de agendas ocultas. A coluna `setor` atual do Penna (texto do setor de APAC) **não é reaproveitada**.
6. **PDF** pela biblioteca que o núcleo Java já usa.
7. **Testes:** JUnit com PostgreSQL de verdade (Testcontainers, o Docker já está aqui). Os 124 testes do FisioViewer viram a **lista de conferência**: cada comportamento deles tem de ter teste equivalente.
8. **Python intocado.** Nenhum arquivo Python do Penna muda por causa do Atendimento, então o congelamento e o comparador Python x Java seguem valendo. A migração `V2` só cria tabelas novas e não entra na comparação.
9. **Visual do FisioViewer (2b):** CSS e estrutura da tela atual do Penna aplicados **na cópia do Java** (`static-ficha`). A cópia do Python, que vai ser aposentada, não muda.
10. **FisioViewer atual segue em uso**, na pasta dele, com os pacientes reais, até o módulo provar paridade e os dados serem migrados.

## 4. Fases

| Fase | Entrega | Pronto quando |
|---|---|---|
| **0. Preparação** | Branch `integracao-atendimento` criada; compose com `name: penna`; zip da pasta antiga. **Pendentes:** renomear a pasta para `PENNA` (precisa fechar a sessão que a usa) e apagar a antiga (aguarda seu "pode apagar") | Feito, menos as duas pendências, que não bloqueiam o resto |
| **1. Alicerce** | `V2__atendimento.sql` (setor, listas, paciente, encaminhamento, tratamento, atendimento, evento, retrato da fila, agendas ocultas, colunas do usuário); `Escopo`; repositórios base; regras do ArchUnit | `mvnw verify` verde; teste de isolamento por setor passa em PostgreSQL |
| **2. Entrada e navegação** | Thymeleaf + HTMX em `/atendimento`; casca com o visual do FisioViewer; login pela sessão do Penna; seletor de setor do administrador; marca "Penna Fisioterapia / Penna CI"; permissões por perfil | Cada perfil vê só o que deve |
| **2b. Visual único** | Visual do FisioViewer nas telas atuais do Penna (fichas, APAC, faturamento), sem mudar o que fazem | Penna e Atendimento parecem o mesmo sistema; testes de contrato da tela continuam passando |
| **3. Pacientes e fila** | Cadastro (CPF ou CNS), encaminhamentos, tratamentos, situações, filtros, ficha com histórico, importação das planilhas | Mesmos resultados do FisioViewer nos testes de fila e pacientes |
| **4. Agenda e "Atendido"** | Calendário, agendamento livre, "Atendido" muda a situação na hora, agendas visíveis por usuário | Testes da agenda equivalentes passam |
| **5. Ponte com o faturamento** | Tela **Atendimentos recebidos** no Penna (leitura), só "Atendido" de 2027 em diante; desfazer tira da lista | Marcar Atendido faz o atendimento aparecer na lista do Penna, na mesma hora |
| **6. Dashboard** | Indicadores, gráficos, retrato diário da fila, período padrão de 2027 | Números iguais aos do FisioViewer com a mesma base |
| **7. Relatórios e PDF** | Comprovantes, gerencial, impressões | PDFs gerados no Windows e no Docker |
| **8. Configurações (feita; inclui bairros e anexos do encaminhamento)** | Listas por setor, usuários, auditoria, ajuda e manual | Coordenação só mexe no próprio setor |
| **9. Migração dos dados (feita)** | Ferramenta de carga única do banco do FisioViewer para as tabelas `atd_*`, com conferência de contagens por setor; ensaio em cópia | Mesmo número de pacientes, encaminhamentos e atendimentos por setor |
| **10. Entrega (roteiro pronto: ROTEIRO_ENTREGA_ATENDIMENTO.md; execução só no corte)** | Entra em produção **junto com o corte do Java (F7)**: túnel + Cloudflare Access, backup, CI, manual, roteiro | Roteiro executado; FisioViewer desligado só depois |

As fases 1 a 4 são o núcleo. Da 5 em diante cada uma já é útil sozinha. Cada fase termina com testes passando e demonstração para você. Nada vai ao servidor sem backup e sem aprovação.

## 5. Riscos

- **Dependência do corte do Java:** o Atendimento só chega à produção na F7. Se o corte atrasar, o FisioViewer continua atendendo, sem perda para os pacientes.
- **Não rodar o Java novo no banco de produção antes do corte** (regra M-04 do Penna). Desenvolvimento e ensaio só em cópia ou banco de teste.
- **Reescrita grande** (meses). Mitigação: fases pequenas, paridade medida pela lista dos 124 testes.
- **Vazamento entre setores:** decisão 3, mais teste específico.
- **Dados de pacientes:** nunca no repositório; o `.gitignore` ganha o que o módulo gerar.

## 6. Decisões pendentes

1. **Exceção à regra "feature nova só depois do corte":** o Atendimento é código novo em Java, em pacote próprio, sem tocar no Python nem nas classes existentes. Posso construí-lo agora, em paralelo com a F6?
2. Telas do Atendimento em **Thymeleaf + HTMX** (recomendado) ou dentro do `app.js` do Penna?
3. Nome do módulo: **Atendimento** (já confirmado) e a marca por setor "Penna Fisioterapia / Penna CI" (confirmada).
