package br.com.penna.nucleo.core;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Competência ({@code AAAAMM}) de um formulário APAC ({@code penna/core/competence.py}). */
public final class Competencia {

    /** {@code CAMPOS_COMPETENCIA}: as colunas que trazem a competência. */
    public static final List<String> CAMPOS_COMPETENCIA = List.of("Competencia", "Competência", "AP_CMP");

    /**
     * {@code CAMPOS_DATA_COMPETENCIA}: datas do próprio formulário, por ordem de preferência, usadas quando a coluna de
     * competência falta ou está vazia (é o mês de quem preencheu a APAC).
     */
    public static final List<String> CAMPOS_DATA_COMPETENCIA = List.of(
            "Data_Autorizacao", "Data_Solicitacao", "Data_Alta_Obito", "Fim_Validade", "Inicio_Validade");

    private Competencia() {
    }

    /** {@code ('2026', '06')} vira {@code '202606'}; fora do padrão, {@code ''}. */
    private static String anoMes(String ano, String mes) {
        if (Texto.tamanho(ano) == 4 && Texto.soDigitos(ano) && (ano.startsWith("19") || ano.startsWith("20"))
                && Texto.soDigitos(mes)) {
            int m = Texto.inteiro(mes);
            if (m >= 1 && m <= 12) {
                return ano + mes;
            }
        }
        return "";
    }

    /**
     * {@code normalize_competence}: competência {@code AAAAMM} a partir do formato real da célula.
     *
     * <p>Aceita {@code AAAAMM}, {@code AAAAMMDD} (inclusive data), {@code DDMMAAAA}, {@code DD/MM/AAAA} e
     * {@code MM/AAAA}. Vazio quando ano e mês não podem ser identificados, em vez de devolver dígitos que não são a
     * competência.
     */
    public static String normalizar(Object valor) {
        if (valor instanceof LocalDate d) {
            return String.format("%04d%02d", d.getYear(), d.getMonthValue());
        }
        if (valor instanceof LocalDateTime dh) {
            return normalizar(dh.toLocalDate());
        }
        String raw = Texto.digitos(valor);
        int n = Texto.tamanho(raw);
        if (n >= 8) {
            String r = anoMes(Texto.pedaco(raw, 0, 4), Texto.pedaco(raw, 4, 6));
            return r.isEmpty() ? anoMes(Texto.pedaco(raw, 4, 8), Texto.pedaco(raw, 2, 4)) : r;
        }
        if (n == 6) {
            String r = anoMes(Texto.pedaco(raw, 0, 4), Texto.pedaco(raw, 4, 6));
            return r.isEmpty() ? anoMes(Texto.pedaco(raw, 2, 6), Texto.pedaco(raw, 0, 2)) : r;
        }
        return "";
    }

    /**
     * {@code resolve_competence}: a competência do formulário, sem nunca inventar uma.
     *
     * <ol>
     *   <li>a coluna de competência, em qualquer formato reconhecível;</li>
     *   <li>senão, o mês das datas do formulário (autorização, solicitação, alta, validade);</li>
     *   <li>vazio quando nada identifica o mês.</li>
     * </ol>
     */
    public static String doFormulario(Map<String, ?> linha) {
        String comp = normalizar(Linhas.valor(linha, CAMPOS_COMPETENCIA.toArray(String[]::new)));
        if (!comp.isEmpty()) {
            return comp;
        }
        for (String campo : CAMPOS_DATA_COMPETENCIA) {
            comp = normalizar(Linhas.valor(linha, campo));
            if (!comp.isEmpty()) {
                return comp;
            }
        }
        return "";
    }
}
