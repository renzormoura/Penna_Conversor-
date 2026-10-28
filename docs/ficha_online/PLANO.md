# Penna Ficha / Penna Web: plano de ação

Versão 1, 2026-10-28. Complementa `DECISOES.md` (o que foi decidido) e `PENDENCIAS.md` (o que falta decidir ou receber).
Os códigos **D-nn** são decisões do usuário; **R-nn**, recomendações do assistente; **P-nn**, pendências.

> **Estado em 2026-10-28:** as Fases 1 a 3 foram construídas por trás do portão de senha (D-71, D-74): núcleo, tela, geração do TXT/Excel/PDF e a entrada no Conversor beta. **Falta** calibrar o dígito verificador com números reais, importar o Excel real, o piloto (Fase 4) e todo o servidor/web (Fase 5). Veja `GUIA_FICHA.md`, seção 5, para o que ainda não foi comprovado.

> **Regra 1 (D-01):** nada do que já existe é alterado. O Penna Conversor, o Penna Master e o relé continuam como estão. Tudo abaixo **acrescenta**.

---

## 1. Objetivo

Substituir a digitação de cada paciente no Excel por uma **ficha digital** com o mínimo de digitação possível. A ficha guarda os dados num banco, gera o TXT da APAC, atualiza o Excel e, mais adiante, alimenta o painel da Secretaria no celular.

**Palavra-chave do projeto: eficiência**: escrever o menos possível, no menor tempo possível. Medida de partida: de 5 a 10 minutos por ficha para um iniciante (D-64).

## 2. Escopo

**Dentro (entrega da versão instalada: a ficha como acréscimo do Conversor, em versão beta de piloto):**
1. Banco de pacientes, alimentado pelo Excel gigante e pelas próprias fichas.
2. Busca do paciente por CPF, CNS, nome e nome da mãe, com confirmação.
3. Ficha com autopreenchimento e validação enquanto se digita.
4. Todas as OCIs, a partir da tabela SIGTAP que o projeto já tem.
5. Numeração automática da APAC por faixa.
6. Lista de fichas (abrir, editar, estados).
7. “Gerar”: TXT + Excel atualizado + fichas em PDF.
8. Resumo para o Master pelo caminho que já existe.
9. Auditoria.

**Depois da aprovação (Penna Web, no servidor):** servidor da Secretaria, acesso por navegador e celular, fluxo completo do analista (lote, conferência, correção, fechamento), painel da Secretaria, integrações oficiais (CADSUS e outras).

**Fora, por decisão:** anexos (D-37), BPA e outros tipos de produção (a estrutura deve permitir, mas não será feito agora), acesso a sistemas oficiais antes da fase final (D-22).

## 3. Arquitetura

### 3.1 Visão em camadas

```
 ┌───────────────────────────────────────────────────────────┐
 │  TELA (HTML/CSS/JS)    a mesma nas duas versões          │  R-01
 ├───────────────────────────────────────────────────────────┤
 │  TRANSPORTE            versão instalada: ponte da janela │
 │                        versão web: HTTP (API JSON)       │
 ├───────────────────────────────────────────────────────────┤
 │  SERVIÇOS  (busca, ficha, numeração, exportação, importador, resumo)
 ├───────────────────────────────────────────────────────────┤
 │  DOMÍNIO   (Paciente, Ficha, Faixa, Número, Lote, ...)    │
 ├───────────────────────────────────────────────────────────┤
 │  DADOS     (repositório)   SQLite agora │ PostgreSQL no servidor
 └───────────────────────────────────────────────────────────┘
        reaproveita, SÓ PARA LEITURA, o que já existe:
        penna.layout · penna.validation · penna.reference (SIGTAP)
        penna.cards · penna.resumo · penna.secretaria (relé)
```

**Por que assim:** quando chegar a fase web, troca-se só o **transporte** e o **banco**. O domínio, os serviços e a tela continuam. Em Tkinter, a tela seria descartada (R-01). O Master já prova que a janela HTML funciona nos PCs.

### 3.2 Onde fica o código novo e como ele entra no Conversor (D-02, D-03, R-12)

- Pasta própria na raiz do repositório: `ficha/` (código), `tests_ficha/` (testes) e `docs/ficha_online/` (documentos). O código novo **importa** `penna.*`, nunca o contrário.
- **A ficha vive dentro do Conversor**, mas por **acréscimo**. O Conversor ganha **um único ponto de entrada**, no mesmo estilo da seção “Secretaria de Saúde” que já existe: um bloco novo na janela, com um botão que abre a **ficha numa janela própria** (a mesma janela HTML do Master). A forma exata do ponto de entrada está em P-20.
- **Pontos de contato com o Conversor existente** (a lista completa e fechada; qualquer outro arquivo é proibido):
  1. `src/penna/ui/app.py`: **um método novo** (`_construir_ficha`) e **uma linha nova** em `__init__` que o chama. **Nenhuma linha existente é alterada ou removida.**
  2. `Conversor.spec`: acrescentar os arquivos novos (`ficha/`, página HTML) à lista do executável **beta**.
  3. Um **interruptor** novo na configuração (`ficha_habilitada`, desligado por padrão). Desligado, a janela fica **idêntica** à de hoje.
- **Isolamento de falhas:** o código da ficha só é carregado quando se clica; qualquer erro lá dentro vira uma mensagem dentro da ficha e **não afeta** o Conversor.
- **Executável beta:** durante o piloto, a ficha só existe num **Conversor beta separado**. O `PennaConversor.exe` de produção, em uso, **não muda** até a aprovação (D-12, R-12).
- Se um dia for **inevitável** mexer em algo compartilhado (por exemplo, uma função do layout), a regra é: mudança **só aditiva**, com a suíte atual passando, e **aprovação explícita** do usuário, registrada como nova decisão em `DECISOES.md`.

### 3.3 O que se reaproveita do Conversor (somente leitura)

| Parte existente | Uso na ficha |
|---|---|
| `penna.layout` (`exportar_txt`, colunas, nomes de arquivo) | Gerar o TXT **com o mesmo código** do Conversor, para sair idêntico |
| `penna.validation` (regras APAC-MAG) | Mostrar os erros enquanto se digita, com as mesmas regras |
| `penna.reference` (SIGTAP: `S_PA`, `S_PAPA`, `S_PAREGR`, `S_PAHA`) | Catálogo de procedimentos e OCIs, compatibilidades, exigências |
| `penna.cards` | Fichas em PDF (hoje um PDF único com todas) |
| `penna.resumo` + `penna.secretaria` | Resumo agregado para o Master pelo relé, sem mudar o contrato |

## 4. Modelo de dados (conceitual)

| Entidade | O que guarda |
|---|---|
| **Paciente** | CPF, CNS, nome, nome da mãe, nascimento, sexo, raça, etnia, nacionalidade, situação de rua, endereço (CEP, logradouro, número, complemento, bairro, município/IBGE), telefone, e-mail, prontuário, data da última atualização, origem do dado |
| **Ficha** (atendimento) | Número da APAC, tipo, competência, validade, setor, estado (D-31), **cópia dos dados do paciente no momento** (para o TXT antigo poder ser regerado igual), procedimento principal e secundários (código, CBO, quantidade), CIDs, profissional executante, solicitante, autorizador, datas, quem criou e alterou |
| **Faixa** | Setor, mês de referência, UF, ano, quinto dígito, número inicial e final, próximo número, ativa |
| **Número da APAC** | Número, ficha, estado: livre → reservado → **enviado (travado)**; descartado volta a livre se não foi enviado (D-42) |
| **Lote** | Setor, competência, estado, quem enviou, arquivos gerados (nome e resumo de verificação) |
| **Profissional** | Nome, CNS, CPF, CBO, CNES, equipe |
| **Catálogo** | Procedimentos e **pacotes de OCI** (principal + secundários exigidos e compatíveis), derivados do SIGTAP |
| **Usuário e perfil** | Login, setor, perfil (setor, analista, final, administrador) |
| **Auditoria** | Quem, quando, qual ficha, o que mudou (antes e depois). Só se acrescenta, nunca se apaga |
| **Configuração** | CNES, órgão emissor e demais padrões do estabelecimento |

**Decisão de desenho importante:** a ficha guarda uma **cópia** dos dados do paciente no instante em que foi gerada. Se o endereço do paciente mudar depois, o TXT de um mês fechado continua regerável idêntico.

## 5. Os campos da ficha: o que o digitador escreve (D-24, D-63, R-09)

Classificação **provisória** das 83 colunas da planilha do Conversor. Confirmar com a planilha real e com o faturamento.

| Origem | Colunas | Quem preenche |
|---|---|---|
| **Vem do cadastro do paciente** (busca por CPF) | `Cpf_Paciente`, `Cns_Paciente`, `Nome_Paciente`, `Nome_Da_Mae`, `Data_Nascimento`, `Sexo`, `Raca`, `Etnia`, `Nacionalidade`, `Situacao_De_Rua`, `Cep`, `Logradouro`/`Rua`, `Numero_Endereco`, `Complemento`, `Bairro`, `Telefone`, `Email`, `No_Prontuario`, `Nome_Do_Responsavel` | **Ninguém**, só confere. Paciente novo: digita **uma vez** |
| **Derivadas do endereço** | `Codigo_Municipio`, `IBGE`, `Nome_Municipio`, `Codigo_Logradouro` | O programa (do CEP e do município) |
| **Padrão do estabelecimento ou do setor** | `Cnes_Solicitante`, `Cnes_Executante`, `Cod_Orgao_Emiss`, `Motivo_Saida`, `Carater_Atend`, `Servico`, `Classif`, `Cnes_Terceiro` | Ninguém (configuração) |
| **Calculadas** | `Numero_Apac` (faixa), `Numero_Apac_Anterior` (sempre zerado, D-39), `Inicio_Validade`/`Fim_Validade` (da data e da regra de validade vigente), competência, `Quantidade` (padrão do procedimento) | O programa |
| **Vêm do profissional escolhido** | `Nome_Profissional`, `Cns_Executante`, `Cbo`, `Equipe`, `Equipe_Area`, `Medico_*` (solicitante), `Autorizador_*` | Escolhe numa lista (o último usado já vem marcado) |
| **O digitador escolhe/escreve** | **1)** CPF (ou nome/mãe, na busca) · **2)** a **OCI** ou o procedimento · **3)** a **data** do atendimento (hoje por padrão) · **4)** o **profissional** (último usado por padrão) · **5)** quais procedimentos **secundários** foram feitos (o pacote vem marcado; desmarca o que não foi feito) · **6)** CID, só quando a regra exigir | **Pessoa** |
| **Raros** | `Cnpj_Fornecedor`, `Num_Nota_Fiscal`, `Data_Identificacao`, `Data_Alta_Obito`, `Cid_Causas_Assoc` | Campo escondido, abre se precisar |

**Tela “Nova ficha”, pensada para teclado e velocidade:**
1. Uma caixa de busca com foco automático. Aceita CPF colado (com ou sem pontos), CNS ou nome. **Enter**.
2. Se a busca for por nome, lista de candidatos (nome, mãe, nascimento). **Enter** escolhe.
3. Cartão do paciente com todos os dados e a data da última atualização: **“Está tudo certo”** (Enter) ou **“Corrigir”** (edita no lugar). Paciente que não existe: formulário mínimo.
4. Atendimento: OCI (os mais usados no topo), data, profissional, secundários marcados.
5. Painel lateral com os **erros ao vivo** (as regras do Conversor) e o número da APAC já reservado.
6. **Ctrl+Enter** salva e abre a próxima ficha **com procedimento e profissional repetidos** (modo lote, para quem digita tudo em um dia só).

**Meta a validar no piloto (hipótese, não promessa):** paciente que já existe, **até 1 a 2 minutos**; paciente novo, **até 4**. O programa registra o tempo de cada ficha.

**CEP:** o projeto não tem uma base de CEP. Sem custo, ela se **forma sozinha** a partir dos endereços já existentes no Excel gigante (CEP → logradouro, bairro e município) e cresce a cada ficha.

## 6. Numeração da APAC

**Estrutura conhecida (manual do SIA, **antigo**; os valores do quinto dígito mudaram):** 13 dígitos = **UF** (2) + **ano** (2) + **quinto dígito** (1) + **sequência** (7) + **dígito verificador** (1). O estado define a série; o faturamento recebe por mês (D-40).

**O que ainda se desconhece (D-43, P-05):** os valores atuais do quinto dígito (os arquivos de teste e as notas do DATASUS usam 7 e 9) e a fórmula exata do dígito verificador (módulo 11 segundo as fontes, com pesos a descobrir).

**Como descobrir sem dado de paciente:** o usuário envia cerca de **20 números de APAC reais** (só os números, mais o setor e o tipo). O assistente testa as fórmulas candidatas contra eles. A fórmula que acertar todos vira teste automático.

**Funcionamento planejado:**
1. O administrador cadastra a **faixa** do mês: setor, mês, quinto dígito, início e fim (D-41).
2. Ao **salvar a ficha como “pronta”**, o programa reserva o próximo número **dentro de uma transação** do banco, calcula o dígito verificador e grava. Dois usuários ao mesmo tempo nunca recebem o mesmo número (R-08).
3. Ficha **descartada antes de enviada** devolve o número (D-42).
4. Ficha **enviada**: o número fica **travado para sempre** (P-13).
5. Aviso quando restarem poucos números na faixa; bloqueio quando acabar.
6. O programa confere que o número está na faixa do setor e que não existe no histórico de remessas (o Conversor já guarda esse histórico).

**Decisão sobre a versão instalada (D-14, D-15; recomendação R-13):**
Várias pessoas do mesmo setor podem digitar, e cada PC tem **seu próprio banco**. Para não haver número repetido, a faixa do setor é **dividida** entre os PCs (opção B do usuário). Como a versão final é **web e de acesso pela internet** (D-15), a opção de usar o servidor na rede interna foi descartada.

**Meu parecer:** a divisão da faixa funciona, mas gera três custos que desaparecem na web: (1) cada PC guarda **seu próprio cadastro de pacientes**, que passa a divergir dos outros; (2) alguém precisa **dividir e acompanhar** as faixas à mão; (3) a Secretaria **não enxerga nada** de forma central. Por isso recomendo (R-13) que a versão instalada seja **piloto** (um ou poucos PCs, um setor, uma faixa inteira para eles) e a **liberação para todos só pela web**.

**Se mesmo assim for liberada para todos:** regras mínimas para a divisão: cada PC recebe um **subintervalo fixo** cadastrado pelo administrador; o PC **recusa** números fora do subintervalo; o administrador confere no fim do mês o uso de cada subintervalo e **redistribui** o que sobrou.

## 7. Servidor e acesso (fase web)

### 7.1 Preparação do equipamento (pode ser feita **já**, em paralelo, pelo TI)

Tudo gratuito, em equipamento existente (D-13, D-50):
- **Hardware:** SSD (mínimo de 256 GB) para o sistema e o banco; **segundo disco** para backup; 8 GB de RAM ou mais.
- **BIOS:** ligar **automaticamente quando a energia voltar** (“Restore on AC Power Loss: Power On”). Isso resolve as quedas sem alguém religar.
- **Nobreak:** com cabo de comunicação ao servidor, para ele **desligar sozinho com segurança** quando a bateria estiver acabando.
- **Sistema:** Ubuntu Server LTS (sugestão; gratuito, estável), instalação mínima, atualizações de segurança automáticas, firewall ligado, acesso remoto só por chave.
- **Banco:** PostgreSQL local (R-04).
- **Relógio sincronizado** (essencial para a auditoria).
- **Backups:** cópia diária do banco para o segundo disco, **cifrada**, e uma cópia semanal para fora da máquina. **Teste de restauração** uma vez por mês (backup que nunca foi restaurado não vale).
- **Criptografia do disco inteiro:** exige digitar a senha a cada reinício, o que conflita com “religa sozinho”. Ficam as opções: confiar na segurança física da sala da Secretaria + permissões do sistema + backups cifrados (**minha sugestão**), ou criptografar o disco e aceitar religar manualmente. **Decisão do TI.**

### 7.2 Acesso pela internet (D-15, D-56)

**Resposta à pergunta do usuário: sim, dá para o servidor ficar no PC da Secretaria e pessoas de outros lugares usarem.** O que se precisa resolver é **como o servidor fica alcançável de fora** e **como se protege**. Os setores não estão na mesma rede (D-56), então a rede interna não basta.

O que decide a escolha (pendência **P-09**): a ligação de internet da Secretaria tem **IP público fixo**, ou é compartilhada (CGNAT)? Quem controla o **roteador e o firewall**? A prefeitura tem um **domínio** e quem altera o DNS dele?

| Opção | Como funciona | Custo | Observação |
|---|---|---|---|
| **A. Domínio da prefeitura + IP público** | Um nome (por exemplo `penna.…gov.br`) aponta para o IP público; o firewall da prefeitura encaminha **só a porta do site** para o servidor; certificado HTTPS gratuito (Let’s Encrypt) | 0 | **A mais simples e sem custo**, se houver IP público e o TI da prefeitura (que pode ser você) liberar a porta. Exposição direta: pede a proteção da seção 8 |
| **B. Cloudflare Tunnel (+ Cloudflare Access)** | O servidor “sai” para a Cloudflare, sem abrir porta no firewall; a Cloudflare ainda põe uma camada de login na frente | 0 em teoria | **Exige um domínio inteiro** apontado para a Cloudflare. Um subdomínio de `gov.br` **não serve** no plano gratuito (a delegação de subdomínio é recurso pago, segundo a documentação oficial). Ou seja: precisaria de um domínio próprio, que **tem custo anual**, o que conflita com “custo zero” (D-13). O plano gratuito cobre até 50 usuários; **confirmar** nas páginas oficiais |
| **C. DNS dinâmico gratuito + porta aberta** | Um nome gratuito (de um serviço de DNS dinâmico) aponta para o IP, mesmo que mude | 0 | Funciona sem domínio da prefeitura; ainda exige **porta aberta** e IP público |
| **D. VPN própria (WireGuard)** | Instalada no servidor; cada pessoa instala um aplicativo e entra | 0 | Seguro, mas **instalar em 50 pessoas** é o mesmo trabalho que o projeto quer evitar. Bom só para **poucas pessoas** (a Secretaria no celular) |
| **E. Tailscale** | VPN gerenciada | 0 só em uso pessoal | **Não serve:** plano gratuito limitado a poucos usuários e a uso não comercial |

**Minha sugestão (a confirmar com P-09):** **A** (ou **C**, se a prefeitura não tiver domínio) para todos os usuários, **com as proteções abaixo**, e **D** como plano B para a Secretaria. Se P-09 mostrar que **não há IP público**, a única saída sem custo seria D para todos ou pagar um domínio para usar a opção B.

**Proteções mínimas para expor o servidor (R-05):**
- Só **a porta do site (HTTPS)** fica visível. Banco de dados, acesso remoto ao servidor e qualquer painel de administração **nunca** ficam expostos à internet.
- **Limite de tentativas** de login e **bloqueio automático** de endereços que erram senha em excesso.
- Sessão que expira; senha forte obrigatória; **segundo fator** (código no celular) para o analista e o administrador.
- Servidor sempre **atualizado**; sistema e programa rodando com o **menor privilégio** possível.
- **Registro (log) de acessos** guardado e revisado.
- Uma **separação** entre o servidor e o restante da rede da Secretaria, para que uma invasão do servidor não chegue aos outros computadores (o TI da prefeitura define como).
- Aviso e plano de resposta caso haja suspeita de vazamento: quem avisar, em quanto tempo, quem desliga o servidor.

> Este é o **ponto de maior risco do projeto**: dados de saúde identificados, num computador, acessíveis pela internet. Não é impeditivo, mas só deve ir ao ar depois de a seção 8 estar feita e de a gestão ter dado ciência por escrito (P-08).

### 7.3 Oracle (ideia do usuário)

Avaliada em R-04: serve, se for, como **destino de cópia de segurança cifrada**. Não como banco principal. Motivos: limites gratuitos que as fontes divergem e podem mudar, risco de instâncias inativas serem recolhidas, conta pessoal, e dados de saúde fora do país. Antes de qualquer uso, conferir os termos vigentes na página oficial da Oracle.

## 8. Segurança e LGPD

O sistema passa a guardar **dados identificados de pacientes**. Isso muda o modelo atual (o Master só vê agregados). Medidas planejadas:

- **Acesso mínimo (D-35):** o setor vê só as fichas dele; o analista vê todas; o master final vê só totais.
- **Auditoria (D-36):** registro de quem viu, criou e alterou, que só recebe acréscimos.
- **Senhas:** guardadas com Argon2id (o projeto já usa); tempo de sessão; bloqueio após tentativas erradas; o administrador revoga acessos (D-54).
- **Dados em repouso:** permissões do sistema, backups cifrados e, nos PCs com a versão instalada, a pasta de dados protegida (BitLocker, se disponível).
- **Dados em trânsito:** HTTPS mesmo na rede interna.
- **Minimização (R-06):** cada setor só tem os pacientes que atende.
- **Registro para a LGPD:** o projeto já tem `docs/LGPD.md`; ele precisa ser **atualizado** para refletir a guarda de dados identificados.
- **Pendência de governança (P-08):** hoje não há responsável nomeado pelos dados. Recomendo **obter por escrito a ciência do Secretário** (que é quem decide sobre os dados) e **indicar um encarregado**. A confirmação do enquadramento legal deve vir do jurídico ou da procuradoria da prefeitura, não do assistente.

## 9. Dados de amostra e o Excel gigante (D-05, R-07)

**Regra:** o assistente **não lê dados reais**. Para desenvolver ele precisa de **formato**, não de pessoas.

O que o usuário envia (todas as amostras podem ser **inventadas**):
- O **cabeçalho** das colunas do Excel gigante, mais **5 linhas fictícias** com o mesmo tipo de problema que existe na base real.
- Cerca de **20 números de APAC reais** (só o número, o setor e o tipo; sem dado do paciente).
- A **lista de OCIs e procedimentos** que o município faz.
- Um **exemplo de faixa** recebida do estado (o texto, sem dado pessoal).
- A lista dos campos que cada setor **preenche à mão** hoje.

**Importador do Excel gigante (roda só na máquina do usuário):**
1. Lê o arquivo e **não o altera**.
2. Normaliza (CPF só com dígitos, CEP, datas, nomes sem acento para busca).
3. Junta **por paciente** (CPF/CNS); quando houver dados diferentes para a mesma pessoa, vale o **mais recente** e o histórico fica guardado.
4. Devolve um **relatório de qualidade só com contagens**: total de linhas, pacientes únicos, sem CPF, CPF inválido, CNS inválido, datas inválidas, CEP inválido, duplicados com dados divergentes.
5. Gera, **na máquina dele**, uma lista de revisão para ele corrigir à mão o que for preciso (nunca enviada ao assistente).

## 10. Fases, entregas e cronograma

**Realismo (importante):** a meta de **um mês para todo o processo** (D-12) **não é realista** para o escopo completo (ficha + servidor + web + painel + todos os fluxos). O que considero **plausível em cerca de quatro semanas**, com as condições abaixo, é a **versão instalada aprovada em um setor piloto** (R-11). Os números são **estimativa minha, com incerteza de uns 50 %**, e só valem se:
- as amostras (seção 9) chegarem **na primeira semana**;
- houver **um setor piloto** disponível a partir da semana 3;
- a fórmula do dígito verificador for descoberta com os exemplos;
- a resposta de P-01 (arquitetura) vier **antes de começar a Fase 1**.

| Fase | Quando (estimativa) | Entrega | Pronto quando |
|---|---|---|---|
| **0. Alinhamento** | Semana 1 | Respostas de P-01 a P-05, amostras, escolha entre A, B ou C. Em paralelo, o TI prepara o servidor (7.1) | Pendências bloqueantes resolvidas |
| **1. Núcleo (sem tela)** | Semanas 1 a 2 | Esquema do banco; importador; busca; faixas e numeração com dígito verificador; catálogo de OCI do SIGTAP; **ficha → linhas → TXT** com o código do Conversor; saída Excel; auditoria | Testes passando; **TXT da ficha idêntico ao do Excel equivalente** em dezenas de fichas fictícias; 20 mil linhas importadas em tempo razoável |
| **2. Tela** | Semanas 2 a 3 | Janela HTML com login, nova ficha, lista, gerar, faixas (administrador), configurações | Fluxo completo feito no teclado, testado numa janela real com capturas de tela |
| **3. Integração** | Semana 3 | **Ponto de entrada no Conversor** (acréscimo isolado, desligado por padrão, seção 3.2); resumo ao Master pelo relé; PDFs das fichas; mensagens de fim de operação; **Conversor beta** gerado à parte | A suíte atual (592 testes) passa sem mudança; com o interruptor desligado, a janela é **idêntica** à de hoje; o Master recebe o mesmo que recebe hoje |
| **4. Piloto “sombra”** | Semana 4 em diante | Um setor piloto usa o **Conversor beta**, com **a ficha e o Excel em paralelo**, e compara os TXT. O Conversor de produção **não é tocado** | **Aprovação** (critérios abaixo) |
| **5. Servidor e web** | Após a aprovação (várias semanas) | Servidor, PostgreSQL, API, a **mesma tela** no navegador, migração do banco, fluxo completo do analista, painel da Secretaria | Setores usando no navegador; analista fecha uma competência sem Excel |
| **6. Integrações oficiais** | Fase final (D-22) | CADSUS e outros | Busca por CPF no cadastro nacional, quando autorizada |

**Critérios para aprovar a versão instalada (Fase 4):**
1. TXT da ficha **idêntico** ao do Excel em todas as fichas comparadas, sem exceção.
2. Tempo mediano por ficha **bem abaixo** dos 5 a 10 minutos de hoje (meta a fixar com o usuário no início do piloto).
3. **Nenhuma perda de dados** e nenhum número de APAC repetido.
4. Backup do banco **restaurado com sucesso** pelo menos uma vez.
5. A recepção/digitador do setor consegue usar sem ajuda depois do treinamento.

## 11. Testes

- **Equivalência (o mais importante):** para um conjunto de fichas fictícias, o TXT gerado pela ficha precisa ser **byte a byte igual** ao que o Conversor gera lendo a planilha equivalente. O teste de referência já existente do Conversor serve de modelo.
- **Numeração:** concorrência (várias gravações ao mesmo tempo), faixa esgotada, descarte e travamento, fórmula do dígito verificador contra os números reais.
- **Importador:** com planilhas fictícias com todos os defeitos (CPF inválido, duplicado, data ruim, sem mãe).
- **Busca:** nomes com acento, ordem trocada, abreviações.
- **Tela:** janela real com dados fictícios e capturas de tela, como já feito no Master.
- **Regressão:** a suíte atual (592 testes) **roda a cada mudança**; se um deles quebrar, a mudança não segue.
- **Arquitetura:** teste que garante as camadas (a tela não fala com o banco; o domínio não importa a tela).

## 12. Guarda de não-interferência (R-10)

Um verificador automático (script + teste) **falha** se uma mudança do projeto da ficha tocar em qualquer coisa fora desta **lista fechada**:
- `ficha/**`, `tests_ficha/**`, `docs/ficha_online/**` (código, testes e documentos novos);
- `src/penna/ui/app.py`, **apenas por acréscimo** (o verificador confere que o diff não **remove nem altera** nenhuma linha existente, só acrescenta o método `_construir_ficha` e a linha que o chama);
- o interruptor novo na configuração e os arquivos novos no `.spec` do **beta**.

Todo o resto (`src/penna/**` exceto o item acima, `relay/**`, `tests/**`, `Master.spec`, `build_exe.bat`, `build_master.bat`) é **proibido**. Exceções só com decisão registrada em `DECISOES.md`.
- O `PennaConversor.exe` de **produção** não é reconstruído por nenhuma tarefa do projeto até a aprovação (R-12).
- Versões: o Conversor de produção segue a sua linha; o beta tem outra; a ficha, outra.
- **Prova de “nada mudou”:** com o interruptor desligado, uma captura da janela do Conversor beta é comparada com a do Conversor de produção e deve ser idêntica.

## 13. Riscos

| Risco | Efeito | Medida |
|---|---|---|
| Vários PCs por setor na versão instalada (D-14) | Número de APAC repetido; cadastros de pacientes divergentes | Faixa dividida em subintervalos fixos; piloto em vez de liberação geral (R-13) |
| Acréscimo no Conversor (D-02) | Algo existente quebrar sem querer | Interruptor desligado por padrão, falhas isoladas, diff só de acréscimos conferido pelo verificador, suíte de regressão, beta separado, produção intocada (R-12) |
| Servidor exposto à internet (D-15) | Invasão e vazamento de dados de saúde | Seção 7.2 (proteções) e seção 8; só entra no ar depois da ciência por escrito da gestão (P-08) |
| Fórmula do dígito verificador não bater | Número recusado pelo SIA | Exemplos reais; teste automático; bloquear o uso enquanto não bater |
| Dados ruins no Excel gigante | Cadastro sujo, duplicados | Relatório de qualidade; revisão manual guiada |
| OCIs com regras que o SIGTAP local não cobre | Pacote incompleto | Levantar a lista real (P-05); testar cada OCI com um caso fictício |
| FTP do DATASUS bloqueado na rede (já ocorreu) | Sem base SIGTAP nova | O servidor central baixa e distribui; na versão instalada, levar a base junto |
| PC servidor parar | Setores sem acesso | Nobreak, religamento automático, backup testado; Excel e o Conversor continuam como plano B |
| Vazamento de dados de paciente | Dano ao paciente e à prefeitura | Seção 8; repositório privado; nenhum dado real fora do servidor |
| Uma pessoa só conhece o sistema | Parada se ela faltar | Documentar e treinar um segundo administrador |
| Prazo de um mês | Cortar qualidade para cumprir | Escopo fechado na seção 10; piloto com critérios, não com data |
| Mudanças do SIA (layout, regras) | TXT recusado | Centralizar no servidor; acompanhar as notas de versão do DATASUS |

## 14. O que **não** fazer

- Não dar ao Excel gigante o papel de banco em tempo real.
- Não duplicar a base inteira de pacientes em cada PC (R-06).
- Não colocar dados reais no repositório, nos testes ou na conversa (D-05).
- Não mexer no Conversor, no Master ou no relé sem decisão registrada (D-01).
- Não ligar a ficha às bases oficiais antes da fase final (D-22).
