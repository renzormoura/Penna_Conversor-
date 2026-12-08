package br.com.penna.paridade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.layout.Txt;
import br.com.penna.nucleo.referencia.Tabelas;
import br.com.penna.nucleo.remessa.Comprovante;
import br.com.penna.nucleo.remessa.Demonstrativo;
import br.com.penna.nucleo.remessa.Estabelecimento;
import br.com.penna.nucleo.remessa.Formatacao;
import br.com.penna.nucleo.remessa.Historico;
import br.com.penna.nucleo.remessa.Referencias;
import br.com.penna.nucleo.remessa.Remessa;
import br.com.penna.nucleo.remessa.Resumo;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * F2.6: o Java monta a remessa exatamente como o Python ({@code vetores/remessa/}, gerado por
 * {@code paridade/vetores_remessa.py}): formatação, estabelecimento, comprovante e demonstrativo byte a byte, o registro
 * da remessa (arquivos gravados e o {@code remessa.json}), o histórico de APACs e, de ponta a ponta, o
 * {@code comprovante.txt} e o {@code demonstrativo.txt} de cada planilha do corpus.
 */
class RemessaParidadeTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<LinkedHashMap<String, Object>> LINHA = new TypeReference<>() {
    };
    private static final String HOJE = "01/07/2026";
    private static final LocalDateTime AGORA = LocalDateTime.of(2026, 7, 1, 10, 20, 30);

    private final Path esperado = Esperado.localizar().pasta();
    private final Path pasta = esperado.resolve("vetores").resolve("remessa");
    private final Path raiz = esperado.getParent().getParent();
    private final Tabelas tabelas = Tabelas.naPasta(raiz.resolve("dados").resolve("bases_sia"));
    private final Configuracao exemplo = Configuracao.ler(raiz.resolve("penna_config.example.json"));

    @TempDir
    Path temp;

    private static JsonNode ler(Path arquivo) {
        try {
            return JSON.readTree(Files.readString(arquivo));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<String, Object> linha(JsonNode no) {
        return JSON.convertValue(no, LINHA);
    }

    private static List<Map<String, Object>> linhas(JsonNode no) {
        List<Map<String, Object>> l = new ArrayList<>();
        no.forEach(x -> l.add(linha(x)));
        return l;
    }

    private static String texto(JsonNode no) {
        return no == null || no.isNull() ? null : no.asString();
    }

    private static Estabelecimento est(JsonNode e) {
        return new Estabelecimento(e.get("nome").asString(), e.get("sigla").asString(), e.get("cgc").asString(),
                e.get("destino").asString(), e.get("indicador").asString(), e.get("cnes").asString());
    }

    private static Map<String, Object> comoMapa(Estabelecimento e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("nome", e.nome());
        m.put("sigla", e.sigla());
        m.put("cgc", e.cgc());
        m.put("destino", e.destino());
        m.put("indicador", e.indicador());
        m.put("cnes", e.cnes());
        return m;
    }

    private static String base64(byte[] b) {
        return Base64.getEncoder().encodeToString(b);
    }

    // ------------------------------------------------------------------ formatação

    @TestFactory
    Stream<DynamicTest> formatacaoIgualAoPython() {
        JsonNode v = ler(pasta.resolve("formatacao.json"));
        Map<String, Function<String, String>> funcoes = Map.of(
                "data", Formatacao::data, "cpf", Formatacao::cpf, "cep", Formatacao::cep, "cgc", Formatacao::cgc);
        List<DynamicTest> testes = new ArrayList<>();
        funcoes.forEach((nome, f) -> testes.add(DynamicTest.dynamicTest(nome, () ->
                v.get(nome).forEach(c -> assertThat(f.apply(texto(c.get(0)))).as("%s(%s)", nome, c.get(0))
                        .isEqualTo(c.get(1).asString())))));
        testes.add(DynamicTest.dynamicTest("com_dv", () -> v.get("com_dv").forEach(c ->
                assertThat(Formatacao.comDv(c.get(0).asString(), c.get(1).asInt())).as("com_dv(%s, %s)", c.get(0),
                        c.get(1)).isEqualTo(c.get(2).asString()))));
        testes.add(DynamicTest.dynamicTest("digitos", () -> v.get("digitos").forEach(c ->
                assertThat(Formatacao.digitos(texto(c.get(0)), c.get(1).asString())).as("digitos(%s, %s)", c.get(0),
                        c.get(1)).isEqualTo(c.get(2).asString()))));
        return testes.stream();
    }

    // ------------------------------------------------------------------ estabelecimento

    @TestFactory
    Stream<DynamicTest> estabelecimentoIgualAoPython() {
        JsonNode v = ler(pasta.resolve("estabelecimento.json"));
        Path configs = esperado.resolve("vetores").resolve("config");
        List<DynamicTest> testes = new ArrayList<>();
        for (Map.Entry<String, JsonNode> caso : v.get("casos").properties()) {
            testes.add(DynamicTest.dynamicTest(caso.getKey(), () -> {
                String[] partes = caso.getKey().split("/");
                Configuracao config = Configuracao.ler(configs.resolve(partes[0]).resolve(Configuracao.ARQUIVO));
                JsonNode ss = v.get("s_ss").get(partes[1]);
                List<Map<String, String>> registros = null;
                if (!ss.isNull()) {
                    registros = new ArrayList<>();
                    for (JsonNode r : ss) {
                        Map<String, String> m = new LinkedHashMap<>();
                        r.properties().forEach(e -> m.put(e.getKey(), e.getValue().asString()));
                        registros.add(m);
                    }
                }
                assertThat(comoMapa(Estabelecimento.dados(config, registros))).isEqualTo(linha(caso.getValue()));
            }));
        }
        assertThat(testes).hasSizeGreaterThan(50);
        return testes.stream();
    }

    // ------------------------------------------------------------------ tabelas do projeto

    /** A forma canônica de {@code vetores_remessa._canonico}. */
    private static String canonico(Object v) {
        if (v instanceof String s) {
            return s;
        }
        if (v instanceof List<?> l) {
            return "[" + String.join(",", l.stream().map(RemessaParidadeTest::canonico).toList()) + "]";
        }
        if (v instanceof Map<?, ?> m) {
            List<String> chaves = new ArrayList<>(m.keySet().stream().map(String.class::cast).toList());
            chaves.sort(ComoPython::comparar);
            return "{" + String.join(",", chaves.stream().map(k -> k + ":" + canonico(m.get(k))).toList()) + "}";
        }
        throw new IllegalArgumentException(String.valueOf(v));
    }

    private static Map<String, Object> resumo(Map<?, ?> v) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(canonico(v).getBytes(StandardCharsets.UTF_8));
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("tamanho", v.size());
            m.put("sha256", HexFormat.of().formatHex(h));
            return m;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void tabelasDoProjetoIguaisAoPython() {
        JsonNode v = ler(pasta.resolve("tabelas.json"));
        Referencias ref = Referencias.ler(tabelas);
        assertThat(resumo(ref.descricoes())).isEqualTo(linha(v.get("descricoes")));
        // o Python lista todo procedimento da S_PAREGR, até os sem regra preenchida
        Map<String, Object> regras = new TreeMap<>();
        for (Map<String, String> r : tabelas.carregar("S_PAREGR").orElseThrow()) {
            String p = ComoPython.strip(r.getOrDefault("REG_PA", ""));
            regras.put(p, ref.regrasDo(p));
        }
        assertThat(resumo(regras)).isEqualTo(linha(v.get("regras")));
        for (Map.Entry<String, JsonNode> e : v.get("amostra_regras").properties()) {
            List<String> python = new ArrayList<>();
            e.getValue().forEach(x -> python.add(x.asString()));
            assertThat(ref.regrasDo(e.getKey())).as(e.getKey()).isEqualTo(python);
        }
    }

    // ------------------------------------------------------------------ comprovante e demonstrativo

    private static Remessa remessa(JsonNode r) {
        Resumo resumo = new Resumo(r.get("competencia").asString(), r.get("qtde_apacs").asInt(),
                r.get("registros").asInt(), r.get("checksum").asString());
        return Remessa.paraComprovante(resumo, r.get("arquivo").asString(), r.get("tipo").asString(),
                r.get("substituida").asString());
    }

    @TestFactory
    Stream<DynamicTest> comprovanteIgualAoPython() {
        List<DynamicTest> testes = new ArrayList<>();
        for (JsonNode c : ler(pasta.resolve("comprovante.json"))) {
            testes.add(DynamicTest.dynamicTest(c.get("nome").asString(), () ->
                    assertThat(base64(Comprovante.bytes(remessa(c.get("resumo")), est(c.get("est")),
                            c.get("hoje").asString()))).isEqualTo(c.get("bytes").asString())));
        }
        return testes.stream();
    }

    @TestFactory
    Stream<DynamicTest> demonstrativoIgualAoPython() {
        JsonNode v = ler(pasta.resolve("demonstrativo.json"));
        Referencias ref = Referencias.ler(tabelas);
        List<DynamicTest> testes = new ArrayList<>();
        for (JsonNode s : v.get("secoes")) {
            testes.add(DynamicTest.dynamicTest(s.get("nome").asString(), () ->
                    assertThat(Demonstrativo.secao(linha(s.get("linha")), s.get("pagina").asInt(), est(s.get("est")),
                            ref)).isEqualTo(s.get("texto").asString())));
        }
        JsonNode d = v.get("documento");
        testes.add(DynamicTest.dynamicTest("documento", () ->
                assertThat(base64(Demonstrativo.bytes(linhas(d.get("linhas")), est(d.get("est")), ref)))
                        .isEqualTo(d.get("bytes").asString())));
        return testes.stream();
    }

    // ------------------------------------------------------------------ registro da remessa e histórico

    /** {@code vetores_remessa._sem_base}: a pasta temporária vira {@code <BASE>} e a barra vira {@code /}. */
    private static String semBase(String texto, Path base) {
        String b = base.toString();
        return texto.replace(b.replace("\\", "\\\\"), "<BASE>").replace(b, "<BASE>")
                .replace("\\\\", "/").replace("\\", "/");
    }

    private static Map<String, String> arvore(Path base) throws IOException {
        Map<String, String> arquivos = new TreeMap<>();
        if (!Files.exists(base)) {
            return arquivos;
        }
        try (Stream<Path> todos = Files.walk(base)) {
            for (Path p : todos.filter(Files::isRegularFile).toList()) {
                byte[] dados = Files.readAllBytes(p);
                String nome = p.getFileName().toString();
                if (nome.equals(Historico.APACS) || nome.equals(Historico.REGISTRO)) {
                    dados = new String(dados, StandardCharsets.ISO_8859_1).replace(System.lineSeparator(), "\n")
                            .getBytes(StandardCharsets.ISO_8859_1);
                }
                String rel = base.relativize(p).toString().replace('\\', '/');
                arquivos.put(rel, nome.endsWith(".json") ? semBase(new String(dados, StandardCharsets.UTF_8), base)
                        : base64(dados));
            }
        }
        return arquivos;
    }

    @TestFactory
    Stream<DynamicTest> registroIgualAoPython() {
        List<DynamicTest> testes = new ArrayList<>();
        for (JsonNode c : ler(pasta.resolve("registro.json"))) {
            String nome = c.get("nome").asString();
            testes.add(DynamicTest.dynamicTest(nome, () -> {
                Path dir = Files.createDirectories(temp.resolve(nome));
                Path txt = dir.resolve("SAIDA.JUN");
                if (!c.get("sem_txt").asBoolean()) {
                    Files.write(txt, "conteudo do TXT\r\n".getBytes(StandardCharsets.US_ASCII));
                }
                Path base = dir.resolve("remessas");
                List<Map<String, Object>> planilha = linhas(c.get("linhas"));
                JsonNode retorno = c.get("retorno");
                if (retorno.isString()) {
                    assertThat(retorno.asString()).isEqualTo("ERRO: UnicodeEncodeError");
                    assertThatThrownBy(() -> Historico.registrar(txt, planilha, exemplo, c.get("tipo").asString(),
                            c.get("substituida").asString(), base, AGORA)).isInstanceOf(Txt.ForaDoCp1252Exception.class);
                } else {
                    Remessa r = Historico.registrar(txt, planilha, exemplo, c.get("tipo").asString(),
                            c.get("substituida").asString(), base, AGORA);
                    Map<String, Object> java = new LinkedHashMap<>();
                    r.comoMapa().forEach((k, x) -> java.put(k, x instanceof String s ? semBase(s, base) : x));
                    assertThat(java).isEqualTo(linha(retorno));
                }
                Map<String, String> python = new TreeMap<>();
                c.get("arquivos").properties().forEach(e -> python.put(e.getKey(), e.getValue().asString()));
                assertThat(arvore(base)).isEqualTo(python);
            }));
        }
        return testes.stream();
    }

    @Test
    void historicoIgualAoPython() throws IOException {
        JsonNode v = ler(pasta.resolve("historico.json"));
        Path base = temp.resolve("historico");
        for (Map.Entry<String, JsonNode> e : v.get("arvore").properties()) {
            Path p = base.resolve(e.getKey());
            if (e.getValue().isNull()) {
                Files.createDirectories(p);
            } else {
                Files.createDirectories(p.getParent());
                Files.write(p, Base64.getDecoder().decode(e.getValue().asString()));
            }
        }
        List<String> python = new ArrayList<>();
        v.get("apacs").forEach(x -> python.add(x.asString()));
        assertThat(Historico.apacsExportadas(base).stream().sorted().toList()).isEqualTo(python);
        assertThat(Historico.apacsExportadas(base.resolve("nao_existe"))).isEmpty();
    }

    // ------------------------------------------------------------------ de ponta a ponta: o corpus

    @TestFactory
    Stream<DynamicTest> corpusGeraOsMesmosRelatorios() throws IOException {
        Estabelecimento est = new Estabelecimento("ESTABELECIMENTO EXEMPLO", "EXEMPLO", "12345678000195",
                "SECRETARIA MUNICIPAL DE SAUDE EXEMPLO", "M", "1234567");
        Referencias ref = Referencias.ler(tabelas);
        List<DynamicTest> testes = new ArrayList<>();
        try (Stream<Path> arquivos = Files.list(esperado.resolve("vetores").resolve("layout").resolve("corpus"))) {
            for (Path json : arquivos.sorted().toList()) {
                String caso = json.getFileName().toString().replace(".json", "");
                Path comprovante = esperado.resolve(caso).resolve("comprovante.txt");
                if (!Files.exists(comprovante)) {
                    continue;
                }
                testes.add(DynamicTest.dynamicTest(caso, () -> {
                    List<Map<String, Object>> planilha = linhas(ler(json).get("linhas"));
                    JsonNode resultado = ler(esperado.resolve(caso).resolve("resultado.json"));
                    JsonNode r = resultado.get("resumo");
                    Resumo resumo = Resumo.calcular(planilha, exemplo);
                    assertThat(resumo).isEqualTo(new Resumo(r.get("competencia").asString(),
                            r.get("qtde_apacs").asInt(), r.get("registros").asInt(), r.get("checksum").asString()));
                    Remessa remessa = Remessa.paraComprovante(resumo, resultado.get("nome_txt").asString(), "1", "");
                    assertThat(Comprovante.bytes(remessa, est, HOJE)).as("comprovante.txt")
                            .isEqualTo(Files.readAllBytes(comprovante));
                    assertThat(Demonstrativo.bytes(planilha, est, ref)).as("demonstrativo.txt")
                            .isEqualTo(Files.readAllBytes(esperado.resolve(caso).resolve("demonstrativo.txt")));
                }));
            }
        }
        assertThat(testes).hasSizeGreaterThanOrEqualTo(5);
        return testes.stream();
    }
}
