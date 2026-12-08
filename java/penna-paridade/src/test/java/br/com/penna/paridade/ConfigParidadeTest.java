package br.com.penna.paridade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.nucleo.config.Configuracao;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * F2.2: para cada {@code penna_config.json} fictício de {@code vetores/config/}, o Java lê, mescla, acusa os mesmos
 * problemas e escolhe a mesma versão do cabeçalho que o Python (comparação em JSON, não em bytes).
 *
 * <p>O texto do motivo de leitura (a mensagem do erro do leitor de JSON) é diferente entre as linguagens; compara-se só
 * se houve erro de leitura.
 */
class ConfigParidadeTest {

    private static final JsonMapper JSON = JsonMapper.builder().enable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS).build();

    private final Path pasta = Esperado.localizar().pasta().resolve("vetores").resolve("config");

    @TestFactory
    Stream<DynamicTest> cadaCasoIgualAoPython() {
        return casos().stream().map(caso -> DynamicTest.dynamicTest(caso.getFileName().toString(), () -> conferir(caso)));
    }

    private void conferir(Path caso) throws IOException {
        JsonNode esperado = JSON.readTree(Files.readString(caso.resolve("esperado.json")));
        Configuracao cfg = Configuracao.ler(caso.resolve("penna_config.json"));

        SoftAssertions sa = new SoftAssertions();
        sa.assertThat(!cfg.erroLeitura().isEmpty()).as("erro de leitura").isEqualTo(esperado.get("erro_leitura").asBoolean());
        List<String> identidade = new ArrayList<>(cfg.problemas());
        identidade.remove(cfg.erroLeitura());
        sa.assertThat(identidade).as("problemas").isEqualTo(textos(esperado.get("problemas_identidade")));
        sa.assertThat((Object) JSON.valueToTree(cfg.cabecalho())).as("header").isEqualTo(esperado.get("header"));
        sa.assertThat((Object) JSON.valueToTree(cfg.padroes())).as("defaults").isEqualTo(esperado.get("defaults"));
        // a ordem das chaves também é a do Python (o dicionário mantém a ordem de inserção)
        sa.assertThat(List.copyOf(cfg.cabecalho().keySet())).as("ordem do header")
                .isEqualTo(nomes(esperado.get("header")));
        for (Map.Entry<String, JsonNode> e : esperado.get("versoes").properties()) {
            String competencia = e.getKey();
            String versao = e.getValue().asString();
            if (versao.startsWith("ERRO:")) {
                sa.assertThatThrownBy(() -> cfg.versao(competencia)).as("versao(%s)", competencia)
                        .isInstanceOf(IllegalStateException.class);
            } else {
                sa.assertThat(cfg.versao(competencia)).as("versao(%s)", competencia).isEqualTo(versao);
            }
        }
        sa.assertAll();
    }

    @Test
    void normalizarVersaoIgualAoPython() throws IOException {
        JsonNode pares = JSON.readTree(Files.readString(pasta.resolve("normalizar_versao.json")));
        assertThat(pares.size()).isGreaterThan(5);
        for (JsonNode par : pares) {
            assertThat(Configuracao.normalizarVersao(par.get(0).asString())).as(par.get(0).asString())
                    .isEqualTo(par.get(1).asString());
        }
    }

    @Test
    void osQuinzeCasosEstaoLa() {
        assertThat(casos()).hasSize(15);
        assertThatThrownBy(() -> Configuracao.ler(pasta.resolve("01_ausente").resolve("penna_config.json")).verificar())
                .hasMessageContaining("não encontrado");
    }

    private List<Path> casos() {
        try (Stream<Path> itens = Files.list(pasta)) {
            return itens.filter(Files::isDirectory).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<String> textos(JsonNode lista) {
        List<String> r = new ArrayList<>();
        lista.forEach(n -> r.add(n.asString()));
        return r;
    }

    private static List<String> nomes(JsonNode objeto) {
        List<String> r = new ArrayList<>();
        objeto.properties().forEach(e -> r.add(e.getKey()));
        return r;
    }
}
