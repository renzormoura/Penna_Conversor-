# Penna Ficha: guia do piloto

Versão 0.2 (2026-10-30). O **Penna Beta** (`dist\PennaConversorBeta.exe`) é a ficha digital, um projeto futuro que ainda não está em uso.
O `PennaConversor.exe` de produção é outro programa e não tem a ficha.

> Nenhum dado real de paciente deve entrar no repositório, em testes ou em conversa (D-05). Os testes usam pacientes **inventados**.

## 1. Como abrir

1. Abra o `PennaConversorBeta.exe`: ele abre direto na tela de **login** da ficha (janela “Penna Ficha”). Não há senha de acesso extra nem janela do Conversor.
2. Entre com o seu usuário e a sua senha (o administrador cria os usuários).

Requisito: o **Microsoft Edge WebView2** (já vem no Windows 11). Sem ele, o programa avisa e mostra o link de instalação.

Os dados ficam em `%LOCALAPPDATA%\PennaConversor\ficha\ficha.db`. O registro de erros fica em `%LOCALAPPDATA%\PennaConversor\penna_ficha.log`.

## 2. Primeiro uso (administrador)

Na primeira abertura aparece **“Primeiro acesso”**: crie o administrador (nome, login e senha de pelo menos 8 caracteres). Depois:

| Passo | Onde | O que fazer |
|---|---|---|
| 1 | **Profissionais** | Cadastre quem executa e solicita os procedimentos (nome, **CBO de 6 dígitos**, CNS, CNES). |
| 2 | **Faixas de APAC → Calibrar o dígito verificador** | Cole **pelo menos 5 números de APAC reais** que o SIA já aceitou (um por linha). O programa mostra as fórmulas que acertam todos; escolha uma. **Sem isso a ficha não recebe número** (o programa não inventa). |
| 3 | **Faixas de APAC → Cadastrar faixa** | Informe o setor, o mês e o primeiro e o último número recebidos do estado. Em cada PC do piloto, cadastre **só o pedaço da faixa que é dele** (D-14). |
| 4 | **Configurações** | Validade da APAC (3 competências), autorizador e tipo de APAC. O CNES, o órgão e o município continuam vindo do `penna_config.json` do Conversor. |
| 5 | **Usuários** | Crie os digitadores (cada um com o seu setor) e os analistas. |
| 6 | **Pacientes → Importar Excel do histórico** | Escolha o Excel (o arquivo **não é alterado**). O relatório mostra só números: linhas lidas, pacientes novos, sem CPF, CPF inválido etc. |

## 3. O dia a dia (digitador)

1. **Nova ficha**: digite o CPF, o CNS ou o nome do paciente (ou da mãe) e aperte **Enter**. Se achar, aparecem os dados: confira com o paciente e aperte **Enter** em “Está tudo certo”, ou **Corrigir**. Paciente novo: preencha uma vez.
2. Escolha a **OCI** (as mais usadas vêm no topo), confira a **data** e o **profissional**, e desmarque o que não foi feito.
3. O quadro **Conferência** mostra, enquanto você digita, os erros e avisos das mesmas regras do Conversor.
4. **Ctrl+Enter** salva e abre a próxima ficha **repetindo o procedimento e o profissional** (bom para digitar o mês todo de uma vez).
5. Ficha com erro bloqueante fica como **rascunho** e **não gasta número**. Ficha **pronta** recebe o número da faixa.
6. **Gerar arquivos**: confere o conjunto das fichas prontas, pergunta a pasta e gera o **TXT**, o **Excel atualizado** e **um único PDF** com todas as fichas. As fichas passam a **enviadas** e os números ficam **travados** para sempre.

Depois de enviada, só o **analista** pode **reabrir** a ficha (o número continua o mesmo). O analista também marca **Conferir** e **Fechar**.

## 4. Segurança e auditoria

- Cada pessoa tem login e senha. O **digitador** só vê e mexe nas fichas do **próprio setor**; o analista e o administrador veem todos.
- A **auditoria** (menu Auditoria, para analista e administrador) registra quem criou, alterou, viu, enviou e reabriu, e quando. Ela **não pode ser alterada nem apagada**.
- O administrador pode **revogar** um acesso na hora e fazer **cópia de segurança** do banco (Pacientes → Cópia de segurança).
- Cinco senhas erradas no login bloqueiam novas tentativas por 30 segundos.

## 5. O que ainda não foi comprovado (leia antes de usar de verdade)

| Item | Situação |
|---|---|
| **Dígito verificador da APAC** | A fórmula **não é conhecida**; o programa traz candidatas e descobre a certa com números reais (passo 2). Sem isso, nenhuma ficha recebe número. |
| **TXT aceito pelo SIA** | O TXT sai **idêntico, byte a byte**, ao que o Conversor gera de uma planilha equivalente (isso está testado). Mas ninguém importou um TXT da ficha no SIA ainda. |
| **Excel gigante real** | A importação foi testada com planilhas **inventadas** (inclusive 20 mil linhas). A planilha real pode ter colunas com outros nomes. |
| **Tempo por ficha** | Hipótese: de 1 a 2 minutos para paciente que já existe, contra 5 a 10 hoje. **Não medido**. A ficha guarda o tempo de cada uma para medir no piloto. |
| **Vários PCs no mesmo setor** | Cada PC tem o **seu banco**: pacientes e faixas **não são compartilhados** entre PCs. Por isso a recomendação é piloto em **um** PC (R-13). |
| **Telas em uso real** | Testadas numa janela real com dados fictícios; falta o teste com a recepção. |
| **Servidor e web** | Ainda não existem. |

## 6. Para quem mantém o código

```
ficha/                 pacote novo (nada do Conversor foi alterado, exceto +15 linhas em src/penna/ui/app.py)
  acesso.py            portão de senha (só sal e hash)
  entrada.py           botão no cabeçalho do Conversor
  beta_main.py         entrada do executável beta (sem argumento: Conversor; com --ficha: janela da ficha)
  dados/               banco SQLite (esquema com migrações; a auditoria é só-acréscimo)
  servicos/            regras: pacientes, catálogo (SIGTAP), numeração, fichas, geração, importador, usuários
  ui/                  janela HTML (pywebview), ponte e página (estilo.css, app.js)
tests_ficha/           137 testes (python -m unittest discover -s tests_ficha -t .)
ConversorBeta.spec     build do beta;  build_beta.bat
```

- **Rodar os testes** (dos dois lados): `python -m unittest discover -s tests` (Conversor, 592) e `python -m unittest discover -s tests_ficha -t .` (ficha).
- **Guarda de não-interferência**: `tests_ficha/test_arquitetura_e_guarda.py`.
- **Reconstruir o beta**: `build_beta.bat`. O `build_exe.bat` (produção) **não** inclui a ficha.


## Numerações de APAC (atualizado em 30/10/2026)

O **analista** (ou o administrador) importa os TXT que a Secretaria entrega, em **Numerações APAC → Importar TXT** (pode escolher vários de uma vez).
Cada arquivo traz o mês no cabeçalho; os números ficam guardados **separados por mês**. A tela mostra uma aba por mês, o que sobra de cada tipo
e quanto cada setor consumiu. Antes de gravar, o programa mostra uma **prévia** (quantos números, avisos, arquivos "JA UTILIZADA").

Quando a ficha fica pronta, ela recebe o próximo número livre **do mês dela** e do tipo do procedimento principal (OCI usa o 7, comum usa o 2).
Alguns procedimentos podem ser pagos por mais de um programa (imagem e PMAE: 7 ou 9; cirurgia ambulatorial: 6 ou 9; radioterapia: 2 ou 9).
Nesses, a ficha mostra o campo **Programa de pagamento**, e o digitador escolhe a série do número. A série 9 também pede a **fonte
orçamentária** e o CPF do paciente (só indígena pode usar o CNS). Se mudar o programa ou o mês da ficha, o número é trocado e o antigo volta ao estoque.
Sem número no mês, a ficha também fica rascunho e avisa. O analista vê um aviso no início quando o estoque de um tipo baixa
(menos de 20 números ou menos de 15% do que foi importado). Há botões para baixar os números que sobraram e os usados do mês.

A tela de Faixas e a calibração do dígito verificador foram retiradas: o programa confere o dígito de cada número na importação.
