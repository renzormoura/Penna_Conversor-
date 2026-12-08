package br.com.penna.nucleo.referencia;

import br.com.penna.nucleo.core.ComoPython;
import java.util.List;
import java.util.Map;

/** Seleção de registros pela competência em que valem ({@code penna/reference/selection.py}). */
public final class Vigencia {

    private Vigencia() {
    }

    /**
     * {@code filtrar_por_competencia}: os registros cujo campo de competência é o maior ainda {@code <= competencia}.
     *
     * <p>Repete o BDSIA: cada competência regrava a tabela, e a regra da APAC é a da tabela vigente na competência dela
     * (nunca a de uma competência futura). Os valores são comparados como texto, como no Python.
     */
    public static List<Map<String, String>> porCompetencia(List<Map<String, String>> registros, String campo,
            String competencia) {
        if (registros == null || registros.isEmpty() || competencia == null || competencia.isEmpty()) {
            return List.of();
        }
        String vigente = null;
        for (Map<String, String> r : registros) {
            String valor = valor(r, campo);
            if (!valor.isEmpty() && ComoPython.comparar(valor, competencia) <= 0
                    && (vigente == null || ComoPython.comparar(valor, vigente) > 0)) {
                vigente = valor;
            }
        }
        if (vigente == null) {
            return List.of();
        }
        String escolhida = vigente;
        return registros.stream().filter(r -> valor(r, campo).equals(escolhida)).toList();
    }

    /** {@code filtrar_por_faixa}: os registros cuja faixa {@code [ini, fim]} cobre a competência (S_CID, S_DEPARA). */
    public static List<Map<String, String>> porFaixa(List<Map<String, String>> registros, String campoIni,
            String campoFim, String competencia) {
        if (registros == null || registros.isEmpty() || competencia == null || competencia.isEmpty()) {
            return List.of();
        }
        return registros.stream().filter(r -> {
            String ini = valor(r, campoIni);
            String fim = valor(r, campoFim);
            return ComoPython.comparar(ini.isEmpty() ? "000000" : ini, competencia) <= 0
                    && ComoPython.comparar(competencia, fim.isEmpty() ? "999999" : fim) <= 0;
        }).toList();
    }

    /** {@code (r.get(campo) or "").strip()}. */
    static String valor(Map<String, String> r, String campo) {
        String v = r.get(campo);
        return v == null ? "" : ComoPython.strip(v);
    }
}
