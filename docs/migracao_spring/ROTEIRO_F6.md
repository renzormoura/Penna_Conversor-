# Roteiro da F6: paridade com o banco real

Este roteiro é executado **por você, no servidor**. Nada aqui toca o banco de produção (M-04) nem sai do servidor
(M-11). A ferramenta imprime só contagens e nomes de método.

## O que já está pronto (no repositório)

- Java completo (F2 a F5), `./mvnw verify` verde.
- `ComparadorAoVivo` (`java/penna-paridade`): entra nos dois servidores com o mesmo login, faz as mesmas 13 leituras
  da tela mais `obter_ficha` e `historico_ficha` das 20 primeiras fichas, e compara a resposta byte a byte.
  Só leitura. A senha é digitada no terminal e descartada.

## O que falta e depende de você

1. **Janela de ensaio (Q-05):** um dia fora do fechamento da competência.
2. **Acesso ao servidor** e um `pg_dump` recente (`./atualizar.sh --so-backup`).
3. **Senha digitada por você** para cada perfil que quiser comparar (um login de cada: administrador, digitador,
   master). Nunca em arquivo, variável ou conversa.
4. **Dockerfile do Java** (`java/Dockerfile`, rascunho): conferir e subir a imagem à mão.
5. As decisões pendentes da F5 (resumo do digitador, `definir_tema`, cota de envio) afetam o que será "diferença".

## Passo a passo

1. **Cópia do banco.** Criar `penna_ensaio` e `penna_ensaio_py` a partir do mesmo `pg_dump`:
   ```
   createdb penna_ensaio && createdb penna_ensaio_py
   pg_restore -d penna_ensaio  penna.dump
   pg_restore -d penna_ensaio_py penna.dump
   ```
   Dois bancos porque o login grava auditoria: cada sistema escreve só na sua cópia, e as respostas continuam
   comparáveis.
2. **Python de ensaio** apontando para `penna_ensaio_py`, em `127.0.0.1:8002` (sem Funnel).
3. **Java de ensaio** apontando para `penna_ensaio`, em `127.0.0.1:8001` (sem Funnel):
   `PENNA_DATABASE_URL=jdbc:postgresql://.../penna_ensaio`, `PENNA_COOKIE_SEGURO=0` (é HTTP local), mesmos
   `config/`, `PENNA_DADOS` e `PENNA_APAC_DIR` do Python, **em modo leitura** (cópias, não os volumes de produção).
4. **Comparar** (num terminal; pede a senha de cada login):
   ```
   java -cp penna-paridade.jar br.com.penna.paridade.aovivo.ComparadorAoVivo http://127.0.0.1:8002 http://127.0.0.1:8001 LOGIN_ADMIN LOGIN_DIGITADOR
   ```
   Saída: por login, o total de chamadas e os métodos que diferem. `ZERO DIFERENÇAS` = código de saída 0.
5. **Cada diferença** vira um teste com dado fictício que a reproduz, é corrigida no Java, e a rodada recomeça
   (passo 1, bancos novos).
6. **Ainda não coberto pela ferramenta** (fazer à mão, conferindo só as contagens):
   - TXT de um lote real nos dois lados e `cmp` dos arquivos (bytes iguais);
   - importação em modo prévia dos arquivos reais (contagens iguais).
   (Criar uma ferramenta para isso exige gravar na cópia; fica para decidir.)

## Saída da F6

Duas rodadas seguidas com zero diferenças, e uso do Java (porta 8001, só no servidor) por uma semana.

## Volta

Parar os dois contêineres de ensaio e `dropdb penna_ensaio penna_ensaio_py`. Produção nunca foi tocada.
