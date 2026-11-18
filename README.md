# PENNA CONVERSOR

Conversor de planilhas Excel em arquivo TXT fiscal APAC-MAG do DATASUS (SIA), com validação de consistência, geração de fichas do paciente em PDF e registro de remessa. Aplicação desktop para Windows, em substituição ao programa APAC-MAG original.

[![CI](https://github.com/renzormoura/Penna_Conversor-/actions/workflows/ci.yml/badge.svg)](https://github.com/renzormoura/Penna_Conversor-/actions/workflows/ci.yml)
[![Python](https://img.shields.io/badge/Python-3.10%2B-3776AB?logo=python&logoColor=white)](https://www.python.org/downloads/)
[![Plataforma](https://img.shields.io/badge/Windows-10%2F11-0078D6?logo=windows&logoColor=white)]()
[![Licença](https://img.shields.io/badge/licença-PENNA%20(custom)-8A2BE2)](LICENSE.txt)

## Sumário

1. [Objetivo](#objetivo)
2. [Funcionalidades](#funcionalidades)
3. [Interface](#interface)
4. [Instalação](#instalação)
5. [Uso](#uso)
6. [Envio à Secretaria](#envio-à-secretaria)
7. [Arquitetura](#arquitetura)
8. [Configuração do estabelecimento](#configuração-do-estabelecimento)
9. [Colunas da planilha](#colunas-da-planilha)
10. [Regras de consistência e bases SIGTAP](#regras-de-consistência-e-bases-sigtap)
11. [Estrutura do projeto](#estrutura-do-projeto)
12. [Desenvolvimento](#desenvolvimento-1)
13. [Testes e qualidade](#testes-e-qualidade)
14. [Privacidade e LGPD](#privacidade-e-lgpd)
15. [Solução de problemas](#solução-de-problemas)
16. [Licença](#licença)

## Objetivo

O programa APAC-MAG original recebia planilhas de APACs oftalmológicas e gerava o arquivo TXT enviado ao DATASUS, mas não possuía interface gráfica moderna e dependia de conferência manual. O PENNA CONVERSOR preserva o layout fiscal do arquivo gerado pelo programa original e acrescenta:

- validação automática antes da exportação (checagens do programa original e regras SIGTAP por competência);
- fichas do paciente em PDF, uma por linha da planilha;
- registro de remessa, com comprovante, demonstrativo e histórico de reenvio.

## Funcionalidades

| Recurso | Descrição |
|---|---|
| Carga da planilha | Arraste o arquivo `.xlsx`, `.xlsm` ou `.xls` para a janela ou use o botão Selecionar. A competência detectada é exibida no cabeçalho. |
| Gate de consistência (RCONSIST) | Executado ao carregar e ao exportar. Ocorrências ERR bloqueiam a exportação; ocorrências AVS são apenas listadas. |
| Regras SIGTAP por competência | Idade, sexo, quantidade, par principal/secundário, habilitação no CNES e CID, com download automático da base do mês via FTP do DATASUS. |
| TXT fiscal APAC-MAG | Cabeçalho `01#APAC` com checksum, blocos 14, 06 e 13, quebra de linha CRLF e codificação CP1252. |
| Competência e extensão automáticas | O mês da planilha define o cabeçalho e a extensão do arquivo (por exemplo, `.JUN`). A versão do cabeçalho é resolvida por competência. |
| Fichas em PDF | Uma ficha por linha, em uma página A4, com as listas de procedimentos e CIDs reduzidas ao que o paciente efetivamente recebeu. |
| Ciclo de remessa | Cópia do TXT, comprovante (modelo RELEXP), demonstrativo (modelo R0201) e histórico de APACs com aviso de reenvio (código 010084). |
| Opções de exportação | Somente TXT, somente fichas ou ambos. |
| Interface responsiva | Validação e geração executam em segundo plano, com indicador de progresso. |

## Interface

Janela única e minimalista: arraste a planilha, escolha o que gerar e clique em Gerar arquivos.

| Início | Planilha pronta | Pendências |
|---|---|---|
| ![Tela inicial](docs/img/tela-inicial.png) | ![Planilha pronta](docs/img/tela-pronta.png) | ![Pendências da planilha](docs/img/tela-pendencias.png) |

As capturas usam dados fictícios.

## Instalação

### Usuário final

Requer Windows 10 ou 11. Não é necessário instalar Python.

| Modalidade | Procedimento |
|---|---|
| Instalação completa | Execute `PennaConversor_Installer.exe`. |
| Portátil | Execute `PennaConversor.exe` (arquivo único). |

Na primeira execução, configure o estabelecimento conforme a seção [Configuração do estabelecimento](#configuração-do-estabelecimento). Sem essa configuração a exportação é bloqueada.

### Desenvolvimento

1. Instale o [Python 3.10 ou superior](https://www.python.org/downloads/) com a opção Add to PATH.
2. Instale o [Inno Setup 6](https://jrsoftware.org/isdl.php) (somente para gerar o instalador).
3. Instale o projeto e as dependências em modo editável: `pip install -e .`.
4. Copie `penna_config.example.json` para `penna_config.json` e preencha os dados do estabelecimento.
5. Execute a interface com `python -m penna` e os testes com `python -m unittest discover -s tests`.
6. Gere os artefatos, conforme o [guia de compilação](GUIA_DE_COMPILACAO.md):

```bash
build_installer.bat   # testes, executável e instalador
build_exe.bat         # somente dist\PennaConversor.exe
```

| Artefato | Caminho |
|---|---|
| Executável standalone | `dist\PennaConversor.exe` |
| Instalador | `installer_output\PennaConversor_Installer.exe` |

## Uso

1. Abra o programa e arraste a planilha para a janela, ou clique em Escolher arquivo (também funcionam Ctrl+O e Colar caminho).
2. A planilha é conferida na hora. O cartão do arquivo mostra o resultado (Pronta, avisos ou erros a corrigir) e o cabeçalho mostra a competência detectada. As pendências aparecem em "Pendências da planilha", com os erros primeiro: erros bloqueiam a geração, avisos não.
3. Em O que gerar, marque TXT fiscal, Fichas em PDF ou ambos. A Base SIGTAP em Automático usa o mês da planilha e, se a base ainda não estiver em cache, baixa o mês sozinha.
4. Clique em Gerar arquivos (ou Ctrl+Enter). O botão só fica ativo com uma planilha sem erros bloqueantes.
   - TXT: informe o nome do arquivo; a extensão do mês é adicionada automaticamente.
   - Fichas (PDF): informe a pasta de destino; é gerado um PDF por linha.
5. Confira a saída: o TXT fiscal e, no histórico de remessas (`%USERPROFILE%\Penna\remessas`), a cópia, o comprovante, o demonstrativo e o aviso de reenvio, quando houver.

## Envio à Secretaria

Cada setor pode enviar à Secretaria um resumo da produção do mês, sem sair do programa. O bloco "Secretaria de Saúde" da janela tem os botões Enviar à Secretaria, Status e Painel (o dashboard do setor, descrito em [Dashboards](#dashboards)).

![Janela com o bloco da Secretaria](docs/img/tela-secretaria.png)

- **O que sai:** apenas totais por procedimento, faixa etária, sexo e município. Nome, CPF, CNS, endereço e número de APAC nunca saem do computador. Combinações com menos de 5 APACs são agrupadas para não identificar pessoas.
- **Como sai:** o resumo é cifrado (AES-256-GCM) com a chave do setor e enviado por um relé no Google Apps Script. Se não houver internet, o envio fica numa fila local e é refeito depois.
- **Acesso:** o master da Secretaria entrega ao setor um arquivo de credencial (`.cred`) e uma senha. A credencial é instalada uma vez; a senha é pedida a cada sessão.
- **Status:** mostra, para cada competência, se a Secretaria recebeu, está conferindo ou já fechou o mês.

### Penna Master

A Secretaria usa um segundo executável, o **Penna Master** (`dist/PennaMaster.exe`, gerado por `build_master.bat`), que não é instalado nos setores.

![Penna Master: painel do mês do analista, com o resumo de um setor aberto para conferência](docs/img/master-tela.png)

A tela é uma página HTML dentro de uma janela do próprio programa (WebView2 do Windows, via `pywebview`): números do mês, evolução, comparação por setor, faixa etária, setores com situação e ações, procedimentos e atividade, em tema escuro ou claro. Nenhuma porta é aberta no computador, e a página não carrega nada da internet. A lógica (cofre, relé, papéis e publicação) segue em Python; a página só chama a ponte `penna.ui.master.web.ponte`.

O master final vê a mesma tela, só com o consolidado que o analista publicou e sem ações:

![Penna Master: visão do master final](docs/img/master-final.png)

Requisito: o **WebView2 Runtime** (já vem no Windows 11 e na maioria dos Windows 10 atualizados). Se faltar, o Master abre a janela antiga em Tkinter, que continua no programa (também com `PennaMaster.exe --tk`).

- **Cofre e senhas:** no primeiro acesso o master cria o cofre do computador. Cada master (dois ou três) tem a própria senha para abri-lo; o cofre guarda as chaves de todos os setores e nunca sai do computador.
- **Setores:** Cadastrar setor gera o arquivo `.cred` e a senha do setor. Nova credencial troca a senha e o token de um setor (com a opção de girar a chave de cifragem, quando a credencial antiga vazou).
- **Competências:** a lista mostra o que cada setor enviou e a situação (recebida, em conferência, fechada, reaberta, retificada). Conferir abre o resumo decifrado com os totais e aponta inconsistências.
- **Fechar e publicar:** passa a competência por conferência e fecha; em seguida publica, cifrado com a chave do setor, o painel do mês com a série dos meses já fechados. Reabrir libera o setor para corrigir e reenviar.
- **Painel geral:** o botão Painel geral abre o dashboard da Secretaria (veja abaixo), com os resumos de todos os setores. Os resumos já lidos ficam num cache cifrado com uma chave derivada do cofre, então a segunda abertura não baixa tudo de novo.
- **Dois tipos de master:** o **analista** recebe, confere, fecha e publica; o **final** só recebe e vê o consolidado publicado. A publicação chega ao setor (painel) e ao final (consolidado) ao mesmo tempo, e o final nunca tem as chaves dos setores. Ver [GUIA_SECRETARIA.md](docs/GUIA_SECRETARIA.md).
- **Masters e relé:** o botão Masters adiciona (analista ou final), remove e troca a senha de cada master (o token do removido é revogado no relé); o botão Relé configura a URL, testa a conexão e mostra o hash do master para cadastrar no relé.

![Conferência de um resumo](docs/img/master-conferencia.png)

O contrato completo está em [docs/secretaria/CONTRATO.md](docs/secretaria/CONTRATO.md) e o guia de publicação do relé em [relay/README.md](relay/README.md). Para quem usa e para quem implanta: [guia do setor](docs/GUIA_SETOR.md), [guia da Secretaria](docs/GUIA_SECRETARIA.md), [checklist de implantação](docs/IMPLANTACAO.md) e [segurança](docs/SEGURANCA_SECRETARIA.md). ### Dashboards

Os dois dashboards usam a mesma janela, com gráficos desenhados no próprio programa (sem bibliotecas de gráfico), no visual do Penna. Quatro indicadores com variação sobre o mês anterior, evolução dos últimos 12 meses, participação por sexo, procedimentos mais realizados (com o nome da tabela SIGTAP/SIA), faixa etária e municípios. Um seletor troca a competência e dois botões alternam entre APACs e Procedimentos. Passar o mouse sobre uma barra mostra o valor exato.

- **Setor (no Conversor):** o botão Painel abre o painel que a Secretaria publicou para a competência fechada mais recente do setor; o seletor baixa os meses anteriores sob demanda.
- **Secretaria (no Master):** o Painel geral soma todos os setores e acrescenta o ranking de setores, quantos enviaram o mês e quais faltam. Envios ainda não fechados entram nos totais, com um aviso na tela.

![Painel do setor](docs/img/painel-setor.png)

![Painel geral da Secretaria](docs/img/painel-geral.png)

Combinações com menos de 5 APACs chegam agrupadas pelo envio e aparecem como "N/D" ou "Não detalhado".

### Penna Web (Docker)

A ficha digital também roda no navegador, em servidor com Docker (FastAPI + PostgreSQL). Não altera o Conversor.

```bash
docker compose up -d --build
docker compose exec penna-web python -m ficha.web.criar_admin
```

Variáveis, volumes, cópia de segurança e HTTPS: [docs/PENNA_WEB.md](docs/PENNA_WEB.md).

## Arquitetura

```
planilha .xlsx
     |
     v
[1] Leitura e normalização      penna.layout.workbook, penna.core
     |   colunas canônicas, datas, CPF/CNS
     v
[2] Detecção de competência     mês da planilha -> cabeçalho e extensão
     |   seletor SIGTAP posicionado no mês
     v
[3] Gate de consistência        penna.validation (motor de regras)
     |   checagens clássicas (APAC, CEP, nascimento, raça, datas)
     |   regras SIGTAP da competência
     |   ERR bloqueia; AVS lista e prossegue
     v
[4] Serialização fiscal         penna.layout (ApacBody, blocos, cabeçalho)
     |   cabeçalho 01#APAC (checksum) e blocos 14, 06 e 13
     |   CP1252, CRLF, layout de largura fixa
     v
[5] Exportação                  penna.services.export
     |   TXT fiscal e/ou fichas em PDF (penna.cards)
     v
[6] Remessa                     penna.remittance
         cópia, comprovante, demonstrativo e histórico
```

Decisões de projeto:

- Camadas com dependência em um só sentido, verificada por teste (`tests/test_arquitetura.py`): `core` e `paths` na base; `config`, `reference`, `layout`, `validation`, `remittance` e `cards` no meio; `services` (casos de uso sem Tk) e `ui` no topo. Detalhes em [docs/ARQUITETURA.md](docs/ARQUITETURA.md). O caminho de geração do TXT é exclusivamente `penna.layout`.
- Base ausente desativa a regra correspondente, nunca gera falso positivo. A interface informa quantas regras foram desativadas na validação.
- Configuração é lida no momento do uso, sem estado global na importação dos módulos.
- Validação e geração executam em thread própria, com indicador de progresso.

## Configuração do estabelecimento

O arquivo `penna_config.json` define o cabeçalho fiscal e os valores padrão da planilha. Contém dados do estabelecimento e por isso não é versionado.

Parta do modelo versionado `penna_config.example.json` (valores fictícios): copie para `penna_config.json` e preencha. Chaves ausentes herdam o valor de fábrica, mas a identidade do estabelecimento (CNES, CGC, órgão, destino e município) não possui valor de fábrica válido. Com o arquivo ausente, corrompido ou ainda com `NAO CONFIGURADO` ou zeros, a exportação é bloqueada com um aviso na tela.

| Modo de execução | Local do arquivo |
|---|---|
| Instalado via setup | `%LOCALAPPDATA%\PennaConversor\penna_config.json` |
| Executável portátil | Mesma pasta de `PennaConversor.exe` |
| Desenvolvimento | Raiz do projeto |

| Campo | Significado |
|---|---|
| `header.orgao_responsavel` | Nome do órgão responsável pela informação |
| `header.cgc` | CGC/CNPJ (14 dígitos) |
| `header.destino` | Secretaria de saúde destinatária das APACs |
| `header.destino_indicador` | `M` (municipal) ou `E` (estadual) |
| `header.versao` | Versão padrão do cabeçalho (`Versao XX.XX`) quando o mês não possui valor definido |
| `header.versao_por_mes` | Histórico por competência (por exemplo, `"202603": "Versao 03.21"`) |
| `header.versao_escolhas` | Escolhas feitas na interface, que prevalecem sobre o histórico do mês |
| `defaults.Cnes_Executante` | CNES do estabelecimento executante |
| `defaults.Codigo_Municipio` | Código IBGE do município |
| `defaults.Cod_Orgao_Emiss` | Código do órgão emissor |

Edite o arquivo em um editor de texto e reabra o programa. A gravação feita pela interface (escolha de versão) é atômica.

## Colunas da planilha

O conversor lê as colunas canônicas do APAC-MAG, com os nomes exatos abaixo (contrato `COLUNAS_PLANILHA`, em `src/penna/layout/columns.py`):

```
Numero_Apac, Numero_Apac_Anterior, Competencia, Tipo_Atendimento,
Cnes_Solicitante, Cnes_Executante, Inicio_Validade, Fim_Validade,
Tipo_Apac, Nacionalidade, No_Prontuario,
Cpf_Paciente, Cns_Paciente, Situacao_De_Rua, Nome_Paciente, Nome_Da_Mae,
Nome_Do_Responsavel, Nome_Profissional, Cep, Logradouro, Rua,
Numero_Endereco, Codigo_Logradouro, Complemento, Bairro, Telefone, Email,
Codigo_Municipio, IBGE, Nome_Municipio, Raca, Data_Nascimento, Sexo, Etnia,
Cod_Procedimento, Cbo, Quantidade, Cns_Executante, Equipe, Equipe_Area,
Cnes_Terceiro, Servico, Classif, Cid_Princ, Cid_Secun, Cid_Causas_Assoc,
Cnpj_Fornecedor, Num_Nota_Fiscal, Data_Identificacao,
Sec1_Cod_Procedimento, Sec1_Cbo, Sec1_Quantidade, ... Sec8_*,
Motivo_Saida, Data_Alta_Obito, Carater_Atend,
Medico_Cns, Medico_Cpf, Medico_Nome,
Data_Solicitacao, Autorizador_Cns, Autorizador_Cpf, Autorizador_Nome,
Data_Autorizacao, Cod_Orgao_Emiss
```

Colunas ausentes são tratadas como vazias, porém o controle de consistência exige os campos obrigatórios (número da APAC, data de nascimento, raça, logradouro, CEP, entre outros).

Datas são aceitas em AAAAMMDD, DDMMAAAA, DD/MM/AAAA e ISO (com ou sem hora), e normalizadas para AAAAMMDD no TXT. Textos devem usar caracteres compatíveis com CP1252 e respeitar a largura do layout.

## Regras de consistência e bases SIGTAP

O validador bloqueia a exportação (ERR) quando há:

- competência inválida ou mista entre as linhas;
- data de nascimento inválida;
- qualquer data do TXT preenchida e inválida (validade, solicitação, autorização, alta ou óbito, emissão);
- caractere não suportado no TXT (fora do CP1252 ou de controle);
- CEP inexistente, raça ou logradouro inválidos, datas incoerentes;
- idade máxima do procedimento excedida;
- quantidade zero no procedimento principal da APAC mãe.

Geram apenas aviso (AVS): texto acima da largura do layout (será truncado), reenvio de APAC presente no histórico (010084) e as regras SIGTAP ainda sem confirmação do comportamento oficial (códigos 000006 a 000009, 010040 e 010041: secundário obrigatório, sexo, quantidade máxima, par principal/secundário e CID). A constante `SEVERIDADE_HIPOTESE`, em `src/penna/validation/catalog.py`, promove essas regras a ERR quando forem confirmadas.

Quando uma base (S_CEP, S_PA, S_PAPA, S_PAHA, S_CID, S_PAREGR) não está disponível, a interface informa quantas regras foram desativadas na validação e quais. O catálogo S_PA utiliza a versão vigente na competência da planilha.

As tabelas SIGTAP ficam em `dados/bases_sia/` (S_PA, S_PAPA, S_PAHA, S_PAREGR, S_CID, S_DEPARA e XUPSHA), são versionadas no repositório e embutidas no executável.

- Bases da instalação do programa original: defina `PENNA_APAC_DIR` apontando para a pasta (por exemplo, `C:\APAC`). Ela tem prioridade sobre as embutidas.
- A base S_CEP não é distribuída. Sem ela, a regra de CEP é desativada.
- Download automático: com o seletor em Automático, o mês detectado na planilha é selecionado e, se o ZIP existir no FTP do DATASUS e não estiver em cache (`dados/sigtap_cache`), o download é iniciado com barra de progresso e a validação é refeita ao concluir. A escolha manual de um mês é preservada. Meses indisponíveis no FTP utilizam as bases locais, com aviso no status.

## Estrutura do projeto

```
PENNA_CONVERSOR/
|-- src/penna/
|   |-- paths.py                  Pastas e recursos (código-fonte e executável)
|   |-- core/                     Texto, datas, identificadores, competência
|   |-- config/                   penna_config.json: fábrica, carga, gate, gravação
|   |-- reference/                Tabelas SIA/SIGTAP (DBF/ZBF) e download do SIGTAP
|   |-- layout/                   TXT fiscal: ApacBody, blocos, cabeçalho, arquivo
|   |-- validation/               Motor de regras de consistência (RCONSIST)
|   |-- remittance/               Remessa, histórico, comprovante e demonstrativo
|   |-- cards/                    Fichas do paciente em PDF
|   |-- resumo/                   Resumo agregado da produção, sem dados de pessoas
|   |-- secretaria/               Canal seguro: pacote cifrado, credencial, cofre, relé e fila
|   |-- services/                 Casos de uso sem interface
|   |-- ui/                       Janela, widgets e tarefas em segundo plano
|   `-- __main__.py               python -m penna
|-- dados/
|   |-- bases_sia/                Bases SIGTAP versionadas
|   `-- modelo_ficha_*.xlsx       Modelo da ficha em PDF
|-- docs/                         ARQUITETURA.md, LGPD.md e secretaria/CONTRATO.md
|-- relay/                        Relé Apps Script, simulador e cliente de teste
|-- tests/                        Testes (unittest) e fixtures
|-- penna_config.example.json     Modelo de configuração
|-- pyproject.toml                Pacote instalável e configuração do ruff
|-- .github/workflows/ci.yml      Integração contínua
|-- Excel_Base.xlsx               Planilha-base
|-- Conversor.spec                Build PyInstaller (arquivo único)
|-- Master.spec                   Build do Penna Master (Secretaria)
|-- build_exe.bat                 Gera dist/PennaConversor.exe
|-- build_master.bat              Gera dist/PennaMaster.exe
|-- build_installer.bat           Gera executável e instalador
|-- installer.iss                 Script do Inno Setup 6
|-- requirements.txt              Dependências fixadas
`-- GUIA_DE_COMPILACAO.md         Guia de compilação
```

## Desenvolvimento

Ambiente local:

```bash
pip install -e .                      # pacote em modo editável (layout src)
copy penna_config.example.json penna_config.json   # e preencha os dados do estabelecimento
python -m penna                       # abre a interface
python -m unittest discover -s tests  # testes
ruff check .                          # lint
```

Como estender (detalhes em [docs/ARQUITETURA.md](docs/ARQUITETURA.md)):

- Nova regra de consistência: crie a `Regra` em `src/penna/validation/rules/`, registre o código em `validation/catalog.py` e inclua-a em `rules/__init__.py`.
- Novo campo do bloco 14: acrescente-o em `ApacBody` (`src/penna/layout/body.py`) na posição do layout e atualize o arquivo de referência de forma consciente (`PENNA_REGENERAR_GOLDEN=1`).
- Novos pacotes precisam de uma regra de dependência em `tests/test_arquitetura.py`.

Commits seguem mensagens objetivas por mudança; o CI (`unittest` e `ruff`) precisa passar.

## Testes e qualidade

```bash
python -m unittest discover -s tests
ruff check .
```

A suíte (240 testes) cobre o núcleo, o motor de validação, o parser SIGTAP, a remessa, as fichas, a configuração, os serviços, a interface e o fluxo Excel para TXT/PDF, além de um teste que impõe a direção das dependências entre pacotes. Arquivos de referência anonimizados em `tests/fixtures/` validam byte a byte o TXT (cabeçalho e blocos 14, 06 e 13), o comprovante e o demonstrativo. Os testes de interface são ignorados quando o `tkinter` não está disponível.

Os testes usam apenas dados fictícios. Em um clone limpo, rode `pip install -e .` e copie `penna_config.example.json` para `penna_config.json` antes de executá-los. O workflow de CI executa `unittest` e `ruff` a cada push.

## Privacidade e LGPD

O repositório não contém dados reais de pacientes nem a configuração do estabelecimento. Permanecem fora do Git (ver [`.gitignore`](.gitignore)):

- `penna_config.json`: CGC, CNES e dados do estabelecimento;
- `dados/remessas/`, `Formatado/` e `Temp/`: histórico e saídas com dados de pacientes, gerados em execução;
- `dados/sigtap_cache/`, `build/`, `dist/` e `installer_output/`: caches e artefatos de build.

O envio à Secretaria leva somente o resumo agregado e cifrado descrito em [Envio à Secretaria](#envio-à-secretaria); credenciais, chaves e a fila ficam em `%LOCALAPPDATA%\PennaConversor\secretaria`, fora do Git.

O histórico de remessas (`%USERPROFILE%\Penna\remessas`) armazena o TXT e o demonstrativo com nome, CPF, CNS e endereço em texto puro. O local, o prazo de retenção proposto e as medidas de proteção estão descritos em [docs/LGPD.md](docs/LGPD.md). Falhas inesperadas são registradas em `%LOCALAPPDATA%\PennaConversor\penna.log`.

## Solução de problemas

| Sintoma | Ação |
|---|---|
| A planilha não carrega | Confirme que o arquivo é `.xlsx`, `.xlsm` ou `.xls`. |
| Consistência reprovada | Corrija as ocorrências ERR listadas na tela e execute novamente. |
| Configuração inválida ao exportar | Preencha o `penna_config.json` a partir de `penna_config.example.json` e reabra o programa. |
| Cabeçalho com dados incorretos | Revise o `penna_config.json` e reabra o programa. |
| Regras SIGTAP desativadas | A base da competência não está disponível. Mantenha o seletor em Automático com acesso à internet ou defina `PENNA_APAC_DIR`. |
| Localizar o comprovante | Pasta `Penna\remessas` no perfil do usuário. |

## Licença

Uso interno. Consulte [LICENSE.txt](LICENSE.txt). É proibida a reprodução, distribuição ou revenda sem autorização escrita.
