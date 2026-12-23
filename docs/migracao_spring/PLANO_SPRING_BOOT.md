# Migração do Penna para Spring Boot: plano detalhado

Data: 2026-12-07. Situação: **perguntas Q-01 a Q-08 respondidas em 2026-12-07; a F0 pode começar quando o responsável mandar. Nenhuma linha de Java foi escrita.**
Base: o código da branch `publicacao` no commit `78e28d8`, as decisões de `docs/ficha_online/DECISOES.md`, o contrato de `docs/secretaria/CONTRATO.md`, `docs/ARQUITETURA.md`, `docs/PENNA_WEB.md` e as regras guardadas ao longo do projeto.

> Este documento não contém dado real de paciente e não deve receber nenhum.

Como ler: os itens com código **M-nn** são regras da migração (para citar). Os itens **Q-nn** são perguntas que só o responsável responde; as **bloqueantes** impedem começar a fase indicada. Cada fase tem **entrada** (o que precisa estar pronto antes), **tarefas**, **saída** (como provar que terminou) e **volta** (como desfazer se der errado).

---

## 0. Opinião antes do plano

O pedido é converter **tudo** para Spring Boot. Dá para fazer, e o plano abaixo faz. Mas a minha opinião sincera, para você decidir com os riscos à vista:

1. **O ganho é de manutenção e de futuro, não de função.** O Penna Web já funciona em Python. A migração não entrega nada novo para quem usa: durante meses, o esforço vai para refazer o que já existe. O ganho real é Java tipado, Spring Security, sessões que não se perdem ao reiniciar, vários processos, e um ecossistema mais comum em órgãos públicos.
2. **O maior risco é o TXT fiscal.** Hoje o TXT sai byte a byte igual ao do programa original, travado por arquivos de referência. Qualquer diferença de um espaço, de acento ou de arredondamento de data vira glosa no SIA. Por isso o plano trata o Python como **oráculo**: o Java só substitui uma peça quando produz **os mesmos bytes** para o mesmo corpus de entradas fictícias.
3. **Spring Boot é servidor web; ele não substitui bem um `.exe` de janela.** O Conversor de produção (`PennaConversor.exe`, Tkinter) e o Beta (pywebview) são programas de desktop. Já está decidido que no fim **todos usam a web** (D-11). Então a proposta é: tudo vira **uma aplicação Spring Boot web**, e os executáveis de desktop são **aposentados**, não convertidos. Até a aposentadoria, o `PennaConversor.exe` continua sendo a produção e **não é tocado** (M-01).
4. **Não migrar e evoluir ao mesmo tempo.** Durante a migração, o Python fica congelado: só correções de erro, cada uma replicada nos dois lados. Feature nova só depois do corte. Sem isso, o alvo anda e a paridade nunca fecha.
5. **Recomendação de ordem:** migrar primeiro o **servidor** (Penna Web e o núcleo que ele usa), cortar o servidor, e só depois aposentar os executáveis. Assim, a produção do faturamento nunca fica sem programa.

Se depois de ler isto você ainda quiser seguir, o plano está pronto para executar fase por fase. A primeira fase (F0) não escreve Java: é preparação e decisões.

> **Decisão do responsável (2026-12-07):** o objetivo final é **aposentar todo o Python e usar só Java**. Isso responde a Q-03 (os executáveis de desktop são aposentados, não convertidos). O Python **não é apagado antes da hora**: ele segue como produção (`PennaConversor.exe`) e como oráculo da paridade até o fim da F7, e só sai na F8, depois de um mês fechado inteiro pela web. Se algum setor não puder usar a web (Q-02), a F8 espera por ele.

---

## 1. Escopo: o que existe hoje e o destino de cada peça

| Peça hoje | Tecnologia | Tamanho aproximado | Destino |
|---|---|---|---|
| Núcleo de regras (`src/penna`: core, config, layout, validation, remittance, reference, numeracao, cards, prontuarios, resumo, secretaria, services) | Python | ~9,7 mil linhas (sem UI) | **Convertido** para Java puro, módulo `penna-nucleo`, sem Spring |
| Penna Conversor de produção (`src/penna/ui`, Tkinter, `PennaConversor.exe`) | Python/Tk | ~3,9 mil linhas | **Aposentado** depois do corte. A função dele já existe na web (menu Conversor Excel) |
| Penna Master (`src/penna/ui/master`, `PennaMaster.exe`) | Python/pywebview | ~2,6 mil linhas | **Aposentado** (já decidido: o Master virou perfil, D-78) |
| Ficha digital: serviços (`ficha/servicos`, `ficha/dados`) | Python | ~3,2 mil linhas | **Convertido** para Java, módulo `penna-web` (serviços + persistência) |
| Penna Web: servidor (`ficha/web`) | FastAPI/uvicorn | ~840 linhas | **Convertido** para Spring Boot (Web MVC + Security + Session) |
| Tela da ficha (`ficha/ui/web`: `app.js`, `pagina.html`, `estilo.css`) | HTML/JS/CSS | ~1,5 mil linhas | **Mantida** como está (arquivos estáticos servidos pelo Spring). Só muda se o contrato da API mudar (ver M-30) |
| Penna Beta (`ficha/ui/janela.py`, `ponte.py`, `PennaConversorBeta.exe`) | pywebview | ~680 linhas | **Aposentado** (a tela é a mesma da web) |
| Relé da Secretaria (`relay/Codigo.gs`) | Google Apps Script | ~455 linhas | **Retirado** (Q-04): não é migrado; a Secretaria usa a web. Continua no ar enquanto o Python estiver em produção e é desligado na F8 |
| Simulador do relé e testes Node (`relay/*.js`) | Node | ~400 linhas | **Mantidos** (testam o relé, não o Python) |
| Banco PostgreSQL (`esquema_pg.py`) | SQL | 12 tabelas | **Mantido igual**: o mesmo banco, as mesmas tabelas, os mesmos dados. Ver M-20 |
| Docker, `atualizar.sh`, deploy pelo GitHub Actions | Docker/bash/YAML | — | **Adaptados** (imagem Java, mesmo nome de serviço `penna-web`) |
| Scripts de build do Windows (`*.bat`, `*.spec`, `installer.iss`) | PyInstaller/Inno | — | **Aposentados** com os executáveis |

Testes de hoje: **647** em `tests` (Conversor e Master), **253** em `tests_ficha` (ficha e web), **11** do relé em Node. Todos têm de ter equivalente no lado Java ou um motivo escrito para não ter (seção 9).

---

## 2. Regras que valem durante toda a migração

Estas regras vêm das decisões já tomadas e não são rediscutidas aqui. Valem para qualquer linha escrita na migração.

### 2.1 Segurança da produção

| Cód. | Regra | Origem |
|---|---|---|
| M-01 | O `PennaConversor.exe` de produção **não muda** até o corte final da fase F8. Nenhum arquivo dele é editado por causa da migração. | D-01, D-02, papéis dos programas |
| M-02 | O Python fica **congelado**: só correção de erro. Toda correção feita no Python durante a migração é replicada no Java **no mesmo dia**, com teste nos dois lados. | Opinião 0.4 |
| M-03 | O Penna Web em Python continua no ar até o Java provar paridade (F6) e passar pelo corte (F7). A volta para o Python é possível até a fase F8. | — |
| M-04 | O banco **nunca é apagado nem recriado**. Antes de qualquer subida do Java contra o banco real: cópia (`pg_dump`). | `atualizar.sh`, LEIA-ME |
| M-05 | Durante a convivência (F6 e F7), o Java **não altera a estrutura do banco**. Qualquer mudança de esquema só depois da F8. | Volta possível (M-03) |

### 2.2 Dados

| Cód. | Regra | Origem |
|---|---|---|
| M-10 | **Dado real nunca entra no repositório**, em teste, documento, log de CI ou conversa com o assistente. O corpus de comparação é **fictício**. | D-05, R-07 |
| M-11 | A comparação Python × Java com dado real (F6) roda **dentro do servidor** e devolve **só contagens** (iguais, diferentes, por tipo), nunca o conteúdo. | R-07 |
| M-12 | O repositório fica **privado antes** de subir qualquer código Java (o histórico antigo tem CPFs e o runner executa código no servidor). | D-04 |
| M-13 | Commits sem `Co-Authored-By` do assistente. | Regra do usuário |

### 2.3 Regras de negócio que o Java tem de reproduzir exatamente

Esta é a lista de conferência das regras que **não podem mudar** na conversão. Cada uma vira pelo menos um teste no lado Java.

**TXT fiscal (APAC-MAG)**
- O TXT sai **byte a byte igual** ao do Python, em **cp1252** (Windows-1252), com as mesmas quebras de linha (`\r\n`), o mesmo nome de arquivo (extensão do mês, por exemplo `.JUN`) e o mesmo cabeçalho.
- O layout do bloco 14 é a ordem dos campos de `ApacBody`; os blocos 06 e 13 e o cabeçalho seguem `layout/`.
- Posição 537 (“sem CPF/Registro Civil”) sempre **`N`** (D-25).
- `Numero_Apac_Anterior` sempre **zerado** (D-39).
- Com CPF e CNS, a ficha manda só o CPF (D-79).
- Sem `penna_config.json` ou com os valores de fábrica, **a geração do TXT fica bloqueada**.
- Comprovante (RELEXP) e demonstrativo (R0201) iguais aos arquivos de referência.

**Validação (motor de regras, RCONSIST)**
- A **ordem das regras** define o `SEQ` do relatório e é preservada.
- **Base ausente desativa a regra**, nunca gera falso positivo.
- Códigos marcados `(HIPOTESE)` só **avisam** até confirmação oficial.
- CPF e CNS válidos, CPF e CNS juntos e raça 99 (códigos 010093 a 010096): **aviso** no Conversor, **erro** na ficha (D-79).
- Erro bloqueante: **nada é gerado**.

**Numeração da APAC**
- Número reservado numa **transação**; nunca dois usuários com o mesmo número (R-08).
- **Nunca reaproveitar** um número depois de enviado ao SIA (P-13); reaproveitar só de ficha descartada antes do envio (D-42).
- Os números do Conversor Excel são **independentes** do estoque da ficha e marcados como usados no controle do servidor (`numeracao_usada.json`, volume `penna_dados`), para nunca saírem duas vezes.
- Dígito verificador (resolvido em 30/10/2026, 721 de 721 números reais): **os 12 primeiros dígitos lidos como número inteiro, módulo 11, com 10 virando 0**. Hoje em `src/penna/numeracao/lista.py` (`dv_confere`). O Java implementa a mesma fórmula na F2 (passo da numeração), com teste de paridade contra o Python e números fictícios cujo dígito é calculado no teste.

**Ficha e perfis**
- Estados: rascunho → pronta → enviada → em conferência → fechada (D-31); ficha enviada só muda se o analista reabrir (D-32).
- Perfis: `digitador` vê só o próprio setor; `analista` vê todos e reabre; `administrador`; `master` vê **só totais** e a API recusa qualquer outra chamada para ele (D-35, D-78).
- Auditoria: quem criou e alterou, e quando (D-36); envios ao Master vão para a auditoria.
- Sem anexos (D-37). Todas as OCIs aceitas (D-38).

**Pacientes e profissionais (importadores)**
- Chave do paciente: CPF, depois CNS, depois nome + mãe + nascimento. Linhas **sem CPF entram**; o CPF vazio é gravado como `NULL`.
- Chave do profissional: CNS, depois CPF, depois nome + CBO.
- Reimportar o mesmo arquivo **não duplica** (idempotente).
- Modo **prévia**: conta tudo e **não grava nada**.
- Relatório e auditoria com **contagens apenas**, nunca dados de pessoas.
- Município pelo IBGE da aba “CEP IBGE CIDADE”, preferindo códigos que começam por `33`.

**Prontuário**
- Só a aba `LISTAGEM`; só as **linhas visíveis** do filtro (`hidden="1"` fica de fora); aviso com mais de 200 visíveis; modelo único (aba DANIELE limpa em `dados/modelo_prontuario.xlsx`).

**Secretaria (se continuar, ver Q-04)**
- Pacote `.penna` exatamente como em `CONTRATO.md`: magia `PENNA1`, cabeçalho JSON autenticado como AAD, nonce de 12 bytes, AES-256-GCM.
- Argon2id com os parâmetros gravados no arquivo (padrão 128 MiB, 4 passadas, 4 faixas), limitados na leitura.
- Só dado agregado sai; células com menos de 5 são agrupadas.
- O relé guarda só o SHA-256 do token.

**Servidor web**
- Login por usuário e senha; senha mínima de 8 caracteres.
- Hash de senha **scrypt** (N=2^14, r=8, p=1, 32 bytes, sal próprio): o Java tem de **ler os hashes que já estão no banco**, senão ninguém entra depois do corte.
- Trava: 5 senhas erradas, 30 segundos, por login.
- Sessão de 120 minutos sem uso; cookie só por HTTPS (`PENNA_COOKIE_SEGURO=1`).
- Porta só em `127.0.0.1`; o HTTPS fica no Tailscale Funnel ou no proxy.
- Rota `/healthz` para o healthcheck do Docker e do deploy.
- Upload por código de envio, download por link da própria sessão; cada sessão só enxerga os próprios arquivos, que somem quando ela termina.
- Limite de envio de 50 MB por arquivo.

---

## 3. Arquitetura alvo

### 3.1 Versões (confirmar na época de começar)

| Item | Escolha | Por quê |
|---|---|---|
| Java | **21 LTS** (Eclipse Temurin) | Suporte longo, records, pattern matching, threads virtuais |
| Spring Boot | **4.2.0** (fixado na F1, em 2026-12-08) | A linha 3.x saiu do suporte gratuito em 06/2026; a 4.0 sai em 12/2026; a 4.2 tem suporte até 12/2027. Spring Framework 7, Jakarta EE 11, JUnit 6 |
| Build | **Maven** (multi-módulo) | Mais comum, mais exemplos, fácil no CI |
| Banco | **PostgreSQL 16** (o mesmo de hoje) | M-05 |
| Migrações de banco | **Flyway** | Versiona o esquema; adota o banco existente sem recriar |
| Pool de conexões | HikariCP (já vem no Spring Boot) | — |

As versões exatas de cada biblioteca são fixadas no `pom.xml` (como hoje no `requirements-web.txt`), nunca “a mais recente” solta.

### 3.2 Módulos

```
penna/                         (repositório)
├── java/
│   ├── pom.xml                (pai: versões fixas de tudo)
│   ├── penna-nucleo/          Java puro, SEM Spring. As regras do src/penna.
│   │   core, config, referencia, layout, validacao, remessa,
│   │   numeracao, fichas (PDF), prontuarios, resumo, secretaria
│   ├── penna-web/             Spring Boot. Serviços da ficha, banco, segurança, API, tela.
│   │   servicos/, dados/, web/, seguranca/, resources/static (app.js etc.)
│   └── penna-paridade/        Ferramenta de linha de comando para a comparação Python × Java (F6)
└── (o Python continua onde está até a F8)
```

**Por que o núcleo sem Spring:** é o mesmo princípio de hoje (`services` não conhece Tk). O núcleo é testado sem servidor, sem banco e sem rede, e não depende da versão do Spring.

### 3.3 Correspondência de pacotes

| Python | Java (`br.com.penna...` (Q-07)) |
|---|---|
| `penna.core` | `nucleo.core` (texto, datas, identificadores, competência) |
| `penna.config` | `nucleo.config` (`penna_config.json`, gate de valores de fábrica) |
| `penna.paths` | `nucleo.caminhos` (pastas vêm de configuração, nunca fixas) |
| `penna.reference` (+ `sigtap`) | `nucleo.referencia` (DBF/ZBF, vigência, SIGTAP por FTP, cache, parser) |
| `penna.layout` | `nucleo.layout` (`ApacBody` vira `record` com a ordem dos campos = layout) |
| `penna.validation` (+ `rules`) | `nucleo.validacao` (interface `Regra`, `RegraItem`, catálogo, motor) |
| `penna.remittance` | `nucleo.remessa` (histórico, comprovante, demonstrativo) |
| `penna.numeracao` | `nucleo.numeracao` |
| `penna.cards` | `nucleo.fichas` (PDF das fichas a partir do modelo `.xlsx`) |
| `penna.prontuarios` | `nucleo.prontuarios` |
| `penna.resumo`, `services.dashboard` | `nucleo.resumo` |
| `penna.secretaria` | `nucleo.secretaria` (pacote, credencial, cofre, relé, fila) |
| `penna.services` (export, validation, files, messages) | `nucleo.servicos` |
| `ficha.dados` | `web.dados` (repositórios JDBC) |
| `ficha.servicos` | `web.servicos` |
| `ficha.web` + `ponte_web.py` | `web.api` (controladores) + `web.seguranca` |
| `ficha/ui/web` | `penna-web/src/main/resources/static` |

A regra de camadas de hoje (`tests/test_arquitetura.py`) vira teste **ArchUnit**: o build falha se um pacote importar de fora da lista permitida, e se o `penna-nucleo` importar qualquer coisa de Spring.

### 3.4 Bibliotecas: o que substitui o quê

| Função | Python hoje | Java | Cuidado |
|---|---|---|---|
| Ler Excel (planilha, BANCO DE DADOS, base, LISTAGEM) | pandas + openpyxl | **Apache POI** (XSSF; leitura em fluxo para o Excel de ~20 mil linhas) | pandas converte tipos sozinho (datas, números como `float`, `NaN`). O POI devolve a célula crua. **Cada coluna precisa da mesma conversão de hoje**, coberta por teste com célula de texto, número, data, vazia e fórmula |
| Linhas ocultas (prontuário) | openpyxl `row_dimensions.hidden` | POI `Row.getZeroHeight()` | Testar com o filtro aplicado de verdade num arquivo fictício |
| Escrever Excel (exportar pacientes) | openpyxl | Apache POI (SXSSF) | — |
| PDF (fichas, prontuários) | reportlab | **OpenPDF** ou **Apache PDFBox** (decidir na F2 com uma prova) | **Fontes:** hoje Calibri e Arial vêm de `C:/Windows/Fonts` e, no contêiner, cai para Helvetica. A Calibri **não pode** ser distribuída na imagem (licença). Usar **Carlito** (métrica igual à Calibri) e **Liberation Sans** (métrica igual à Arial), ambas livres, embutidas no PDF. Isso deixa o PDF do servidor **melhor** que o de hoje, mas **diferente**: a comparação de PDF é visual e de texto, não de bytes (seção 9.3) |
| AES-256-GCM | `cryptography` | JCA (`Cipher "AES/GCM/NoPadding"`) | Etiqueta de 16 bytes no fim; AAD = bytes 0 a 8+H |
| Argon2id | `cryptography`/argon2 | **Bouncy Castle** `Argon2BytesGenerator` | Ler os parâmetros do arquivo e limitar como hoje |
| scrypt (senhas da web) | `hashlib.scrypt` | Bouncy Castle `SCrypt` | Mesmos N, r, p e tamanho; comparar em tempo constante |
| PBKDF2 (portão do Beta) | `hashlib` | — | O portão some com o Beta (aposentado). Não migrar |
| DBF/ZBF (bases do SIA) | leitor próprio (`reference/dbf.py`) | leitor próprio em Java (o de hoje tem ~70 linhas) | Codificação dos DBF (cp850/cp1252): conferir campo a campo |
| FTP do DATASUS (SIGTAP) | `ftplib` | **Apache Commons Net** | Modo passivo; tempo limite; arquivo parcial nunca vira cache |
| ZIP | `zipfile` | `java.util.zip` | — |
| JSON | `json` | Jackson (já vem no Spring) | Ordem das chaves e formato de números no pacote `.penna`: o cabeçalho é **autenticado**, então o JSON tem de sair **byte a byte** igual quando for comparado |
| Banco | psycopg + pool | JDBC + HikariCP, **Spring JdbcClient** (SQL explícito) | **Não usar JPA/Hibernate** na migração: o SQL de hoje é explícito, e trocar por ORM muda comportamento (ver M-21) |
| Sessão | memória do processo | **Spring Session JDBC** (no PostgreSQL) | Resolve o “um processo só” de hoje; sessões sobrevivem a reinício |
| Segurança | código próprio | **Spring Security** | Configurar para o comportamento de hoje, não o padrão do Spring (ver F5) |

### 3.5 A API entre a tela e o servidor

Hoje a página chama `POST /api/<método>` com os argumentos em lista, e o servidor só aceita os métodos de uma lista branca (a `PonteWeb`). São cerca de 60 métodos (ficha, pacientes, números, usuários, importação, Conversor Excel, painel, resumo ao Master, cópia de segurança).

| Cód. | Regra |
|---|---|
| M-30 | **Na migração, o contrato HTTP fica idêntico**: mesma rota `/api/{metodo}`, mesmo corpo, mesma resposta JSON, mesmos códigos de erro, mesma lista branca. Assim o `app.js` **não muda** e a tela não precisa ser retestada do zero. |
| M-31 | Um teste de contrato compara, para cada método da lista branca, a resposta do Python e a do Java para a mesma chamada (seção 9.4). |
| M-32 | Trocar a API por REST “bonita” (`GET /pacientes/{id}` etc.) **só depois da F8**, como projeto separado. |

---

## 4. Estratégia

1. **Python é o oráculo.** Antes de converter uma peça, o Python gera as saídas de referência para um corpus de entradas fictícias. O Java só substitui a peça quando produz o mesmo resultado.
2. **De baixo para cima**, na ordem das dependências: o que não depende de nada primeiro (core), o servidor por último.
3. **Cada fase termina com o CI verde** e com a lista de conferência da fase marcada.
4. **Convivência e corte com volta.** O Java sobe ao lado do Python (outra porta, cópia do banco) antes de assumir o lugar dele.
5. **Uma peça por vez no Git:** um commit (ou PR) por pacote convertido, com os testes dele.

---

## 5. Fases

Estimativas são grosseiras: o tamanho do trabalho depende de quantas horas por semana há para ele, de quem escreve e de quanto o Java já é conhecido. Os números servem para comparar as fases entre si, não como prazo.

### F0. Preparação (sem Java)

**Entrada:** este plano aprovado; respostas das perguntas bloqueantes de F0 (seção 11).

**Tarefas**
1. Tornar o repositório **privado** (M-12) ou recriá-lo limpo, sem o histórico com CPFs.
2. Deixar o CI do Python **verde**: hoje ele falha (o `tests/fixtures/comprovante_referencia.prn` está fora do Git por causa do `*.PRN` no `.gitignore`, e há 10 avisos do ruff). Sem o oráculo verde, não há referência confiável.
3. **Congelar** o Python (M-02): anunciar a data; a partir dela, só correções.
   **Feito: congelado em 2026-12-07** (Q-08). A partir do commit que conserta o CI, o Python só recebe correção de erro, e cada correção também entra no Java e em `paridade/esperado/`.
4. **Montar o corpus fictício** (pasta `paridade/corpus/`, versionada):
   - planilhas do Conversor cobrindo cada código do catálogo de validação (pelo menos uma linha que dispara cada um e uma que não dispara);
   - planilhas com datas em todos os formatos que aparecem (texto, número de série do Excel, vazias), acentos, nomes longos, CEP inválido, CNS provisório, CPF com e sem máscara;
   - arquivos BANCO DE DADOS e base (profissionais) fictícios com os mesmos cabeçalhos dos reais, incluindo linhas sem CPF, repetidas, com CPF inválido;
   - planilha de prontuário com filtro aplicado (linhas ocultas);
   - TXT de numerações de APAC fictícios;
   - bases SIA/SIGTAP: as que já estão em `dados/bases_sia` (públicas).
5. **Gerar as saídas de referência com o Python** para todo o corpus (TXT, comprovante, demonstrativo, relatório de validação em JSON, relatórios de importação, PDF), guardadas em `paridade/esperado/`, com o commit do Python que as gerou.
6. Escrever o **inventário de testes** (seção 9.1): cada um dos 647 + 253 testes com o destino no Java.

**Saída:** CI do Python verde; corpus e saídas de referência versionados; inventário de testes completo; repositório privado.

**Andamento (2026-12-07):**
- [ ] 1. Repositório privado: **com o responsável**.
- [x] 2. CI do Python verde. Foram corrigidos: o `.prn` de referência, os 10 avisos do ruff e a guarda da ficha. Conferido num clone limpo.
- [x] 3. Python congelado (Q-08).
- [x] 4. Corpus fictício em `paridade/corpus/`, com 9 casos e 18 de 26 códigos do catálogo (ver `paridade/README.md`).
- [x] 5. Saídas de referência em `paridade/esperado/`, mais os vetores de DV, CPF e CNS. O CI confere que o Python ainda as gera (`paridade/test_paridade.py`). PDF ainda não: entra com a comparação de PDF (9.3), no passo das fichas da F2.
- [x] 6. Inventário em `paridade/INVENTARIO_TESTES.md`: 900 testes. Destino de cada um: 299 no `penna-nucleo`, 242 no `penna-web`, 292 não migram e 67 dependem de revisão do responsável.

**Volta:** nada a desfazer (nada mudou no produto).

### F1. Esqueleto Java

**Entrada:** F0 pronta; Q-07 respondida (nome dos pacotes).

**Tarefas**
1. Criar `java/` com o `pom.xml` pai (Java 21, versões fixas), módulos `penna-nucleo`, `penna-web`, `penna-paridade`.
2. Ferramentas de qualidade, equivalentes às de hoje:
   - **ArchUnit** (camadas, como `test_arquitetura.py`; o núcleo não importa Spring);
   - **Error Prone** ou **SpotBugs** + regra que **proíbe `catch (Exception e)` genérico** e bloco `catch` vazio (equivalente ao BLE001/S110 do ruff);
   - **Spotless** (formatação), **JaCoCo** (cobertura, sem meta obrigatória no começo).
3. Novo job no GitHub Actions: `mvn -B verify` em `ubuntu-latest`. O job do Python continua.
4. Dockerfile Java em rascunho (multi-estágio: Maven → `eclipse-temurin:21-jre`), **sem** substituir o atual.

**Saída:** `mvn verify` verde no CI com um teste vazio por módulo e as regras de arquitetura ativas.

**Volta:** apagar a pasta `java/` (nada em produção depende dela).

**Andamento (2026-12-08):**
- [x] 1. `java/` com o `pom.xml` pai (Java 21, Spring Boot 4.2.0, versões fixas) e os três módulos, com o wrapper do Maven (`mvnw`).
- [x] 2. ArchUnit (o mesmo mapa de camadas do Python, e o núcleo proibido de usar Spring, banco, rede e tela). Checkstyle no lugar de Error Prone ou SpotBugs: é mais simples e cobre exatamente o BLE001 e o S110 (catch genérico e catch vazio), com o escape `// permitido: IllegalCatch - motivo`. JaCoCo só com relatório. **Spotless ficou para depois**: a formatação automática entra quando houver código de verdade (F2), para não reformatar à toa.
- [x] 3. Job `java` no `ci.yml`, com `./mvnw -B verify` no `ubuntu-latest`.
- [x] 4. `java/Dockerfile` em rascunho (multiestágio, Temurin 21 JRE, uid 10001, healthcheck em `/healthz`). Ainda não foi construído.
- Conferido: `verify` verde, com 17 testes. Também conferi que uma classe errada derruba o build (camada proibida, catch genérico, catch vazio) e que o escape funciona.

### F2. Núcleo puro (`penna-nucleo`)

**Entrada:** F1 pronta.

Ordem obrigatória (cada item só começa com o anterior verde):

| Passo | Pacote | O que conferir antes de seguir |
|---|---|---|
| 2.1 | `core` | Normalização de texto (acentos, maiúsculas, espaços) igual, caractere a caractere, para uma lista de nomes difíceis; datas; CPF/CNS (dígitos, provisório); competência |
| 2.2 | `config` | Lê o mesmo `penna_config.json`; mesmos valores de fábrica; **gate** que bloqueia o TXT com valores de fábrica; gravação atômica |
| 2.3 | `referencia` | DBF/ZBF lidos com os mesmos registros e a mesma codificação; seleção por vigência; SIGTAP: parser com os layouts; FTP com servidor falso nos testes; cache |
| 2.4 | `layout` | **Golden do TXT**: `apac_referencia.txt` byte a byte; nome do arquivo; cabeçalho; blocos 06, 13 e 14; cp1252; `\r\n` |
| 2.5 | `validacao` | Cada regra com os testes de hoje; mesma ordem e mesmo `SEQ`; base ausente desativa; hipótese só avisa; relatório do corpus igual ao esperado (comparação em JSON canônico) |
| 2.6 | `remessa` | Comprovante e demonstrativo byte a byte (golden); histórico de APACs (aviso “APAC já enviada”) |
| 2.7 | `numeracao` | Distribuição por tipo, lista, indefinidos; leitura e gravação do `numeracao_usada.json` **no mesmo formato** (o arquivo do servidor é compartilhado no corte) |
| 2.8 | `fichas` (PDF) | Prova de conceito OpenPDF × PDFBox na primeira semana; depois: mesmo texto por página (extraído), mesma quantidade de páginas, comparação visual com tolerância (seção 9.3) |
| 2.9 | `prontuarios` | Só linhas visíveis; aviso acima de 200; duas páginas por paciente; texto igual ao do Python |
| 2.10 | `resumo` | Agregação, agrupamento de células menores que 5, análises e indicadores iguais em JSON canônico |
| 2.11 | `secretaria` (se Q-04 = continuar) | Pacote `.penna` aberto nos dois sentidos: Java abre o que o Python gerou e o Python abre o que o Java gerou; credencial e cofre idem; vetores fixos (chave, nonce) para comparar bytes |
| 2.12 | `servicos` | `validar_arquivo` e `exportar` de ponta a ponta para o corpus inteiro: saídas iguais às de `paridade/esperado/` |

**Saída:** `penna-paridade` roda o corpus inteiro no Java e compara com `paridade/esperado/`: **zero diferenças** em TXT, comprovante, demonstrativo e relatórios; PDFs dentro da tolerância e revisados a olho (amostra).

**Volta:** nenhuma (nada em produção usa o Java ainda).

**Andamento:**
- [x] 2.1 `core` (2026-12-08): `br.com.penna.nucleo.core` com `Texto`, `Datas`, `Identificadores`, `Competencia` e `Linhas`; cada método cita no Javadoc o nome da função Python. Paridade: `paridade/esperado/vetores/core.tsv` (79 entradas difíceis × 17 funções, gerado pelo Python) e `cpf_cns.tsv` conferidos pelo `CoreParidadeTest`; os testes do Python sobre o core estão portados em `CoreTest`. Conferido também que uma regra quebrada de propósito derruba a paridade.
  - Regras do Python que o Java imita de propósito: o texto conta **caracteres**, não unidades UTF-16; `strip()` tira também o espaço sem quebra (U+00A0); `\d` aceita dígitos de outros alfabetos (`３`, `٣`); o ponto da expressão regular só não casa com `\n`; número vira texto como o `str()` do Python (`12345.0`, `1e+16`).
  - O leitor de planilha (2.12) tem de entregar ao core os mesmos textos que o `pd.read_excel(dtype=str)` entrega hoje.
- [x] 2.2 `config` (2026-12-08): `br.com.penna.nucleo.config` com `Configuracao`, `Fabrica` e `ConfigInvalidaException`; JSON com Jackson 3 (a versão do Spring Boot 4.2, sem trazer o Spring). Paridade: `paridade/esperado/vetores/config/`, 15 arquivos de config fictícios (ausente, quebrado, com BOM, UTF-8 inválido, NaN, chave repetida, número no lugar de texto, seção de tipo errado...) com o que o Python lê, mescla, acusa e escolhe de versão; comparação em JSON, inclusive a ordem das chaves. Testes do Python portados em `ConfiguracaoTest`. Conferido que uma regra quebrada de propósito derruba a paridade.
  - Diferenças de propósito: sem cache global (cada `Configuracao` é imutável; o servidor guarda a instância); quem chama diz onde está o arquivo (a busca ao lado do `.exe` era do programa de mesa); **sem `set_versao_mes`** (só a tela Tk gravava a versão escolhida; se a web precisar, entra com gravação atômica e o mesmo formato do arquivo).
  - Igual ao Python, de propósito: `versao_escolhas` ou `versao_por_mes` que não é mapa faz o Python quebrar; o Java também recusa (exceção), em vez de consertar em silêncio. O texto do motivo de leitura (mensagem do leitor de JSON) é diferente entre as linguagens; só a existência do erro é comparada.
- [x] 2.3 `referencia` (2026-12-08): `br.com.penna.nucleo.referencia` com `Dbf` (DBF e ZBF, cp850), `Tabelas` (busca na ordem do Python: DBF avulso, ZBF, `BACKUP/<mês mais recente>`, e o SIGTAP como reserva), `Vigencia` e `HabilitacoesCnes`; em `referencia.sigtap`, `LayoutSigtap`, `ParserSigtap`, `CacheSigtap` e a interface `BaixadorSigtap`. Novos auxiliares: `core.ComoPython` (strip, fatia, `splitlines`, `zfill`, comparação por ponto de código) e `caminhos.Caminhos` (a instalação antiga do APAC, `PENNA_APAC_DIR`). Paridade: `paridade/esperado/vetores/referencia/` (gerado por `paridade/vetores_referencia.py`): as bases de `dados/bases_sia` inteiras (contagem, hash do conteúdo e amostras), 22 DBF/ZBF estragados de propósito, a árvore `BACKUP`, a vigência, as habilitações do CNES e três ZIP do SIGTAP (um com as quebras de linha que só o Python reconhece). Testes do Python portados em `ReferenciaTest`. Conferido que trocar o `splitlines` ou a codificação derruba a paridade.
  - Diferenças de propósito: o FTP de verdade (Apache Commons Net) fica no `penna-web`; o núcleo só tem a interface `BaixadorSigtap` e as regras de nome e listagem (o ArchUnit proíbe rede no núcleo). O ZIP baixado é gravado em arquivo temporário e renomeado, para um download interrompido nunca virar cache (o Python gravava direto no nome final). Sem cache global: cada `Tabelas` guarda o seu (por caminho e data de modificação), e a lista de candidatos não é memorizada.
  - `referencia` agora depende de `core` (regra do ArchUnit atualizada).
  - Atenção: o `dados/bases_sia/XUPSHA.DBF` versionado tem o CNES 4234316, não o fictício do manifesto. Os vetores não o repetem (o CNES do arquivo é lido do próprio DBF), mas vale conferir se é um CNES real.
- [x] 2.4 `layout` (2026-12-08): `br.com.penna.nucleo.layout` com `CorpoApac` (bloco 14; a ordem de `CAMPOS` é o layout), `Blocos` (06 e 13), `Cabecalho` (01#APAC e checksum), `Txt` (montagem e cp1252 estrito), `NomesArquivo`, `LeituraTxt`, `Planilha`, `Derivados`, `Constantes` e `Colunas`. Paridade: `paridade/esperado/vetores/layout/` (gerado por `paridade/vetores_layout.py`): 47 linhas fictícias difíceis (campo a campo, blocos e o TXT inteiro), 17 listas de linhas prontas (TXT, cabeçalho e checksum, inclusive as que quebram), o cabeçalho e o TXT com cada um dos 15 configs da 2.2, nomes de arquivo, 16 leituras de TXT e, **de ponta a ponta**, as 9 planilhas do corpus: o Java monta o TXT com as mesmas linhas que o pandas entrega e o resultado é igual, byte a byte, ao `esperado/<caso>/saida.txt` (e ao golden `tests/fixtures/apac_referencia.txt`). Testes do Python portados em `LayoutTest`. Conferido que quatro regras quebradas de propósito (o `int()` do checksum, o CPF que não corta, as quebras de linha da leitura, o `?` no lugar do caractere) derrubam a paridade.
  - Diferenças de propósito: o config e a data de geração chegam por parâmetro (o Python lia o config global e a data de hoje); `Txt.exportar` devolve os bytes e quem chama grava; a leitura do `.xlsx` (`carregar_planilha`) e `apacs_sem_numero`, que dependem do Excel e do número da linha, ficam para o 2.12, junto com o leitor de planilha.
  - Igual ao Python, de propósito (a paridade cobra): o checksum usa o `int()` do Python (espaços, sinal, `_`, dígitos de outros alfabetos) e quebra com nº de APAC que não é número; o CPF com mais de 11 dígitos **alarga** o bloco 14 (o validador barra antes); o indicador de destino é o primeiro caractere sem limpar; caractere fora do cp1252 faz a geração falhar (nunca vira `?`). A planilha `09_codigos` do corpus quebra assim no Python (`BAIRRO ŁODZ`); a validação a reprova antes.

- [x] 2.5 `validacao` (2026-12-08): `br.com.penna.nucleo.validacao` com `Validador` (o motor e a lista `DA_LINHA`, na ordem do Python), `RegrasDaLinha` (APAC, textos, datas, paciente, endereço e CID), `RegrasDeProcedimento` (as regras de item, `DO_ITEM`, e a condicionada 0009), `Regra`, `Contexto` (as bases, com `Bases` injetadas, `Fontes` e `Opcoes`), `Consultas` (as consultas às tabelas), `LinhaApac`, `Ocorrencia`, `ResultadoValidacao` e `Catalogo`. Paridade: `paridade/esperado/vetores/validacao/` (gerado por `paridade/vetores_validacao.py`): 89 planilhas fictícias (83 de uma linha difícil cada e 6 de várias linhas) validadas em quatro cenários de bases (fictícias injetadas, vazias, as do projeto e sem SIGTAP), com as mesmas ocorrências, na mesma ordem, com o mesmo `SEQ` e as mesmas regras desativadas. Os vetores disparam os 26 códigos do catálogo; o corpus dispara 18. Também entram o contexto lido das tabelas do projeto (6 competências, com e sem SIGTAP; tamanho e SHA-256 de uma forma canônica), o catálogo, o `isdigit` e o cp1252 conferidos em cada ponto de código e, de ponta a ponta, o `validacao.txt` e as contagens de cada planilha do corpus. Os testes do Python sobre a validação estão portados em `ValidacaoTest`.
  - Diferenças de propósito: o config chega por parâmetro, e o CNES padrão é lido dele na hora do uso, como no Python. A S_CEP não tem cache global, porque o `Tabelas` já guarda cada arquivo. O histórico de remessas entra como um `Supplier`, porque `remessa` é o 2.6. O resultado é um `record` com as ocorrências e as regras desativadas; no Python era uma lista com um atributo a mais.
  - Igual ao Python, de propósito (a paridade cobra):
    - o `str.isdigit()` do logradouro aceita sobrescritos e algarismos circulados, então `8²` e `①` passam;
    - os limites da S_PA passam pelo `int()` do Python (`" 5 "`, `1_0`, `٣`, `-1`), e um `PA_IDADEMX` corrompido desliga também o mínimo;
    - o limite vazio de um par cai no primeiro par equivalente sem os zeros à esquerda;
    - com só uma das bases de habilitação (S_PAHA ou XUPSHA), a 030008 não roda, nem pela lista fixa;
    - o nº de APAC inválido sai com a APAC vazia, o que reinicia o `SEQ`;
    - o CNES padrão não é cortado em 7 dígitos, então um config com CNES maior avisa 030001 em toda linha.
  - Diferença conhecida, fora do alcance dos dados: o Java 21 usa o Unicode 15 e o Python 3.10 o Unicode 13. Dígitos de alfabetos novos (Tangsa, Kawi e Nag Mundari, 30 caracteres) contam como dígito só no Java. Vale também para o `core` desde o 2.1.
  - O `LARGURA_TEXTO` do `layout` virou mapa ordenado: a validação percorre os campos na ordem do Python, e essa ordem decide a das ocorrências. O `Txt.cabeNoCp1252` usa uma tabela calculada uma vez.

- [x] 2.6 `remessa` (2026-12-08): `br.com.penna.nucleo.remessa` com:
  - `Formatacao` (DV, datas, CPF, CEP, CGC e o cp1252 tolerante dos relatórios);
  - `Estabelecimento` (S_SS com o `header` do config no que faltar) e `Referencias` (descrições da S_PA e regras condicionadas da S_PAREGR, lidas uma vez);
  - `Resumo`, `Remessa` (o `remessa.json`, escrito como o `json.dumps` do Python), `Comprovante`, `Demonstrativo` e `Historico` (registro da remessa e `apacsExportadas`, que alimenta o aviso "APAC já enviada").

  Paridade: `paridade/esperado/vetores/remessa/` (gerado por `paridade/vetores_remessa.py`):
  - a formatação para entradas difíceis;
  - o estabelecimento com os 15 configs da 2.2 × 5 S_SS fictícias;
  - as descrições e regras das tabelas do projeto (tamanho e SHA-256);
  - 13 comprovantes e 70 seções do demonstrativo, byte a byte;
  - 7 registros de remessa com o relógio fixo (o que é gravado e o que volta, inclusive a quebra por APAC fora do cp1252);
  - o histórico lido de uma árvore fictícia com os dois layouts de pasta.

  De ponta a ponta, o `comprovante.txt` e o `demonstrativo.txt` das 5 planilhas aprovadas do corpus saem iguais, byte a byte, assim como o resumo do `resultado.json`. Os testes do Python estão portados em `RemessaTest`. As 17 mutações de propósito (formatos, larguras, ordem das regras, layouts do histórico, escape do JSON etc.) derrubam algum teste; duas só caíram depois de ganhar vetor (código com exatamente N dígitos no `com_dv` e sigla curta no comprovante).
  - Diferenças de propósito:
    - o config, as tabelas, a pasta base das remessas e o relógio chegam por parâmetro; o Python usava a pasta padrão do programa e o `datetime.now()`, chamado duas vezes;
    - os relatórios devolvem bytes, e o `gravar` é à parte.
    - Na validação, o `Supplier` do histórico passa a ser `() -> Historico.apacsExportadas(base)`, que nunca lança exceção (pasta ilegível é pulada, como no glob do Python).
  - Igual ao Python, de propósito:
    - o `apacs.txt` e o `remessa.json` usam o fim de linha do sistema (modo texto); os vetores normalizam para `\n`;
    - APAC com dígito de outro alfabeto quebra o registro e deixa o `apacs.txt` vazio, sem o `remessa.json`;
    - no demonstrativo, `Nome_Do_Responsavel` NaN é "verdadeiro" e sai vazio;
    - a S_SS usa o `upper()` completo (`ß` vira `SS`), o config usa só o ASCII;
    - `destino_indicador` que não é texto quebra.
  - Fora da paridade: a busca do `apacs.txt` diferencia maiúsculas como o sistema de arquivos (no Windows, `APACS.TXT` conta nos dois lados).


- [x] 2.7 `numeracao` (2026-12-08): `br.com.penna.nucleo.numeracao` com:
  - `Tipos` (tipo pelo quinto dígito e pelo procedimento principal) e `Indefinidos` (os procedimentos em que o faturamento digita o número);
  - `ListaNumeros` (lê o TXT da Secretaria, com cabeçalho, competência e quantidade, e junta vários arquivos; o arquivo "utilizado(a)" marca os números como já usados);
  - `Controle` (o `numeracao_usada.json`, lido e gravado **no mesmo formato** do Python: `indent=0`, UTF-8, gravação por arquivo temporário e troca);
  - `Distribuicao` (distribui por tipo, reaproveita o número da mesma linha, avisa repetidos, números fora da lista e competência diferente) e `Arquivos.salvarLista`.
  - O `json.dumps` do Python virou `core.JsonPython`, usado também pelo `remessa.json` do 2.6; por isso `numeracao` pode usar o `core` (ArquiteturaTest).

  Paridade: `paridade/esperado/vetores/numeracao/` (gerado por `paridade/vetores_numeracao.py`):
  - tipos e dígito verificador para entradas difíceis;
  - listas lidas de texto e de arquivo (UTF-8 com e sem BOM, cp1252, Latin-1, nomes "utilizado") e juntadas;
  - o `numeracao_usada.json` lido de 24 arquivos (bons, quebrados e de formato estranho), com o que é achado por chave e o que é gravado com o relógio fixo, byte a byte;
  - 32 cenários de distribuição em um ou mais passos (registrar e distribuir de novo).

  Os testes do Python estão portados em `NumeracaoTest`. Das 24 mutações de propósito, 23 derrubam algum teste. Seis só caíram depois de ganhar vetor:
  - chave NaN no controle;
  - par ruim depois de um item bom;
  - número de outro tipo digitado e registrado;
  - mais de 5 linhas no aviso;
  - espaço não ASCII no cabeçalho;
  - título cp1252 que o Latin-1 lê errado.

  A que sobra (não tirar o BOM no `lerArquivo`) é equivalente, porque o `lerTexto` também tira o BOM de cada linha.
  - Diferenças de propósito:
    - o caminho do controle e o relógio chegam por parâmetro; o Python usava a pasta do usuário e o `datetime.now()`;
    - a planilha entra como lista de mapas, com as linhas do Excel à parte; no Python era um DataFrame e o índice.
  - Ficam para o 2.12, junto com a leitura do Excel: `salvar_planilha_numerada`, `carregar_planilha` e `apacs_sem_numero`.
  - Igual ao Python, de propósito:
    - um item do controle que não é objeto nem lista de pares (`5`, `null`) quebra a leitura (TypeError);
    - um par de tamanho errado zera o controle todo (ValueError);
    - chaves que não são texto viram texto, como no `dict(pares)` gravado pelo `json`;
    - NaN é verdadeiro;
    - dígitos de outros alfabetos são aceitos onde o `isdigit` aceita, e quebram onde o `int()` não aceita (`²` no dígito verificador);
    - o controle usa o fim de linha do sistema (modo texto); os vetores normalizam para `\n`.

- [x] 2.8 `fichas` (2026-12-08): `br.com.penna.nucleo.fichas` com **PDFBox** 3.0 (decidido na prova: o mesmo PDFBox extrai o texto e renderiza a página na comparação da 9.3) e as fontes **Carlito** e **Liberation Sans** embutidas em `penna-nucleo/src/main/resources` (OFL, licenças junto). Classes:
  - `PlanilhaXlsx` (o `.xlsx` visto como o openpyxl vê; o POI 5.5 só lê o XML) e `Modelo` (geometria, estilos, mesclagens, realces condicionais, seções e listas do formulário);
  - `TextoFicha` e `NomeArquivo` (formatos e nome do PDF), `Fontes` (nome no PDF, largura do reportlab e quebra de linha);
  - `Conteudo` e `Ficha` (o `montar_ficha`), `Pagina` e `Extras` (o desenho e a escala), `Fichas` (o `exportar_fichas` e o `gerar_ficha_pdf`);
  - `Tela`, a interface do canvas, com duas implementações: `TelaPdf` (o PDF) e `TelaGravada` (só anota as chamadas).

  Paridade: `paridade/esperado/vetores/fichas/` (gerado por `paridade/vetores_fichas.py`):
  - o modelo lido do `.xlsx` em três casos: o enxuto do projeto, ele com um "original" fictício ao lado (`original_ficticio.xlsx`) o original sozinho e um modelo escrito à mão em XML cru (`modelo_estranho.xlsx`, de `paridade/modelo_estranho.py`) com o que o do projeto não exercita: sem margens, `<col>` com intervalo e sem largura, largura que cai no meio no arredondamento, cores `indexed` e `theme` juntas, data fora das células de dados, mesclagem abaixo da última célula e cujo canto herda a borda do fim, e a regra "contém" consultada com o termo no meio do texto. Conferidos larguras, alturas, margens, cabeçalho, tema, cada célula (valor, fonte, cor, alinhamento, fundo, bordas), mesclagens, realces, seções e listas;
  - textos e formatos, as caixas marcadas, a largura e a quebra de 17 textos difíceis em cada uma das 8 fontes, e a tabela de larguras inteira de cada fonte (SHA-256 de todo código de 0 a 0x10FFFF);
  - 86 fichas montadas (41 linhas inventadas e as 45 do corpus): sobrescritas, cobertos, extras, blocos, linhas ocultas, escala e o **desenho chamada a chamada** (contagem e SHA-256; 5 casos com cada chamada);
  - o `exportar_fichas` de uma planilha fictícia de 6 linhas e o `gerar_ficha_pdf` de 3 fichas avulsas (título longo e sem nome), com as chamadas do documento e do desenho, e o `fichas.pdf` de verdade, que o Java compara pela 9.3: mesmo número de páginas, mesmo texto por página e imagem a 100 dpi com tolerância (fora dela, sai uma imagem lado a lado em `target/paridade-pdf/`; `-DargLine=-Dparidade.pdf.imagens=true` grava sempre, para a revisão humana do item 4).

  Os testes do Python estão portados em `FichasTest`, fora as opções de exportação da tela (Tkinter), a busca do modelo no executável e o reportlab ausente. Das 37 mutações de propósito (leitura do `.xlsx`, arredondamentos, cores, larguras, quebra, caixas, ocultação, desenho, escala, título, recorte), 36 derrubam algum teste; 13 só caíram depois de ganhar vetor (o modelo estranho, os realces, o rótulo enorme nos extras e as fichas avulsas). A que sobra (NBSP com a largura do espaço) é equivalente: nas 8 fontes o NBSP aponta para o mesmo glifo do espaço.
  - Diferenças de propósito:
    - fontes: no Windows o Python usa a Calibri e a Arial do sistema; no servidor cairia para a Helvetica. O Java embute a Carlito e a Liberation Sans, de mesma métrica. Os vetores são gerados com elas, então o desenho é o mesmo, número a número;
    - o negrito itálico da Calibri: o Python procura `calibribi.ttf` (o arquivo do Windows é `calibriz.ttf`) e cai para a Helvetica; o Java usa a Carlito Bold Italic;
    - fonte com nome que não é "Arial" vira Carlito (no Python, Helvetica);
    - caractere que a fonte não tem sai como `?` (o reportlab desenha a "caixinha" do glifo 0); a posição e a largura não mudam;
    - o modelo, o "original", o nome do estabelecimento e as descrições da S_PA chegam por parâmetro; a busca do modelo ao lado do executável não foi portada.
  - Igual ao Python, de propósito:
    - a largura do `<col min max>` vale só para a coluna `min` (o openpyxl guarda a dimensão pela primeira coluna do intervalo);
    - um valor NaN na linha interrompe a cópia das colunas; infinito quebra a ficha;
    - o início da validade nos extras sem a coluna do fim na linha quebra (o `list.index` do Python);
    - texto centralizado mais largo que a célula começa antes dela e é cortado pelo recorte: "MASCULINO" no `D12` perde a primeira letra, como no PDF de hoje.
  - Fica para o 2.9 em diante: o prontuário em PDF, que usa as fichas.
- [x] 2.9 `prontuarios` (2026-12-08): `br.com.penna.nucleo.prontuarios`. Classes:
  - `Leitura` (o `leitura.py`: a aba LISTAGEM, a chave do cabeçalho, as linhas ocultas pelo filtro) sobre `XlsxSomenteLeitura`, que reproduz o openpyxl em modo somente leitura: dimensão da aba, linhas puladas e buracos, números (`_cast_number`), datas e durações nas duas épocas (1900 e 1904, com o dia fantasma de 1900), textos compartilhados e em linha, fonética fora, estilos de data embutidos e próprios; apoio em `No`, `Xml`, `Intervalos`, `Numeros`, `FormatosNumericos` e `Datas`;
  - `Conteudo` (o `montar_prontuario`) e `Prontuarios` (modelo, escala das duas páginas, nome do arquivo, `exportar_prontuarios` e o limite de 200 da tela em `muitosPacientes`). O desenho reaproveita `Pagina` e `Modelo` das fichas.

  Paridade: `paridade/esperado/vetores/prontuarios/` (gerado por `paridade/vetores_prontuarios.py`): 48 Excels da LISTAGEM (feitos pelo openpyxl e escritos à mão em XML cru: tipos de célula, épocas, estilos, linhas fora de ordem, sem `r`, repetidas, ocultas com `1` e `true`, dimensão estranha, XML quebrado, aba sem arquivo, outra extensão, arquivo que nem é ZIP), com o `eh_arquivo_de_prontuario` e o `ler_listagem` (pacientes, total e ocultos, ou o tipo do erro); a chave do cabeçalho para todo caractere do Unicode 13 (SHA-256); 24 pacientes montados; o modelo; nomes de arquivo; o desenho chamada a chamada, o progresso e o `prontuarios.pdf` de 3 pacientes, comparado pela 9.3.

  Os testes do Python estão portados em `ProntuariosTest`, fora a tela (Tkinter). Das 29 mutações de propósito (linhas ocultas, cabeçalho, dimensão, buracos, tipos de célula, estilos, épocas, durações, conteúdo, escala, páginas, índice, limite, nome), todas derrubam algum teste; 5 só caíram depois de ganhar vetor ou teste (estilo 0 de data, índice negativo de texto compartilhado, o dia 60 de 1900, duração com fração de milissegundo e página curta que não amplia).
  - Diferenças de propósito:
    - o caminho do modelo e a data de hoje chegam por parâmetro;
    - o Java 21 conhece o Unicode 15, o Python do projeto o 13: os vetores da chave cobrem só o que os dois conhecem;
    - as fontes do PDF vão sem a tabela de ligaduras (`GSUB`): o PDFBox 3 juntaria "ti" num glifo só (some da extração e muda a largura); o reportlab não junta nada. Vale também para as fichas.
  - Igual ao Python, de propósito:
    - uma linha ruim depois da primeira não impede o `eh_arquivo_de_prontuario` (só a primeira linha é lida);
    - "marca combinante" é a do `unicodedata.combining` (classe canônica diferente de zero), não a categoria Mn/Mc/Me;
    - os erros de Excel estragado são os do openpyxl (número inválido, texto compartilhado que não existe, infinito).
- [x] 2.10 `resumo` (2026-12-08): `br.com.penna.nucleo.resumo`. Classes:
  - `Agregacao` (o `agregacao.py`: faixa etária, sexo, município, procedimentos do principal e dos 9 secundários, o agrupamento em duas etapas das células com menos de 5 APACs) e `Resumo` (o resultado, com `comoMapa` e `paraBytes`, o JSON compacto em UTF-8 que o Python manda);
  - `Analise` (o `analise.py`: por procedimento, faixa, sexo e município, a variação percentual e os totais), sobre as linhas como vêm do JSON.
  - No `core`: o `str()`/`repr()` do Python passou das fichas para `ComoPython` (e o `repr` escapa o não imprimível como o Python), o `int()` de texto tem o limite de 4300 dígitos do Python 3.10.7+ e o `JsonPython` ganhou o formato compacto.

  Paridade: `paridade/esperado/vetores/resumo/` (gerado por `paridade/vetores_resumo.py`): a faixa etária em 741 pares (nascimento, competência) com datas e competências estranhas (dígitos árabes, de largura cheia, sobrescritos); 72 resumos comparados **byte a byte** no JSON que vai para a Secretaria (casos inventados, sorteados, as 9 planilhas do corpus e as linhas que o `ler_txt_apac` lê de cada TXT esperado, com mínimo 5 e 1, fusos com meia hora e com segundos, quantidade no limite de 4300 dígitos e além dele); a análise de linhas boas e estranhas (tipos trocados, NaN, infinito, linha que não é dicionário) com os 5 limites de município e os totais com os erros do Python; e a variação percentual em 324 pares.

  Os testes do Python estão portados em `ResumoTest` (o de `test_resumo.py` e o `TestAnalise` de `test_dashboard.py`), fora os da versão do pacote e do envio (ficam para os serviços). Das 30 mutações de propósito (faixas, aniversário, limites, colunas, secundários, agrupamento, ordem, fuso, arredondamentos, rótulos, limites de fatia, totais, divisão exata, JSON compacto e o limite de 4300 dígitos), todas derrubam algum teste; 7 só caíram depois de ganhar vetor ou teste (idade de 130 anos, "ﬀ" no sexo, a ordem por ponto de código entre municípios em dígitos de largura cheia e matemáticos, "Outros" negativo e a variação entre inteiros grandes). Uma 31ª era código morto e saiu.
  - Diferenças de propósito:
    - o relógio (`agora`) chega por parâmetro; sem ele, `OffsetDateTime.now()`;
    - os erros do Python sobre JSON estranho viram exceções do Java (`AttributeError` = `ClassCastException`, `TypeError` = `UnsupportedOperationException`, `OverflowError` = `ArithmeticException`, `ValueError` = `NumberFormatException`).
  - Igual ao Python, de propósito:
    - quantidades e somas são inteiros sem limite (`BigInteger`), e a variação entre inteiros divide o valor exato com um arredondamento só;
    - `0-0` contra uma base negativa dá `-0.0`; o `str()` de `None`, `True`, listas e dicionários vira rótulo do mesmo jeito.

- [x] 2.12 `servicos` (2026-12-09): `br.com.penna.nucleo.servicos`, `layout.PlanilhaExcel` e o novo pacote `xlsx`. Classes:
  - `xlsx`: o leitor de `.xlsx` do 2.9 saiu de `prontuarios` e virou público (`XlsxSomenteLeitura`, `DatasExcel` e auxiliares), com a regra do ArchUnit atualizada. Ganhou o modo do pandas: a dimensão da aba é descartada (`reset_dimensions`), a extensão não é conferida (o pandas entrega o conteúdo, não o nome) e a célula de erro vem como `CelulaErro`.
  - `PlanilhaExcel` (o `carregar_planilha`): o `pd.read_excel(dtype=str, keep_default_na=False)`: erro vira vazio, número de valor inteiro vira inteiro, tudo passa pelo `str()` do Python, cabeçalho vazio vira `Unnamed: n` e repetido ganha `.1`, `.2` (com a igualdade do Python: `True == 1`), linhas completadas até a largura da maior, colunas esperadas que faltam entram vazias e as linhas em branco saem mantendo a linha do Excel (posição + 2).
  - `Servicos` (`validar_arquivo`, `resolver_sigtap`, `converter_excel_para_txt`, `exportar`, `texto_regras_desativadas`), `Mensagens`, `Arquivos`, `PlanoExportacao`, `ResultadoExportacao`, `PlanilhaValidada` e `Ambiente`.

  Paridade: `paridade/esperado/vetores/servicos/` (gerado por `paridade/vetores_servicos.py`): a leitura de 48 Excels (feitos pelo openpyxl e escritos à mão: cabeçalhos estranhos, tipos de célula, linhas em branco, dimensão declarada errada, abas, XML quebrado), os textos do fim da exportação (765 combinações) e os arquivos. De ponta a ponta, `validarArquivo` + `exportar` sobre as 9 planilhas do corpus geram o relatório de validação, o TXT, o comprovante e o demonstrativo **byte a byte** iguais aos de `paridade/esperado/<caso>/`. Os testes do Python estão portados em `ServicosTest` (`test_servicos.py`, o fluxo de `test_exportacao_opcoes.py` sem a tela e o `resolver_sigtap` de `test_sigtap_automatico.py`).

  Mutações de propósito: 42; todas derrubam algum teste. A revisão achou três divergências que as mutações não alcançavam, hoje com vetor: coluna com números e booleanos misturados (o pandas reaproveita o primeiro valor igual), BOM e aspas no começo do primeiro cabeçalho, e aba de gráfico antes da planilha (o openpyxl a pula; vale também para a LISTAGEM dos prontuários). Três só caíram depois de ganhar vetor (vários vazios no fim da linha, cabeçalho `Unnamed` antes do literal, `True` e `1` no cabeçalho); uma era código morto (o `NaN` numérico já falha na leitura da célula) e saiu; uma é equivalente (linhas em branco no fim somem no filtro de qualquer jeito).
  - Diferenças de propósito: o config, as pastas, o relógio e as bases chegam por `Ambiente` (o Python lia globais); `exportar` recebe a planilha já lida; o aviso de falha da remessa usa a mensagem da exceção do Java (a do Python não tem equivalente). `parse_dropped_path(s)` é arrastar-e-soltar do desktop e não foi migrado.
  - Só roda no Windows quando compara textos com caminhos (os vetores trazem `\`).

### F3. Banco (`penna-web/dados`)

**Entrada:** F2 até 2.7 pronta (os serviços dependem de numeração e validação).

**Tarefas**
1. **Flyway, versão 1 = o esquema de hoje**, copiado de `esquema_pg.py` sem nenhuma mudança (12 tabelas, os mesmos índices, as mesmas restrições, `UNIQUE` do CPF permitindo vários `NULL`).
2. Configurar `baselineOnMigrate` para que o Flyway **adote** o banco que já existe sem recriá-lo, e `validateOnMigrate` ligado. Na convivência, o Flyway **só valida** (M-05).
3. Um teste compara o esquema criado pelo Flyway com o criado pelo `esquema_pg.py` (consultando o `information_schema` dos dois): colunas, tipos, nulos, padrões, índices, restrições. Diferença = teste vermelho.
4. Repositórios com SQL explícito (`JdbcClient`), um por tabela, com as mesmas consultas do `ficha/dados/pg.py` e de cada serviço.
5. Testes com **Testcontainers** (PostgreSQL 16 real dentro do teste, no CI). A variante SQLite dos testes de hoje **não** é migrada (o desktop será aposentado).
6. **Transações:** mapear cada `with con:` / `commit` do Python para `@Transactional` no mesmo ponto. Atenção especial às escritas que hoje usam `BEGIN IMMEDIATE`: no PostgreSQL, o `ficha/dados/pg.py` transforma isso em `BEGIN` mais `pg_advisory_xact_lock(TRAVA_ESCRITA)`. O Java usa **a mesma trava, com o mesmo número**, para que Python e Java nunca escrevam ao mesmo tempo durante a convivência (é o que garante a reserva de número de APAC sem repetição).

**Saída:** esquema idêntico comprovado por teste; repositórios cobertos; teste de concorrência (duas reservas de número ao mesmo tempo nunca dão o mesmo número).

**Feito (F3, parcial; o resto entra junto com cada serviço da F4):**
- `V1__esquema.sql` = `MIGRACOES_PG[0]` byte a byte (mais a `esquema_versao` do Python com a versão 1, para o Python adotar um banco criado pelo Flyway). `Banco.migrar`: `baselineOnMigrate` (versão 1) + `validateOnMigrate`.
- Comparação do esquema: em vez de dois bancos no teste, o Python grava as consultas ao catálogo e as linhas que o PostgreSQL devolveu (`python -m paridade.gerar_banco`, precisa do Docker, grava `paridade/esperado/vetores/banco/esquema.json`); o Java roda as mesmas consultas no esquema do Flyway e compara (tabelas, colunas, restrições, índices, gatilhos, função). Também testa: migrar duas vezes não muda nada; banco criado pelo Python é adotado (BASELINE) sem perder dados; a auditoria só recebe acréscimos.
- `Escrita` = `transacao(con)` com a mesma trava (`pg_advisory_xact_lock(7001)`). `Auditoria` e `Numeros` (estoque) em `JdbcClient`, com `JsonPython.linha` (`json.dumps(sort_keys=True)`) para o texto da auditoria. Teste de concorrência: 12 fios reservando 60 números nunca repetem (mutação: sem a trava o teste fica vermelho).
- Os demais repositórios (usuário, paciente, ficha, lote etc.) entram na F4, cada um com o seu serviço, para a consulta nascer junto da regra que a usa.
- Desvio: Testcontainers usa `postgres:17-alpine` (a imagem já presente na máquina), não a 16 do plano. Anotar para decisão do dono.

**Volta:** nenhuma em produção.

### F4. Serviços da ficha (`penna-web/servicos`)

**Entrada:** F3 pronta.

Ordem: `normalizacao` → `auditoria` → `configuracao` → `usuarios` (hash scrypt compatível) → `catalogo`, `cids`, `programas` → `profissionais` → `pacientes` → `estoque` (números) → `fichas` → `validacao` → `exportacao` (lote, TXT e Excel da ficha) → `importador` (numerações) → `importador_banco` → `importador_profissionais` → `painel` → `resumo_master`.

Para cada serviço:
- todos os testes de `tests_ficha` dele convertidos;
- regras de perfil (o digitador só vê o setor; o master só totais) testadas **no serviço**, não só na tela;
- auditoria gravada nos mesmos pontos e com o mesmo conteúdo;
- importadores: prévia não grava; reimportar não duplica; linhas sem CPF entram com `NULL`; relatório só com contagens (os 20 + 12 testes de hoje).

**Teste de compatibilidade de senhas:** usuários criados pelo Python (hash scrypt no banco) entram no Java com a senha certa e são recusados com a errada; e o contrário.

**Feito (F4, primeira parte):** `normalizacao` (vetores do Python, 291 casos), `configuracao`, `usuarios` (scrypt via BouncyCastle 1.84, hash cruzado Python↔Java por vetor; revisor Opus: espaços Unicode, perfil nulo e senha com surrogate corrigidos), `programas`, `profissionais`, `pacientes` (testes portados de `test_pacientes.py`), com a auditoria nos mesmos pontos. Segunda e terceira partes: `estoque` (importar, reservar, liberar, enviar, situação; 15 testes, inclui concorrência) e `fichas` + `validacao` (25 testes). Dentro da transação da ficha, o estoque usa as variantes `reservarCom`/`liberarCom` (sem abrir outra transação): um `SemNumero` capturado numa transação aninhada do Spring marcaria a de fora para desfazer, e a ficha precisa gravar como rascunho. Os testes de ficha validam com bases vazias (só o CEP de exemplo): a conferência com o SIGTAP real (`catalogo.pacote`) fica para quando o catálogo for portado. Faltam: `catalogo` e `cids` (dependem do SIGTAP local, ausente no repositório), `exportacao`, importadores, `painel`, `resumo_master`. Diferença conhecida: `Escrita` aninhada não existe (nenhum chamador aninha).

**Saída:** os 253 testes da ficha (menos os do SQLite e os do Beta, listados no inventário) passando no Java; o corpus da ficha (pacientes, fichas, lotes fictícios) gera no Java o mesmo TXT e o mesmo Excel que no Python.

**Volta:** nenhuma em produção.

### F5. Servidor web (`penna-web/web` e `seguranca`)

**Entrada:** F4 pronta.

**Tarefas**
1. Controlador `POST /api/{metodo}` com a **mesma lista branca** da `PonteWeb`; método fora da lista = mesma resposta de erro de hoje.
2. `POST /api/enviar` (upload com código), `GET /api/arquivo/{codigo}/{nome}` (download só da própria sessão), `GET /healthz`, `GET /` (página).
3. **Spring Security configurado para o comportamento de hoje:**
   - login próprio (não o formulário padrão do Spring);
   - trava de 5 erros por 30 segundos por login;
   - sessão de 120 minutos sem uso; troca do código de sessão ao entrar (fixação de sessão);
   - cookie `HttpOnly`, `Secure` (se `PENNA_COOKIE_SEGURO=1`), `SameSite`;
   - os mesmos cabeçalhos de hoje (middleware `cabecalhos` do `servidor.py`): `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, `Cache-Control: no-store`;
   - a proteção contra CSRF de hoje: cookie `SameSite=Strict` mais o cabeçalho próprio da página (`_exigir_pagina`: sem ele, 403 "Chamada recusada."). Reproduzir exatamente isso e **desligar o CSRF padrão do Spring**, que exigiria mudar o `app.js` (M-30);
   - `FORWARDED_ALLOW_IPS` → `server.forward-headers-strategy` só para o proxy local.
4. Sessão no banco (Spring Session JDBC): tabela própria, criada pelo Flyway **numa versão separada** que só **acrescenta** tabelas (não muda as de hoje; M-05 continua valendo).
5. Arquivos temporários por sessão, apagados ao encerrar (como hoje).
6. Limite de 50 MB por arquivo (`spring.servlet.multipart.max-file-size`).
7. Variáveis de ambiente com **os mesmos nomes** de hoje (`PENNA_DATABASE_URL`, `PENNA_COOKIE_SEGURO`, `PENNA_SESSAO_MINUTOS`, `PENNA_LIMITE_ENVIO_MB`, `PENNA_PERMITIR_PRIMEIRO_ACESSO`, `PENNA_PORTA`), para o `docker-compose.yml` e o `.env` do servidor continuarem valendo.
8. Comando `criar_admin` (hoje `python -m ficha.web.criar_admin`): vira um modo de linha de comando do próprio JAR.
9. Conversor Excel na web: as mesmas telas e chamadas (`conversor_*`), usando o `penna-nucleo`.
10. Dockerfile final: usuário sem privilégios (uid 10001, como hoje), os mesmos volumes e caminhos (`/config`, `/var/penna`, `/app/dados/remessas`, `/app/dados/sigtap_cache`), healthcheck em `/healthz`, limite de memória da JVM (`-XX:MaxRAMPercentage`), fontes Carlito e Liberation instaladas.

**Pastas do servidor Java (ligação da ponte, `Pastas`, `AmbienteDoServidor` e `MontagemDaPonte` em `penna-web`).** Reproduzem o Python rodando no Docker, com variáveis novas, todas opcionais: `PENNA_APP_DIR` é a pasta do programa com `dados/` (bases SIA, modelos da ficha e do prontuário; padrão: a pasta de trabalho ou a primeira acima dela que tem `dados/bases_sia`; no Docker, `/app`), e dela saem `dados/remessas` (se não der para criar, `~/Penna/remessas`) e `dados/sigtap_cache`; `PENNA_CONFIG_DIR` é onde fica o `penna_config.json` (padrão: a pasta de trabalho, `/config` no Docker; ausente ou ruim = valores de fábrica, sem derrubar a partida); `PENNA_DADOS` é a pasta gravável com o `numeracao_usada.json` do Conversor Excel (padrão: `LOCALAPPDATA/PennaConversor` se `LOCALAPPDATA` existir, como o `Dockerfile` define `/var/penna`, senão `~/PennaConversor`); `PENNA_APAC_DIR` (já existia no Python) continua apontando a instalação do APAC-MAG. O config é lido uma vez na partida (o cache por processo do Python); o estabelecimento (S_SS com o `header` do config no que faltar), as descrições da S_PA e o controle da numeração são relidos a cada uso; os modelos da ficha e do prontuário são lidos no primeiro uso e guardados. O download do SIGTAP usa o FTP do DATASUS pelo cliente `ftp://` do próprio Java.

**Saída:** teste de contrato (seção 9.4) com zero diferenças para todos os métodos da lista branca; teste da tela no navegador (Playwright ou manual guiado) passando pelos fluxos principais (seção 9.5); imagem Docker sobe com o mesmo `docker-compose.yml` mudando só o `build`.

**Volta:** nenhuma em produção.

**Feito (F5):** camada HTTP (`web/`), ponte com os 59 métodos e as regras de perfil (`ponte/`), ambiente real (`Pastas`, `AmbienteDoServidor`), `--criar-admin` e teste de ponta a ponta com login real. Decisões: sessões em memória e filtro próprio (sem Spring Security nem Spring Session), como o Python de hoje; `Secure`, `HttpOnly` e `SameSite=Strict` no cookie. Revisão Opus: corrigidos o vazamento de SQL na tela, a senha do banco no log, a memória da trava de login e o cookie morto no duplo clique. Decididas pelo responsável (2026-12-09): o digitador **não** vê totais de outros setores em `resumo_master` (sem prévia, envios nem resumo enviado); `definir_tema` e `definir_competencia` passam a exigir **administrador** (diferem do Python: aparecem como diferença na F6 ; na página do Java o botão de tema some e a competência vira só leitura para os demais perfis, únicas diferenças aceitas no `app.js`, listadas em `PaginaTest`); envios sem cota (como o Python); testes de banco voltam ao PostgreSQL 16. Ficam abertos: `estado` remonta o ambiente a cada chamada; `java/Dockerfile` ainda rascunho; FTP do SIGTAP sem teste de rede real.

### F6. Paridade com o banco real (convivência, sem usuários no Java)

**Entrada:** F5 pronta; Q-05 respondida (janela de ensaio).

**Tarefas**
1. No servidor, criar um **segundo banco** (`penna_ensaio`) a partir do `pg_dump` mais recente. O banco de produção não é tocado.
2. Subir o Java **em outra porta** (por exemplo `127.0.0.1:8001`), **sem Funnel**, apontando para `penna_ensaio`.
3. Rodar no servidor a ferramenta `penna-paridade` contra os dois sistemas (Python em `penna_ensaio`-cópia e Java), comparando:
   - leitura de cada tela (listas de fichas, pacientes, painel, números) por perfil;
   - geração de TXT de lotes reais: bytes iguais;
   - login dos usuários reais (com a senha **digitada por você**, não guardada);
   - importação em **modo prévia** dos arquivos reais: contagens iguais.
4. A ferramenta imprime **só contagens** e a lista de métodos com diferença (M-11). Nada de dado sai do servidor.
5. Toda diferença vira um teste com dado **fictício** que a reproduz, é corrigida no Java, e a rodada recomeça.

**Saída:** duas rodadas seguidas com **zero diferenças**; o responsável usa o Java (porta 8001, só no servidor) por pelo menos uma semana em ensaio com os fluxos do dia a dia.

**Volta:** desligar o contêiner de ensaio e apagar o banco `penna_ensaio`.

### F7. Corte do servidor

**Entrada:** F6 pronta; data marcada fora do período de fechamento de competência (Q-05); todos avisados.

**Passo a passo do dia do corte**
1. Avisar os usuários: o site fica fora por até 30 minutos.
2. `./atualizar.sh --so-backup` (cópia do banco); copiar também os volumes `penna_remessas` e `penna_dados`.
3. Anotar o commit do Python em uso.
4. Parar o `penna-web` Python (`docker compose stop penna-web`).
5. Subir o Java no lugar dele (mesmo nome de serviço, mesma porta, mesmos volumes, mesmo `.env`, mesmo `config/`): acrescentar `COMPOSE_FILE=docker-compose.yml:docker-compose.java.yml` ao `.env` e rodar `./atualizar.sh --forcar`. Para voltar, apagar a linha e rodar `docker compose up -d --build`.
6. Esperar `healthy`.
7. Teste de fumaça (lista na seção 10), com um usuário de cada perfil.
8. Reabrir o acesso (o Funnel já aponta para a mesma porta).

**Durante as 4 semanas seguintes**
- As sessões e o banco são do Java; o esquema **não muda** (M-05).
- A imagem Python fica guardada (`penna-web:python-<commit>`) para a volta.
- Toda falha é registrada; falha grave = volta.

**Volta (se precisar):** parar o Java; subir a imagem Python guardada com o mesmo `docker-compose`. Como o esquema não mudou, o Python lê o banco do jeito que o Java deixou. As sessões abertas caem (as pessoas entram de novo). As tabelas de sessão do Java ficam no banco sem atrapalhar.

### F8. Aposentadoria

**Entrada:** 4 semanas sem volta; aprovação do responsável.

**Tarefas**
1. Os setores passam a usar o Conversor Excel **da web** no lugar do `PennaConversor.exe` (conferir antes que todos têm acesso; ver Q-02).
2. Depois de um mês fechado inteiro pela web, aposentar o `PennaConversor.exe`, o Beta e o Master; arquivar os instaladores.
3. Retirar o Python do repositório (ou mover para uma branch de arquivo), o CI do Python e os scripts de build do Windows.
4. Só agora: liberar mudanças de esquema (Flyway V3 em diante) e a API REST (M-32).
5. Atualizar `README.md`, `ARQUITETURA.md`, `PENNA_WEB.md`, `LEIA-ME_SERVIDOR.txt` e o workflow de deploy.

**Volta:** até o passo 2, o `.exe` continua instalado nos PCs.

---

## 6. Deploy durante e depois da migração

| Momento | O que o `deploy.yml` faz |
|---|---|
| F1 a F5 | Job `testes` (Python) como hoje **mais** o job `mvn verify`. O deploy continua subindo o **Python** (o Java ainda não vai ao servidor). |
| F6 | Igual; o contêiner de ensaio do Java é subido **à mão**, nunca pelo deploy automático. |
| F7 em diante | O deploy sobe a imagem Java. O `atualizar.sh` continua igual (o serviço chama `penna-web`; o healthcheck é o do Docker). O `docker compose build` passa a compilar com Maven dentro da imagem. |
| F8 | Sai o job do Python. |

O rollback automático do deploy continua valendo (volta ao commit anterior e refaz a imagem). No corte (F7), a volta para o Python é **manual** (seção F7), porque troca a tecnologia inteira.

Atenção ao tempo de build: a imagem Java com Maven demora mais que a do Python. Usar cache das dependências do Maven numa camada própria do Dockerfile (como hoje o `requirements-web.txt`), e conferir o `timeout-minutes: 20` do job de deploy.

---

## 7. Riscos e como cada um é tratado

| # | Risco | Chance | Efeito | Como é tratado |
|---|---|---|---|---|
| 1 | TXT com diferença de 1 byte (acento, espaço, data) | Alta sem cuidado | Glosa no SIA | Golden byte a byte; corpus que cobre cada campo; paridade com lotes reais (F6) |
| 2 | Leitura de Excel diferente do pandas (datas como número, `NaN`, texto com espaço, fórmulas) | Alta | Validação e TXT errados | Conversão por coluna documentada e testada com todos os tipos de célula (F2.1, F2.12) |
| 3 | Hash de senha incompatível | Média | Ninguém entra depois do corte | Teste com hashes gerados pelo Python (F4); ensaio de login real (F6) |
| 4 | Números de APAC repetidos por erro de transação | Baixa | Grave (APAC duplicada) | Teste de concorrência (F3); paridade do estoque (F6); `numeracao_usada.json` no mesmo formato |
| 5 | PDF com texto fora do lugar (fontes) | Alta | Ficha feia, não inválida | Carlito/Liberation; comparação visual com tolerância e revisão humana (9.3) |
| 6 | Python e Java divergem porque alguém corrigiu só um lado | Média | Paridade nunca fecha | Congelamento (M-02); a paridade roda no CI a cada push |
| 7 | Migração longa demais e abandonada no meio | Média | Dois sistemas para manter | Fases que entregam algo sozinhas; F0 a F5 não tocam a produção; dá para parar em qualquer fase sem prejuízo |
| 8 | Mudança de esquema impede a volta | Baixa | Volta impossível | M-05: esquema congelado até a F8 |
| 9 | Diferença de comportamento do Spring Security (CSRF, cookies, redirecionamentos) quebra a tela | Média | Tela não funciona | Teste de contrato (9.4) e teste da tela no navegador (9.5) |
| 10 | Memória: JVM no PC servidor junto com o PostgreSQL | Média | Servidor lento | `MaxRAMPercentage`, limite no compose, medida no ensaio (F6) |
| 11 | Dado real vazar em log de CI ou na conversa | Baixa | Grave (LGPD) | M-10, M-11; logs do Java sem dado de pessoa (revisão nos pontos de `log`) |
| 12 | Relé do Google: cliente Java fala diferente do Python | Média | Setores sem envio | **Eliminado:** o relé foi retirado (Q-04), não há cliente Java para ele |

---

## 8. Estimativa (grosseira)

| Fase | Esforço relativo | Observação |
|---|---|---|
| F0 | Pequeno | Depende mais de decisões que de código; o corpus fictício é a parte maior |
| F1 | Pequeno | — |
| F2 | **Grande** (~40% do total) | O núcleo concentra as regras; validação, layout e PDF são as partes mais longas |
| F3 | Médio | Esquema é cópia; o trabalho é nos testes e nas transações |
| F4 | Grande (~25%) | Muitos serviços, cada um com perfis e auditoria |
| F5 | Médio | Segurança é a parte delicada |
| F6 | Médio, **em calendário** | Precisa de dias de uso real em ensaio |
| F7 | Pequeno, **um dia** | Mais o mês de observação |
| F8 | Pequeno | Depende da adoção pelos setores |

Em ordem de grandeza: são cerca de 14 mil linhas de Python a reescrever (o JS da tela fica), mais os testes. Para uma pessoa trabalhando em parte do tempo, **meses**, não semanas. Não dou um número fechado porque não sei quantas horas por semana há para isso nem quem vai escrever o Java (Q-01).

---

## 9. Testes

### 9.1 Inventário

Planilha (ou tabela neste repositório) com uma linha por teste de hoje: arquivo, nome do teste, o que ele garante, **destino** (classe de teste Java, “coberto por teste de contrato”, ou “não migra” com o motivo). Motivos aceitos para não migrar: teste de tela Tkinter, de janela pywebview, do portão do Beta, da variante SQLite, do Master desktop. Os 45 arquivos de `tests` e os 19 de `tests_ficha` entram todos no inventário. Nenhum teste some sem uma linha dizendo por quê.

### 9.2 Comparação de saídas (paridade)

- `penna-paridade` roda o corpus no Java e compara com `paridade/esperado/`:
  - TXT, comprovante, demonstrativo: **bytes**;
  - relatórios (validação, importação, painel, resumo): **JSON canônico** (chaves ordenadas, números normalizados);
  - PDF: seção 9.3.
- Roda no CI a cada push, de F2 até F8.

### 9.3 PDF

1. Mesmo número de páginas.
2. Mesmo texto por página (extraído com PDFBox nos dois), na mesma ordem.
3. Comparação de imagem (renderizar a 100 dpi) com tolerância; as diferenças acima do limite geram uma imagem lado a lado para revisão humana.
4. Uma amostra impressa e conferida por quem usa a ficha antes do corte.

### 9.4 Contrato da API

Para cada método da lista branca, com usuários fictícios de cada perfil, a mesma sequência de chamadas é feita no Python e no Java (cada um com seu banco fictício igual); as respostas são comparadas em JSON canônico, campos de data e identificadores gerados normalizados. Inclui as chamadas **proibidas** (o master chamando `listar_fichas`, o digitador pedindo outro setor): a recusa tem de ser igual.

### 9.5 Tela

Os fluxos principais no navegador, por perfil: entrar e sair; buscar paciente, criar, conferir; criar ficha, salvar, mudar de estado, reabrir; reservar número; gerar lote e baixar TXT; importar Excel (prévia e gravar); importar profissionais; Conversor Excel (planilha → TXT, PDF, prontuário); painel; resumo ao Master; usuários. Automatizar com Playwright se der tempo; senão, roteiro manual com caixa de marcar.

### 9.6 Propriedades (testes gerados)

Com **jqwik**: validação de CPF e CNS, normalização de texto e formatação de campos do TXT testadas com milhares de entradas aleatórias, comparando com o resultado do Python gerado em lote (arquivo de vetores).

---

## 10. Lista de conferência do corte (dia da F7)

- [ ] Cópia do banco feita e com tamanho coerente; volumes `penna_remessas` e `penna_dados` copiados
- [ ] Imagem Python guardada com etiqueta e comando de volta escrito
- [ ] `docker compose ps`: `penna-web` (Java) `healthy`, `db` `healthy`
- [ ] Entrar com um usuário de cada perfil (administrador, analista, digitador, master)
- [ ] Senha errada 5 vezes trava por 30 segundos
- [ ] Digitador vê só o próprio setor; master só vê totais
- [ ] Buscar paciente por CPF, por nome, por mãe
- [ ] Abrir uma ficha existente; salvar sem mudar nada; a auditoria registra
- [ ] Reservar um número de APAC; o número é o próximo esperado
- [ ] Gerar o TXT de um lote de teste e comparar os bytes com o gerado pelo Python no ensaio
- [ ] Conversor Excel com a planilha fictícia do corpus: TXT igual ao esperado
- [ ] Download e upload funcionam; o arquivo de outra sessão é recusado
- [ ] Painel e resumo ao Master abrem
- [ ] `/healthz` responde; o deploy automático reconhece a saúde
- [ ] Acesso pelo endereço do Funnel, de fora (celular)

---

## 11. Perguntas para o responsável

| Cód. | Pergunta | Bloqueia | Opções |
|---|---|---|---|
| **Q-01** | **Quem vai escrever e manter o Java?** Só o assistente, você, ou outra pessoa? Já conhece Java/Spring? | F1 | **Respondida em 2026-12-07: o próprio responsável** escreve e mantém. Consequência: bibliotecas simples e conhecidas, cada commit explicado, nada “mágico” do Spring sem comentário |
| **Q-02** | **Os setores que usam o `PennaConversor.exe` têm acesso à web** (internet estável e login)? Sem isso, a aposentadoria do `.exe` (F8) não acontece e ele fica em Python por tempo indeterminado. | F8 | **Respondida em 2026-12-07: sim, todos.** A F8 não tem bloqueio de acesso |
| **Q-03** | Confirma que os executáveis de desktop são **aposentados** e não convertidos (opinião 0.3)? A alternativa, um Java de desktop (JavaFX) ou um Spring Boot rodando em cada PC, dobra o trabalho e contradiz D-11. | F0 | **Respondida em 2026-12-07: aposentar.** Todo o Python sai na F8; fica só Java |
| **Q-04** | **Canal da Secretaria (relé no Google, pacote `.penna`, cofre):** com todos na web, os setores e a Secretaria passam a usar o mesmo servidor, e o relé deixa de ser necessário. Migrar o relé para Java ou **retirá-lo** e fazer o painel da Secretaria dentro da web? | F2.11 | **Respondida em 2026-12-07: retirar o relé.** O painel da Secretaria passa a ser um perfil dentro da web; a F2.11 (pacote `.penna`, credencial, cofre) não é migrada e o relé sai na F8 |
| **Q-05** | Qual é o período do mês em que **não pode** haver mudança no servidor (fechamento da competência, envio ao SIA)? | F6, F7 | **Respondida em 2026-12-07: sem restrição.** O Penna Web ainda não está em produção, então o ensaio e a troca do servidor podem ser em qualquer dia. A restrição de datas vale só para a F8, quando os setores deixam o `PennaConversor.exe` (esse sim é produção) |
| **Q-06** | Dígito verificador da APAC no Java. | F2 | **Respondida em 2026-12-07: feito em Java.** Correção: ele **não** estava pendente; a fórmula foi confirmada em 30/10/2026 (ver “Numeração da APAC” na seção 2). O Java reproduz a mesma fórmula, com paridade |
| **Q-07** | Nome dos pacotes Java (aparece em todo arquivo): `br.gov.rj.mendes.saude.penna`, `br.com.penna` ou outro? Depende de quem é o dono do código (ponto em aberto também na FAPERJ). | F1 | **Respondida em 2026-12-07: `br.com.penna`** |
| **Q-08** | O congelamento do Python (M-02) é aceitável? Durante a migração, pedidos novos (como o importador de profissionais) ficam para depois do corte. | F0 | **Respondida em 2026-12-07: sim, congelar.** Só correções de erro, replicadas nos dois lados; pedidos novos ficam para depois do corte |

---

## 12. Resumo em uma tela

1. **F0**: repositório privado, CI do Python verde, Python congelado, corpus fictício e saídas de referência.
2. **F1**: esqueleto Maven com as regras de arquitetura e o CI.
3. **F2**: núcleo em Java puro, peça por peça, até o corpus inteiro sair igual.
4. **F3**: o mesmo banco, adotado pelo Flyway sem mudança.
5. **F4**: serviços da ficha, com senhas compatíveis.
6. **F5**: servidor Spring com a mesma API, a mesma segurança e o mesmo Docker.
7. **F6**: ensaio no servidor com cópia do banco real, só contagens saindo.
8. **F7**: corte num dia, com volta pronta por quatro semanas.
9. **F8**: aposentar os executáveis e o Python.

Em nenhuma fase antes da F7 a produção muda. Em nenhuma fase o assistente vê dado real.
