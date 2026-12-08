package br.com.penna.paridade;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.layout.Txt;
import br.com.penna.nucleo.referencia.Tabelas;
import br.com.penna.nucleo.validacao.Catalogo;
import br.com.penna.nucleo.validacao.Contexto;
import br.com.penna.nucleo.validacao.Ocorrencia;
import br.com.penna.nucleo.validacao.RegrasDaLinha;
import br.com.penna.nucleo.validacao.RegrasDeProcedimento;
import br.com.penna.nucleo.validacao.ResultadoValidacao;
import br.com.penna.nucleo.validacao.Validador;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * F2.5: o Java valida exatamente como o Python ({@code vetores/validacao/}, gerado por
 * {@code paridade/vetores_validacao.py}): mesmas ocorrências, na mesma ordem, com o mesmo {@code SEQ}, as mesmas regras
 * desativadas em quatro cenários de bases, o mesmo contexto lido das tabelas do projeto e, de ponta a ponta, o
 * {@code validacao.txt} de cada planilha do corpus.
 */
class ValidacaoParidadeTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<LinkedHashMap<String, Object>> LINHA = new TypeReference<>() {
    };

    private final Path esperado = Esperado.localizar().pasta();
    private final Path pasta = esperado.resolve("vetores").resolve("validacao");
    private final Path raiz = esperado.getParent().getParent();
    private final Path basesDoProjeto = raiz.resolve("dados").resolve("bases_sia");
    private final Configuracao exemplo = Configuracao.ler(raiz.resolve("penna_config.example.json"));

    private static JsonNode ler(Path arquivo) {
        try {
            return JSON.readTree(Files.readString(arquivo));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<Map<String, Object>> linhas(JsonNode no) {
        List<Map<String, Object>> l = new ArrayList<>();
        no.forEach(x -> l.add(JSON.convertValue(x, LINHA)));
        return l;
    }

    // ------------------------------------------------------------------ cenários de bases

    /** As tabelas do projeto, como no {@code ambiente_fixo}: sem a instalação antiga e sem SIGTAP. */
    private Contexto.Fontes fontesDoProjeto() {
        return new Contexto.Fontes(Tabelas.naPasta(basesDoProjeto), null, basesDoProjeto,
                raiz.resolve("nao-existe-instalacao-antiga"), () -> {
                    throw new AssertionError("o histórico de remessas não devia ser lido");
                });
    }

    private static Set<String> conjunto(JsonNode no) {
        Set<String> s = new LinkedHashSet<>();
        no.forEach(x -> s.add(x.asString()));
        return s;
    }

    private static Map<String, Set<String>> mapaDeConjuntos(JsonNode no) {
        Map<String, Set<String>> m = new LinkedHashMap<>();
        no.properties().forEach(e -> m.put(e.getKey(), conjunto(e.getValue())));
        return m;
    }

    private static Map<String, Map<String, String>> mapaDeMapas(JsonNode no) {
        Map<String, Map<String, String>> m = new LinkedHashMap<>();
        no.properties().forEach(e -> {
            Map<String, String> dentro = new LinkedHashMap<>();
            e.getValue().properties().forEach(d -> dentro.put(d.getKey(), d.getValue().asString()));
            m.put(e.getKey(), dentro);
        });
        return m;
    }

    private static List<Map<String, String>> registros(JsonNode no) {
        List<Map<String, String>> l = new ArrayList<>();
        no.forEach(r -> {
            Map<String, String> m = new LinkedHashMap<>();
            r.properties().forEach(e -> m.put(e.getKey(), e.getValue().asString()));
            l.add(m);
        });
        return l;
    }

    private Map<String, Contexto.Opcoes> cenarios() {
        JsonNode b = ler(pasta.resolve("bases_injetadas.json"));
        Contexto.Bases injetadas = new Contexto.Bases(conjunto(b.get("base_ceps")), mapaDeMapas(b.get("catalogo_pa")),
                mapaDeMapas(b.get("pares_secundarios")), mapaDeConjuntos(b.get("habilitacoes_exigidas")),
                conjunto(b.get("habilitacoes_cnes")), null, registros(b.get("cids_registros")),
                mapaDeConjuntos(b.get("regras_condicionadas")), conjunto(b.get("historico_apacs")));
        Contexto.Bases vazias = new Contexto.Bases(Set.of(), Map.of(), Map.of(), Map.of(), Set.of(), null, List.of(),
                Map.of(), Set.of());
        Contexto.Bases soHistorico = new Contexto.Bases(null, null, null, null, null, null, null, null, Set.of());
        Contexto.Fontes fontes = fontesDoProjeto();
        Map<String, Contexto.Opcoes> c = new LinkedHashMap<>();
        c.put("injetado", new Contexto.Opcoes(injetadas, fontes, exemplo, true, false));
        c.put("vazio", new Contexto.Opcoes(vazias, fontes, exemplo, true, false));
        c.put("projeto", new Contexto.Opcoes(soHistorico, fontes, exemplo, true, false));
        c.put("sem_sigtap", new Contexto.Opcoes(Contexto.Bases.NENHUMA, fontes, exemplo, false, false));
        return c;
    }

    private static String comoJson(ResultadoValidacao r) {
        List<List<String>> ocorrencias = new ArrayList<>();
        for (Ocorrencia o : r.ocorrencias()) {
            ocorrencias.add(List.of(o.cmpt(), o.numApac(), o.tipo(), o.seq(), o.cod(), o.descricao()));
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ocorrencias", ocorrencias);
        m.put("desativadas", r.regrasDesativadas());
        return JSON.writeValueAsString(m);
    }

    // ------------------------------------------------------------------ planilhas fictícias x cenários

    @TestFactory
    Stream<DynamicTest> planilhasIguaisAoPython() {
        Map<String, Contexto.Opcoes> cenarios = cenarios();
        List<DynamicTest> testes = new ArrayList<>();
        for (JsonNode caso : ler(pasta.resolve("planilhas.json"))) {
            String nome = caso.get("nome").asString();
            List<Map<String, Object>> planilha = linhas(caso.get("linhas"));
            testes.add(DynamicTest.dynamicTest(nome, () -> {
                assertThat(caso.get("resultados").propertyNames()).containsExactlyElementsOf(cenarios.keySet());
                cenarios.forEach((cenario, opcoes) -> assertThat(comoJson(Validador.validar(planilha, opcoes)))
                        .as("%s / %s", nome, cenario)
                        .isEqualTo(JSON.writeValueAsString(caso.get("resultados").get(cenario))));
            }));
        }
        return testes.stream();
    }

    // ------------------------------------------------------------------ de ponta a ponta: o corpus

    @TestFactory
    Stream<DynamicTest> corpusGeraOMesmoRelatorio() throws IOException {
        Contexto.Opcoes opcoes = cenarios().get("projeto");
        Path corpus = esperado.resolve("vetores").resolve("layout").resolve("corpus");
        List<DynamicTest> testes = new ArrayList<>();
        try (Stream<Path> arquivos = Files.list(corpus)) {
            for (Path json : arquivos.sorted().toList()) {
                String caso = json.getFileName().toString().replace(".json", "");
                testes.add(DynamicTest.dynamicTest(caso, () -> {
                    List<Map<String, Object>> planilha = linhas(ler(json).get("linhas"));
                    ResultadoValidacao r = Validador.validar(planilha, opcoes);
                    assertThat(r.relatorio()).isEqualTo(Files.readString(esperado.resolve(caso).resolve("validacao.txt"),
                            StandardCharsets.UTF_8));
                    JsonNode resultado = ler(esperado.resolve(caso).resolve("resultado.json"));
                    assertThat(r.resumo().erros()).isEqualTo(resultado.get("erros").asInt());
                    assertThat(r.resumo().avisos()).isEqualTo(resultado.get("avisos").asInt());
                    assertThat(r.temErros()).isEqualTo(resultado.get("reprovada").asBoolean());
                }));
            }
        }
        return testes.stream();
    }

    // ------------------------------------------------------------------ contexto lido das tabelas do projeto

    /** A forma canônica de {@code vetores_validacao._canonico}. */
    private static String canonico(Object v) {
        if (v == null) {
            return "None";
        }
        if (v instanceof String s) {
            return s;
        }
        if (v instanceof Set<?> s) {
            List<String> itens = new ArrayList<>(s.stream().map(ValidacaoParidadeTest::canonico).toList());
            itens.sort(ComoPython::comparar);
            return "[" + String.join(",", itens) + "]";
        }
        if (v instanceof List<?> l) {
            return "[" + String.join(",", l.stream().map(ValidacaoParidadeTest::canonico).toList()) + "]";
        }
        if (v instanceof Map<?, ?> m) {
            List<String> chaves = new ArrayList<>(m.keySet().stream().map(String.class::cast).toList());
            chaves.sort(ComoPython::comparar);
            return "{" + String.join(",", chaves.stream().map(k -> k + ":" + canonico(m.get(k))).toList()) + "}";
        }
        throw new IllegalArgumentException(v.getClass().toString());
    }

    private static Map<String, Object> resumo(Object v) {
        if (v == null) {
            return null;
        }
        int tamanho = v instanceof Collection<?> c ? c.size() : ((Map<?, ?>) v).size();
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(canonico(v).getBytes(StandardCharsets.UTF_8));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("tamanho", tamanho);
            m.put("sha256", HexFormat.of().formatHex(h));
            return m;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @TestFactory
    Stream<DynamicTest> contextoIgualAoPython() {
        List<DynamicTest> testes = new ArrayList<>();
        for (Map.Entry<String, JsonNode> caso : ler(pasta.resolve("contexto.json")).properties()) {
            JsonNode v = caso.getValue();
            testes.add(DynamicTest.dynamicTest(caso.getKey(), () -> {
                Contexto ctx = Contexto.montar(v.get("competencia").asString(), new Contexto.Opcoes(
                        Contexto.Bases.NENHUMA, fontesDoProjeto(), exemplo, v.get("usar_sigtap").asBoolean(), false));
                Map<String, Object> campos = new LinkedHashMap<>();
                campos.put("base_ceps", ctx.baseCeps());
                campos.put("catalogo_pa", ctx.catalogoPa());
                campos.put("pares_secundarios", ctx.paresSecundarios());
                campos.put("habilitacoes_exigidas", ctx.habilitacoesExigidas());
                campos.put("habilitacoes_cnes", ctx.habilitacoesCnes());
                campos.put("cids_validos", ctx.cidsValidos());
                campos.put("cids_registros", ctx.cidsRegistros());
                campos.put("cids_restricoes", ctx.cidsRestricoes());
                campos.put("regras_condicionadas", ctx.regrasCondicionadas());
                campos.put("historico_apacs", ctx.historicoApacs());
                campos.forEach((campo, valor) -> assertThat(JSON.writeValueAsString(resumo(valor)))
                        .as("%s.%s", caso.getKey(), campo).isEqualTo(JSON.writeValueAsString(v.get(campo))));
            }));
        }
        return testes.stream();
    }

    // ------------------------------------------------------------------ catálogo, caracteres e auxiliares

    @Test
    void catalogoIgualAoPython() {
        JsonNode c = ler(pasta.resolve("catalogo.json"));
        assertThat(JSON.writeValueAsString(Catalogo.CODIGOS)).isEqualTo(JSON.writeValueAsString(c.get("catalogo")));
        assertThat(JSON.writeValueAsString(Catalogo.SEVERIDADE_PADRAO))
                .isEqualTo(JSON.writeValueAsString(c.get("severidade")));
        assertThat(Catalogo.SEVERIDADE_HIPOTESE).isEqualTo(c.get("severidade_hipotese").asString());
    }

    private static Set<Integer> inteiros(JsonNode no) {
        Set<Integer> s = new TreeSet<>();
        no.forEach(x -> s.add(x.asInt()));
        return s;
    }

    @Test
    void isdigitECp1252IguaisAoPythonEmCadaPontoDeCodigo() {
        JsonNode c = ler(pasta.resolve("caracteres.json"));
        Set<Integer> naoDecimais = new TreeSet<>();
        Set<Integer> cp1252 = new TreeSet<>();
        for (int cp = 0; cp <= Character.MAX_CODE_POINT; cp++) {
            if (cp >= Character.MIN_SURROGATE && cp <= Character.MAX_SURROGATE) {
                continue;
            }
            if (ComoPython.eDigito(cp) && !Character.isDigit(cp)) {
                naoDecimais.add(cp);
            }
            if (Txt.cabeNoCp1252(cp)) {
                cp1252.add(cp);
            }
        }
        assertThat(naoDecimais).isEqualTo(inteiros(c.get("digito_nao_decimal")));
        assertThat(cp1252).isEqualTo(inteiros(c.get("cp1252")));
    }

    @Test
    void auxiliaresIguaisAoPython() {
        JsonNode a = ler(pasta.resolve("auxiliares.json"));
        a.get("caractere_invalido").properties().forEach(e ->
                assertThat(RegrasDaLinha.caractereInvalidoNoTxt(e.getKey())).as(e.getKey())
                        .isEqualTo(e.getValue().asString()));
        for (JsonNode t : a.get("idade_em_anos")) {
            assertThat(RegrasDeProcedimento.idadeEmAnos(t.get(0).asString(), t.get(1).asString()))
                    .as(t.toString()).isEqualTo(t.get(2).asLong());
        }
    }
}
