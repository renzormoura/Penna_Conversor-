package br.com.penna.web.servicos;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.penna.web.dados.PostgresDeTeste;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.databind.JsonNode;

/** A normalização dá o que o Python dá, caso a caso ({@code paridade/esperado/vetores/ficha/normalizacao.json}). */
class NormalizacaoParidadeTest {

    private static Object entrada(JsonNode e) {
        if (e.isNull()) {
            return null;
        }
        if (e.isObject()) {
            return e.has("data") ? LocalDate.parse(e.get("data").asString())
                    : LocalDateTime.parse(e.get("datahora").asString());
        }
        return e.asString();
    }

    private static Function<Object, Object> funcao(String nome) {
        return switch (nome) {
            case "so_digitos" -> Normalizacao::soDigitos;
            case "sem_acento" -> v -> Normalizacao.semAcento((String) v);
            case "normalizar_nome" -> Normalizacao::normalizarNome;
            case "palavras_do_nome" -> Normalizacao::palavrasDoNome;
            case "normalizar_cpf" -> Normalizacao::normalizarCpf;
            case "cpf_valido" -> Normalizacao::cpfValido;
            case "normalizar_cns" -> Normalizacao::normalizarCns;
            case "cns_valido" -> Normalizacao::cnsValido;
            case "normalizar_cep" -> Normalizacao::normalizarCep;
            case "cep_valido" -> Normalizacao::cepValido;
            case "normalizar_data" -> Normalizacao::normalizarData;
            case "data_br" -> v -> Normalizacao.dataBr((String) v);
            default -> throw new IllegalArgumentException(nome);
        };
    }

    private static Object esperado(JsonNode s) {
        if (s.isBoolean()) {
            return s.asBoolean();
        }
        if (s.isArray()) {
            List<String> l = new ArrayList<>();
            s.forEach(x -> l.add(x.asString()));
            return l;
        }
        return s.asString();
    }

    @TestFactory
    List<DynamicTest> casos() {
        List<DynamicTest> testes = new ArrayList<>();
        int i = 0;
        for (JsonNode c : PostgresDeTeste.vetor("ficha/normalizacao.json")) {
            String f = c.get("funcao").asString();
            Object e = entrada(c.get("entrada"));
            Object esp = esperado(c.get("saida"));
            testes.add(DynamicTest.dynamicTest(f + " #" + i++ + " " + c.get("entrada"),
                    () -> assertThat(funcao(f).apply(e)).isEqualTo(esp)));
        }
        return testes;
    }
}
