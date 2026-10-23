# Relé Penna (Fase 0)

Script do Google Apps Script que recebe e entrega pacotes cifrados entre os setores e a Secretaria.
O contrato está em [`docs/secretaria/CONTRATO.md`](../docs/secretaria/CONTRATO.md). Use **somente dados fictícios** nesta fase.

| Arquivo | Para quê |
|---|---|
| `Codigo.gs` | O relé, para colar no Apps Script |
| `cliente_teste.py` | Cliente de linha de comando que cifra, envia e lê pacotes fictícios |
| `simulador.js`, `teste_rele.js` | Apps Script simulado em memória e testes do relé |
| `servidor_simulado.js` | Servidor local que imita o Apps Script, para testar o cliente sem o Google |
| `test_cliente.py` | Testes do formato do pacote |

Os arquivos `config*.json` (URL, token e chaves) ficam fora do git.

## Testes locais (sem Google)

```bash
node --test relay/teste_rele.js
python -m unittest relay.test_cliente -v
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

## Roteiro de teste na ponta a ponta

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
