package br.com.penna.web.web;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.penna.web.ponte.FabricaDePontes;
import jakarta.servlet.MultipartConfigElement;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/**
 * A camada HTTP num Tomcat de verdade (com a ponte de mentira): cabeçalhos também nas respostas de erro do servidor,
 * corpo de erro do FastAPI para rota e método inexistentes, cookie como o navegador recebe e o limite do multipart.
 */
@SpringBootTest(classes = ServidorRealTest.Montagem.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ServidorRealTest {

    static final List<PonteFalsa> PONTES = new CopyOnWriteArrayList<>();

    /** Só a camada HTTP, com 1 MB de limite de envio. */
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import({ControladorDaFicha.class, TratadorDeErros.class, CabecalhosDeSeguranca.class})
    static class Montagem {

        @Bean
        ConfiguracaoWeb configuracaoWeb() {
            return new ConfiguracaoWeb(false, 120, 1, false,
                    Path.of(System.getProperty("java.io.tmpdir"), "penna_web_teste_real"), Optional.empty());
        }

        @Bean
        FabricaDePontes fabricaDePontes() {
            return PonteFalsa.fabrica(PONTES);
        }

        @Bean(destroyMethod = "encerrarTodas")
        Sessoes sessoes(ConfiguracaoWeb c, FabricaDePontes fabrica) {
            return new Sessoes(Duration.ofMinutes(c.sessaoMinutos()), c.pastaTemp(), fabrica, System::nanoTime);
        }

        @Bean
        ListaBranca listaBranca() {
            return () -> ControladorDaFichaTest.METODOS;
        }

        @Bean
        Saude saude() {
            return () -> true;
        }

        @Bean
        MultipartConfigElement multipartConfigElement(ConfiguracaoWeb c) {
            return c.multipart();
        }
    }

    @Value("${local.server.port}")
    private int porta;

    private final HttpClient http = HttpClient.newHttpClient();

    private URI uri(String caminho) {
        return URI.create("http://127.0.0.1:" + porta + caminho);
    }

    private HttpResponse<String> enviar(HttpRequest pedido) throws IOException, InterruptedException {
        return http.send(pedido, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static void temCabecalhos(HttpResponse<?> r) {
        assertThat(r.headers().firstValue("X-Content-Type-Options")).hasValue("nosniff");
        assertThat(r.headers().firstValue("X-Frame-Options")).hasValue("DENY");
        assertThat(r.headers().firstValue("Referrer-Policy")).hasValue("no-referrer");
        assertThat(r.headers().firstValue("Cache-Control")).hasValue("no-store");
    }

    private String entrar() throws IOException, InterruptedException {
        HttpResponse<String> r = enviar(HttpRequest.newBuilder(uri("/api/entrar")).header("x-penna", "1")
                .POST(HttpRequest.BodyPublishers.ofString("{\"args\":[\"adm\",\"" + PonteFalsa.SENHA + "\"]}")).build());
        assertThat(r.body()).contains("\"ok\":true");
        String cookie = r.headers().firstValue("Set-Cookie").orElseThrow();
        return cookie.substring(0, cookie.indexOf(';'));
    }

    private HttpRequest multipart(String cookie, String nome, byte[] conteudo) {
        String fronteira = "----penna" + System.nanoTime();
        ByteArrayOutputStream corpo = new ByteArrayOutputStream();
        corpo.writeBytes(("--" + fronteira + "\r\nContent-Disposition: form-data; name=\"arquivo\"; filename=\"" + nome
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        corpo.writeBytes(conteudo);
        corpo.writeBytes(("\r\n--" + fronteira + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return HttpRequest.newBuilder(uri("/api/enviar")).header("x-penna", "1").header("Cookie", cookie)
                .header("Content-Type", "multipart/form-data; boundary=" + fronteira)
                .POST(HttpRequest.BodyPublishers.ofByteArray(corpo.toByteArray())).build();
    }

    @Test
    void paginaECookieComoONavegadorRecebe() throws Exception {
        HttpResponse<String> r = enviar(HttpRequest.newBuilder(uri("/")).build());
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.headers().firstValue("Content-Type")).hasValue("text/html;charset=UTF-8");
        temCabecalhos(r);
        String cookie = r.headers().firstValue("Set-Cookie").orElseThrow();
        assertThat(cookie).matches("penna_sessao=[A-Za-z0-9_-]{43}; Path=/; HttpOnly; SameSite=Strict");
    }

    @Test
    void errosDoServidorComCabecalhosECorpoDoFastApi() throws Exception {
        HttpResponse<String> semRota = enviar(HttpRequest.newBuilder(uri("/nao/existe")).build());
        assertThat(semRota.statusCode()).isEqualTo(404);
        assertThat(semRota.body()).isEqualTo("{\"detail\":\"Not Found\"}");
        temCabecalhos(semRota);

        HttpResponse<String> metodoErrado = enviar(HttpRequest.newBuilder(uri("/api/estado")).build());
        assertThat(metodoErrado.statusCode()).isEqualTo(405);
        assertThat(metodoErrado.body()).isEqualTo("{\"detail\":\"Method Not Allowed\"}");
        temCabecalhos(metodoErrado);

        HttpResponse<String> recusada = enviar(HttpRequest.newBuilder(uri("/api/estado"))
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build());
        assertThat(recusada.statusCode()).isEqualTo(403);
        assertThat(recusada.body()).isEqualTo("{\"detail\":\"Chamada recusada.\"}");
        temCabecalhos(recusada);

        HttpResponse<String> falha = enviar(HttpRequest.newBuilder(uri("/api/explodir")).header("x-penna", "1")
                .POST(HttpRequest.BodyPublishers.ofString("{}")).build());
        assertThat(falha.statusCode()).isEqualTo(500);
        assertThat(falha.body()).isEqualTo("Internal Server Error");
        temCabecalhos(falha);

        HttpResponse<String> saude = enviar(HttpRequest.newBuilder(uri("/healthz")).build());
        assertThat(saude.body()).isEqualTo("{\"status\":\"ok\"}");
        temCabecalhos(saude);
    }

    @Test
    void envioNoLimiteEAcimaDaFolgaDoMultipart() throws Exception {
        String cookie = entrar();
        HttpResponse<String> pequeno = enviar(multipart(cookie, "a.txt", "conteudo".getBytes(StandardCharsets.UTF_8)));
        assertThat(pequeno.statusCode()).isEqualTo(200);
        assertThat(pequeno.body()).startsWith("{\"ok\":true,\"codigo\":").contains("\"nome\":\"a.txt\"");
        temCabecalhos(pequeno);

        HttpResponse<String> acimaDoLimite = enviar(multipart(cookie, "b.txt", new byte[1024 * 1024 + 10]));
        assertThat(acimaDoLimite.body()).isEqualTo("{\"ok\":false,\"erro\":\"Arquivo grande demais (o limite é 1 MB).\"}");

        HttpResponse<String> acimaDaFolga = enviar(multipart(cookie, "c.txt", new byte[2 * 1024 * 1024 + 100]));
        assertThat(acimaDaFolga.statusCode()).isEqualTo(200);
        assertThat(acimaDaFolga.body()).isEqualTo("{\"ok\":false,\"erro\":\"Arquivo grande demais (o limite é 1 MB).\"}");
        temCabecalhos(acimaDaFolga);
    }

    @Test
    void envioGrandeSemLoginContinua401() throws Exception {
        HttpResponse<String> r = enviar(multipart("penna_sessao=inventado", "c.txt", new byte[2 * 1024 * 1024 + 100]));
        assertThat(r.statusCode()).isEqualTo(401);
        assertThat(r.body()).isEqualTo("{\"detail\":\"Entre com o seu login primeiro.\"}");
    }
}
