# Requisitos do APAC x o que o Conversor valida

Levantamento feito em 28/10/2026 a partir de: `LERNOTAS.TXT` (APAC 04.03, histórico das versões 02.35 a 04.03), `layout_Exportacao_APAC.pdf` (de 08/07/2026, igual nas versões 04.02 e 04.03), `Manual_Operacional_APAC` (genérico, sem críticas), relatórios `RCONSIST.*` da instalação em `C:\APAC` (só as mensagens, sem dados de paciente) e leitura do código do Conversor.

**Limite deste levantamento:** as críticas que o APAC realmente aplica ficam dentro do `APAC.exe` (comprimido). O que está aqui vem das notas oficiais e dos relatórios reais. Onde a nota diz só "validar" (CPF, CNS), o algoritmo é o padrão público do Ministério da Saúde, **não confirmado no executável**.

Legenda do Conversor: **Sim** = valida e bloqueia · **Aviso** = só avisa · **Não** = não valida · **Conflito** = o Conversor aceita o que o APAC recusa.

## 1. Identificação do paciente (as mais prováveis de causar erro)

| Regra do APAC | Origem | Conversor |
|---|---|---|
| CPF precisa ser válido (dígitos verificadores) | 03.00 (validação do campo CPF/CNS) | **Aviso** (010093, desde 28/10/2026; erro na ficha) |
| CNS precisa ser válido (dígito verificador, começa com 1, 2, 7, 8 ou 9) | 03.00 | **Aviso** (010094; erro na ficha) |
| Não pode informar CNS e CPF do paciente ao mesmo tempo | 03.07 | **Aviso** (010095; a ficha envia só o CPF) |
| Procedimento com atributo 058 ("CPF obrigatório"): identificar só por CPF (exceto raça 05 indígena, que pode usar CNS) | 03.13, 03.26, 04.00 | **Não** (a tabela S_PA já traz `PA_CPFPCN`) |
| Procedimento com "CNS obrigatório": aceita CNS ou CPF | 03.26 | **Não** (S_PA traz `PA_CNSPCN`) |
| Campo "Pessoa sem CPF/Registro Civil" (S/N), válido desde 07/2026 | 04.00, 04.01 | Preenche sempre "N", conforme decisão sua |
| APAC com quinto dígito 9: identificar só por CPF (exceto indígena) | 03.17 | **Não** |
| Situação de rua (S/N), obrigatório desde 12/2024 | 03.08 | Preenche "N" quando vazio |
| Sexo: F, M ou I (indeterminado, desde 01/2026) | 03.20 | **Não** valida o domínio |
| Data de nascimento inválida | RCONSIST | Sim |
| **Raça/cor 99 não é permitida** (desde 07/2022 nas notas, 04/2023 nas APAC iniciadas) | 02.44, 02.45, 02.49 | **Aviso** (010096, competência 04/2023 em diante; vale também para raça vazia, que sairia 99; erro na ficha, que já não oferece o 99) |
| Etnia obrigatória só quando raça = 05; em branco nos demais casos | layout | **Não** |
| CEP precisa existir na tabela do APAC | RCONSIST | Sim (se a base `S_CEP` estiver presente) |
| Código do logradouro (3 dígitos) | RCONSIST | Sim |

## 2. Datas e validade

| Regra do APAC | Origem | Conversor |
|---|---|---|
| Data de solicitação anterior ao nascimento | RCONSIST | Sim |
| Data de encerramento maior que a data de fim da validade | RCONSIST | Sim |
| Data de solicitação deve ser igual ou anterior ao início da validade | 03.13 | **Não** |
| Data de autorização deve ser igual ou posterior à de solicitação | 02.39, 03.13 | **Não** |
| Data de autorização não pode ser maior que o início da validade | 03.14 | **Não** |
| Validade normal da APAC: 3 competências (a regra de 2 competências, atributo 054, acabou em 04/2026) | 03.22 | **Não** valida o período |
| OCI (grupo 09): data do diagnóstico cito/histopatológico maior ou igual ao início da validade | 03.13 | **Não** |
| Datas existentes (formato AAAAMMDD) | regra local | Sim |

## 3. Profissionais

| Regra do APAC | Origem | Conversor |
|---|---|---|
| CNS do médico responsável diferente do CNS do autorizador | 03.13 | **Não** |
| CNS do responsável, do autorizador e do executante: 15 dígitos válidos | layout | **Não** (preenche zeros quando vazio) |
| CNES executante e habilitação exigida pelo procedimento | RCONSIST | Aviso (o APAC também só avisa) |

## 4. Procedimentos

| Regra do APAC | Origem | Conversor |
|---|---|---|
| Procedimento não permitido para a idade máxima/mínima | RCONSIST | Sim |
| Quantidade zero em APAC do PMAE (principal ou secundário) | 03.04, RCONSIST | Sim |
| Regra condicionada 0011: mínimo de 2 secundários, sendo um deles 03.01.01.007-2 ou 03.01.01.030-7, e nunca só esses dois | 03.03, 03.12 | **Não** |
| Atributo 061 (OCI mama) e 062 (OCI colo do útero): exigem secundários específicos | 03.23, 04.01 | **Não** |
| Atributos 056 e 057: exigem tomografia ou ressonância | 03.13 | **Não** |
| Atributos 064, 071, 072 (exigem procedimentos específicos) e 073 (dispensa consultas) | 04.03 | **Não** |
| Atributos 067 a 070: exigem punção, exames, imagem ou biópsia | 04.00 | **Não** |
| Secundário obrigatório do principal (compatibilidade obrigatória, Anexo V) | 03.09 | Aviso |
| Secundário permitido para o principal, e quantidade do par | 03.10 | Aviso |
| Quantidade acima do máximo | notas 03.xx | Aviso |
| Sexo do procedimento ("ação" não bloqueia desde 02.35) | 02.35 | Aviso (coerente com o APAC) |
| CID principal existente e compatível com o sexo | notas 02.35 | Aviso |
| Habilitações do Agora Tem Especialistas (38.02 a 38.06) só quando o quinto dígito é 9 | 04.00 | **Não** |

## 5. Número da APAC e campos de controle

| Regra do APAC | Origem | Conversor |
|---|---|---|
| Quinto dígito 0, 7, 8 ou 9 só para procedimentos com atributos 052 ou 053; quinto dígito 0 não é mais permitido (desde 12/2025); 7 aceita o atributo 065 | 03.03, 03.16, 03.17, 03.19, 04.02 | **Não** |
| Fonte orçamentária obrigatória na APAC de quinto dígito 9 | 03.21 | **Não** |
| Número da APAC com 13 dígitos e dígito verificador | layout | Só confere se o número é válido para exportar (000005) |
| Campo de controle do cabeçalho (soma de procedimentos + quantidade + número da APAC) | layout | Sim, o Conversor calcula |
| Caráter de atendimento 01 a 06; motivo de saída permitido | layout, 03.03 | **Não** valida o domínio |

## 6. O que isso diz sobre os erros que você vê

- A **raça 99** é o caso mais provável de erro em massa: o Conversor deixa passar e o APAC recusa. Isso vale também para a ficha digital, que oferece "99 - Sem informação" na lista.
- **CPF e CNS inválidos** e **CPF e CNS informados juntos** não são pegos pelo Conversor.
- As regras de **datas entre si** (solicitação, autorização, início da validade) não existem no Conversor.
- As regras que **exigem outros procedimentos** (0011, 061, 062, 064, 071 e outras) não existem no Conversor. Para as OCI, a 0011 é a mais relevante.
- A **defasagem do seu APAC** (04.01 e tabelas de 05/2026) também gera erro: ele não conhece as regras e tabelas de 09 e 10/2026.

## 7. O que mudou em 28/10/2026

CPF e CNS inválidos, CPF e CNS juntos e raça 99 passaram a ser conferidos (códigos 010093 a 010096). No Conversor entram como **aviso** (hipótese, como as demais regras ainda sem amostra do RCONSIST); na ficha bloqueiam a ficha pronta. Quando a sondagem do item 8 confirmar o comportamento do APAC, basta mover os códigos para o grupo ERR em `catalog.py`.

## 8. Como confirmar de forma segura

1. Atualizar o APAC para a 04.03 e instalar o `BDSIA202610a`.
2. Gerar TXT **fictício** com um defeito de cada vez (raça 99, CPF com dígito errado, CPF e CNS juntos, datas trocadas, CNS iguais) e importar no APAC. A lista de mensagens que voltar mostra, regra por regra, o que o APAC realmente trata como erro.
3. Corrigir o Conversor e a ficha com essa lista e acrescentar testes.
