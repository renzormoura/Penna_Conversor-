package br.com.penna.paridade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.nucleo.config.ConfigInvalidaException;
import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.layout.Blocos;
import br.com.penna.nucleo.layout.Cabecalho;
import br.com.penna.nucleo.layout.CorpoApac;
import br.com.penna.nucleo.layout.LeituraTxt;
import br.com.penna.nucleo.layout.NomesArquivo;
import br.com.penna.nucleo.layout.Planilha;
import br.com.penna.nucleo.layout.Txt;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * F2.4: o Java monta o TXT APAC-MAG exatamente como o Python ({@code vetores/layout/}, gerado por
 * {@code paridade/vetores_layout.py}): campos do bloco 14, blocos 06 e 13, cabeçalho, checksum, o arquivo em cp1252,
 * nomes de arquivo, a leitura do TXT e, de ponta a ponta, o {@code saida.txt} de cada planilha do corpus.
 */
class LayoutParidadeTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final LocalDate DATA_TXT = LocalDate.of(2026, 7, 1);
    private static final TypeReference<LinkedHashMap<String, String>> LINHA = new TypeReference<>() {
    };

    /** Que exceção do Java corresponde a cada quebra do Python. */
    private static final Map<String, Class<? extends RuntimeException>> ERROS = Map.of(
            "ERRO: ValueError", NumberFormatException.class,
            "ERRO: UnicodeEncodeError", Txt.ForaDoCp1252Exception.class,
            "ERRO: ConfigInvalidaError", ConfigInvalidaException.class,
            "ERRO: TxtInvalido", LeituraTxt.TxtInvalidoException.class,
            "ERRO: AttributeError", IllegalStateException.class);

    private final Path esperado = Esperado.localizar().pasta();
    private final Path pasta = esperado.resolve("vetores").resolve("layout");
    private final Configuracao exemplo = Configuracao.ler(esperado.getParent().getParent()
            .resolve("penna_config.example.json"));

    private static JsonNode ler(Path arquivo) {
        try {
            return JSON.readTree(Files.readString(arquivo));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<String, String> linha(JsonNode no) {
        return JSON.convertValue(no, LINHA);
    }

    private static List<String> textos(JsonNode no) {
        List<String> l = new ArrayList<>();
        no.forEach(x -> l.add(x.asString()));
        return l;
    }

    /** Compara com o Python: o valor (serializado, para valer também a ordem das chaves) ou a mesma quebra. */
    private static void conferir(String oQue, JsonNode python, Supplier<Object> java) {
        if (python.isString() && python.asString().startsWith("ERRO: ")) {
            Class<? extends RuntimeException> tipo = ERROS.get(python.asString());
            assertThat(tipo).as("%s: quebra do Python sem par no Java: %s", oQue, python.asString()).isNotNull();
            assertThatThrownBy(java::get).as(oQue).isInstanceOf(tipo);
            return;
        }
        assertThat(JSON.writeValueAsString(java.get())).as(oQue).isEqualTo(JSON.writeValueAsString(python));
    }

    private static String base64(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }

    // ------------------------------------------------------------------ linhas fictícias difíceis

    @TestFactory
    Stream<DynamicTest> linhasIguaisAoPython() {
        List<DynamicTest> testes = new ArrayList<>();
        for (JsonNode caso : ler(pasta.resolve("linhas.json"))) {
            String nome = caso.get("nome").asString();
            Map<String, String> l = linha(caso.get("linha"));
            testes.add(DynamicTest.dynamicTest(nome, () -> {
                conferir(nome + " corpo", caso.get("corpo"), () -> CorpoApac.deLinha(l, exemplo).campos());
                conferir(nome + " blocos", caso.get("blocos"), () -> Blocos.daApac(l, exemplo));
                conferir(nome + " txt", caso.get("txt"), () -> base64(Txt.exportar(List.of(l), exemplo, DATA_TXT)));
            }));
        }
        return testes.stream();
    }

    // ------------------------------------------------------------------ TXT, cabeçalho e checksum de linhas prontas

    @TestFactory
    Stream<DynamicTest> txtCabecalhoEChecksumIguaisAoPython() {
        List<DynamicTest> testes = new ArrayList<>();
        for (JsonNode caso : ler(pasta.resolve("txt.json"))) {
            String nome = caso.get("nome").asString();
            List<String> linhas = textos(caso.get("linhas"));
            testes.add(DynamicTest.dynamicTest(nome, () -> {
                conferir(nome + " render", caso.get("render"), () -> Txt.renderizar(linhas, exemplo, DATA_TXT));
                conferir(nome + " cabecalho", caso.get("cabecalho"),
                        () -> Cabecalho.montar(linhas, exemplo, DATA_TXT));
                conferir(nome + " checksum", caso.get("checksum"), () -> Cabecalho.checksum(linhas));
            }));
        }
        return testes.stream();
    }

    @TestFactory
    Stream<DynamicTest> cabecalhoComCadaConfigIgualAoPython() {
        JsonNode vetor = ler(pasta.resolve("cabecalho_por_config.json"));
        List<String> linhas = textos(vetor.get("linhas"));
        Path configs = esperado.resolve("vetores").resolve("config");
        List<DynamicTest> testes = new ArrayList<>();
        for (Map.Entry<String, JsonNode> caso : vetor.get("casos").properties()) {
            Configuracao config = Configuracao.ler(configs.resolve(caso.getKey()).resolve(Configuracao.ARQUIVO));
            Map<String, String> referencia = linha(ler(pasta.resolve("linhas.json")).get(1).get("linha"));
            testes.add(DynamicTest.dynamicTest(caso.getKey(), () -> {
                conferir("cabecalho", caso.getValue().get("cabecalho"), () -> Cabecalho.montar(linhas, config, DATA_TXT));
                conferir("txt", caso.getValue().get("txt"),
                        () -> base64(Txt.exportar(List.of(referencia), config, DATA_TXT)));
            }));
        }
        return testes.stream();
    }

    // ------------------------------------------------------------------ nomes de arquivo

    @Test
    void nomesIguaisAoPython() {
        JsonNode n = ler(pasta.resolve("nomes.json"));
        n.get("sigla").properties().forEach(e ->
                assertThat(NomesArquivo.sigla(e.getKey())).as(e.getKey()).isEqualTo(e.getValue().asString()));
        n.get("extensao").properties().forEach(e ->
                assertThat(NomesArquivo.extensao(e.getKey())).as(e.getKey()).isEqualTo(e.getValue().asString()));
        n.get("nome_base").properties().forEach(e ->
                assertThat(NomesArquivo.nomeBase(Path.of(e.getKey()))).as(e.getKey())
                        .isEqualTo(e.getValue().asString()));
        for (JsonNode t : n.get("nome_sugerido")) {
            assertThat(NomesArquivo.nomeSugerido(Path.of(t.get(0).asString()), t.get(1).asString()))
                    .as(t.toString()).isEqualTo(t.get(2).asString());
        }
        for (JsonNode t : n.get("forcar_extensao")) {
            assertThat(NomesArquivo.forcarExtensao(Path.of(t.get(0).asString()), t.get(1).asString()).toString())
                    .as(t.toString()).isEqualTo(t.get(2).asString());
        }
    }

    // ------------------------------------------------------------------ leitura do TXT

    @TestFactory
    Stream<DynamicTest> leituraIgualAoPython() {
        List<DynamicTest> testes = new ArrayList<>();
        for (JsonNode caso : ler(pasta.resolve("leitura.json"))) {
            String nome = caso.get("nome").asString();
            String texto = caso.get("texto").asString();
            testes.add(DynamicTest.dynamicTest(nome, () -> conferir(nome, caso.get("resultado"), () -> {
                LeituraTxt.Resultado r = LeituraTxt.ler(texto);
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("competencia", r.competencia());
                m.put("apacs", r.apacs());
                return m;
            })));
        }
        return testes.stream();
    }

    // ------------------------------------------------------------------ de ponta a ponta: o corpus

    @Test
    void corpusInteiroTemVetor() throws IOException {
        try (Stream<Path> planilhas = Files.list(esperado.getParent().resolve("corpus"));
                Stream<Path> vetores = Files.list(pasta.resolve("corpus"))) {
            assertThat(vetores.map(p -> p.getFileName().toString().replace(".json", "")).sorted().toList())
                    .isEqualTo(planilhas.map(p -> p.getFileName().toString().replace(".xlsx", "")).sorted().toList());
        }
    }

    @TestFactory
    Stream<DynamicTest> corpusGeraOMesmoTxt() throws IOException {
        List<DynamicTest> testes = new ArrayList<>();
        try (Stream<Path> arquivos = Files.list(pasta.resolve("corpus"))) {
            for (Path json : arquivos.sorted().toList()) {
                String caso = json.getFileName().toString().replace(".json", "");
                testes.add(DynamicTest.dynamicTest(caso, () -> {
                    JsonNode v = ler(json);
                    List<Map<String, String>> planilha = new ArrayList<>();
                    v.get("linhas").forEach(l -> planilha.add(linha(l)));
                    conferir(caso + " txt", v.get("txt"), () -> base64(Txt.exportar(planilha, exemplo, DATA_TXT)));
                    assertThat(Planilha.competencia(planilha)).isEqualTo(v.get("competencia").asString());

                    Path saida = esperado.resolve(caso).resolve("saida.txt");
                    if (Files.exists(saida)) {
                        assertThat(Txt.exportar(planilha, exemplo, DATA_TXT)).as("saida.txt")
                                .isEqualTo(Files.readAllBytes(saida));
                    }
                    JsonNode resultado = ler(esperado.resolve(caso).resolve("resultado.json"));
                    String competencia = resultado.get("competencia").asString();
                    if (!competencia.isEmpty()) {
                        assertThat(NomesArquivo.nomeSugerido(Path.of(caso + ".xlsx"), competencia))
                                .isEqualTo(resultado.get("nome_txt").asString());
                    }
                }));
            }
        }
        return testes.stream();
    }
}
