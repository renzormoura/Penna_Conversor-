package br.com.penna.web.atendimento.servicos;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * As listas fixas do SUS que o BPA consulta (nacionalidade, etnia, tipo de via, caráter, raça, município, CEP), tiradas do
 * BDSIA 07/2026 do DATASUS e do IBGE. Vêm dentro do programa; o que muda todo mês fica na {@link TabelaSigtap}.
 */
public final class DominiosSus {

    private static final Map<String, Map<String, String>> LISTAS = new HashMap<>();
    /** CEP onde uma faixa começa → município (6 dígitos). */
    private static final TreeMap<String, String> CEP = new TreeMap<>();
    /** Município de 6 dígitos → o de 7. */
    private static final Map<String, String> IBGE = new HashMap<>();

    static {
        cada("dominios.tsv", c -> LISTAS.computeIfAbsent(c[0], x -> new TreeMap<>()).put(c[1], c[2]));
        cada("municipios.tsv", c -> {
            LISTAS.computeIfAbsent("municipio", x -> new TreeMap<>()).put(c[0], c[1]);
            IBGE.put(c[0].substring(0, 6), c[0]);
        });
        cada("cep.tsv", c -> CEP.put(c[0], c[1]));
    }

    private DominiosSus() {
    }

    private static void cada(String arquivo, java.util.function.Consumer<String[]> linha) {
        try (var r = new BufferedReader(new InputStreamReader(
                DominiosSus.class.getResourceAsStream("/tabelas-sus/" + arquivo), StandardCharsets.UTF_8))) {
            r.lines().map(l -> l.split("\t")).forEach(linha);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Código → nome; vazio se a lista não existe. */
    public static Map<String, String> lista(String nome) {
        return LISTAS.getOrDefault(nome, Map.of());
    }

    public static String nome(String lista, String codigo) {
        return lista(lista).getOrDefault(codigo, "");
    }

    /** O município (7 dígitos) de um CEP; vazio se não se sabe. */
    public static String municipioDoCep(String cep) {
        Map.Entry<String, String> e = cep.matches("\\d{8}") ? CEP.floorEntry(cep) : null;
        return e == null ? "" : IBGE.getOrDefault(e.getValue(), "");
    }
}
