package br.com.penna.paridade;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.penna.nucleo.core.JsonPython;
import br.com.penna.nucleo.resumo.Agregacao;
import br.com.penna.nucleo.resumo.Analise;
import br.com.penna.nucleo.resumo.Resumo;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.core.StreamReadConstraints;
import tools.jackson.core.json.JsonFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Paridade do resumo agregado ({@code penna.resumo}) com os vetores de {@code paridade/vetores_resumo.py}: a faixa
 * etária, o resumo inteiro em bytes (o JSON que vai para a Secretaria), a análise e a variação percentual.
 */
class ResumoParidadeTest {

    /** Os vetores têm inteiros de 4300 dígitos (o limite do Python): o Jackson, por padrão, para em 1000. */
    private static final JsonMapper JSON = JsonMapper.builder(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNumberLength(10_000).build()).build())
            .enable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS).build();

    private final Path pasta = Esperado.localizar().pasta().resolve("vetores").resolve("resumo");

    private JsonNode ler(String nome) throws IOException {
        return JSON.readTree(Files.readString(pasta.resolve(nome)));
    }

    /** O valor do JSON como o Python o tinha: inteiro -> BigInteger, real -> Double, objeto -> mapa ordenado. */
    static Object py(JsonNode no) {
        if (no == null || no.isNull()) {
            return null;
        }
        if (no.isIntegralNumber()) {
            return no.bigIntegerValue();
        }
        if (no.isNumber()) {
            return no.doubleValue();
        }
        if (no.isBoolean()) {
            return no.booleanValue();
        }
        if (no.isString()) {
            return no.asString();
        }
        if (no.isArray()) {
            List<Object> l = new ArrayList<>();
            no.forEach(x -> l.add(py(x)));
            return l;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        no.properties().forEach(e -> m.put(e.getKey(), py(e.getValue())));
        return m;
    }

    static String erro(Throwable e) {
        return "ERRO: " + switch (e) {
            case NumberFormatException x -> "ValueError";
            case ArithmeticException x -> "OverflowError";
            case ClassCastException x -> "AttributeError";
            case UnsupportedOperationException x -> "TypeError";
            case IllegalArgumentException x -> "ValueError";
            default -> e.getClass().getSimpleName();
        };
    }

    interface Chamada {
        Object executar();
    }

    /** O resultado em JSON compacto (para comparar com o do Python) ou o erro. */
    static String json(Chamada c) {
        try {
            return JsonPython.compacto(c.executar());
        } catch (RuntimeException e) {  // permitido: IllegalCatch - o vetor guarda o tipo da exceção do Python
            return erro(e);
        }
    }

    static String esperado(JsonNode no) {
        return no.isString() && no.asString().startsWith("ERRO: ") ? no.asString() : JsonPython.compacto(py(no));
    }

    @Test
    void faixaEtariaIgualAoPython() throws IOException {
        for (JsonNode c : ler("faixas.json")) {
            String java = json(() -> Agregacao.faixaEtaria(py(c.get(0)), c.get(1).asString()));
            assertThat(java).as(c.toString()).isEqualTo(esperado(c.get(2)));
        }
    }

    @TestFactory
    Stream<DynamicTest> agregarIgualAoPython() throws IOException {
        List<DynamicTest> testes = new ArrayList<>();
        for (JsonNode c : ler("agregar.json")) {
            testes.add(DynamicTest.dynamicTest(c.get("nome").asString(), () -> confereAgregar(c)));
        }
        return testes.stream();
    }

    private static void confereAgregar(JsonNode c) {
        String nome = c.get("nome").asString();
        List<Map<String, Object>> linhas = new ArrayList<>();
        for (JsonNode l : c.get("linhas")) {
            Map<String, Object> m = new LinkedHashMap<>();
            l.forEach(par -> m.put(par.get(0).asString(), py(par.get(1))));
            linhas.add(m);
        }
        String app = c.has("app") ? c.get("app").asString() : Agregacao.APP;
        String responsavel = c.has("responsavel") ? c.get("responsavel").asString() : "";
        int minimo = c.has("minimo") ? c.get("minimo").intValue() : Agregacao.MINIMO_POR_CELULA;
        OffsetDateTime agora = OffsetDateTime.parse(c.get("agora").asString());
        String java;
        try {
            Resumo r = Agregacao.agregar(linhas, c.get("competencia").asString(), app, responsavel, minimo, agora);
            java = new String(r.paraBytes(), StandardCharsets.UTF_8);
        } catch (RuntimeException e) {  // permitido: IllegalCatch - o vetor guarda o tipo da exceção do Python
            java = erro(e);
        }
        String python = c.has("erro") ? c.get("erro").asString() : c.get("bytes").asString();
        assertThat(java).as(nome).isEqualTo(python);
    }

    private static List<List<Object>> contagens(List<Analise.Contagem> l) {
        return l.stream().map(x -> List.<Object>of(x.rotulo(), x.apacs())).toList();
    }

    @Test
    void analiseIgualAoPython() throws IOException {
        JsonNode v = ler("analise.json");
        for (JsonNode c : v.get("casos")) {
            String nome = c.get("nome").asString();
            List<?> linhas = (List<?>) py(c.get("linhas"));
            assertThat(json(() -> Analise.porProcedimento(linhas).stream()
                    .map(p -> List.<Object>of(p.codigo(), p.apacs(), p.qtde())).toList()))
                    .as(nome + " por_procedimento").isEqualTo(esperado(c.get("por_procedimento")));
            assertThat(json(() -> contagens(Analise.porFaixa(linhas)))).as(nome + " por_faixa")
                    .isEqualTo(esperado(c.get("por_faixa")));
            assertThat(json(() -> contagens(Analise.porSexo(linhas)))).as(nome + " por_sexo")
                    .isEqualTo(esperado(c.get("por_sexo")));
            for (int limite : new int[] {6, 2, 0, -1, 100}) {
                assertThat(json(() -> contagens(Analise.porMunicipio(linhas, limite))))
                        .as(nome + " por_municipio " + limite).isEqualTo(esperado(c.get("por_municipio_" + limite)));
            }
        }
        for (JsonNode t : v.get("totais")) {
            @SuppressWarnings("unchecked")
            Map<String, Object> resumo = (Map<String, Object>) py(t.get(0));
            assertThat(json(() -> {
                Analise.Totais x = Analise.totaisDoResumo(resumo);
                return List.of(x.apacs(), x.qtde());
            })).as(t.get(0).toString()).isEqualTo(esperado(t.get(1)));
        }
    }

    @Test
    void variacaoIgualAoPython() throws IOException {
        for (JsonNode c : ler("variacao.json")) {
            Object a = py(c.get(0));
            Object b = py(c.get(1));
            String java = json(() -> a instanceof BigInteger x && b instanceof BigInteger y
                    ? Analise.variacaoPercentual(x, y) : Analise.variacaoPercentual(flutuante(a), flutuante(b)));
            assertThat(java).as(c.toString()).isEqualTo(esperado(c.get(2)));
        }
    }

    /** {@code float(int)} do Python: inteiro grande demais é {@code OverflowError}. */
    private static double flutuante(Object v) {
        double d = ((Number) v).doubleValue();
        if (v instanceof BigInteger && Double.isInfinite(d)) {
            throw new ArithmeticException("int too large to convert to float");
        }
        return d;
    }
}
