# Ficha online: registro de decisões

Projeto: **Penna Ficha**, a ficha digital que substitui a digitação no Excel e, depois, o **Penna Web** (o mesmo sistema no servidor da Secretaria).
Data do registro: 2026-10-28. Fonte: respostas do responsável pelo projeto (TI da Saúde) ao questionário de 35 perguntas.

Como ler: cada linha traz o **código** (D-nn, para citar), a **decisão**, **de onde veio** e o **status**.
- **Decidido**: o usuário disse; vale até ele mudar.
- **Interpretação**: li a resposta de um jeito e preciso da confirmação (listada em `PENDENCIAS.md`).
- **Recomendação**: proposta minha, ainda não aprovada.

> Este documento não contém dado real de paciente e não deve receber nenhum.

---

## 1. Princípios (regras de ouro)

| Cód. | Decisão | Origem | Status |
|---|---|---|---|
| D-01 | **Nada do que já existe é alterado.** O Penna Conversor está em uso: o que for criado só **acrescenta**. | Pedido inicial | Decidido |
| D-02 | O Conversor **só recebe acréscimos**: uma **entrada nova** para abrir a ficha. Nenhuma tela, botão, texto, regra ou comportamento que já existe é alterado. *(Revisa a resposta 28, em que se aceitava não ter botão novo.)* | Resp. P-03 (2026-10-28) | Decidido (a forma da entrada está em P-20) |
| D-03 | A ficha fica **dentro do Conversor**, como acréscimo, e não como executável separado. O código novo mora em pasta própria (`ficha/`) e o Conversor só ganha o ponto de entrada. | Resp. P-03 | Decidido |
| D-04 | Todo o repositório passa a **privado**. | Resp. 27 | Decidido (ele fará) |
| D-05 | Dados reais de pacientes **nunca** entram no repositório, em testes, em documentos ou na conversa com o assistente. Amostras são fictícias ou anonimizadas (ver `PLANO.md`, seção 9). | Regra do projeto | Decidido |

## 2. Caminho de entrega

| Cód. | Decisão | Origem | Status |
|---|---|---|---|
| D-10 | **Primeiro versão instalada** (desktop), validar e aprovar; **depois** o plano web. | Resp. 0.1, 2.8 | Decidido |
| D-11 | No fim, **todos usam a versão web**. | Resp. 2.8 | Decidido |
| D-12 | Prazo desejado: o mais rápido possível, **no máximo um mês** para todo o processo. | Resp. 35 | Decidido (meta); ver nota de realismo em `PLANO.md`, seção 10 |
| D-13 | Sem custo: usar só equipamento e software que já existem ou gratuitos. | Resp. 2.7, 34 | Decidido |
| D-14 | Na versão **instalada**, várias pessoas podem digitar no mesmo setor, e a **faixa do setor é dividida** entre os PCs (opção B). | Resp. P-01 | Decidido (ver R-13: recomendo limitar a versão instalada a piloto) |
| D-15 | A versão final é **web e não será de rede interna**: usuários de **outros lugares** acessam o servidor da Secretaria. Isso exige acesso pela internet. | Resp. P-01, P-02 | Decidido |

## 3. Dados e banco

| Cód. | Decisão | Origem | Status |
|---|---|---|---|
| D-20 | O **Excel gigante** (cerca de 20 mil linhas) é “traduzido” para um **banco de dados**. O Excel deixa de ser a fonte e passa a ser **saída e backup**. | Resp. 0.2 | Decidido |
| D-21 | A ficha guarda **todos os dados digitados** do paciente e do atendimento. | Resp. 0.4 | Decidido |
| D-22 | Fonte de dados por CPF: **banco próprio**. CADSUS, RNDS e os sistemas do município ficam para a **fase final**; o contato para o acesso já existe. | Resp. 1.1, 1.2 | Decidido |
| D-23 | O envio do Excel gigante será feito “quando necessário”. | Resp. 1.3 | Decidido, com a regra D-05 |
| D-24 | Busca do paciente por **CPF, nome do paciente, nome da mãe e outros dados**. O programa mostra os dados encontrados; quem digita **confere e confirma**. | Resp. 20 | Decidido |
| D-25 | Sem CPF não existe paciente nesta rede; o indicador “pessoa sem CPF/Registro Civil” (posição 537 do corpo da APAC) fica **sempre “N”**. | Resp. 21 | Decidido (já implementado no Conversor em 2026-10-27, commit `cd209af`) |
| D-26 | O **Excel** é gerado e atualizado **a partir do banco** (uma via só: banco → Excel). | Resp. 0.5 | **Recomendação** (ver R-03) |
| D-27 | Mecanismo de banco: **SQLite** na versão instalada; **PostgreSQL** no servidor. Oracle só se for para backup cifrado, depois de conferir os termos. | Ideia do Oracle (resp. 0) | **Recomendação** (ver R-04) |

## 4. Fluxo da ficha

| Cód. | Decisão | Origem | Status |
|---|---|---|---|
| D-30 | Ao escrever a ficha, os dados são **guardados**; ao apertar **“gerar”**, o programa **gera o TXT** e, ao mesmo tempo, **atualiza o Excel**. | Resp. 0.5, 6 | Decidido |
| D-31 | Estados da ficha: **rascunho → pronta → enviada → em conferência → fechada**; “exportar” vira “enviar o lote para o analista”. | Resp. 5 | Decidido |
| D-32 | A ficha enviada só é editada se o **analista reabrir**. | Resp. 22 | Decidido |
| D-33 | A ficha vai para uma **lista**, onde pode ser aberta e editada. | Pedido inicial | Decidido |
| D-34 | **Quem gera o TXT:** no começo as duas opções (setor e analista); no projeto final, **só o analista**. | Resp. 23 | Decidido |
| D-35 | **Quem vê o quê:** o setor vê só as fichas dele; o analista vê todas; o master final vê só totais/consolidado. | Resp. 24 | Decidido |
| D-36 | **Trilha de auditoria:** quem criou e alterou cada ficha, e quando. | Resp. 25 | Decidido |
| D-37 | **Sem anexos** (laudo, foto) por enquanto; se precisar, vê-se depois. | Resp. 26 | Decidido |
| D-38 | **Todas as OCIs** devem ser aceitas, de forma que o sistema também sirva para outros tipos de procedimento no futuro. | Resp. 19 | Decidido |
| D-39 | A APAC usa só o número novo; **`Numero_Apac_Anterior` fica sempre zerado**. | Resp. 16 | Decidido |

## 5. Numeração da APAC

| Cód. | Decisão | Origem | Status |
|---|---|---|---|
| D-40 | O estado entrega uma **faixa por mês**; o responsável do faturamento recebe e entrega **uma faixa por setor**. | Resp. 11, 12 | Decidido |
| D-41 | O responsável pelo sistema **cadastra a faixa uma vez por mês no próprio sistema**; o programa usa o número **automaticamente** quando alguém grava um paciente. | Resp. 14 | Decidido |
| D-42 | O número pode ser **reaproveitado** quando a ficha é descartada. | Resp. 15 | Decidido, com a condição P-13 (nunca reaproveitar depois de enviado ao SIA) |
| D-43 | O **quinto dígito** e as regras de composição do número ainda **não são conhecidos**: o usuário vai mandar exemplos. | Resp. 13 | Aberto |

## 6. Servidor e acesso

| Cód. | Decisão | Origem | Status |
|---|---|---|---|
| D-50 | O servidor será o **PC ligado 24 h na Secretaria**, formatado com **sistema operacional de servidor**. | Resp. 0.3 | Decidido |
| D-51 | O responsável é do **TI da Saúde**: escolhe hardware e sistema, tem acesso físico total e instala o servidor. | Resp. 4, 6 | Decidido |
| D-52 | **Nobreak** disponível. Quedas de energia ocorrem; o responsável religa o equipamento. | Resp. 5 | Decidido |
| D-53 | A Secretaria deve poder abrir **no celular** e ter “tudo na mão”: todas as informações gerais (produção por setor e mês, pendências etc.). | Resp. 9, pedido inicial | Decidido |
| D-54 | **Login com usuário e senha**; o próprio responsável revoga acessos. | Resp. 32 | Decidido |
| D-55 | A parte web **depende da aprovação** da versão instalada. | Resp. 0.1 | Decidido |
| D-56 | Os setores e a Secretaria **não estão na mesma rede**. Pergunta do usuário: dá para fazer o servidor no PC da Secretaria e outras pessoas, de fora, usarem? **Resposta do assistente: sim**, desde que se resolva o acesso pela internet (domínio ou IP público, proteção e certificado). Detalhe em `PLANO.md`, seção 7.2. | Resp. P-02 | Decidido (a forma de acesso é pendência P-09) |

## 7. Operação

| Cód. | Decisão | Origem | Status |
|---|---|---|---|
| D-60 | Cerca de **50 usuários** (funcionários e masters). | Resp. 29 | Decidido |
| D-61 | Os setores têm **internet estável**. | Resp. 30 | Decidido |
| D-62 | **Suporte** e treinamento: o responsável do faturamento. | Resp. 31 | Decidido |
| D-63 | Quem digita: **recepção ou digitador** (usuários não técnicos). | Resp. 18 | Decidido |
| D-64 | **Medida de partida:** de 5 a 10 minutos por ficha para um iniciante; às vezes todas as fichas são digitadas em um único dia. | Resp. 17 | Decidido (dado de partida) |
| D-65 | **Tempo de guarda dos dados**: ainda a confirmar. | Resp. 33 | Aberto |
| D-66 | **Responsável pelos dados (LGPD):** hoje ninguém nomeado; cada um cuida dos seus. | Resp. 10 | Aberto (ver P-08) |

---

## 8. Recomendações do assistente (não aprovadas)

Aqui o assistente dá opinião, inclusive contra o que foi pedido. Cada uma precisa de “aceito” ou “recuso”.

| Cód. | Recomendação | Motivo |
|---|---|---|
| R-01 | Fazer a **tela da ficha em HTML dentro de uma janela** (a mesma técnica do Penna Master), e não em Tkinter. | A versão instalada serve de teste e **a mesma tela vai para o servidor** depois, sem reescrever. Em Tkinter, a tela seria jogada fora na fase web. |
| R-02 | Começar pelo **núcleo sem tela** (banco, busca, numeração, TXT), testado com dados fictícios. | É o que não muda entre instalado e web; é onde estão os riscos. |
| R-03 | O Excel **só sai do banco** (banco → Excel), e ninguém edita à mão o Excel gerado. | Duas fontes que se alteram nos dois sentidos divergem. Se alguém ainda editar o Excel à mão, existe um caminho de “reimportar”, mas ele é a exceção. |
| R-04 | No servidor usar **PostgreSQL** (gratuito, local). **Oracle Cloud** só como cópia de segurança **cifrada antes de sair** da máquina, e depois de conferir na página oficial os limites vigentes. | Os limites gratuitos da Oracle variam segundo as fontes e podem mudar; instâncias ociosas podem ser reclamadas; dados de saúde fora do país levantam a questão de transferência internacional na LGPD. Um banco local resolve sem custo e sem esse risco. |
| R-05 | **Acesso pela internet com camadas de proteção**: HTTPS, limite de tentativas, bloqueio de IPs que erram senha, só a porta do site exposta (banco e administração nunca expostos) e, se possível, uma camada de login na frente (Cloudflare Access). Detalhe em `PLANO.md`, seção 7.2. | Como o acesso não será por rede interna (D-15), o servidor ficará visível na internet com dados de saúde. Isso é o maior risco do projeto e pede cuidado desde o desenho. |
| R-12 | Cuidados para o **acréscimo no Conversor** (D-02): **(1)** a entrada só aparece se a ficha estiver **habilitada** em configuração (desligada por padrão), de modo que quem não ligar vê exatamente o Conversor de hoje; **(2)** o código da ficha é carregado só quando se abre a ficha, e **qualquer erro dentro dela fica dentro dela** e não derruba o Conversor; **(3)** o acréscimo é um bloco novo no mesmo estilo da seção “Secretaria de Saúde”, **sem mudar linha alguma existente**; **(4)** durante o piloto, a ficha vai numa **versão beta separada** do Conversor, e o `PennaConversor.exe` de produção **não muda** até a aprovação; **(5)** a suíte atual de 592 testes e o teste de referência do TXT rodam a cada mudança. | Respeita “só adiciona” sem apostar o trabalho de quem usa o Conversor hoje. |
| R-13 | A versão **instalada** deve ser **só piloto** (um PC, ou poucos, no setor piloto), e **não** uma liberação para todos. A liberação geral vem pela web. | Como a versão final é web (D-15), a instalada com várias pessoas por setor gera: um banco de pacientes **diferente em cada PC** (dados duplicados e divergentes), faixa de numeração **dividida à mão** e nenhuma visão central. Isso é trabalho jogado fora e risco de número repetido. Para **aprovar a ficha** (tela, TXT idêntico, tempo), um piloto basta. |
| R-06 | **Não distribuir a base completa de pacientes** a todos os setores. Cada setor enxerga só os pacientes que ele atende. | Minimização de dados (LGPD): 50 pessoas não precisam das 20 mil linhas. |
| R-07 | O assistente **nunca lê dados reais**. O importador do Excel gigante roda **na máquina do responsável** e devolve só um relatório de qualidade. Para desenvolver, bastam o **cabeçalho das colunas** e algumas linhas inventadas. | Cada dado lido na conversa sai da máquina. O repositório já teve CPFs no histórico antigo. |
| R-08 | Numeração: gerar o número numa **transação** do banco, **travar o número depois de enviado** e avisar quando a faixa estiver acabando. | Impede dois usuários com o mesmo número e o reaproveitamento indevido. |
| R-09 | **Medir o tempo por ficha** dentro do programa (da abertura até o salvamento) e definir uma meta. | Sem medida, não dá para mostrar que melhorou. |
| R-10 | Um **guarda automático** que falha se o código novo tocar nos arquivos do Conversor. | Transforma a regra D-01 em verificação, não em promessa. |
| R-11 | A meta de **um mês** vale para a **versão instalada aprovada**; o servidor e a web vêm em seguida. | Ver realismo em `PLANO.md`, seção 10. |

---

## 9. Respostas de 2026-10-28 (P-20 a P-22) e o que foi construído

| Cód. | Decisão | Origem | Status |
|---|---|---|---|
| D-70 | **Durante o piloto, a ficha vai num Conversor beta separado** (`PennaConversorBeta.exe`). O `PennaConversor.exe` de produção **não leva** o pacote da ficha e não foi reconstruído. | P-21: “sim” | Decidido e feito |
| D-71 | **A ficha não é liberada para ninguém ainda.** Ao apertar o botão, aparece um pedido de senha de acesso. A senha fica **só com o responsável pelo projeto**. | P-22: “ainda não libere” | Decidido e feito |
| D-72 | A senha do portão **não está escrita em nenhum arquivo**: o código guarda só o sal e o hash (PBKDF2, 300 mil repetições). Três erros seguidos bloqueiam por 60 segundos. | Assistente | Feito |
| D-73 | O portão é uma **cortina, não um cofre**: quem tem o executável e conhecimento técnico consegue contorná-lo. A proteção real dos dados é o **login do sistema** (usuário, perfil e setor) e as medidas do `PLANO.md`, seção 8. | Assistente | Decidido |
| D-74 | “Crie tudo” por trás do portão: o núcleo, a tela e a geração dos arquivos foram construídos de uma vez, **mas nada foi validado em uso real** (ver `GUIA_FICHA.md`, seção “O que ainda não foi comprovado”). | P-22 | Feito |
| D-75 | **O botão “Ficha digital” fica no cabeçalho** do Conversor (canto direito), e não num bloco no fim da janela. | **Desvio do que foi escolhido** (“bloco novo”) | **Recomendação do assistente, a confirmar** |
| D-76 | A ficha abre em **outra janela e outro processo** (o mesmo executável beta, com `--ficha`): o Conversor usa Tkinter e a janela HTML também precisa da thread principal. | Assistente | Feito |
| D-77 | O Excel “atualizado” que a ficha gera tem as **mesmas colunas da planilha do Conversor**: ele pode ser aberto no Conversor normal, inclusive para “Enviar à Secretaria” (o resumo continua pelo caminho de hoje). | Assistente | Feito |
| D-78 | **Novo perfil “Master”** (cumpre a D-35): só recebe totais. O analista (ou administrador) envia um resumo pela tela “Resumo ao Master”; o Master lê o último envio de cada competência. Vê total de fichas, total de procedimentos (principais e secundários), fichas por setor, situação das fichas, série de meses e números de APAC restantes. **Nunca** vê ficha, paciente, CPF, número de APAC nem usuários, e a ponte recusa qualquer outra chamada para ele. Cada envio é uma foto guardada e vai para a auditoria. | Pedido do responsável | Decidido (o que o Master recebe a mais está em P-11) |
| D-79 | **Mudança autorizada no Conversor** (a pedido do responsável, depois do marco da ficha): o Conversor passou a conferir **CPF e CNS válidos, CPF e CNS juntos e raça 99** (códigos 010093 a 010096, novos arquivos de teste e `docs/APAC_REQUISITOS.md`). Entram como **aviso** até uma amostra real do APAC confirmar; na ficha são **erro**. A ficha não oferece mais a raça 99 e envia só o CPF quando o paciente tem CPF e CNS. A lista de arquivos liberados está em `LIBERADOS_PELO_RESPONSAVEL`, no teste de guarda. | Pedido do responsável | Decidido (promover a erro: depende da sondagem no APAC) |

### Por que o botão foi para o cabeçalho (D-75)

Ao testar no Conversor beta numa janela do tamanho de um notebook de 1366×768, o bloco novo **ficava escondido**: o Conversor já usa toda a altura disponível nessas telas, e a seção “Secretaria de Saúde” mal cabe. Um bloco a mais empurraria a janela para baixo e o botão não apareceria. O cabeçalho tem espaço livre à direita e não gasta altura. Se você preferir o bloco no fim da janela, é só pedir, mas ele só cabe em telas maiores.

### Como a regra “só acrescentar” é verificada

`tests_ficha/test_arquitetura_e_guarda.py` confere, pelo git, que desde o último commit do Conversor (`c7bd484`) **nenhum arquivo do Conversor, do Master ou do relé foi alterado**, exceto `src/penna/ui/app.py`, que **só ganhou linhas** (15 linhas, nenhuma removida). O teste falha se alguém mexer em mais alguma coisa.
