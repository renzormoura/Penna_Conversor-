package br.com.penna.nucleo.prontuarios;

import br.com.penna.nucleo.core.ComoPython;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Referências de célula e intervalo do openpyxl ({@code range_boundaries}, {@code coordinate_to_tuple}). */
final class Intervalos {

    private static final Pattern INTERVALO = Pattern.compile(
            "^[$]?([A-Za-z]{1,3})?[$]?(\\d+)?(:[$]?([A-Za-z]{1,3})?[$]?(\\d+)?)?\\n?$", Pattern.UNICODE_CHARACTER_CLASS);  // o $ do Python aceita um \n no fim

    private Intervalos() {
    }

    /**
     * {@code range_boundaries}: (mín. coluna, mín. linha, máx. coluna, máx. linha), com {@code null} onde o intervalo
     * não diz (colunas inteiras, linhas inteiras).
     *
     * @throws IllegalArgumentException referência inválida (o {@code ValueError} do Python)
     */
    static Integer[] limites(String ref) {
        String msg = ref + " is not a valid coordinate or range";
        Matcher m = ref == null ? null : INTERVALO.matcher(ref);
        if (m == null || !m.matches()) {
            throw new IllegalArgumentException(msg);
        }
        String minCol = m.group(1);
        String minRow = m.group(2);
        String sep = m.group(3);
        String maxCol = m.group(4);
        String maxRow = m.group(5);
        if (sep != null) {
            boolean todos = minCol != null && minRow != null && maxCol != null && maxRow != null;
            boolean soColunas = minCol != null && maxCol != null && minRow == null && maxRow == null;
            boolean soLinhas = minRow != null && maxRow != null && minCol == null && maxCol == null;
            if (!(todos || soColunas || soLinhas)) {
                throw new IllegalArgumentException(msg);
            }
        }
        Integer c1 = minCol == null ? null : Integer.valueOf(coluna(minCol));
        Integer r1 = minRow == null ? null : Integer.valueOf(ComoPython.paraInt(minRow).intValueExact());
        Integer c2 = maxCol == null ? c1 : Integer.valueOf(coluna(maxCol));
        Integer r2 = maxRow == null ? r1 : Integer.valueOf(ComoPython.paraInt(maxRow).intValueExact());
        return new Integer[] {c1, r1, c2, r2};
    }

    /** {@code column_index_from_string}: A..ZZZ. */
    static int coluna(String letras) {
        String msg = "'" + letras + "' is not a valid column name. Column names are from A to ZZZ";
        if (letras.codePointCount(0, letras.length()) > 3) {
            throw new IllegalArgumentException(msg);
        }
        int idx = 0;
        int potencia = 1;
        String m = letras.toUpperCase(Locale.ROOT);
        for (int i = m.length() - 1; i >= 0; i--) {
            char c = m.charAt(i);
            if (c < 'A' || c > 'Z') {
                throw new IllegalArgumentException(msg);
            }
            idx += (c - 'A' + 1) * potencia;
            potencia *= 26;
        }
        if (!(idx > 0 && idx < 18279)) {
            throw new IllegalArgumentException(msg);
        }
        return idx;
    }

    /** {@code coordinate_to_tuple}: valida a linha e devolve a coluna. */
    static int colunaDaCoordenada(String coordenada) {
        int idx = 0;
        for (int i = 0; i < coordenada.length(); i++) {
            idx = i;
            if (coordenada.charAt(i) >= '0' && coordenada.charAt(i) <= '9') {
                break;
            }
        }
        ComoPython.paraInt(coordenada.substring(idx));
        return coluna(coordenada.substring(0, idx));
    }
}
