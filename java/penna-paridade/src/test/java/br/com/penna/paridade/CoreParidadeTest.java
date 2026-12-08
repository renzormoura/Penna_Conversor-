package br.com.penna.paridade;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.penna.nucleo.core.Competencia;
import br.com.penna.nucleo.core.Datas;
import br.com.penna.nucleo.core.Identificadores;
import br.com.penna.nucleo.core.Texto;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;

/**
 * F2.1: as funções do pacote core dão, para cada entrada de {@code vetores/core.tsv}, exatamente o que o Python deu.
 *
 * <p>Também confere {@code vetores/cpf_cns.tsv}, a lista maior de CPF e CNS.
 */
class CoreParidadeTest {

    private static final Map<String, Function<String, String>> FUNCOES = Map.ofEntries(
            Map.entry("text", Texto::texto),
            Map.entry("digits", Texto::digitos),
            Map.entry("text_upper", Texto::maiusculas),
            Map.entry("pad_right_10", v -> Texto.alinharEsquerda(v, 10)),
            Map.entry("pad_left_10", v -> Texto.alinharDireita(v, 10)),
            Map.entry("pad_right_5_x", v -> Texto.alinharEsquerda(v, 5, 'x')),
            Map.entry("normalize_date", Datas::normalizarData),
            Map.entry("date_to_txt", Datas::dataParaTxt),
            Map.entry("birth_date_to_txt", Datas::nascimentoParaTxt),
            Map.entry("is_real_date", v -> sn(Datas.dataReal(v))),
            Map.entry("normalize_competence", Competencia::normalizar),
            Map.entry("normalize_cpf", Identificadores::normalizarCpf),
            Map.entry("format_cpf", Identificadores::formatarCpf),
            Map.entry("normalize_cns", Identificadores::normalizarCns),
            Map.entry("normalize_code_10", v -> Identificadores.normalizarCodigo(v, 10)),
            Map.entry("cpf_valido", v -> sn(Identificadores.cpfValido(v))),
            Map.entry("cns_valido", v -> sn(Identificadores.cnsValido(v))));

    private final Esperado esperado = Esperado.localizar();

    @Test
    void cadaFuncaoDoCoreDaOMesmoQueOPython() {
        List<String[]> linhas = tabela("core.tsv");
        String[] cabecalho = linhas.getFirst();
        assertThat(FUNCOES.keySet()).containsExactlyInAnyOrder(List.of(cabecalho).subList(1, cabecalho.length)
                .toArray(String[]::new));
        assertThat(linhas).hasSizeGreaterThan(50);

        SoftAssertions sa = new SoftAssertions();
        for (String[] linha : linhas.subList(1, linhas.size())) {
            String entrada = linha[0];
            for (int i = 1; i < cabecalho.length; i++) {
                sa.assertThat(FUNCOES.get(cabecalho[i]).apply(entrada))
                        .as("%s(%s)", cabecalho[i], visivel(entrada))
                        .isEqualTo(linha[i]);
            }
        }
        sa.assertAll();
    }

    @Test
    void cpfECnsDaListaGrandeIgualAoPython() {
        List<String[]> linhas = tabela("cpf_cns.tsv");
        SoftAssertions sa = new SoftAssertions();
        for (String[] linha : linhas.subList(1, linhas.size())) {
            sa.assertThat(sn(Identificadores.cpfValido(linha[0]))).as("cpf %s", linha[0]).isEqualTo(linha[1]);
            sa.assertThat(sn(Identificadores.cnsValido(linha[0]))).as("cns %s", linha[0]).isEqualTo(linha[2]);
        }
        sa.assertAll();
        assertThat(linhas).hasSizeGreaterThan(100);
    }

    /** Lê um TSV de {@code vetores/}, desfazendo o escape de {@code gerar_esperado._esc}. */
    private List<String[]> tabela(String arquivo) {
        String conteudo = new String(esperado.bytes("vetores", arquivo), StandardCharsets.UTF_8);
        List<String[]> linhas = new ArrayList<>();
        for (String linha : conteudo.split("\r?\n")) {
            String[] celulas = linha.split("\t", -1);
            for (int i = 0; i < celulas.length; i++) {
                celulas[i] = desescapar(celulas[i]);
            }
            linhas.add(celulas);
        }
        return linhas;
    }

    private static String desescapar(String s) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char p = s.charAt(++i);
                sb.append(switch (p) {
                    case 't' -> '\t';
                    case 'n' -> '\n';
                    case 'r' -> '\r';
                    default -> p;
                });
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String visivel(String s) {
        return "'" + s.replace("\t", "\\t").replace("\n", "\\n") + "'";
    }

    private static String sn(boolean b) {
        return b ? "S" : "N";
    }
}
