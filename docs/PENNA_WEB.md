# Penna Web (Docker)

A ficha digital no navegador: o mesmo sistema do Penna Beta (as mesmas telas e as mesmas regras do Conversor), servido por **FastAPI** sobre **PostgreSQL**. Entra só no servidor; o Conversor de produção e o `.exe` do Beta não mudam.

## Como funciona

| Peça | Onde | O que faz |
|---|---|---|
| Tela | `ficha/ui/web/` | A mesma página do Beta. No navegador ela chama o servidor por HTTP (`/api/<método>`); na janela instalada continua usando a ponte do pywebview. |
| Servidor | `ficha/web/` | Sessão por login (cookie), uma ponte por sessão, envio e download de arquivos, rota de saúde. |
| Banco | `ficha/dados/pg.py`, `esquema_pg.py` | PostgreSQL com a mesma interface do SQLite: os serviços (`ficha/servicos`) não mudam. A bateria de testes da ficha roda nos dois bancos. |

No navegador não existe "escolher arquivo/pasta do computador": o que a pessoa envia (TXT das numerações, Excel de histórico) vai pelo próprio navegador, e o que o sistema gera (TXT, Excel, PDF) sai como link de download. Cada sessão só enxerga os próprios arquivos, que somem quando ela termina.

## Conversor Excel (planilha para TXT)

O menu **Conversor Excel** (analista e administrador) faz no navegador o mesmo que o Penna Conversor instalado, chamando o mesmo código (`penna.services`):

1. A pessoa arrasta (ou escolhe) a **planilha Excel**; se quiser, também os **TXT das numerações de APAC**.
2. O programa confere a consistência (as mesmas regras e a mesma base SIGTAP) e mostra o relatório. **Com erro bloqueante, nada é gerado.**
3. Sem erro, ela marca o que quer (**TXT fiscal**, **fichas em PDF**) e baixa: o TXT (com a extensão do mês, por exemplo `.JUN`), o comprovante, o demonstrativo e o PDF das fichas. O TXT sai idêntico ao do Conversor instalado.
4. Planilha de **prontuário** (aba LISTAGEM) é reconhecida sozinha e gera o PDF dos prontuários, só com as linhas visíveis do filtro.

Detalhes que valem lembrar:

* As **numerações do Conversor Excel** são independentes do estoque de numerações da ficha: a lista do TXT fica na sessão da pessoa, e os números que saem no TXT são marcados como usados num arquivo do servidor (volume `penna_dados`), para nunca saírem duas vezes.
* O **histórico de remessas** (que alimenta o aviso "APAC já enviada") é um só para o servidor inteiro (volume `penna_remessas`).
* A **base SIGTAP** do mês da planilha é baixada do DATASUS pelo próprio servidor (botão "Baixar a base de ..."), e fica guardada no volume `penna_sigtap`. O servidor precisa de saída para a internet só para isso.
* O `penna_config.json` do servidor (`config/`) vale para todos: sem ele (ou com valores de fábrica) o TXT fica bloqueado, como no Conversor.
* Fora desta primeira versão: **enviar para a Secretaria** (o relé) e o painel da Secretaria continuam só no Conversor instalado.

## Subir

```bash
cp penna_config.example.json config/penna_config.json   # edite com os dados do estabelecimento (fora do git)
echo "POSTGRES_PASSWORD=$(openssl rand -hex 24)" > .env  # fora do git
docker compose up -d --build
docker compose exec penna-web python -m ficha.web.criar_admin
```

O site responde em `http://127.0.0.1:8000` (só no próprio servidor). Quem fica na frente, com HTTPS, é o proxy reverso (veja abaixo).

Sem `config/penna_config.json` o programa usa os valores de fábrica e **bloqueia a geração do TXT** (a mesma regra do Conversor).

## Variáveis de ambiente

Todas opcionais, exceto a senha do banco (`POSTGRES_PASSWORD`, no `.env`).

| Variável | Padrão | Para quê |
|---|---|---|
| `POSTGRES_PASSWORD` | (obrigatória) | Senha do PostgreSQL. Use só letras e números (ela entra numa URL). |
| `PENNA_PORTA` | `8000` | Porta no servidor (só em `127.0.0.1`). |
| `PENNA_COOKIE_SEGURO` | `1` | Cookie de sessão só por HTTPS. Use `0` apenas para testar sem HTTPS. |
| `PENNA_SESSAO_MINUTOS` | `120` | Minutos sem uso até a sessão cair. |
| `PENNA_LIMITE_ENVIO_MB` | `50` | Tamanho máximo de cada arquivo enviado. |
| `PENNA_PERMITIR_PRIMEIRO_ACESSO` | `0` | `1` mostra a tela de criar o primeiro administrador (deixe `0`; use `criar_admin`). |
| `PENNA_DATABASE_URL` | montada pelo compose | `postgresql://usuario:senha@host:5432/banco`. |

## Dados e volumes

* `penna_pg`: o banco (pacientes, fichas, numerações, auditoria). **É o que precisa de cópia de segurança.**
* `penna_remessas`: histórico de remessas que o programa grava (TXT, comprovante e demonstrativo de cada geração).
* `penna_dados`: controle dos números de APAC já usados pelo Conversor Excel.
* `penna_sigtap`: bases SIGTAP baixadas do DATASUS (podem ser baixadas de novo).
* `./config`: `penna_config.json` (somente leitura).

Além do banco, vale copiar `penna_remessas` e `penna_dados` de vez em quando (o histórico de remessas e o controle de números). O `atualizar.sh` copia só o banco.

Cópia de segurança do banco (o botão "Cópia de segurança" da tela não existe no navegador):

```bash
docker compose exec -T db pg_dump -U penna -Fc penna > penna_$(date +%F).dump
```

## Em produção

* **HTTPS:** coloque um proxy reverso (Caddy, nginx ou Traefik) na frente de `127.0.0.1:8000`, com certificado válido. O cookie de sessão só viaja por HTTPS.
* **Um processo só:** as sessões ficam na memória; não use `--workers` maior que 1.
* **Só a porta do proxy** fica visível na internet. O banco não publica porta.
* Leia `docs/ficha_online/PLANO.md` (seções 7 e 8) antes de expor o servidor; a ciência da gestão (P-08) vem antes de ir ao ar.

## Limites conhecidos

* **PDF no Linux:** as fontes do PDF (Calibri e Arial) são procuradas em `C:/Windows/Fonts`; no contêiner o programa cai para a Helvetica, e alguns textos das fichas ficam um pouco mais largos.
* A trava de senha errada é por login (5 erros, 30 s), não por endereço IP.
* Imagem baseada em Python 3.10 (a versão do projeto), que já saiu de suporte.
