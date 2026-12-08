package br.com.penna.paridade;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.penna.nucleo.referencia.Dbf;
import br.com.penna.nucleo.referencia.HabilitacoesCnes;
import br.com.penna.nucleo.referencia.Tabelas;
import br.com.penna.nucleo.referencia.Vigencia;
import br.com.penna.nucleo.referencia.sigtap.BaixadorSigtap;
import br.com.penna.nucleo.referencia.sigtap.CacheSigtap;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * F2.3: o Java lê as bases SIA, os DBF/ZBF de borda, a árvore com BACKUP, a vigência, as habilitações do CNES e o ZIP do
 * SIGTAP exatamente como o Python ({@code vetores/referencia/}, gerado por {@code paridade/vetores_referencia.py}).
 */
class ReferenciaParidadeTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Path esperado = Esperado.localizar().pasta();
    private final Path pasta = esperado.resolve("vetores").resolve("referencia");
    private final Path basesDoProjeto = esperado.getParent().getParent().resolve("dados").resolve("bases_sia");

    @TempDir
    Path temporaria;

    // ------------------------------------------------------------------ bases versionadas

    @TestFactory
    Stream<DynamicTest> basesVersionadasIguaisAoPython() {
        return arquivos(pasta.resolve("bases"), ".json").map(json -> DynamicTest.dynamicTest(nome(json), () -> {
            JsonNode e = ler(json);
            Path arquivo = basesDoProjeto.resolve(e.get("arquivo").asString());
            List<Map<String, String>> registros = (arquivo.toString().toUpperCase().endsWith(".ZBF")
                    ? Dbf.lerZbf(arquivo) : Dbf.lerArquivo(arquivo)).orElse(List.of());
            assertThat(registros).hasSize(e.get("registros").asInt());
            assertThat(assinatura(registros)).as("sha256").isEqualTo(e.get("sha256").asString());
            if (e.has("primeiros")) {
                assertThat(arvore(registros.subList(0, Math.min(3, registros.size())))).isEqualTo(e.get("primeiros"));
                assertThat(arvore(registros.getLast())).isEqualTo(e.get("ultimo"));
            }
        }));
    }

    // ------------------------------------------------------------------ DBF e ZBF de borda

    @TestFactory
    Stream<DynamicTest> dbfEZbfDeBordaIguaisAoPython() {
        return arquivos(pasta.resolve("dbf"), ".json").map(json -> DynamicTest.dynamicTest(nome(json), () -> {
            String base = nome(json).replace(".json", "");
            Path dbf = json.resolveSibling(base + ".dbf");
            Optional<List<Map<String, String>>> lido = Files.exists(dbf) ? Dbf.lerArquivo(dbf)
                    : Dbf.lerZbf(json.resolveSibling(base + ".zbf"));
            assertThat(arvore(lido.orElse(null))).isEqualTo(ler(json));
            lido.ifPresent(r -> assertThat(ordem(r)).as("ordem dos campos").isEqualTo(ordem(ler(json))));
        }));
    }

    // ------------------------------------------------------------------ ordem de busca

    @Test
    void arvoreComBackupEscolheOMesmoArquivoQueOPython() {
        Tabelas tabelas = Tabelas.naPasta(pasta.resolve("arvore"));
        SoftAssertions sa = new SoftAssertions();
        ler(pasta.resolve("arvore.json")).properties().forEach(e -> sa.assertThat(
                arvore(tabelas.carregar(e.getKey()).orElse(null))).as(e.getKey()).isEqualTo(e.getValue()));
        sa.assertAll();
    }

    // ------------------------------------------------------------------ vigência e CNES

    @Test
    void vigenciaIgualAoPython() {
        JsonNode v = ler(pasta.resolve("vigencia.json"));
        List<Map<String, String>> registros = mapas(v.get("registros"));
        List<Map<String, String>> faixas = mapas(v.get("faixas"));
        SoftAssertions sa = new SoftAssertions();
        v.get("por_competencia").properties().forEach(e -> sa.assertThat(
                ids(Vigencia.porCompetencia(registros, "CMP", e.getKey()))).as("competência %s", e.getKey())
                .isEqualTo(textos(e.getValue())));
        v.get("por_faixa").properties().forEach(e -> sa.assertThat(
                ids(Vigencia.porFaixa(faixas, "INI", "FIM", e.getKey()))).as("faixa %s", e.getKey())
                .isEqualTo(textos(e.getValue())));
        sa.assertAll();
    }

    @Test
    void habilitacoesDoCnesIguaisAoPython() {
        JsonNode c = ler(pasta.resolve("cnes.json"));
        // o CNES de dentro da XUPSHA não está no vetor: vem do próprio arquivo, na mesma ordem
        List<String> doArquivo = Dbf.lerArquivo(basesDoProjeto.resolve("XUPSHA.DBF")).orElseThrow().stream()
                .map(r -> r.getOrDefault("UPSHA_UPS", "")).collect(Collectors.toCollection(TreeSet::new))
                .stream().toList();
        Path semInstalacao = temporaria.resolve("sem_instalacao");
        SoftAssertions sa = new SoftAssertions();
        c.get("habilitacoes").properties().forEach(porCnes -> {
            String rotulo = porCnes.getKey();
            String cnes = rotulo.startsWith("do_arquivo_")
                    ? doArquivo.get(Integer.parseInt(rotulo.substring("do_arquivo_".length())))
                    : c.get("cnes_fixos").get(rotulo).asString();
            porCnes.getValue().properties().forEach(porComp -> {
                Optional<SortedSet<String>> ativas = HabilitacoesCnes.carregar(cnes, porComp.getKey(), basesDoProjeto,
                        basesDoProjeto, semInstalacao);
                sa.assertThat(arvore(ativas.map(List::copyOf).orElse(null))).as("%s em %s", rotulo, porComp.getKey())
                        .isEqualTo(porComp.getValue());
            });
        });
        sa.assertAll();
    }

    // ------------------------------------------------------------------ SIGTAP

    @TestFactory
    Stream<DynamicTest> zipDoSigtapIgualAoPython() {
        return pastas(pasta.resolve("sigtap")).map(caso -> DynamicTest.dynamicTest(nome(caso), () -> {
            Path cache = temporaria.resolve(nome(caso));
            Files.createDirectories(cache);
            Files.copy(caso.resolve("TabelaUnificada_202606.zip"), cache.resolve("TabelaUnificada_202606.zip"));
            CacheSigtap sigtap = new CacheSigtap(cache, new SemFtp());
            JsonNode e = ler(caso.resolve("esperado.json"));
            assertThat(arvore(sigtap.carregar("202606").orElse(null))).isEqualTo(e.get("tabelas"));
            assertThat(sigtap.competenciasEmCache()).isEqualTo(textos(e.get("competencias_em_cache")));
        }));
    }

    /** O FTP do teste: não tem nenhum arquivo (o Python foi rodado com o FTP desligado). */
    private static final class SemFtp implements BaixadorSigtap {
        @Override
        public List<String> listar() {
            return List.of();
        }

        @Override
        public byte[] baixar(String nome, Progresso progresso) throws IOException {
            throw new IOException("sem rede no teste");
        }
    }

    // ------------------------------------------------------------------ auxiliares

    /** A mesma assinatura do Python: um registro por linha, {@code CAMPO=valor} separados por tabulação. */
    private static String assinatura(List<Map<String, String>> registros) throws NoSuchAlgorithmException {
        String texto = registros.stream()
                .map(r -> r.entrySet().stream().map(x -> x.getKey() + "=" + x.getValue())
                        .collect(Collectors.joining("\t")))
                .collect(Collectors.joining("\n"));
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(texto.getBytes(
                StandardCharsets.UTF_8)));
    }

    private static JsonNode arvore(Object valor) {
        return JSON.valueToTree(valor);
    }

    private static JsonNode ler(Path json) {
        try {
            return JSON.readTree(Files.readString(json));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<List<String>> ordem(List<Map<String, String>> registros) {
        return registros.stream().map(r -> List.copyOf(r.keySet())).toList();
    }

    private static List<List<String>> ordem(JsonNode registros) {
        List<List<String>> r = new ArrayList<>();
        registros.forEach(reg -> {
            List<String> chaves = new ArrayList<>();
            reg.properties().forEach(e -> chaves.add(e.getKey()));
            r.add(chaves);
        });
        return r;
    }

    private static List<Map<String, String>> mapas(JsonNode lista) {
        List<Map<String, String>> r = new ArrayList<>();
        lista.forEach(n -> {
            Map<String, String> m = new java.util.LinkedHashMap<>();
            n.properties().forEach(e -> m.put(e.getKey(), e.getValue().asString()));
            r.add(m);
        });
        return r;
    }

    private static List<String> ids(List<Map<String, String>> registros) {
        return registros.stream().map(r -> r.get("ID")).toList();
    }

    private static List<String> textos(JsonNode lista) {
        List<String> r = new ArrayList<>();
        lista.forEach(n -> r.add(n.asString()));
        return r;
    }

    private static String nome(Path p) {
        return p.getFileName().toString();
    }

    private static Stream<Path> arquivos(Path dir, String sufixo) {
        return listar(dir).stream().filter(p -> nome(p).endsWith(sufixo));
    }

    private static Stream<Path> pastas(Path dir) {
        return listar(dir).stream().filter(Files::isDirectory);
    }

    private static List<Path> listar(Path dir) {
        try (Stream<Path> itens = Files.list(dir)) {
            return itens.sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
