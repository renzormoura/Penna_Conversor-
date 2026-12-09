package br.com.penna.nucleo.prontuarios;

import br.com.penna.nucleo.core.ComoPython;
import java.util.Locale;
import java.util.regex.Pattern;

/** Os números das células como o Python os lê ({@code _cast_number}, {@code int()} e {@code float()}). */
final class Numeros {

    private static final Pattern DECIMAL = Pattern.compile("[+-]?(\\d+(\\.\\d*)?|\\.\\d+)([eE][+-]?\\d+)?");

    private Numeros() {
    }

    /**
     * {@code _cast_number}: com ponto ou {@code e}, {@code float}; senão, {@code int}.
     *
     * @throws NumberFormatException o que o Python recusa ({@code ValueError})
     */
    static Object doTexto(String valor) {
        if (valor.contains(".") || valor.contains("E") || valor.contains("e")) {
            return flutuante(valor);
        }
        return ComoPython.paraInt(valor);
    }

    /**
     * {@code float(s)}: espaços nas pontas, dígitos de qualquer alfabeto, {@code _} entre dígitos, {@code inf} e
     * {@code nan}.
     *
     * @throws NumberFormatException o que o Python recusa ({@code ValueError})
     */
    static double flutuante(String s) {
        String t = ComoPython.strip(s);
        String palavra = t.toLowerCase(Locale.ROOT);
        String semSinal = palavra.startsWith("+") || palavra.startsWith("-") ? palavra.substring(1) : palavra;
        boolean negativo = palavra.startsWith("-");
        if (semSinal.equals("inf") || semSinal.equals("infinity")) {
            return negativo ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
        }
        if (semSinal.equals("nan")) {
            return Double.NaN;
        }
        StringBuilder ascii = new StringBuilder();
        int anterior = -1;
        for (int i = 0; i < t.length(); ) {
            int c = t.codePointAt(i);
            int n = Character.charCount(c);
            if (Character.isDigit(c)) {
                ascii.append((char) ('0' + Character.digit(c, 10)));
            } else if (c == '_') {
                boolean depois = i + n < t.length() && Character.isDigit(t.codePointAt(i + n));
                if (anterior < 0 || !Character.isDigit(anterior) || !depois) {
                    throw invalido(s);
                }
            } else if (c < 128) {
                ascii.append((char) c);
            } else {
                throw invalido(s);
            }
            anterior = c;
            i += n;
        }
        if (!DECIMAL.matcher(ascii).matches()) {
            throw invalido(s);
        }
        return Double.parseDouble(ascii.toString());
    }

    private static NumberFormatException invalido(String s) {
        return new NumberFormatException("could not convert string to float: '" + s + "'");
    }
}
