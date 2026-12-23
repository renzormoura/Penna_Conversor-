# Imagem do Penna Web em Java. NAO substitui o Dockerfile da raiz (Python), que continua em uso ate a troca (F7);
# no servidor ela entra pelo docker-compose.java.yml. Construir, da raiz do repositorio:
#     docker build -f java/Dockerfile -t penna-web-java java
#
# Dois estagios: o primeiro compila com o Maven; o segundo so tem o Java de execucao (JRE) e o .jar.

FROM eclipse-temurin:21-jdk AS compilacao
WORKDIR /src
# primeiro so os pom.xml: as dependencias ficam em cache enquanto so o codigo muda
COPY mvnw pom.xml checkstyle.xml ./
COPY .mvn .mvn
COPY penna-nucleo/pom.xml penna-nucleo/
COPY penna-web/pom.xml penna-web/
COPY penna-paridade/pom.xml penna-paridade/
RUN ./mvnw -B -q dependency:go-offline -pl penna-web -am
COPY penna-nucleo penna-nucleo
COPY penna-web penna-web
RUN ./mvnw -B -q package -pl penna-web -am -DskipTests

FROM eclipse-temurin:21-jre
# curl so para o healthcheck; mesmo usuario sem privilegio do Dockerfile Python (uid 10001)
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/* \
    && useradd --uid 10001 --create-home penna \
    && mkdir -p /var/penna && chown penna:penna /var/penna
WORKDIR /app
COPY --from=compilacao /src/penna-web/target/penna-web-*.jar /app/penna-web.jar
# a tabela do SUS (SIGTAP) que a tela do BPA baixa; em producao, um volume aqui evita baixar de novo a cada imagem
RUN mkdir -p /app/dados/sigtap_cache /app/dados/remessas && chown -R penna:penna /app/dados
USER penna
# LOCALAPPDATA=/var/penna: a mesma pasta de dados do Dockerfile Python (volume penna_dados): controle de APAC e,
# no Atendimento, as fotos/PDFs dos encaminhamentos (/var/penna/PennaConversor/atendimento).
ENV PENNA_HOST=0.0.0.0 PENNA_PORT=8000 LOCALAPPDATA=/var/penna TZ=America/Sao_Paulo
VOLUME ["/var/penna"]
EXPOSE 8000
HEALTHCHECK --interval=30s --timeout=5s --start-period=40s --retries=3 \
    CMD ["sh", "-c", "curl -fsS -o /dev/null http://127.0.0.1:${PENNA_PORT}/healthz || exit 1"]
ENTRYPOINT ["java", "-jar", "/app/penna-web.jar"]
