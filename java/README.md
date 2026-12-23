# Penna em Java (migração)

O plano completo está em [`docs/migracao_spring/PLANO_SPRING_BOOT.md`](../docs/migracao_spring/PLANO_SPRING_BOOT.md). Esta pasta é a versão em Java, construída ao lado do Python. O Python continua sendo a produção e o oráculo até a troca, na fase F7.

## Como compilar e testar

Precisa só do **Java 21** (Temurin). O Maven vem pelo wrapper e é baixado sozinho na primeira vez.

```powershell
cd java
.\mvnw.cmd verify
```

O `verify` faz, nesta ordem:
1. confere as versões mínimas: Java 21 e Maven 3.9;
2. compila com todos os avisos ligados;
3. roda os testes (JUnit 6 e AssertJ), entre eles o **ArchUnit**;
4. roda o **Checkstyle**;
5. gera o relatório de cobertura (JaCoCo) em `*/target/site/jacoco/index.html`.

O **ArchUnit** confere as camadas do núcleo, com a mesma regra de `tests/test_arquitetura.py`, e proíbe que o núcleo use Spring, banco, rede ou tela.

O **Checkstyle** é o equivalente ao ruff:
- proíbe `catch (Exception e)` genérico;
- proíbe `catch` vazio;
- proíbe `import` com `*` ou sem uso.

## Módulos

| Módulo | O que é | Pacote |
|---|---|---|
| `penna-nucleo` | Java puro, sem Spring. As regras de `src/penna`: TXT, validação, numeração, remessa e PDF | `br.com.penna.nucleo` |
| `penna-web` | Spring Boot 4.2. Ficha, banco, segurança e a API `/api/{metodo}` | `br.com.penna.web` |
| `penna-paridade` | Compara a saída do Java com `paridade/esperado`, que foi gerada pelo Python | `br.com.penna.paridade` |

As versões de tudo ficam fixas no `pom.xml` desta pasta. Os módulos não repetem versão.

## Regras do dia a dia

- **Exceção consciente a um catch genérico** (o `# noqa: BLE001` do Python): escreva o comentário na mesma linha do `catch`:
  ```java
  } catch (Exception e) { // permitido: IllegalCatch - motivo
  ```
- **Pacote novo no núcleo:** precisa entrar no mapa `PERMITIDO` do `ArquiteturaTest`, com as dependências decididas. Sem isso, o build falha.
- **Uma parte do núcleo só fica pronta quando a paridade dela fecha**, ou seja, quando produz os mesmos bytes que `paridade/esperado`. Ver `paridade/README.md` na raiz.
- **Nenhum dado real** em teste, em commit ou em arquivo de exemplo.

## Imagem Docker

O `Dockerfile` desta pasta não substitui o da raiz, que é o Python e está em uso. No servidor, a versão Java entra pelo `docker-compose.java.yml` da raiz, só no dia do corte (F7). Para construir:

```powershell
docker build -f java/Dockerfile -t penna-web-java java
```
