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

    /**
     * As únicas diferenças aceitas entre o {@code app.js} do Python e o do Java (decisão do responsável, 2026-12-09:
     * tema e competência de trabalho só para o administrador). Pares {texto do Python, texto do Java}.
     */
    static final List<String[]> DIFERENCAS_DO_APP = List.of(
            new String[] {"'Competência'), comp),",
                "'Competência'), eu.administra ? comp : h('b', { id: 'comp-trabalho' }, compBr(S.est.competencia))),"},
            new String[] {"        h('button', { class: 'ib', id: 'tema', ",
                "        !eu.administra ? null : h('button', { class: 'ib', id: 'tema', "});

    /** O texto do Python com as diferenças aceitas aplicadas (cada uma tem de existir exatamente uma vez). */
    static String comDiferencas(String python) {
        String r = python;
        for (String[] d : DIFERENCAS_DO_APP) {
            assertThat(r.split(java.util.regex.Pattern.quote(d[0]), -1)).as(d[0]).hasSize(2);
            r = r.replace(d[0], d[1]);
        }
        return r;
    }

    private static String recurso(String nome) throws IOException {
        try (InputStream entrada = PaginaTest.class.getClassLoader().getResourceAsStream(nome)) {
            assertThat(entrada).as(nome).isNotNull();
            return new String(entrada.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void mesmoHtmlDoPython() throws IOException {
        // o Python nunca escreve \r (lê com read_text); se o git trocar o fim de linha do vetor, a comparação continua
        // única diferença do estilo: o visual do FisioViewer, anexado depois do estilo do Python
        String visual = recurso(Pagina.PASTA + "visual.css").replace("\r\n", "\n");
        String doPython = comDiferencas(recurso("vetores/pagina_python.html").replace("\r\n", "\n"));
        assertThat(doPython.split(java.util.regex.Pattern.quote("\n</style>"), -1)).hasSize(2);
        String esperado = doPython.replace("\n</style>", visual + "\n</style>");
        String montado = Pagina.montar();
        assertThat(montado).doesNotContain("\r");
        assertThat(montado).isEqualTo(esperado);
        assertThat(montado).doesNotContain("/*LOGO*/", "/*ESTILO*/", "/*SCRIPT*/").contains("data:image/png;base64,");
    }

    @Test
    void arquivosDaTelaSaoCopiasDosDoPythonSoComAsDiferencasAceitas() throws IOException {
        Path raiz = Path.of("").toAbsolutePath();
        while (raiz != null && !Files.isDirectory(raiz.resolve("ficha/ui/web"))) {
            raiz = raiz.getParent();
        }
        assertThat(raiz).as("raiz do repositório").isNotNull();
        for (String nome : List.of("pagina.html", "estilo.css", "app.js")) {
            String python = Files.readString(raiz.resolve("ficha/ui/web").resolve(nome), StandardCharsets.UTF_8);
            String doPython = python.replace("\r\n", "\n");
            assertThat(recurso(Pagina.PASTA + nome).replace("\r\n", "\n")).as(nome)
                    .isEqualTo(nome.equals("app.js") ? comDiferencas(doPython) : doPython);
        }
        try (InputStream logo = PaginaTest.class.getClassLoader().getResourceAsStream(Pagina.PASTA + "penna_header.png")) {
            assertThat(logo).isNotNull();
            assertThat(logo.readAllBytes()).isEqualTo(Files.readAllBytes(raiz.resolve("penna_header.png")));
        }
    }
}
