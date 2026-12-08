package br.com.penna.nucleo.core;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

/**
 * Operações de texto com o comportamento exato do Python, para os lugares em que o Java faria diferente e a diferença
 * mudaria um resultado: fatiar ({@code s[a:b]}), quebrar em linhas ({@code splitlines}), completar com zeros
 * ({@code zfill}), comparar textos e converter dígitos.
 *
 * <p>Tudo conta caracteres de verdade (pontos de código), não unidades UTF-16.
 */
public final class ComoPython {

    private ComoPython() {
    }

    /** {@code s.strip()}. */
    public static String strip(String s) {
        return Texto.tirarEspacos(s);
    }

    /** {@code s[ini:fim]}, com índices negativos e fora do tamanho tratados como no Python. */
    public static String fatia(String s, int ini, int fim) {
        int n = Texto.tamanho(s);
        int a = ajustar(ini, n);
        int b = ajustar(fim, n);
        if (a >= b) {
            return "";
        }
        int ia = s.offsetByCodePoints(0, a);
        return s.substring(ia, s.offsetByCodePoints(ia, b - a));
    }

    /** {@code s[ini:]}. */
    public static String fatia(String s, int ini) {
        return fatia(s, ini, Integer.MAX_VALUE);
    }

    private static int ajustar(int i, int n) {
        if (i < 0) {
            return Math.max(0, n + i);
        }
        return Math.min(i, n);
    }

    /**
     * {@code s.splitlines()}: quebra em {@code \n}, {@code \r}, {@code \r\n} e também nas quebras que o Java não
     * considera ({@code \v}, {@code \f}, {@code \x1c} a {@code \x1e}, {@code \x85}, U+2028, U+2029). Sem linha vazia no
     * fim.
     */
    public static List<String> linhas(String s) {
        List<String> linhas = new ArrayList<>();
        int ini = 0;
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (quebra(c)) {
                linhas.add(s.substring(ini, i));
                i += c == '\r' && i + 1 < s.length() && s.charAt(i + 1) == '\n' ? 2 : 1;
                ini = i;
            } else {
                i++;
            }
        }
        if (ini < s.length()) {
            linhas.add(s.substring(ini));
        }
        return linhas;
    }

    private static boolean quebra(char c) {
        return c == '\n' || c == '\r' || c == 0x0B || c == 0x0C || c >= 0x1C && c <= 0x1E || c == 0x85
                || c == 0x2028 || c == 0x2029;
    }

    /** {@code s.zfill(largura)}: zeros à esquerda, depois do sinal {@code +} ou {@code -} se houver. */
    public static String zfill(String s, int largura) {
        int falta = largura - Texto.tamanho(s);
        if (falta <= 0) {
            return s;
        }
        if (!s.isEmpty() && (s.charAt(0) == '+' || s.charAt(0) == '-')) {
            return s.charAt(0) + "0".repeat(falta) + s.substring(1);
        }
        return "0".repeat(falta) + s;
    }

    /** Compara textos como o Python ({@code a < b}): ponto de código a ponto de código. */
    public static int comparar(String a, String b) {
        int i = 0;
        int j = 0;
        while (i < a.length() && j < b.length()) {
            int ca = a.codePointAt(i);
            int cb = b.codePointAt(j);
            if (ca != cb) {
                return Integer.compare(ca, cb);
            }
            i += Character.charCount(ca);
            j += Character.charCount(cb);
        }
        return Boolean.compare(i < a.length(), j < b.length());
    }

    /** {@code s.isdigit()} para os casos em que o Python não quebra depois no {@code int()}: só dígitos decimais. */
    public static boolean soDigitos(String s) {
        return Texto.soDigitos(s);
    }

    /** {@code int(s)} de um texto só de dígitos (de qualquer alfabeto), sem limite de tamanho. */
    public static BigInteger inteiro(String s) {
        StringBuilder sb = new StringBuilder();
        s.codePoints().forEach(c -> sb.append(Character.digit(c, 10)));
        return new BigInteger(sb.toString());
    }

    /**
     * {@code int(s)} de um texto qualquer: espaços nas pontas, sinal, dígitos de qualquer alfabeto e {@code _} entre
     * dígitos são aceitos, como no Python.
     *
     * @throws NumberFormatException onde o Python levantaria {@code ValueError}
     */
    public static BigInteger paraInt(String s) {
        String t = strip(s);
        int i = 0;
        boolean negativo = false;
        if (!t.isEmpty() && (t.charAt(0) == '+' || t.charAt(0) == '-')) {
            negativo = t.charAt(0) == '-';
            i = 1;
        }
        StringBuilder sb = new StringBuilder();
        boolean anteriorDigito = false;
        while (i < t.length()) {
            int c = t.codePointAt(i);
            if (Character.isDigit(c)) {
                sb.append(Character.digit(c, 10));
                anteriorDigito = true;
            } else if (c == '_' && anteriorDigito && i + 1 < t.length() && Character.isDigit(t.codePointAt(i + 1))) {
                anteriorDigito = false;
            } else {
                throw new NumberFormatException("invalid literal for int() with base 10: '" + s + "'");
            }
            i += Character.charCount(c);
        }
        if (sb.isEmpty()) {
            throw new NumberFormatException("invalid literal for int() with base 10: '" + s + "'");
        }
        BigInteger n = new BigInteger(sb.toString());
        return negativo ? n.negate() : n;
    }

    /** Só os dígitos ({@code re.sub(r"\D", "", s)}), sem passar pela limpeza de {@link Texto#digitos}. */
    public static String digitos(String s) {
        StringBuilder sb = new StringBuilder();
        s.codePoints().filter(Character::isDigit).forEach(sb::appendCodePoint);
        return sb.toString();
    }
}
