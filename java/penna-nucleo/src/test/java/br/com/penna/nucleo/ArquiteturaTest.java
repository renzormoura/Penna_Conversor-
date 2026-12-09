package br.com.penna.nucleo;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * A arquitetura do núcleo, executável: a mesma regra de {@code tests/test_arquitetura.py} do Python.
 *
 * <p>Cada pacote só pode usar os pacotes do núcleo listados em {@link #PERMITIDO} (além dele mesmo). A direção é
 * sempre das camadas altas para as baixas. Um import fora da lista faz o build falhar.
 */
class ArquiteturaTest {

    private static final String NUCLEO = "br.com.penna.nucleo";

    /** Pacote -> pacotes do núcleo que ele pode usar. Mesmo mapa do Python, com os nomes em português. */
    static final Map<String, Set<String>> PERMITIDO = new LinkedHashMap<>();

    static {
        PERMITIDO.put("caminhos", Set.of());                                          // penna.paths
        PERMITIDO.put("core", Set.of());
        PERMITIDO.put("config", Set.of("caminhos", "core"));
        PERMITIDO.put("referencia", Set.of("caminhos", "core"));  // penna.reference (+ core: as regras do Python)
        PERMITIDO.put("layout", Set.of("config", "core", "xlsx"));
        PERMITIDO.put("validacao", Set.of("config", "core", "layout", "referencia", "remessa"));
        PERMITIDO.put("remessa", Set.of("config", "core", "layout", "referencia", "caminhos"));
        PERMITIDO.put("fichas", Set.of("config", "core", "caminhos", "referencia"));  // penna.cards
        PERMITIDO.put("resumo", Set.of("core"));
        PERMITIDO.put("numeracao", Set.of("caminhos", "core"));  // penna.numeracao (+ core: as regras do Python)
        PERMITIDO.put("xlsx", Set.of("core"));                      // o Excel lido como o openpyxl lê
        PERMITIDO.put("prontuarios", Set.of("fichas", "core", "xlsx"));  // penna.prontuarios (+ core: as regras do Python)
        PERMITIDO.put("servicos", Set.of("config", "core", "fichas", "layout", "numeracao", "caminhos", "referencia", "remessa",
                "resumo", "validacao"));                                              // penna.services
    }

    private static JavaClasses nucleo;

    @BeforeAll
    static void importar() {
        nucleo = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(NUCLEO);
    }

    @TestFactory
    List<DynamicTest> cadaPacoteSoUsaOsDeBaixo() {
        return PERMITIDO.entrySet().stream()
                .map(e -> DynamicTest.dynamicTest(e.getKey(), () -> {
                    String[] liberados = pacotes(e.getKey(), e.getValue());
                    classes().that().resideInAPackage(NUCLEO + "." + e.getKey() + "..")
                            .should().onlyDependOnClassesThat(
                                    resideOutsideOfPackage(NUCLEO + "..").or(resideInAnyPackage(liberados)))
                            .allowEmptyShould(true)
                            .check(nucleo);
                }))
                .toList();
    }

    @Test
    void todoPacoteDoNucleoEstaNoMapa() {
        // pacote novo precisa entrar no PERMITIDO (com as dependências decididas), como no Python
        classes().that().resideInAPackage(NUCLEO + ".*..")
                .should().resideInAnyPackage(PERMITIDO.keySet().stream()
                        .map(p -> NUCLEO + "." + p + "..").toArray(String[]::new))
                .allowEmptyShould(true)
                .check(nucleo);
    }

    @Test
    void nucleoNaoUsaSpringBancoRedeNemTela() {
        noClasses().should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..", "jakarta..", "javax.servlet..", "java.sql..", "javax.sql..",
                        "java.awt..", "javax.swing..", "javafx..", "java.net.http..",
                        "org.apache.commons.net..")  // FTP do SIGTAP: fica no penna-web
                .allowEmptyShould(true)
                .check(nucleo);
    }

    private static String[] pacotes(String pacote, Set<String> outros) {
        return java.util.stream.Stream.concat(Arrays.stream(new String[] {pacote}), outros.stream())
                .map(p -> NUCLEO + "." + p + "..")
                .toArray(String[]::new);
    }
}
