package br.com.penna.nucleo.core;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * O {@code json.dumps(valor, ensure_ascii=False, indent=n)} do Python, caractere a caractere, para os arquivos que o
 * Python e o Java gravam no mesmo formato ({@code remessa.json}, {@code numeracao_usada.json}).
 *
 * <p>Aceita mapas, listas, textos, números, lógicos e {@code null}. Como no Python, número de ponto flutuante sai no
 * formato do {@code repr} ({@code 1e+20}, {@code 0.1}) e {@code NaN}/infinito saem como {@code NaN}/{@code Infinity};
 * chave que não é texto vira texto ({@code 1}, {@code 1.5}, {@code true}, {@code null}).
 */
public final class JsonPython {

    private JsonPython() {
    }

    /** O texto JSON, com {@code indent} espaços por nível (0 = cada item numa linha, sem recuo). */
    public static String dumps(Object valor, int indent) {
        StringBuilder sb = new StringBuilder();
        escrever(sb, valor, indent, 0);
        return sb.toString();
    }

    private static void escrever(StringBuilder sb, Object valor, int indent, int nivel) {
        switch (valor) {
            case null -> sb.append("null");
            case CharSequence cs -> sb.append(texto(cs.toString()));
            case Map<?, ?> m -> {
                if (m.isEmpty()) {
                    sb.append("{}");
                    return;
                }
                sb.append('{');
                String sep = "\n";
                for (Map.Entry<?, ?> e : m.entrySet()) {
                    sb.append(sep).append(" ".repeat(indent * (nivel + 1))).append(texto(chave(e.getKey())))
                            .append(": ");
                    escrever(sb, e.getValue(), indent, nivel + 1);
                    sep = ",\n";
                }
                sb.append('\n').append(" ".repeat(indent * nivel)).append('}');
            }
            case Collection<?> c -> {
                if (c.isEmpty()) {
                    sb.append("[]");
                    return;
                }
                sb.append('[');
                String sep = "\n";
                for (Object item : c) {
                    sb.append(sep).append(" ".repeat(indent * (nivel + 1)));
                    escrever(sb, item, indent, nivel + 1);
                    sep = ",\n";
                }
                sb.append('\n').append(" ".repeat(indent * nivel)).append(']');
            }
            default -> sb.append(escalar(valor));
        }
    }

    /**
     * {@code json.dumps(valor, ensure_ascii=False, sort_keys=ordenar)}: numa linha só, com {@code ", "} e {@code ": "}
     * (os separadores de fábrica do Python). Com {@code ordenar}, as chaves saem em ordem de ponto de código.
     */
    public static String linha(Object valor, boolean ordenar) {
        StringBuilder sb = new StringBuilder();
        linha(sb, valor, ordenar);
        return sb.toString();
    }

    private static void linha(StringBuilder sb, Object valor, boolean ordenar) {
        switch (valor) {
            case null -> sb.append("null");
            case CharSequence cs -> sb.append(texto(cs.toString()));
            case Map<?, ?> m -> {
                List<Map.Entry<?, ?>> itens = new ArrayList<>(m.entrySet());
                if (ordenar) {
                    itens.sort((x, y) -> ComoPython.comparar(chave(x.getKey()), chave(y.getKey())));
                }
                sb.append('{');
                String sep = "";
                for (Map.Entry<?, ?> e : itens) {
                    sb.append(sep).append(texto(chave(e.getKey()))).append(": ");
                    linha(sb, e.getValue(), ordenar);
                    sep = ", ";
                }
                sb.append('}');
            }
            case Collection<?> c -> {
                sb.append('[');
                String sep = "";
                for (Object item : c) {
                    sb.append(sep);
                    linha(sb, item, ordenar);
                    sep = ", ";
                }
                sb.append(']');
            }
            default -> sb.append(escalar(valor));
        }
    }

    /** {@code json.dumps(valor, ensure_ascii=False, separators=(",", ":"))}: numa linha só, sem espaços. */
    public static String compacto(Object valor) {
        StringBuilder sb = new StringBuilder();
        compacto(sb, valor);
        return sb.toString();
    }

    private static void compacto(StringBuilder sb, Object valor) {
        switch (valor) {
            case null -> sb.append("null");
            case CharSequence cs -> sb.append(texto(cs.toString()));
            case Map<?, ?> m -> {
                sb.append('{');
                String sep = "";
                for (Map.Entry<?, ?> e : m.entrySet()) {
                    sb.append(sep).append(texto(chave(e.getKey()))).append(':');
                    compacto(sb, e.getValue());
                    sep = ",";
                }
                sb.append('}');
            }
            case Collection<?> c -> {
                sb.append('[');
                String sep = "";
                for (Object item : c) {
                    sb.append(sep);
                    compacto(sb, item);
                    sep = ",";
                }
                sb.append(']');
            }
            default -> sb.append(escalar(valor));
        }
    }

    /** Número, lógico ou {@code null} como o JSON do Python escreve. */
    private static String escalar(Object valor) {
        return switch (valor) {
            case null -> "null";
            case Boolean b -> b ? "true" : "false";
            case Double d -> flutuante(d);
            case Float f -> flutuante(Double.parseDouble(Float.toString(f)));
            case BigDecimal bd -> flutuante(bd.doubleValue());
            case Integer i -> i.toString();
            case Long l -> l.toString();
            case Short s -> s.toString();
            case Byte b -> b.toString();
            case BigInteger bi -> inteiro(bi);
            default -> throw new IllegalArgumentException("Object of type " + valor.getClass().getSimpleName()
                    + " is not JSON serializable");
        };
    }

    /** O {@code str(int)} do Python 3.10.7+: acima de 4300 dígitos é {@code ValueError}. */
    private static String inteiro(BigInteger bi) {
        String s = bi.abs().toString();
        if (s.length() > ComoPython.LIMITE_DE_DIGITOS) {
            throw new NumberFormatException("Exceeds the limit (4300) for integer string conversion");
        }
        return bi.signum() < 0 ? "-" + s : s;
    }

    private static String flutuante(double d) {
        if (Double.isNaN(d)) {
            return "NaN";
        }
        if (Double.isInfinite(d)) {
            return d > 0 ? "Infinity" : "-Infinity";
        }
        return Texto.reprFloat(d);
    }

    /** A chave de um objeto JSON: texto fica, número/lógico/{@code null} viram o texto do JSON. */
    private static String chave(Object k) {
        return k instanceof CharSequence cs ? cs.toString() : escalar(k);
    }

    /** Uma string JSON com {@code ensure_ascii=False}: só aspas, barra e controles abaixo de 0x20 são escapados. */
    public static String texto(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }
}
