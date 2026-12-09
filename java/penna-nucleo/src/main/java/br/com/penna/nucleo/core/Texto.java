package br.com.penna.nucleo.core;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Set;

/**
 * Primitivas de texto: conversão, dígitos, caixa e alinhamento de campos fixos ({@code penna/core/text.py}).
 *
 * <p>Funções puras e totais: nunca lançam exceção (valor inválido vira {@code ""} ou o padrão pedido).
 *
 * <p>Tudo aqui conta <b>pontos de código</b> (caracteres de verdade), como o Python, e não unidades UTF-16 do Java. Os
 * "espaços" das pontas e os "dígitos" seguem as regras do Python ({@code str.strip()} e {@code \d}), que não são as do
 * Java: o Python tira o espaço sem quebra (U+00A0) e aceita dígitos de outros alfabetos (como {@code ３} ou {@code ٣}).
 */
public final class Texto {

    /** Como o pandas escreve célula vazia quando vira texto. */
    private static final Set<String> NULOS_TEXTUAIS = Set.of("nan", "None", "NaT");

    private static final DateTimeFormatter DATA_HORA = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss");

    private Texto() {
    }

    /** {@code text}: qualquer valor vira texto limpo (sem nulo, NaN ou espaço nas pontas). */
    public static String texto(Object valor) {
        if (valor == null) {
            return "";
        }
        if (valor instanceof Double d && d.isNaN() || valor instanceof Float f && f.isNaN()) {
            return "";
        }
        String s = tirarEspacos(comoPython(valor));
        return NULOS_TEXTUAIS.contains(s) ? "" : s;
    }

    /** {@code digits}: só os dígitos (de qualquer alfabeto, como o {@code \d} do Python). */
    public static String digitos(Object valor) {
        StringBuilder sb = new StringBuilder();
        texto(valor).codePoints().filter(Character::isDigit).forEach(sb::appendCodePoint);
        return sb.toString();
    }

    /**
     * {@code text_upper}: maiúsculas só nas letras ASCII; acentos ficam como estão.
     *
     * <p>É o comportamento do programa antigo, conferido num arquivo real: {@code JOãO} continua com o {@code ã} minúsculo.
     */
    public static String maiusculas(Object valor) {
        StringBuilder sb = new StringBuilder();
        texto(valor).codePoints().map(c -> c >= 'a' && c <= 'z' ? c - ('a' - 'A') : c).forEach(sb::appendCodePoint);
        return sb.toString();
    }

    /** {@code pad_right}: alinha à esquerda; corta ou completa com espaço até {@code largura} caracteres. */
    public static String alinharEsquerda(Object valor, int largura) {
        return alinharEsquerda(valor, largura, ' ');
    }

    /** {@code pad_right} com o caractere de preenchimento escolhido. */
    public static String alinharEsquerda(Object valor, int largura, char preenchimento) {
        String s = cortar(texto(valor), largura);
        return s + String.valueOf(preenchimento).repeat(largura - tamanho(s));
    }

    /** {@code pad_left}: alinha à direita; corta ou completa com zeros à esquerda até {@code largura} caracteres. */
    public static String alinharDireita(Object valor, int largura) {
        return alinharDireita(valor, largura, '0');
    }

    /** {@code pad_left} com o caractere de preenchimento escolhido. */
    public static String alinharDireita(Object valor, int largura, char preenchimento) {
        String s = cortar(texto(valor), largura);
        return String.valueOf(preenchimento).repeat(largura - tamanho(s)) + s;
    }

    /** Quantidade de caracteres de verdade (o {@code len} do Python). */
    public static int tamanho(String s) {
        return s.codePointCount(0, s.length());
    }

    /** Os primeiros {@code n} caracteres (o {@code s[:n]} do Python). */
    public static String cortar(String s, int n) {
        if (tamanho(s) <= n) {
            return s;
        }
        return s.substring(0, s.offsetByCodePoints(0, n));
    }

    /** Pedaço entre os caracteres {@code de} e {@code ate} (o {@code s[de:ate]} do Python, com índices válidos). */
    static String pedaco(String s, int de, int ate) {
        int ini = s.offsetByCodePoints(0, de);
        return s.substring(ini, s.offsetByCodePoints(ini, ate - de));
    }

    /** Todos os caracteres são dígitos (o {@code isdigit} do Python, para textos que já passaram por {@link #digitos}). */
    static boolean soDigitos(String s) {
        return !s.isEmpty() && s.codePoints().allMatch(Character::isDigit);
    }

    /** Valor de um texto só de dígitos (de qualquer alfabeto), como o {@code int()} do Python. */
    static int inteiro(String s) {
        int n = 0;
        for (int c : s.codePoints().toArray()) {
            n = n * 10 + Character.digit(c, 10);
        }
        return n;
    }

    /** Completa com zeros à esquerda até {@code largura} (o {@code zfill} do Python, para textos só de dígitos). */
    static String zeros(String s, int largura) {
        int falta = largura - tamanho(s);
        return falta > 0 ? "0".repeat(falta) + s : s;
    }

    // ------------------------------------------------------------------ regras do Python

    /** O {@code str.strip()} do Python: tira das pontas tudo o que o Python chama de espaço. */
    public static String tirarEspacos(String s) {
        int ini = 0;
        int fim = s.length();
        while (ini < fim && espacoPython(s.codePointAt(ini))) {
            ini += Character.charCount(s.codePointAt(ini));
        }
        while (fim > ini && espacoPython(s.codePointBefore(fim))) {
            fim -= Character.charCount(s.codePointBefore(fim));
        }
        return s.substring(ini, fim);
    }

    /** O {@code str.isspace()} do Python, caractere a caractere. */
    public static boolean espacoPython(int c) {
        return c >= 0x09 && c <= 0x0D
                || c >= 0x1C && c <= 0x20
                || c == 0x85 || c == 0xA0 || c == 0x1680
                || c >= 0x2000 && c <= 0x200A
                || c == 0x2028 || c == 0x2029 || c == 0x202F || c == 0x205F || c == 0x3000;
    }

    /** O {@code str()} do Python para os tipos que chegam aqui. */
    public static String comoPython(Object valor) {
        return switch (valor) {
            case CharSequence cs -> cs.toString();
            case Boolean b -> b ? "True" : "False";
            case Double d -> reprFloat(d);
            case Float f -> reprFloat(Double.parseDouble(Float.toString(f)));
            case BigDecimal bd -> bd.toPlainString();
            case Integer i -> i.toString();
            case Long l -> l.toString();
            case Short s -> s.toString();
            case Byte b -> b.toString();
            case BigInteger bi -> bi.toString();
            case LocalDateTime dh -> dh.getNano() == 0 ? DATA_HORA.format(dh)
                    : DATA_HORA.format(dh) + String.format(".%06d", dh.getNano() / 1000);
            case LocalDate d -> d.toString();
            default -> valor.toString();
        };
    }

    /** O {@code repr(float)} do Python: {@code 12345.0}, {@code 1e+16}, {@code 1e-05}, {@code inf}. */
    static String reprFloat(double d) {
        if (Double.isNaN(d)) {
            return "nan";
        }
        if (Double.isInfinite(d)) {
            return d > 0 ? "inf" : "-inf";
        }
        if (d == 0) {
            return 1 / d < 0 ? "-0.0" : "0.0";
        }
        // Double.toString já dá os dígitos mais curtos (Java 19+); só o formato é diferente do Python
        BigDecimal bd = new BigDecimal(Double.toString(Math.abs(d))).stripTrailingZeros();
        String dig = bd.unscaledValue().toString();
        int exp = dig.length() - 1 - bd.scale();
        String sinal = d < 0 ? "-" : "";
        if (exp >= -4 && exp < 16) {
            String fixo = bd.toPlainString();
            return sinal + (fixo.contains(".") ? fixo : fixo + ".0");
        }
        String mantissa = dig.length() == 1 ? dig : dig.charAt(0) + "." + dig.substring(1);
        return sinal + mantissa + "e" + (exp < 0 ? "-" : "+") + String.format("%02d", Math.abs(exp));
    }
}
