package br.com.penna.nucleo.core;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;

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

    /** O limite do Python 3.10.7+ na conversão de texto para inteiro: mais de 4300 dígitos é {@code ValueError}. */
    public static final int LIMITE_DE_DIGITOS = 4300;

    private static String limitado(CharSequence digitos) {
        if (digitos.length() > LIMITE_DE_DIGITOS) {
            throw new NumberFormatException("Exceeds the limit (4300) for integer string conversion: value has "
                    + digitos.length() + " digits");
        }
        return digitos.toString();
    }

    /** {@code s.isdigit()} para os casos em que o Python não quebra depois no {@code int()}: só dígitos decimais. */
    public static boolean soDigitos(String s) {
        return Texto.soDigitos(s);
    }

    /** {@code int(s)} de um texto só de dígitos (de qualquer alfabeto), até {@link #LIMITE_DE_DIGITOS} dígitos. */
    public static BigInteger inteiro(String s) {
        StringBuilder sb = new StringBuilder();
        s.codePoints().forEach(c -> sb.append(Character.digit(c, 10)));
        return new BigInteger(limitado(sb));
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
        BigInteger n = new BigInteger(limitado(sb));
        return negativo ? n.negate() : n;
    }

    /**
     * Os caracteres que o {@code str.isdigit()} do Python 3.10 aceita sem serem dígitos decimais: sobrescritos,
     * subscritos, algarismos circulados... (faixas {@code [início, fim]}, geradas a partir do Python).
     */
    private static final int[] DIGITOS_NAO_DECIMAIS = {
        0xB2, 0xB3, 0xB9, 0xB9, 0x1369, 0x1371, 0x19DA, 0x19DA, 0x2070, 0x2070, 0x2074, 0x2079, 0x2080, 0x2089,
        0x2460, 0x2468, 0x2474, 0x247C, 0x2488, 0x2490, 0x24EA, 0x24EA, 0x24F5, 0x24FD, 0x24FF, 0x24FF,
        0x2776, 0x277E, 0x2780, 0x2788, 0x278A, 0x2792, 0x10A40, 0x10A43, 0x10E60, 0x10E68, 0x11052, 0x1105A,
        0x1F100, 0x1F10A,
    };

    /** {@code chr(c).isdigit()}: dígito decimal de qualquer alfabeto ou um dos {@link #DIGITOS_NAO_DECIMAIS}. */
    public static boolean eDigito(int c) {
        if (Character.isDigit(c)) {
            return true;
        }
        for (int i = 0; i < DIGITOS_NAO_DECIMAIS.length; i += 2) {
            if (c >= DIGITOS_NAO_DECIMAIS[i] && c <= DIGITOS_NAO_DECIMAIS[i + 1]) {
                return true;
            }
        }
        return false;
    }

    /** {@code s.isdigit()}: não vazio e todo caractere é {@linkplain #eDigito(int) dígito}. */
    public static boolean eDigito(String s) {
        return !s.isEmpty() && s.codePoints().allMatch(ComoPython::eDigito);
    }

    /** {@code s.lstrip(c)}. */
    public static String tirarEsquerda(String s, char c) {
        int i = 0;
        while (i < s.length() && s.charAt(i) == c) {
            i++;
        }
        return s.substring(i);
    }

    /** {@code s.strip(c)}. */
    public static String tirar(String s, char c) {
        String t = tirarEsquerda(s, c);
        int fim = t.length();
        while (fim > 0 && t.charAt(fim - 1) == c) {
            fim--;
        }
        return t.substring(0, fim);
    }

    /** {@code s.ljust(largura)}: completa com espaços até a largura em caracteres; nunca corta. */
    public static String ljust(String s, int largura) {
        int falta = largura - Texto.tamanho(s);
        return falta > 0 ? s + " ".repeat(falta) : s;
    }

    /** {@code s.rjust(largura)}: espaços à esquerda até a largura em caracteres; nunca corta. */
    public static String rjust(String s, int largura) {
        int falta = largura - Texto.tamanho(s);
        return falta > 0 ? " ".repeat(falta) + s : s;
    }

    /** {@code s.upper()} (completo, não só ASCII: {@code ß} vira {@code SS}). */
    public static String upper(String s) {
        return s.toUpperCase(Locale.ROOT);
    }

    /**
     * {@code repr(chr(c))} para caracteres de controle e do Latin-1: {@code '\n'}, {@code '\t'}, {@code '\r'},
     * {@code '\x01'}, {@code '\x7f'}. Imprimíveis saem entre aspas simples.
     */
    public static String repr(int c) {
        String corpo = switch (c) {
            case '\n' -> "\\n";
            case '\t' -> "\\t";
            case '\r' -> "\\r";
            case '\\' -> "\\\\";
            case '\'' -> "\\'";
            default -> c < 0x20 || c >= 0x7F && c <= 0xA0 || c == 0xAD
                    ? String.format("\\x%02x", c) : new String(Character.toChars(c));
        };
        return "'" + corpo + "'";
    }

    /** Só os dígitos ({@code re.sub(r"\D", "", s)}), sem passar pela limpeza de {@link Texto#digitos}. */
    public static String digitos(String s) {
        StringBuilder sb = new StringBuilder();
        s.codePoints().filter(Character::isDigit).forEach(sb::appendCodePoint);
        return sb.toString();
    }

    /** O {@code str()} do Python: {@code None}, {@code True}, o {@code repr} do float e, em listas e dicionários, o
     * {@code repr} de cada item. */
    public static String str(Object valor) {
        return valor == null || valor instanceof Collection<?> || valor instanceof Map<?, ?> ? repr(valor)
                : Texto.comoPython(valor);
    }

    /** O {@code repr()} do Python para os valores que vêm de planilhas e de JSON. */
    public static String repr(Object valor) {
        return switch (valor) {
            case null -> "None";
            case CharSequence cs -> reprTexto(cs.toString());
            case Collection<?> c -> {
                StringBuilder sb = new StringBuilder("[");
                String sep = "";
                for (Object item : c) {
                    sb.append(sep).append(repr(item));
                    sep = ", ";
                }
                yield sb.append(']').toString();
            }
            case Map<?, ?> m -> {
                StringBuilder sb = new StringBuilder("{");
                String sep = "";
                for (Map.Entry<?, ?> e : m.entrySet()) {
                    sb.append(sep).append(repr(e.getKey())).append(": ").append(repr(e.getValue()));
                    sep = ", ";
                }
                yield sb.append('}').toString();
            }
            default -> Texto.comoPython(valor);
        };
    }

    /** O {@code repr} de um texto: aspas simples (duplas se só houver simples) e o não imprimível escapado. */
    private static String reprTexto(String s) {
        char aspa = s.indexOf('\'') >= 0 && s.indexOf('"') < 0 ? '"' : '\'';
        StringBuilder sb = new StringBuilder().append(aspa);
        s.codePoints().forEach(c -> {
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c == aspa) {
                        sb.append('\\').append((char) c);
                    } else if (imprimivel(c)) {
                        sb.appendCodePoint(c);
                    } else if (c <= 0xFF) {
                        sb.append(String.format("\\x%02x", c));
                    } else if (c <= 0xFFFF) {
                        sb.append(String.format("\\u%04x", c));
                    } else {
                        sb.append(String.format("\\U%08x", c));
                    }
                }
            }
        });
        return sb.append(aspa).toString();
    }

    /** {@code str.isprintable()} de um caractere: nem controle, formato, separador (fora o espaço) ou não atribuído. */
    private static boolean imprimivel(int c) {
        if (c == ' ') {
            return true;
        }
        return switch (Character.getType(c)) {
            case Character.CONTROL, Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED,
                 Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.SPACE_SEPARATOR -> false;
            default -> true;
        };
    }
}
