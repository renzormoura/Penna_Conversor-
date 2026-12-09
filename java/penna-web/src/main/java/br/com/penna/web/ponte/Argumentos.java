package br.com.penna.web.ponte;

import br.com.penna.nucleo.core.ComoPython;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Os argumentos que a página manda (JSON: texto, número, verdadeiro/falso, lista, objeto) convertidos como o Python
 * converte dentro da ponte ({@code int(...)}, {@code bool(...)}, {@code str(...)}). Argumento do tipo errado lança
 * {@link IllegalArgumentException}, que a ponte transforma na mensagem genérica de erro inesperado.
 */
final class Argumentos {

    private Argumentos() {
    }

    /** O argumento {@code i}, ou {@code padrao} quando a página não mandou (parâmetro com valor padrão no Python). */
    static Object arg(List<Object> args, int i, Object padrao) {
        return i < args.size() ? args.get(i) : padrao;
    }

    /** Texto; {@code null} vira {@code ""} (o {@code (x or "")} do Python). */
    static String texto(Object v) {
        if (v == null) {
            return "";
        }
        return v instanceof String s ? s : ComoPython.str(v);
    }

    /** {@code int(v)}: número (truncado), verdadeiro/falso (1/0) ou texto com um inteiro. */
    static int inteiro(Object v) {
        if (v instanceof Boolean b) {
            return b ? 1 : 0;
        }
        if (v instanceof Integer i) {
            return i;
        }
        if (v instanceof Long || v instanceof Short || v instanceof Byte) {
            return Math.toIntExact(((Number) v).longValue());
        }
        if (v instanceof Number n) {
            double d = n.doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                throw new IllegalArgumentException("cannot convert float " + d + " to integer");
            }
            return new BigDecimal(n.toString()).intValueExact();
        }
        if (v instanceof String s) {
            String t = ComoPython.strip(s);
            try {
                return Integer.parseInt(t.startsWith("+") ? t.substring(1) : t);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("invalid literal for int() with base 10: " + ComoPython.repr(s), e);
            }
        }
        throw new IllegalArgumentException("int() argument must be a string or a number, not '"
                + (v == null ? "NoneType" : v.getClass().getSimpleName()) + "'");
    }

    /** {@code None} fica {@code null}; o resto, {@link #inteiro}. */
    static Integer inteiroOuNulo(Object v) {
        return v == null ? null : inteiro(v);
    }

    /** {@code bool(v)}: vazio, zero e {@code None} são falsos. */
    static boolean verdade(Object v) {
        return switch (v) {
            case null -> false;
            case Boolean b -> b;
            case Number n -> n.doubleValue() != 0;
            case String s -> !s.isEmpty();
            case Collection<?> c -> !c.isEmpty();
            case Map<?, ?> m -> !m.isEmpty();
            default -> true;
        };
    }

    /** Um objeto JSON (dicionário). */
    @SuppressWarnings("unchecked")
    static Map<String, Object> mapa(Object v) {
        if (v instanceof Map<?, ?> m) {
            return (Map<String, Object>) m;
        }
        throw new IllegalArgumentException("era esperado um objeto");
    }

    /** Uma lista JSON; {@code None} vira lista vazia (o {@code (x or [])} do Python). */
    @SuppressWarnings("unchecked")
    static List<Object> lista(Object v) {
        if (v == null) {
            return List.of();
        }
        if (v instanceof List<?> l) {
            return (List<Object>) l;
        }
        throw new IllegalArgumentException("era esperada uma lista");
    }
}
