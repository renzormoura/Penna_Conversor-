package br.com.penna.nucleo.remessa;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.referencia.Tabelas;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * O que os relatórios da remessa consultam das tabelas SIA ({@code descricoes_procedimentos} e
 * {@code regras_do_procedimento} de {@code establishment.py}), lido uma vez.
 *
 * @param descricoes {@code {código de 9 dígitos: descrição}} da S_PA (a primeira ocorrência vence)
 * @param regras {@code {código de 9 dígitos: regras condicionadas ordenadas}} da S_PAREGR
 */
public record Referencias(Map<String, String> descricoes, Map<String, List<String>> regras) {

    /** Nenhuma tabela: sem descrições e sem regras. */
    public static final Referencias NENHUMA = new Referencias(Map.of(), Map.of());

    public Referencias {
        descricoes = Collections.unmodifiableMap(new LinkedHashMap<>(descricoes));
        regras = Collections.unmodifiableMap(new LinkedHashMap<>(regras));
    }

    /** Lê a S_PA e a S_PAREGR. */
    public static Referencias ler(Tabelas tabelas) {
        return de(tabelas.carregar("S_PA").orElse(List.of()), tabelas.carregar("S_PAREGR").orElse(List.of()));
    }

    /** Monta a partir dos registros da S_PA e da S_PAREGR. */
    public static Referencias de(List<Map<String, String>> sPa, List<Map<String, String>> sParegr) {
        Map<String, String> descricoes = new LinkedHashMap<>();
        for (Map<String, String> r : sPa) {
            String id = limpo(r, "PA_ID");
            if (!id.isEmpty()) {
                descricoes.putIfAbsent(id, limpo(r, "PA_DC"));
            }
        }
        Map<String, TreeSet<String>> porProcedimento = new LinkedHashMap<>();
        for (Map<String, String> r : sParegr) {
            String regra = limpo(r, "REG_REGRA");
            if (!regra.isEmpty()) {
                porProcedimento.computeIfAbsent(limpo(r, "REG_PA"), k -> new TreeSet<>(ComoPython::comparar)).add(regra);
            }
        }
        Map<String, List<String>> regras = new LinkedHashMap<>();
        porProcedimento.forEach((k, v) -> regras.put(k, List.copyOf(new ArrayList<>(v))));
        return new Referencias(descricoes, regras);
    }

    /** {@code regras_do_procedimento}: as regras condicionadas do procedimento, ordenadas. */
    public List<String> regrasDo(String procedimento9) {
        return regras.getOrDefault(procedimento9, List.of());
    }

    /** {@code (r.get(campo) or "").strip()}. */
    private static String limpo(Map<String, String> r, String campo) {
        String v = r.get(campo);
        return v == null ? "" : ComoPython.strip(v);
    }
}
