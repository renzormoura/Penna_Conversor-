package br.com.penna.web.dados;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * O esquema que o Flyway cria é o do Python ({@code ficha/dados/esquema_pg.py}): as mesmas consultas ao catálogo do
 * PostgreSQL, que o Python rodou em {@code paridade/esperado/vetores/banco/esquema.json}, dão as mesmas linhas
 * (tabelas, colunas, tipos, nulos, padrões, restrições, índices, gatilhos e a função). Também confere a adoção de um banco
 * que já existe.
 */
@Testcontainers
class EsquemaTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    private static PGSimpleDataSource novoBanco(String nome) throws SQLException {
        PGSimpleDataSource admin = dados("postgres");
        try (Connection c = admin.getConnection(); Statement s = c.createStatement()) {
            s.execute("CREATE DATABASE " + nome);
        }
        return dados(nome);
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

    private static JsonNode vetor() throws IOException {
        Path arquivo = Path.of("").toAbsolutePath();
        while (!Files.isDirectory(arquivo.resolve("paridade"))) {
            arquivo = arquivo.getParent();
        }
        return new ObjectMapper().readTree(Files.readString(
                arquivo.resolve("paridade/esperado/vetores/banco/esquema.json"), StandardCharsets.UTF_8));
    }

    private static List<List<String>> consultar(PGSimpleDataSource dados, String sql) throws SQLException {
        List<List<String>> linhas = new ArrayList<>();
        try (Connection c = dados.getConnection(); Statement s = c.createStatement(); ResultSet r = s.executeQuery(sql)) {
            int n = r.getMetaData().getColumnCount();
            while (r.next()) {
                List<String> linha = new ArrayList<>();
                for (int i = 1; i <= n; i++) {
                    linha.add(r.getString(i));
                }
                linhas.add(linha);
            }
        }
        return linhas;
    }

    private static Map<String, List<List<String>>> catalogo(PGSimpleDataSource dados, JsonNode consultas)
            throws SQLException {
        Map<String, List<List<String>>> r = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> e : consultas.properties()) {
            r.put(e.getKey(), consultar(dados, e.getValue().asString()));
        }
        return r;
    }

    private static Map<String, List<List<String>>> esperado(JsonNode resultado) {
        Map<String, List<List<String>>> r = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> e : resultado.properties()) {
            List<List<String>> linhas = new ArrayList<>();
            for (JsonNode l : e.getValue()) {
                List<String> linha = new ArrayList<>();
                l.forEach(v -> linha.add(v.isNull() ? null : v.asString()));
                linhas.add(linha);
            }
            r.put(e.getKey(), linhas);
        }
        return r;
    }

    @Test
    void oFlywayCriaOMesmoEsquemaQueOPython() throws Exception {
        PGSimpleDataSource dados = novoBanco("esquema_novo");
        Banco.migrar(dados);
        JsonNode v = vetor();
        Map<String, List<List<String>>> esperado = esperado(v.get("resultado"));
        Map<String, List<List<String>>> obtido = catalogo(dados, v.get("consultas"));
        assertThat(obtido.keySet()).containsExactlyElementsOf(esperado.keySet());
        esperado.forEach((nome, linhas) -> assertThat(obtido.get(nome)).as(nome).isEqualTo(linhas));
    }

    @Test
    void migrarDeNovoNaoMudaNada() throws Exception {
        PGSimpleDataSource dados = novoBanco("esquema_repetido");
        Banco.migrar(dados);
        Banco.migrar(dados);
        assertThat(consultar(dados, "SELECT versao FROM esquema_versao")).containsExactly(List.of("1"));
        assertThat(consultar(dados, "SELECT version, type FROM flyway_schema_history ORDER BY installed_rank"))
                .containsExactly(List.of("1", "SQL"), List.of("2", "SQL"), List.of("3", "SQL"), List.of("4", "SQL"), List.of("5", "SQL"),
                        List.of("6", "SQL"), List.of("7", "SQL"), List.of("8", "SQL"));   // 2 a 8 = Atendimento, usuários, rota, profissionais e BPA
    }

    @Test
    void adotaOBancoQueOPythonJaCriou() throws Exception {
        PGSimpleDataSource dados = novoBanco("esquema_do_python");
        // o banco como o Python o deixa: o esquema e a versão 1, sem histórico do Flyway
        Path sql = Path.of("src/main/resources/db/migration/V1__esquema.sql");
        try (Connection c = dados.getConnection(); Statement s = c.createStatement()) {
            s.execute(Files.readString(sql, StandardCharsets.UTF_8));
            s.execute("INSERT INTO usuario (login, nome, perfil, sal, hash, criado_em) "
                    + "VALUES ('exemplo', 'USUARIO EXEMPLO', 'digitador', 'x', 'y', '2026-12-09T10:00:00')");
        }
        Banco.migrar(dados);
        assertThat(consultar(dados, "SELECT version, type FROM flyway_schema_history ORDER BY installed_rank"))
                .containsExactly(List.of("1", "BASELINE"), List.of("2", "SQL"), List.of("3", "SQL"), List.of("4", "SQL"), List.of("5", "SQL"),
                        List.of("6", "SQL"), List.of("7", "SQL"), List.of("8", "SQL"));
        // quem já digitava vira funcionário do CEOF
        assertThat(consultar(dados, "SELECT p.perfil, s.slug FROM atendimento.perfil_usuario p "
                + "JOIN atendimento.setor s ON s.id = p.setor_id")).containsExactly(List.of("FUNCIONARIO", "ceof"));
        assertThat(consultar(dados, "SELECT login FROM usuario")).containsExactly(List.of("exemplo"));
        assertThat(consultar(dados, "SELECT versao FROM esquema_versao")).containsExactly(List.of("1"));
    }

    @Test
    void aAuditoriaSoRecebeAcrescimos() throws Exception {
        PGSimpleDataSource dados = novoBanco("esquema_auditoria");
        Banco.migrar(dados);
        try (Connection c = dados.getConnection(); Statement s = c.createStatement()) {
            s.execute("INSERT INTO auditoria (quando, usuario, entidade, entidade_id, acao) "
                    + "VALUES ('2026-12-09T10:00:00', 'exemplo', 'ficha', '1', 'criar')");
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> s.execute("UPDATE auditoria SET acao = 'x'"))
                    .hasMessageContaining("a auditoria só recebe acréscimos");
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> s.execute("DELETE FROM auditoria"))
                    .hasMessageContaining("a auditoria só recebe acréscimos");
        }
    }
}
