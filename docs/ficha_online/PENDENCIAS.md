# Ficha online: pendências, perguntas e o que preciso receber

Atualizado em 2026-10-28 (segunda versão, com as respostas a P-01, P-02 e P-03). Ao responder, trocar o status e registrar a decisão em `DECISOES.md`.
**Bloqueante** = impede começar a parte correspondente do plano.

---

## A. Respondidas em 2026-10-28 (resultado e consequências)

| Cód. | Resposta | O que muda |
|---|---|---|
| **P-01** | **B**: várias pessoas digitam no mesmo setor, e a faixa é dividida. A versão final é web, **não de rede interna**. | Registrado em D-14 e D-15. A opção “servidor na rede interna” foi descartada. Recomendo limitar a versão instalada a piloto (R-13); ver P-22 |
| **P-02** | Os PCs **não** estão na mesma rede. Pergunta: dá para o servidor ficar no PC da Secretaria e pessoas de outros lugares usarem? | **Sim.** Registrado em D-56. O acesso pela internet é o ponto de maior risco: ver `PLANO.md`, seção 7.2, e P-09 |
| **P-03** | A ficha deve ser **acréscimo ao Conversor**, sem alterar o que existe. | Registrado em D-02 e D-03 (revisam a resposta 28). Cuidados em R-12. A forma da entrada está em P-20 |

### Respostas de P-20 a P-22 (2026-10-28)

| Cód. | Resposta | Consequência |
|---|---|---|
| **P-20** | “Bloco novo” | Feito, mas o assistente colocou o botão no **cabeçalho** (D-75), porque o bloco ficava escondido em telas 1366×768. **Confirmar.** |
| **P-21** | Sim, beta separado | `PennaConversorBeta.exe` (D-70) |
| **P-22** | Não liberar; botão com senha | Portão de senha (D-71 a D-73) |

## A2. (resolvidas) Perguntas que bloqueavam o início do código

| Cód. | Pergunta | Opções |
|---|---|---|
| **P-20** | **Como a ficha aparece dentro do Conversor?** | **(a)** um **bloco novo** na janela, no mesmo estilo da seção “Secretaria de Saúde”, com o botão “Abrir ficha digital” (**recomendo**: não mexe em nenhuma linha existente) · **(b)** uma **aba lateral** (sua ideia original; muda o desenho de toda a janela, ou seja, **altera** o Conversor, o que foge de “só adiciona”) · **(c)** um botão discreto no cabeçalho |
| **P-21** | **Durante o piloto**, a ficha vai num **Conversor beta separado**, e o Conversor de produção não muda até a aprovação? | Sim, beta separado (**recomendo**) · Não, direto no Conversor de produção, com interruptor desligado por padrão |
| **P-22** | A versão instalada será **só piloto** (R-13) ou **liberada para todos os setores** antes da web? | Só piloto (**recomendo**) · Liberada para todos (aceitando cadastros de pacientes separados por PC e faixas divididas à mão) |
| **P-09** | **Acesso pela internet** (ver `PLANO.md`, 7.2). A ligação de internet da Secretaria tem **IP público fixo** ou é compartilhada? Quem controla o **roteador e o firewall**? A prefeitura tem **domínio** e quem altera o DNS? Os usuários acessam de **casa**, de **outras unidades**, de **celular**? | Define entre as opções A a D do plano. Pode ser respondida pelo TI quando verificar |

## B. Decisões que preciso confirmar (interpretei, mas não quero concluir sozinho)

| Cód. | O que entendi | Confirmar |
|---|---|---|
| **P-06** | Na versão instalada, o analista continua recebendo **só o resumo pelo relé** (como hoje) e o **TXT** vem do setor. O fluxo de “ver as fichas individuais, corrigir e fechar” fica para a **versão web**. (Corta escopo para caber no mês.) | Concorda? Se não, a versão instalada precisa de um canal seguro para as fichas chegarem ao analista (trabalho grande) |
| **P-07** | “Atualizar o Excel” ao gerar = **gerar/atualizar a partir do banco** (uma via só), e não o contrário (R-03). Qual arquivo Excel exatamente? Um por setor, ou um geral? | Confirmar o formato e o nome |
| **P-10** | Se o **setor e o analista** puderem gerar o TXT do mesmo lote (D-34), o do setor passa a ser **provisório** e o do analista é o que vale, para não existirem dois arquivos concorrentes. | Concorda? |
| **P-11** | (Primeira versão feita, D-78: totais, procedimentos, setores, situação, meses e números de APAC.) O que exatamente o **master final** recebe? Hoje é o consolidado agregado publicado. Quer **mais** do que isso (por exemplo, totais por procedimento ou por OCI)? | Listar |
| **P-12** | Na versão instalada, **onde o administrador cadastra a faixa do mês**? Opções: **(a)** o responsável do setor digita início e fim ao receber · **(b)** o administrador cadastra no Master e a faixa chega ao setor pelo relé · **(c)** só na versão web | Escolher |
| **P-13** | **Depois que a APAC foi enviada ao SIA, o número nunca pode ser reaproveitado**; só os de fichas **descartadas antes de enviar** voltam para a faixa (D-42). | Confirmar |
| **P-14** | Qual **setor** será o piloto, e quem lá usará? | Indicar |

## C. Governança, legal e operação

| Cód. | Pendência | Observação |
|---|---|---|
| **P-08** | **Responsável pelos dados e encarregado (LGPD).** Hoje ninguém nomeado. | Recomendo: **ciência por escrito do Secretário** (que decide sobre os dados) e a **indicação de um encarregado**. A confirmação jurídica deve vir da procuradoria da prefeitura |
| **P-15** | **Tempo de guarda dos dados** (D-65). | Você vai confirmar |
| **P-16** | **Segundo administrador.** Quem mais sabe operar o servidor se você não estiver? | Reduz o risco de dependência |
| **P-17** | **Termo de uso** para os usuários (50 pessoas) sobre sigilo e uso dos dados. | Pode ser um texto curto, assinado na entrega do acesso |
| **P-18** | O **tipo de APAC** (inicial, continuidade, única) e a **validade** (3 competências desde 04/2026, segundo as notas do DATASUS) valem como pensamos? | Confirmar com o faturamento |
| **P-19** | A rede da prefeitura **bloqueou o FTP do DATASUS**. Quem libera? | Relevante para atualizar a base SIGTAP no servidor |

## D. O que preciso que você envie (nenhum dado real de paciente)

Regra: o assistente **não lê dados reais**. Tudo pode ser **inventado**, desde que tenha o mesmo formato e os mesmos tipos de problema da base real.

| # | Item | Para quê |
|---|---|---|
| 1 | O **cabeçalho das colunas** do Excel gigante + **5 linhas fictícias** (incluindo uma com CPF faltando, uma duplicada e uma com data ruim) | Importador e banco |
| 2 | Cerca de **20 números de APAC reais** (apenas o número) com o **setor** e o **tipo** (por exemplo, o procedimento) | Descobrir o quinto dígito e a fórmula do dígito verificador |
| 3 | A **lista de OCIs e procedimentos** que o município faz (códigos ou nomes) | Catálogo e pacotes |
| 4 | Um **exemplo de faixa** recebida do estado (o texto do documento, sem dado pessoal) | Cadastro de faixa |
| 5 | Os **campos que cada setor preenche à mão hoje** no Excel, e os que copia de um paciente para outro | Reduzir a digitação |
| 6 | O **nome real e o CNES** de cada setor/estabelecimento (se não for sigilo) | Configuração por setor |
| 7 | A **lista de profissionais** (nome, CNS, CBO) — pode ser fictícia, só para o formato | Cadastro de profissionais |

## E. Atividades suas, independentes do código (pode começar já)

- [ ] Tornar o repositório **privado** (D-04). Observação: o histórico antigo continha CPFs; privado resolve a exposição daqui para frente.
- [ ] Preparar o PC servidor (checklist da seção 7.1 do plano): BIOS com religamento automático, SSD, segundo disco, nobreak com cabo, Ubuntu Server, PostgreSQL, relógio sincronizado.
- [ ] Decidir a **criptografia do disco** (confiar na segurança física, ou criptografar e religar à mão).
- [ ] Conversar com o jurídico/Secretário sobre P-08.
- [ ] Escolher o **setor piloto** e a pessoa de contato (P-14).
- [ ] Anotar **quanto tempo leva uma ficha hoje**, em 5 ou 10 casos reais, de pessoas diferentes (a medida de partida do piloto).

## F. Fica para depois (registrado para não esquecer)

- Integração com **CADSUS / RNDS / sistemas do município** (D-22, fase final). O contato do acesso já existe; a especificação técnica do serviço de consulta do CADSUS é pública, mas o processo de autorização deve ser confirmado com o DATASUS.
- **Anexos** de documentos (D-37).
- Outros tipos de produção (BPA etc.).
- Possível **atalho no Conversor** para abrir a ficha, só depois do piloto (D-02).


## Atualização de 30/10/2026: dígito verificador da APAC resolvido

O usuário enviou os TXT reais da Secretaria (APAC comum, eletiva, OCI e AIH eletiva, 721 números). **O dígito verificador é os 12 primeiros dígitos lidos como um número inteiro, módulo 11, com 10 virando 0** (721 de 721). A fórmula está em `ficha/servicos/numeracao.py` (`ALGORITMO_CONFIRMADO`) e na leitura da lista de números do Conversor. A tela de Faixas e a calibração foram retiradas do Beta (30/10/2026): o programa só confere o dígito de cada número importado. Os números não foram copiados para o repositório.

Formato do arquivo: cabeçalho com tipo, competência e quantidade; depois números de 13 dígitos (12 + hífen + dígito), quatro por linha, separados por `|`. Um arquivo por tipo. Nome com "JA UTILIZADA" = números já usados.
