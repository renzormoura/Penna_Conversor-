package br.com.penna.web.atendimento;

import static com.tngtech.archunit.lang.SimpleConditionEvent.violated;
import static com.tngtech.archunit.lang.SimpleConditionEvent.satisfied;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import br.com.penna.web.atendimento.dados.Escopo;
import br.com.penna.web.atendimento.dados.SemEscopo;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** A regra que impede o vazamento entre setores: o escopo é obrigatório em todo repositório do Atendimento. */
class ArquiteturaAtendimentoTest {

    private static final String RAIZ = "br.com.penna.web.atendimento";

    private static com.tngtech.archunit.core.domain.JavaClasses classes;

    @BeforeAll
    static void importar() {
        classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(RAIZ);
    }

    @Test
    void todoMetodoPublicoDeRepositorioRecebeOEscopoPrimeiro() {
        ArchCondition<JavaMethod> condicao = new ArchCondition<>("receber Escopo como primeiro parâmetro") {
            @Override
            public void check(JavaMethod metodo, ConditionEvents eventos) {
                List<JavaClass> parametros = metodo.getRawParameterTypes();
                if (!parametros.isEmpty() && parametros.get(0).isEquivalentTo(Escopo.class)) {
                    eventos.add(satisfied(metodo, metodo.getFullName()));
                } else {
                    eventos.add(violated(metodo, metodo.getFullName() + " não recebe Escopo como primeiro parâmetro"));
                }
            }
        };
        methods().that().arePublic().and().areDeclaredInClassesThat().resideInAPackage(RAIZ + ".dados")
                .and().areDeclaredInClassesThat().haveSimpleNameEndingWith("Repo")
                .and().areDeclaredInClassesThat().areNotAnnotatedWith(SemEscopo.class)
                .should(condicao).check(classes);
    }

    @Test
    void osDadosNaoConhecemATela() {
        noClasses().that().resideInAPackage(RAIZ + ".dados..").should().dependOnClassesThat()
                .resideInAnyPackage(RAIZ + ".web..", RAIZ + ".servicos..").allowEmptyShould(true).check(classes);
    }
}
