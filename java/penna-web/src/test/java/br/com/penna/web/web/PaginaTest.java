package br.com.penna.web.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A página montada em Java é a mesma do Python ({@code ficha/ui/pagina.py}). O vetor
 * {@code vetores/pagina_python.html} foi gravado com {@code pagina.montar()} do Python (bytes UTF-8, só {@code \n}).
 */
class PaginaTest {

    private static String recurso(String nome) throws IOException {
        try (InputStream entrada = PaginaTest.class.getClassLoader().getResourceAsStream(nome)) {
            assertThat(entrada).as(nome).isNotNull();
            return new String(entrada.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void mesmoHtmlDoPython() throws IOException {
        // o Python nunca escreve \r (lê com read_text); se o git trocar o fim de linha do vetor, a comparação continua
        String esperado = recurso("vetores/pagina_python.html").replace("\r\n", "\n");
        String montado = Pagina.montar();
        assertThat(montado).doesNotContain("\r");
        assertThat(montado).isEqualTo(esperado);
        assertThat(montado).doesNotContain("/*LOGO*/", "/*ESTILO*/", "/*SCRIPT*/").contains("data:image/png;base64,");
    }

    @Test
    void arquivosDaTelaSaoCopiasSemAlteracaoDosDoPython() throws IOException {
        Path raiz = Path.of("").toAbsolutePath();
        while (raiz != null && !Files.isDirectory(raiz.resolve("ficha/ui/web"))) {
            raiz = raiz.getParent();
        }
        assertThat(raiz).as("raiz do repositório").isNotNull();
        for (String nome : List.of("pagina.html", "estilo.css", "app.js")) {
            String python = Files.readString(raiz.resolve("ficha/ui/web").resolve(nome), StandardCharsets.UTF_8);
            assertThat(recurso(Pagina.PASTA + nome).replace("\r\n", "\n")).as(nome).isEqualTo(python.replace("\r\n", "\n"));
        }
        try (InputStream logo = PaginaTest.class.getClassLoader().getResourceAsStream(Pagina.PASTA + "penna_header.png")) {
            assertThat(logo).isNotNull();
            assertThat(logo.readAllBytes()).isEqualTo(Files.readAllBytes(raiz.resolve("penna_header.png")));
        }
    }
}
