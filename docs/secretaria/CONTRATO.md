# Contrato do canal Setor - Secretaria (Fase 0)

Rascunho para aprovação. Define o que trafega entre o **Penna Conversor** (setor), o **Penna Master**
e o **relé** (Google Apps Script). Nenhum segredo faz parte deste documento ou do repositório.

Versão do contrato: **1**.

## 1. Princípios

1. O dado que sai do setor é **agregado**; CPF, CNS, nome, endereço e número de APAC nunca saem do computador do setor.
2. O relé só **move arquivos já cifrados**; ele não os lê. Decide apenas quem pode gravar ou ler onde.
3. O setor é identificado **pelo token**, nunca por um campo da requisição: um setor não consegue escrever nem ler a pasta de outro.
4. Tudo o que depende do Google (URL do relé, token) fica dentro da credencial cifrada, não no executável.

## 2. Perfis e credenciais

| Perfil | Quem | Credencial |
|---|---|---|
| `setor` | Um login por setor | Arquivo `.cred` aberto pela senha do setor; contém a chave do setor, o token e a URL do relé |
| `master` (analista) | 1 a 2 pessoas | Cofre aberto pela senha de cada pessoa; contém a URL do relé, o token de cada master e as chaves de todos os setores (com a numeração `kid`) e a chave do final. Confere, fecha e **publica** |
| `final` | 1 a 2 pessoas | Cofre só do final: URL do relé, o token dele e a **chave do final**. Não tem as chaves dos setores. Só **recebe** o consolidado que o analista publica |

O **token** é um valor aleatório de 32 bytes (`secrets.token_urlsafe(32)`), gerado no computador de quem o usa.
O relé guarda somente o `SHA-256` do token (64 caracteres hexadecimais). Quem cadastra um setor (master) envia o hash,
e o token nunca passa pelo relé em claro no cadastro.

Detalhes da implementação (`src/penna/secretaria`):

- A senha vira chave por **Argon2id** (padrão 128 MiB, 4 passadas, 4 faixas; os parâmetros ficam no arquivo e são limitados na leitura). Senha mínima: 8 caracteres (o programa recomenda frases mais longas, porque não há bloqueio por tentativas).
- A credencial (`.cred`) e o cofre são JSON. No cofre, uma chave-mestra aleatória cifra o conteúdo do analista e cada analista tem um espaço com essa chave embrulhada pela própria senha. A **chave do final** fica dentro desse conteúdo e também numa seção própria (URL e tokens dos finais); cada final tem um espaço que embrulha só essa chave. O arquivo entregue ao final (`exportar_final`) leva apenas a seção dos finais e os espaços deles, sem o conteúdo do analista.
- **Não há assinatura separada.** O AES-GCM já autentica: só quem tem a chave do setor (o setor e o master) produz um pacote que abre. A chave pública do master no executável, prevista antes, deixa de ser necessária.
- Remover um master do cofre não anula cópias antigas que ele já tenha; nesse caso gire as chaves dos setores e revogue o token dele no relé.

## 3. Formato do pacote `.penna`

Binário, usado para resumos (setor -> analista), painéis (analista -> setor) e consolidados (analista -> final).

```
offset  tamanho  conteúdo
0       6        magia ASCII "PENNA1"
6       2        tamanho H do cabeçalho (big-endian)
8       H        cabeçalho em JSON UTF-8 (em claro, autenticado)
8+H     12       nonce aleatório (novo a cada arquivo)
20+H    N        texto cifrado AES-256-GCM, com a etiqueta de 16 bytes no fim
```

- Dados associados (AAD) da cifragem: os bytes de `0` a `8+H` (magia, tamanho e cabeçalho). Trocar o cabeçalho invalida o arquivo.
- Cabeçalho:

```json
{"f": 1, "tipo": "resumo", "setor": "FATURAMENTO", "cmpt": "202606", "ver": 1, "kid": 1}
```

| Campo | Significado |
|---|---|
| `f` | versão do formato do pacote |
| `tipo` | `resumo` (setor -> analista), `painel` (analista -> setor) ou `consolidado` (analista -> final) |
| `setor` | identificador do setor: `^[A-Z0-9_]{2,30}$` |
| `cmpt` | competência `AAAAMM` |
| `ver` | versão do envio (inteiro, crescente por setor e competência) |
| `kid` | número da chave do setor (rotação de senha/chave) |

O nome do arquivo no Drive é neutro: `<AAAAMM>_v<ver>.penna`, dentro de `entrada/<SETOR>/` ou `saida/<SETOR>/`.

### 3.1 Conteúdo do `resumo` (antes de cifrar)

JSON UTF-8. Somente campos agregados:

```json
{
  "esquema": 1,
  "gerado_em": "2026-07-03T14:10:00-03:00",
  "app": "penna-conversor 1.x",
  "responsavel": "texto livre opcional",
  "cmpt": "202606",
  "totais": {"apacs": 42, "qtde": 118},
  "linhas": [
    {"proc": "0905010035", "faixa": "40-59", "sexo": "F", "municipio": "330340", "apacs": 6, "qtde": 12}
  ]
}
```

Regras:

- `faixa`: `0-4`, `5-14`, `15-19`, `20-39`, `40-59`, `60+`. Idade exata e data de nascimento nunca são enviadas.
- **Supressão de células pequenas:** uma combinação com `qtde` abaixo de 5 é somada em `faixa = "*"`, `sexo = "*"`.
- Nenhum campo de texto livre dos pacientes. `responsavel` é só registro, não autenticação.
- `apacs` = APACs (linhas da planilha) em que o procedimento aparece; `qtde` = soma das quantidades. Os códigos de procedimento têm 10 dígitos.
- **Sem valores em reais por enquanto:** o leitor do SIGTAP ainda não traz o valor do procedimento. O campo `valor` entra numa versão futura do esquema.
- `faixa` e `sexo` valem `ND` quando o dado não existe ou não é utilizável, e `*` quando foram agrupados pela regra acima; o município vale `ND` ou `*` do mesmo modo.

### 3.2 Conteúdo do `painel` (antes de cifrar)

Publicado pelo master, cifrado com a chave do setor, quando a competência é fechada:

```json
{
  "esquema": 1, "tipo": "painel", "setor": "FATURAMENTO", "cmpt": "202606", "ver": 2,
  "publicado_em": "2026-07-03T12:00:00-03:00",
  "resumo": { "...o resumo da versão fechada, como na seção 3.1..." },
  "serie": [{"cmpt": "202605", "apacs": 6, "qtde": 6}, {"cmpt": "202606", "apacs": 8, "qtde": 8}]
}
```

### 3.3 Conteúdo do `consolidado` (antes de cifrar)

É o mesmo conteúdo do `painel`, com `"tipo": "consolidado"` e o campo `publicado_por` (nome do analista). Vai cifrado com a **chave do final** (`kid` 1), no mesmo ato da publicação do painel. Como o resumo já é agregado (seção 3.1), o final não recebe dado pessoal nem os pacotes brutos dos setores.

`serie` traz os totais das competências já fechadas do setor, até a publicada (no máximo 12), para o gráfico mensal. O cabeçalho do pacote usa o `kid` atual do setor: depois de girar a chave, o setor precisa da credencial nova para abrir o painel.

## 4. Estados da competência

```
(nada) --enviar--> enviada --master--> em_conferencia --master--> fechada
                      ^                                              |
                      |                                              v
                 retificada <--enviar-- reaberta <------master-------+
```

| Estado | Quem define | O setor pode enviar? | O setor vê o painel? |
|---|---|---|---|
| `enviada` | relé (ao receber) | sim | não |
| `em_conferencia` | master | sim | não |
| `fechada` | master | **não** | sim, depois de publicado |
| `reaberta` | master | sim | não |
| `retificada` | relé (envio após `reaberta`) | sim | não |

Reenviar exige `ver` **maior** que a última versão da competência. Vale sempre a última versão.

## 5. Protocolo do relé

Requisição: `POST` na URL da implantação, corpo JSON (`Content-Type: text/plain`). Resposta: JSON.
Toda resposta tem `ok` (booleano); em erro, `erro` com um código.

Campos comuns: `v` (contrato, `1`), `op`, `token`, `ts` (epoch em milissegundos; tolerância de 10 minutos).

| `op` | Perfil | Campos | Resposta |
|---|---|---|---|
| `ping` | qualquer | | `perfil`, `setor`, `servico` |
| `enviar` | setor | `cmpt`, `ver`, `dados` (base64) | recibo: `cmpt`, `ver`, `estado`, `recebido_em`, `sha256` |
| `importar` | master | `setor`, `cmpt`, `ver`, `dados` (base64) | igual ao `enviar`; grava a entrada em nome do setor (dados antigos), com as mesmas regras de versão e de competência fechada |
| `status` | setor | | `competencias`: lista de `cmpt`, `estado`, `ver`, `recebido_em`, `publicado` |
| `painel` | setor | `cmpt` | `dados` (base64), `sha256`; só se `fechada` e publicado |
| `listar` | master | `cmpt` (opcional) | `competencias` com `setor` incluído |
| `baixar` | master | `setor`, `cmpt`, `ver` (opcional) | `dados` (base64), `sha256` |
| `estado` | master | `setor`, `cmpt`, `estado` (`em_conferencia`, `fechada`, `reaberta`) | `estado` |
| `publicar` | master | `setor`, `cmpt`, `dados` (painel do setor, base64), `final` (consolidado, base64) | `sha256`, `publicado_em`; só se `fechada`; sem `final`, `parametro_invalido` |
| `cadastrar` | master | `hash`, `perfil`, `setor` (se perfil `setor`), `nome` | `ok` |
| `revogar` | master | `hash` | `ok` |
| `tokens` | master | | lista de `hash8`, `perfil`, `setor`, `nome`, `ativo`, `criado_em` |
| `listar_final` | final, master | | `publicados`: lista de `setor`, `cmpt`, `ver`, `publicado_em`, `sha256` |
| `baixar_final` | final, master | `setor`, `cmpt` | `dados` (base64), `sha256`, `publicado_em`; `nao_publicado` se não houver |

Códigos de erro: `contrato_invalido`, `operacao_invalida`, `nao_autorizado`, `proibido`, `relogio_fora`,
`parametro_invalido`, `arquivo_grande`, `arquivo_invalido`, `versao_antiga`, `competencia_fechada`,
`inexistente`, `nao_publicado`, `competencia_nao_fechada`, `estado_invalido`, `ja_existe`, `ocupado`, `erro_interno`.

Limites: arquivo decodificado até **2 MiB**; as chamadas são serializadas por trava (uma de cada vez).
Transições do `estado` do master: `em_conferencia` a partir de `enviada`/`retificada`; `fechada` somente a partir de `em_conferencia`; `reaberta` somente a partir de `fechada`.
O `revogar` não permite ao master revogar o próprio token (`proibido`).
O `cadastrar` aceita os perfis `setor`, `master` e `final`, só pelo master (analista). Sair de `fechada` (reabrir) apaga o painel do setor **e** o consolidado do final.

## 6. O que o relé guarda

- No Drive: `entrada/<SETOR>/<AAAAMM>_v<ver>.penna`, `saida/<SETOR>/<AAAAMM>.penna` e `final/<SETOR>/<AAAAMM>.penna`.
- Nas propriedades do script: `tok:<sha256>` (perfil, setor, ativo), `est:<SETOR>:<AAAAMM>` (estado, versão, hash, hora), `pub:<SETOR>:<AAAAMM>` e `fin:<SETOR>:<AAAAMM>` (hash, versão, hora e nome do analista que publicou).
- Nunca: o token em claro, chaves de cifragem, ou conteúdo legível dos pacotes.

## 7. Limites assumidos

- A URL do relé pode ser acessada por quem tiver o link; a proteção é o token e a cifragem.
- O relé não limita tentativas por frequência (somente a trava e as cotas do Apps Script); o tamanho é limitado.
- O registro de auditoria é o log de execuções do Apps Script. Um registro próprio fica para a Fase 3.
- A senha é do setor, não da pessoa.
- A conta que hospeda o relé é ponto único de falha. Enquanto o relé estiver fora do ar, os envios ficam na fila local dos setores; para trocar de conta, publica-se outro relé e o master gera novas credenciais (a credencial guarda a URL).

## 8. O que a Fase 0 precisa confirmar na prática

1. Publicar o script como aplicativo da Web, executando como o dono e com acesso para qualquer pessoa com o link.
2. Um `POST` de ponta a ponta a partir do Python, seguindo o redirecionamento do Apps Script.
3. Gravar e ler um pacote cifrado fictício; medir o tempo de resposta e o tamanho aceito.
4. Revogar um token e ver a recusa imediata.
