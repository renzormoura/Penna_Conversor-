# Relé Penna (Fase 0)

Script do Google Apps Script que recebe e entrega pacotes cifrados entre os setores e a Secretaria.
O contrato está em [`docs/secretaria/CONTRATO.md`](../docs/secretaria/CONTRATO.md). Use **somente dados fictícios** nesta fase.

| Arquivo | Para quê |
|---|---|
| `Codigo.gs` | O relé, para colar no Apps Script |
| `cliente_teste.py` | Cliente de linha de comando que cifra, envia e lê pacotes fictícios |
| `simulador.js`, `teste_rele.js` | Apps Script simulado em memória e testes do relé |
| `gerar_planilha_ficticia.py` | Planilha de APACs fictícias para testar o envio |
| `servidor_simulado.js` | Servidor local que imita o Apps Script, para testar o cliente sem o Google |

Os arquivos `config*.json` (URL, token e chaves) ficam fora do git.

## Testes locais (sem Google)

```bash
node --test relay/teste_rele.js
python -m unittest tests.test_secretaria -v
```

## Publicar o relé de teste

Faça com a conta Google do setor de faturamento, já com verificação em duas etapas.

1. Gere o token do master e guarde-o. O hash é o que vai para o script:
   ```bash
   python relay/cliente_teste.py gerar-token
   ```
2. Abra <https://script.google.com>, **Novo projeto**, e cole o conteúdo de `relay/Codigo.gs` no lugar do código inicial.
3. Em `HASH_MASTER_INICIAL`, cole o **HASH** (64 caracteres) do passo 1.
4. No menu de funções do editor, escolha `iniciar` e clique em **Executar**. Na primeira vez o Google pede autorização: *Revisar permissões*, escolha a conta, **Avançado**, *Acessar (nome do projeto) (não seguro)*, **Permitir**. O aviso é normal porque o script é seu e não foi verificado pelo Google.
5. Confira, em *Execuções*, que `iniciar` terminou. No Drive da conta aparece a pasta `PENNA_SECRETARIA` com `entrada` e `saida`.
6. Apague o valor de `HASH_MASTER_INICIAL` no código (volte a `''`) e salve.
7. **Implantar** > **Nova implantação** > tipo **App da Web**:
   - *Executar como*: **Eu**;
   - *Quem pode acessar*: **Qualquer pessoa**.
   Copie a **URL do app da Web** (termina em `/exec`).
8. Crie `relay/config_local.json`, que não vai para o git:
   ```json
   {"url": "COLE_A_URL_AQUI", "token": "COLE_O_TOKEN_DO_PASSO_1"}
   ```

Sempre que mudar o código, use **Implantar** > **Gerenciar implantações** > editar > **Nova versão**. A URL continua a mesma.

## Roteiro com o Penna Master e o Conversor (recomendado)

Use **somente dados fictícios**. Tudo roda no mesmo computador: o Master e o Conversor guardam seus arquivos em pastas diferentes de `%LOCALAPPDATA%\PennaConversor`.

**1. Preparar.** Gere os dois executáveis (`build_master.bat` e `build_exe.bat`) ou use `dist\PennaMaster.exe` e `dist\PennaConversor.exe`. Crie a planilha fictícia:

```bash
python relay/gerar_planilha_ficticia.py planilha_ficticia.xlsx
```

**2. Master: criar o cofre.** Abra o PennaMaster. No primeiro acesso informe seu nome e uma senha de 8+ caracteres (de preferência uma frase) e deixe a URL em branco. O programa mostra o **hash do master**: clique em Copiar hash.

**3. Publicar o relé.** Siga os passos de "Publicar o relé de teste" (acima), mas no passo 1 o hash é o copiado no Master (não use `gerar-token`). Ao final você terá a **URL terminada em /exec**.

**4. Master: configurar o relé.** Botão Relé, cole a URL e clique em Salvar e testar. Deve aparecer "Relé respondeu e reconheceu este master." em verde.

**5. Master: cadastrar um setor.** Botão Cadastrar setor: código `FATURAMENTO`, uma senha para o setor (8+ caracteres) e onde salvar o `FATURAMENTO.cred`.

**6. Conversor: enviar.** Abra o PennaConversor e arraste a `planilha_ficticia.xlsx`. Clique em Enviar à Secretaria, escolha o `FATURAMENTO.cred`, digite a senha do setor, confira o resumo (deve dizer 120 APACs) e confirme. O botão Status deve mostrar 2026/06, versão 1, "Recebida".

**7. Master: conferir e fechar.** Botão Atualizar, selecione a linha, Conferir (abre os totais e as linhas) e depois Fechar e publicar.

**8. Conversor: ver o painel.** Botão Painel: abre o dashboard de junho de 2026. Botão Status: a competência aparece "Fechada".

**9. Painel geral.** No Master, botão Painel geral.

**10. Casos para provocar:**
- enviar de novo a mesma competência depois de fechada (deve recusar com a mensagem da competência fechada);
- Reabrir no Master, corrigir e reenviar no Conversor (versão 2, "Retificada");
- desligar a internet e enviar (deve guardar na fila e avisar); religar e usar Status (reenvia sozinho);
- Nova credencial no Master e tentar enviar com a credencial antiga (deve ser recusada).

**O que anotar** (decide o que ajustar antes de usar de verdade):

1. O botão Salvar e testar funcionou de primeira? Se deu "resposta inesperada", a implantação não está como "Qualquer pessoa".
2. Quantos segundos leva: o Enviar, o Atualizar e o Painel geral (a primeira abertura baixa todos os resumos; as próximas usam o cache).
3. Algum bloqueio ou aviso do Google na conta (verificação, limite, pedido de login)?
4. O Windows ou o antivírus reclamou de algum dos executáveis?
5. A tela cabe e fica legível no computador do setor (resolução e escala)?
6. Os números do painel batem com a planilha (APACs, procedimentos, sexo, faixas)?
7. Tudo o que você estranhou no texto ou no fluxo.

Para refazer do zero: feche os programas, apague as pastas `%LOCALAPPDATA%\PennaConversor\master` e `%LOCALAPPDATA%\PennaConversor\secretaria` e crie um relé novo (ou apague `PENNA_SECRETARIA` do Drive e rode `iniciar()` de novo).

## Roteiro alternativo pela linha de comando

```bash
python relay/cliente_teste.py ping
python relay/cliente_teste.py cadastrar FATURAMENTO
python relay/cliente_teste.py cadastrar FARMACIA
python relay/cliente_teste.py --config relay/config_FATURAMENTO.json enviar 202606 1
python relay/cliente_teste.py --config relay/config_FATURAMENTO.json status
python relay/cliente_teste.py listar
python relay/cliente_teste.py baixar FATURAMENTO 202606
python relay/cliente_teste.py estado FATURAMENTO 202606 em_conferencia
python relay/cliente_teste.py estado FATURAMENTO 202606 fechada
python relay/cliente_teste.py publicar FATURAMENTO 202606
python relay/cliente_teste.py --config relay/config_FATURAMENTO.json painel 202606
python relay/cliente_teste.py --config relay/config_FARMACIA.json painel 202606
python relay/cliente_teste.py tokens
```

O esperado:

- o `enviar` devolve um recibo e `hash confere com o enviado: True`;
- reenviar com a mesma versão falha com `versao_antiga`;
- `baixar` mostra o conteúdo fictício decifrado;
- `painel` do FATURAMENTO funciona só depois de fechada e publicada;
- `painel` do FARMACIA falha com `inexistente`: um setor não alcança o painel de outro;
- depois de `fechada`, um novo `enviar` falha com `competencia_fechada`.

## O que anotar (decide a Fase 1)

1. O `POST` do Python chegou ao Google e a resposta voltou em JSON (o Apps Script responde com redirecionamento)?
2. Tempo de cada chamada (o `enviar` imprime os segundos).
3. Algum bloqueio ou aviso da conta (restrição, pedido de verificação)?
4. Revogue um setor com `python relay/cliente_teste.py revogar relay/config_FARMACIA.json` e confirme que o `ping` dele passa a falhar.

## Cuidados

- O token e as chaves em `config*.json` são segredos: não envie por e-mail nem comite.
- A URL do app da Web não é segredo forte; a proteção é o token e a cifragem.
- Se a conta do Google for bloqueada, o relé para: mantenha um segundo responsável na recuperação da conta.
