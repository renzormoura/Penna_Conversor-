package br.com.penna.web.dados;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicInteger;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Um PostgreSQL real para os testes (um só contêiner por execução), com um banco novo e migrado por chamada. */
public final class PostgresDeTeste {

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
    private static final AtomicInteger CONTADOR = new AtomicInteger();

    static {
        POSTGRES.start();
    }

    private PostgresDeTeste() {
    }

    /** Um banco vazio com o esquema do Flyway aplicado. */
    public static PGSimpleDataSource novoBanco() {
        String nome = "t" + CONTADOR.incrementAndGet();
        try (Connection c = dados("postgres").getConnection(); Statement s = c.createStatement()) {
            s.execute("CREATE DATABASE " + nome);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        PGSimpleDataSource d = dados(nome);
        Banco.migrar(d);
        return d;
    }

    private static PGSimpleDataSource dados(String banco) {
        PGSimpleDataSource d = new PGSimpleDataSource();
        d.setServerNames(new String[] {POSTGRES.getHost()});
        d.setPortNumbers(new int[] {POSTGRES.getFirstMappedPort()});
        d.setDatabaseName(banco);
        d.setUser(POSTGRES.getUsername());
        d.setPassword(POSTGRES.getPassword());
        return d;
    }

    /** Um vetor de {@code paridade/esperado/vetores}. */
    public static JsonNode vetor(String relativo) {
        Path raiz = Path.of("").toAbsolutePath();
        while (!Files.isDirectory(raiz.resolve("paridade"))) {
            raiz = raiz.getParent();
        }
        try {
            return new ObjectMapper().readTree(Files.readString(
                    raiz.resolve("paridade/esperado/vetores").resolve(relativo), StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
