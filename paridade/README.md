# Paridade Python x Java

Esta é a régua da migração para Java (plano em `docs/migracao_spring/PLANO_SPRING_BOOT.md`, fase F0). O Python está **congelado** desde 2026-12-07 (Q-08) e é o oráculo. Uma parte do Java só substitui a parte do Python quando gera **os mesmos bytes** para o mesmo corpus.

**Nada aqui é dado real.** Os nomes são inventados. CPF, CNS e números de APAC são calculados por fórmula. O estabelecimento é o "ESTABELECIMENTO EXEMPLO", e a configuração é a do `penna_config.example.json`.

## O que tem

| Pasta ou arquivo | O que é |
|---|---|
| `corpus/*.xlsx` | Planilhas fictícias do Conversor, uma por caso (`gerar_corpus.py`) |
| `esperado/<caso>/` | Saídas do Python para cada planilha (`gerar_esperado.py`) |
| `esperado/vetores/` | Dígito verificador da APAC, CPF e CNS, e as funções do pacote core (`core.tsv`: texto, datas, competência, CPF e CNS), para uma lista fixa de entradas; em `config/`, um caso por `penna_config.json` fictício com o que o Python leu, mesclou, acusou e escolheu de versão; em `referencia/` (gerado por `vetores_referencia.py`), as bases SIA do projeto, DBF/ZBF estragados de propósito, a árvore `BACKUP`, vigência, habilitações do CNES e ZIP do SIGTAP fictícios; em `layout/` (gerado por `vetores_layout.py`), o TXT APAC-MAG: campos do bloco 14, blocos, cabeçalho e checksum de linhas difíceis, o cabeçalho com cada config, nomes de arquivo, a leitura do TXT e as linhas de cada planilha do corpus com o TXT que o Python gera delas; em `validacao/` (gerado por `vetores_validacao.py`), planilhas fictícias validadas em quatro cenários de bases (ocorrências, `SEQ` e regras desativadas), o contexto lido das tabelas do projeto, o catálogo e os caracteres em que o `isdigit` e o cp1252 do Python decidem; em `remessa/` (gerado por `vetores_remessa.py`), a formatação dos relatórios, o estabelecimento com cada config e S_SS fictícias, as descrições e regras das tabelas do projeto, comprovantes e seções do demonstrativo de casos difíceis (bytes), o que `registrar_remessa` grava com o relógio fixo e o que `apacs_exportadas` lê de uma árvore fictícia. Em `numeracao/` (gerado por `vetores_numeracao.py`), o tipo pelo quinto dígito e pelo procedimento, o dígito verificador, listas de números lidas de texto e de arquivo (UTF-8 com e sem BOM, cp1252, "utilizados") e juntadas, o `numeracao_usada.json` lido de 24 arquivos (bons, quebrados e de formato estranho) e gravado com o relógio fixo, e 32 cenários de distribuição em vários passos. Em `fichas/` (gerado por `vetores_fichas.py`), as fichas em PDF: o modelo lido do `.xlsx` (o enxuto do projeto, ele com um "original" fictício, o original sozinho e o `modelo_estranho.xlsx`, escrito à mão por `modelo_estranho.py` com o que o do projeto não exercita), os textos e formatos, a largura e a quebra de linha em cada fonte (Carlito e Liberation Sans, as que o Java embute) e a tabela de larguras inteira de cada uma, a ficha montada de 86 linhas (41 inventadas e 45 do corpus) com a escala e o desenho (as chamadas ao canvas, uma a uma), as fichas avulsas do `gerar_ficha_pdf` e o `fichas.pdf` de uma planilha fictícia, que o Java compara por página, texto e imagem. Em `prontuarios/` (gerado por `vetores_prontuarios.py`), a LISTAGEM lida de 48 Excels fictícios (do openpyxl e escritos à mão, com o que o openpyxl em modo somente leitura faz de cada célula estranha), a chave do cabeçalho para todo caractere, o conteúdo de 24 pacientes, o modelo, nomes de arquivo, o desenho e o `prontuarios.pdf` de 3 pacientes. Em `resumo/` (gerado por `vetores_resumo.py`), a faixa etária, o resumo agregado em bytes (inventados, sorteados, as planilhas do corpus e as linhas lidas de cada TXT esperado), a análise e a variação percentual. Em `servicos/` (gerado por `vetores_servicos.py`), a leitura da planilha pelo pandas de 48 Excels fictícios, os textos do fim da exportação e os arquivos; as saídas de cada planilha do corpus são as de `esperado/<caso>/`. Barra, tabulação e quebra de linha vêm escapadas (`\\`, `\t`, `\n`, `\r`) |
| `esperado/MANIFESTO.json` | Commit do Python que gerou as saídas |
| `INVENTARIO_TESTES.md` | Os 900 testes do Python e o destino de cada um no Java (`inventario.py`) |
| `test_paridade.py` | Roda no CI: o Python de hoje ainda gera exatamente o que está em `esperado/` |

Em cada caso de `esperado/`:
- `validacao.txt`: o relatório de consistência no formato do RCONSIST, mais as regras desativadas;
- `saida.txt`: o TXT fiscal em bytes exatos (cp1252, CRLF). Só existe quando não há erro bloqueante, como no Conversor;
- `comprovante.txt` e `demonstrativo.txt`: os relatórios da remessa em bytes exatos;
- `resultado.json`: a competência, o nome do TXT, as contagens, o resumo e o SHA-256 de cada arquivo.

## Os casos

| Caso | O que cobre |
|---|---|
| 01_referencia | A APAC do teste golden, com identificadores válidos |
| 02_varias_apacs | 6 APACs com variações: sexo, raça, sem complemento, sem secundários, quantidades |
| 03_textos | Acentos, minúsculas, espaços sobrando, nomes e endereços longos (truncamento), apóstrofo e hífen |
| 04_datas | Datas com barra, no formato ISO e como célula de data do Excel |
| 05_identificacao | CPF com e sem máscara, CPF inválido, sem CPF, sem CNS, CNS inválido, CNS provisório |
| 06_erros | Linhas que bloqueiam o TXT, incluindo a data como número de série do Excel, que o Python recusa |
| 07_outro_mes | Competência de julho (`.JUL`) e uma linha com competência divergente |
| 08_vazia | Planilha só com o cabeçalho |
| 09_codigos | Uma linha mirando cada código do catálogo de validação |

**Códigos do catálogo cobertos: 18 de 26.** Os 8 que faltam precisam de uma destas coisas:
- uma base que não está no repositório: `010022` (CEP, a S_CEP não é pública aqui);
- o histórico de remessas: `010084`;
- procedimentos específicos ainda não montados no corpus: `000007`, `000016`, `000024`, `010032`, `010040` e `010041`.

Esses 8 continuam cobertos pelos testes unitários do inventário.

## Ambiente fixo

O gerador fixa o ambiente para que o resultado não dependa da máquina:
- **Configuração:** o `penna_config.example.json`.
- **Tabelas:** só as de `dados/bases_sia`, que são públicas. A instalação do programa original (`C:/APAC`) é desligada, porque pode ter dado real. Se ela continuar acessível, o gerador aborta. O cache do SIGTAP e o histórico de remessas não são usados.
- **Datas:** a data do TXT e a do comprovante são sempre 01/07/2026.

## Comandos (na raiz do projeto)

```powershell
python -m paridade.gerar_corpus
```
Cria as planilhas que faltam. Com `--refazer`, recria todas.

```powershell
python -m paridade.gerar_esperado
```
Gera de novo as saídas de referência. Use só quando o corpus mudar ou quando uma correção do Python mudar uma saída de propósito.

```powershell
python -m paridade.inventario
```
Gera de novo o inventário dos testes.

```powershell
python -m unittest discover -s paridade -t .
```
Faz a mesma conferência que o CI.

**Correção no Python congelado:** se ela muda uma saída, o `test_paridade` falha. Nesse caso:
1. gere de novo com `gerar_esperado`;
2. confira o diff de `esperado/`;
3. faça a mesma correção no Java;
4. faça um commit só com as duas coisas.

Os arquivos de `esperado/` não passam por conversão de fim de linha (`.gitattributes`), porque a comparação é byte a byte.

## Vetor do banco (F3)

`python -m paridade.gerar_banco` (precisa do Docker; usa `postgres:17-alpine` local) grava `esperado/vetores/banco/esquema.json`: as consultas ao catálogo do PostgreSQL e as linhas que o esquema do Python (`esquema_pg`) produz. O Java (`EsquemaTest`) roda as mesmas consultas no esquema criado pelo Flyway. Não entra no `gerar_esperado`.
