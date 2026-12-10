package br.com.penna.paridade.aovivo;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** O comparador ao vivo contra dois servidores de mentira, com dados inventados. */
class ComparadorAoVivoTest {

    private final List<HttpServer> servidores = new java.util.ArrayList<>();

    @AfterEach
    void parar() {
        servidores.forEach(s -> s.stop(0));
    }

    /** Um servidor que responde o mesmo JSON a toda chamada de leitura; {@code painel} pode ser trocado. */
    private String servidor(String painel, boolean aceitaLogin) throws IOException {
        HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        s.createContext("/", troca -> {
            String caminho = troca.getRequestURI().getPath();
            String corpo;
            if ("/".equals(caminho)) {
                troca.getResponseHeaders().add("Set-Cookie", "penna_sessao=abc; Path=/");
                corpo = "<html></html>";
            } else if (caminho.endsWith("/entrar")) {
                corpo = aceitaLogin ? "{\"ok\": true}" : "{\"ok\": false, \"erro\": \"x\"}";
            } else if (caminho.endsWith("/painel")) {
                corpo = painel;
            } else if (caminho.endsWith("/listar_fichas")) {
                corpo = "{\"ok\":true,\"fichas\":[{\"id\":7},{\"id\":9},{\"id\":7}]}";
            } else {
                corpo = "{\"ok\":true}";
            }
            byte[] bytes = corpo.getBytes(StandardCharsets.UTF_8);
            troca.sendResponseHeaders(200, bytes.length);
            troca.getResponseBody().write(bytes);
            troca.close();
        });
        s.start();
        servidores.add(s);
        return "http://127.0.0.1:" + s.getAddress().getPort() + "/";
    }

    @Test
    void servidoresIguaisDaoZeroDiferencas() throws Exception {
        List<ComparadorAoVivo.Par> pares = ComparadorAoVivo.compararLogin(
                new ComparadorAoVivo.Lado(servidor("{\"n\":1}", true)),
                new ComparadorAoVivo.Lado(servidor("{\"n\":1}", true)), "fulano", "senha-inventada".toCharArray());
        // 13 leituras sem argumento + 2 métodos por ficha para as 2 fichas distintas (7 e 9)
        assertThat(pares).hasSize(13 + 4);
        assertThat(pares).allMatch(ComparadorAoVivo.Par::igual);
    }

    @Test
    void diferencaApareceSoComoContagemENomeDoMetodo() throws Exception {
        List<ComparadorAoVivo.Par> pares = ComparadorAoVivo.compararLogin(
                new ComparadorAoVivo.Lado(servidor("{\"n\":1}", true)),
                new ComparadorAoVivo.Lado(servidor("{\"n\":2}", true)), "fulano", "senha-inventada".toCharArray());
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int diferentes = ComparadorAoVivo.resumir("fulano", pares, new PrintStream(buffer, true, StandardCharsets.UTF_8));
        String saida = buffer.toString(StandardCharsets.UTF_8);
        assertThat(diferentes).isEqualTo(1);
        assertThat(saida).contains("DIFERENTE painel: 1 de 1");
        assertThat(saida).doesNotContain("\"n\"").doesNotContain("senha-inventada");
    }

    @Test
    void loginRecusadoEmUmLadoNaoPassaComoIgual() throws Exception {
        List<ComparadorAoVivo.Par> pares = ComparadorAoVivo.compararLogin(
                new ComparadorAoVivo.Lado(servidor("{}", true)),
                new ComparadorAoVivo.Lado(servidor("{}", false)), "fulano", "x".toCharArray());
        assertThat(pares).isNull();
    }

    @Test
    void aspasEBarrasDaSenhaViramJsonValido() {
        assertThat(ComparadorAoVivo.json("a\"b\\c")).isEqualTo("\"a\\\"b\\\\c\"");
    }

    @Test
    void codigosDeFichaSaoUnicosELimitados() {
        assertThat(ComparadorAoVivo.idsDasFichas("{\"id\":1},{\"id\": 2},{\"id\":1},{\"id\":3}", 2))
                .containsExactly("1", "2");
    }
}
