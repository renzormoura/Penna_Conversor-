package br.com.penna.web;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.penna.web.dados.PostgresDeTeste;
import br.com.penna.web.servicos.Usuarios;
import br.com.penna.web.web.Sessoes;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * A aplicação inteira sobe com um PostgreSQL de verdade (a {@code Montagem}: banco pelo {@code PENNA_DATABASE_URL},
 * Flyway, serviços e sessões) e o {@code /healthz} responde como o do Python.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PennaWebAplicacaoTest {

    @Value("${local.server.port}")
    private int porta;

    @Autowired
    private Usuarios usuarios;

    @Autowired
    private Sessoes sessoes;

    @DynamicPropertySource
    static void banco(DynamicPropertyRegistry registro) {
        PGSimpleDataSource d = PostgresDeTeste.novoBanco();
        String url = "postgresql://" + URLEncoder.encode(d.getUser(), StandardCharsets.UTF_8) + ":"
                + URLEncoder.encode(d.getPassword(), StandardCharsets.UTF_8) + "@" + d.getServerNames()[0] + ":"
                + d.getPortNumbers()[0] + "/" + d.getDatabaseName();
        registro.add("PENNA_DATABASE_URL", () -> url);
        registro.add("PENNA_TEMP", () -> Path.of(System.getProperty("java.io.tmpdir"), "penna_web_teste").toString());
        // nunca ler a C:/APAC real da máquina de quem roda os testes
        registro.add("PENNA_APAC_DIR", () -> Path.of(System.getProperty("java.io.tmpdir"), "penna_web_teste_apac")
                .toString());
    }

    @Test
    void sobeComOBancoEOHealthzRespondeOk() throws Exception {
        HttpResponse<String> r = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta + "/healthz")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.body()).isEqualTo("{\"status\":\"ok\"}");
        assertThat(r.headers().firstValue("X-Frame-Options")).hasValue("DENY");
        assertThat(usuarios.existeAlgum()).as("esquema do Flyway aplicado, banco vazio").isFalse();
        assertThat(sessoes.quantas()).isZero();
    }
}
