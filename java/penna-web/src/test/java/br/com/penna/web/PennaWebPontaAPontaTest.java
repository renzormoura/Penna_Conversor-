package br.com.penna.web;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.penna.web.dados.PostgresDeTeste;
import br.com.penna.web.servicos.Usuarios;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;

/**
 * De ponta a ponta: a aplicação inteira (a {@code Montagem} e a {@code MontagemDaPonte}, com a ponte de verdade, o
 * PostgreSQL do Testcontainers e as bases do repositório em {@code PENNA_APP_DIR}) respondendo por HTTP real, como a
 * página chama ({@code x-penna: 1} e {@code {"args": [...]}}): sessão, login, troca do cookie, perfis e saída
 * ({@code tests_ficha/test_web.py}). Usuários e senhas inventados.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PennaWebPontaAPontaTest {

    private static final String SENHA = "senha-segura-1";
    private static final String COOKIE = "penna_sessao";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @TempDir
    static Path temp;

    @Value("${local.server.port}")
    private int porta;

    @Autowired
    private Usuarios usuarios;

    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    static Path raiz() {
        Path r = Path.of("").toAbsolutePath();
        while (!Files.isDirectory(r.resolve("paridade"))) {
            r = r.getParent();
        }
        return r;
    }

    @DynamicPropertySource
    static void propriedades(DynamicPropertyRegistry registro) {
        PGSimpleDataSource d = PostgresDeTeste.novoBanco();
        String url = "postgresql://" + URLEncoder.encode(d.getUser(), StandardCharsets.UTF_8) + ":"
                + URLEncoder.encode(d.getPassword(), StandardCharsets.UTF_8) + "@" + d.getServerNames()[0] + ":"
                + d.getPortNumbers()[0] + "/" + d.getDatabaseName();
        registro.add("PENNA_DATABASE_URL", () -> url);
        registro.add("PENNA_COOKIE_SEGURO", () -> "0");
        registro.add("PENNA_TEMP", () -> temp.resolve("sessoes").toString());
        registro.add("PENNA_APP_DIR", () -> raiz().toString());
        // nada do computador de quem roda o teste: config ausente (= fábrica), controle e APAC-MAG em pasta vazia
        registro.add("PENNA_CONFIG_DIR", () -> temp.resolve("config").toString());
        registro.add("PENNA_DADOS", () -> temp.resolve("dados").toString());
        registro.add("PENNA_APAC_DIR", () -> temp.resolve("sem-apac").toString());
    }

    // ------------------------------------------------------------------ apoio

    private record Resposta(int status, Map<String, Object> corpo, String cookie) {
    }

    private static String cookieDe(HttpResponse<?> r) {
        return r.headers().allValues("Set-Cookie").stream().filter(c -> c.startsWith(COOKIE + "="))
                .map(c -> c.substring(COOKIE.length() + 1, c.indexOf(';'))).findFirst().orElse(null);
    }

    private String novaSessao() throws Exception {
        HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta + "/?penna"))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.headers().firstValue("Content-Type")).hasValueSatisfying(v -> assertThat(v).startsWith(
                "text/html"));
        String codigo = cookieDe(r);
        assertThat(codigo).as("cookie da sessão").isNotBlank();
        assertThat(r.headers().allValues("Set-Cookie").get(0)).contains("HttpOnly").contains("SameSite=Strict")
                .doesNotContain("Secure");
        return codigo;
    }

    @SuppressWarnings("unchecked")
    private Resposta chamar(String codigo, String metodo, Object... args) throws Exception {
        String corpo = JSON.writeValueAsString(Map.of("args", Arrays.asList(args)));
        HttpRequest.Builder p = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta + "/api/" + metodo))
                .header("x-penna", "1").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(corpo));
        if (codigo != null) {
            p.header("Cookie", COOKIE + "=" + codigo);
        }
        HttpResponse<String> r = http.send(p.build(), HttpResponse.BodyHandlers.ofString());
        return new Resposta(r.statusCode(), JSON.readValue(r.body(), Map.class), cookieDe(r));
    }

    /** Uma resposta que não é o "Erro inesperado" da ponte (o que um serviço mal ligado daria). */
    private static void semErroInesperado(Resposta r, String metodo) {
        assertThat(r.status()).as(metodo).isEqualTo(200);
        assertThat(String.valueOf(r.corpo().get("erro"))).as(metodo).doesNotStartWith("Erro inesperado");
    }

    private static void ok(Resposta r, String metodo) {
        assertThat(r.status()).as(metodo).isEqualTo(200);
        assertThat(r.corpo()).as(metodo + ": " + r.corpo().get("erro")).containsEntry("ok", true);
    }

    // ------------------------------------------------------------------ o fluxo

    @Test
    @SuppressWarnings("unchecked")
    void sessaoLoginPerfisESaidaPelaPonteDeVerdade() throws Exception {
        usuarios.criar("adm", "Administrador", SENHA, "administrador", "", "sistema");

        String anonimo = novaSessao();
        Resposta estado = chamar(anonimo, "estado");
        ok(estado, "estado");
        assertThat(estado.corpo()).containsEntry("tem_usuarios", true).containsEntry("usuario", null);
        assertThat((String) estado.corpo().get("competencia")).matches("\\d{6}");
        assertThat(estado.corpo()).containsKey("municipio_padrao");   // lido do config pelo Ambiente do núcleo

        Resposta errada = chamar(anonimo, "entrar", "adm", "senha-errada-9");
        assertThat(errada.corpo()).containsEntry("ok", false).containsEntry("erro", "Login ou senha incorretos.");
        assertThat(errada.cookie()).as("senha errada não troca o código").isEqualTo(anonimo);

        Resposta entrou = chamar(anonimo, "entrar", "adm", SENHA);
        ok(entrou, "entrar");
        String adm = entrou.cookie();
        assertThat(adm).as("cookie novo depois do login").isNotBlank().isNotEqualTo(anonimo);
        assertThat(chamar(anonimo, "painel").corpo()).as("o código de antes do login não vale mais")
                .containsEntry("ok", false);

        ok(chamar(adm, "painel"), "painel");
        Resposta lista = chamar(adm, "usuarios");
        ok(lista, "usuarios");
        assertThat((List<Map<String, Object>>) lista.corpo().get("usuarios")).extracting(u -> u.get("login"))
                .containsExactly("adm");
        ok(chamar(adm, "setores"), "setores");
        ok(chamar(adm, "listar_fichas"), "listar_fichas");
        ok(chamar(adm, "lotes"), "lotes");
        ok(chamar(adm, "numeros_resumo"), "numeros_resumo");
        // o catálogo (SIGTAP das bases do repositório) e o Conversor Excel (Ambiente, config, SIGTAP em cache)
        semErroInesperado(chamar(adm, "procedimentos", ""), "procedimentos");
        semErroInesperado(chamar(adm, "conversor_estado"), "conversor_estado");
        semErroInesperado(chamar(adm, "resumo_master"), "resumo_master");

        ok(chamar(adm, "criar_usuario", "ana", "Ana Digitadora", SENHA, "digitador", "FATURAMENTO"), "criar_usuario");

        String sessaoDaAna = novaSessao();
        Resposta ana = chamar(sessaoDaAna, "entrar", "ana", SENHA);
        ok(ana, "entrar (digitador)");
        Resposta recusada = chamar(ana.cookie(), "criar_usuario", "bia", "Bia", SENHA, "digitador", "SAMU");
        assertThat(recusada.corpo()).containsEntry("ok", false)
                .containsEntry("erro", "Esta ação é só do administrador.");
        assertThat(usuarios.existeAlgum()).isTrue();

        ok(chamar(adm, "sair"), "sair");
        assertThat(chamar(adm, "painel").corpo()).containsEntry("ok", false)
                .containsEntry("erro", "Entre com o seu login primeiro.");
        Resposta depois = chamar(adm, "estado");
        ok(depois, "estado depois de sair");
        assertThat(depois.corpo()).containsEntry("usuario", null);
    }

    @Test
    void semOCabecalhoDaPaginaRecusa() throws Exception {
        String codigo = novaSessao();
        HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta
                + "/api/estado")).header("Cookie", COOKIE + "=" + codigo).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"args\":[]}")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).isEqualTo(403);
        assertThat(r.body()).isEqualTo("{\"detail\":\"Chamada recusada.\"}");
    }
}
