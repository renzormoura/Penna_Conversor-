package br.com.penna.nucleo.numeracao;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Texto;
import java.math.BigInteger;
import java.util.Collection;
import java.util.Map;

/** Pequenas regras do Python que a numeração usa em mais de um lugar. */
final class Numeros {

    private static final BigInteger ONZE = BigInteger.valueOf(11);
    private static final BigInteger DEZ = BigInteger.TEN;

    private Numeros() {
    }

    /** A verdade do Python: {@code None}, {@code ""}, {@code False}, zero e coleção vazia são falsos ({@code NaN} não). */
    static boolean verdadeiro(Object v) {
        return switch (v) {
            case null -> false;
            case CharSequence cs -> !cs.isEmpty();
            case Boolean b -> b;
            case Double d -> d != 0.0;
            case Float f -> f != 0.0f;
            case BigInteger bi -> bi.signum() != 0;
            case Number n -> n.doubleValue() != 0;
            case Collection<?> c -> !c.isEmpty();
            case Map<?, ?> m -> !m.isEmpty();
            default -> true;
        };
    }

    /** {@code re.sub(r"\D", "", "" if valor is None else str(valor))}. */
    static String digitos(Object valor) {
        return valor == null ? "" : ComoPython.digitos(Texto.comoPython(valor));
    }

    /**
     * {@code dv_confere}: os 12 primeiros dígitos lidos como um número, módulo 11 (10 vira 0).
     *
     * @throws NumberFormatException onde o Python quebra ({@code isdigit} aceita {@code ²}, o {@code int()} não)
     */
    static boolean dvConfere(String numero) {
        if (Texto.tamanho(numero) != 13 || !ComoPython.eDigito(numero)) {
            return false;
        }
        BigInteger corpo = ComoPython.paraInt(ComoPython.fatia(numero, 0, 12));
        BigInteger dv = ComoPython.paraInt(ComoPython.fatia(numero, 12));
        return corpo.mod(ONZE).mod(DEZ).equals(dv);
    }
}
