package br.com.penna.nucleo.numeracao;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Texto;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tipo da numeração (quinto dígito do número) e tipo exigido por cada procedimento principal ({@code tipos.py}).
 *
 * <p>Só <b>comum</b> (quinto dígito 2) e <b>OCI</b> (7) são entregues automaticamente. Os demais tipos são reconhecidos e
 * contados, mas nunca distribuídos sozinhos.
 */
public final class Tipos {

    public static final String COMUM = "comum";
    public static final String OCI = "oci";
    public static final String DESCONHECIDO = "desconhecido";
    public static final List<String> AUTOMATICOS = List.of(COMUM, OCI);

    private static final Map<String, String> PELO_QUINTO = Map.of(
            "2", COMUM, "6", "cirurgia", "7", OCI, "9", "creditos", "8", "extra", "0", "parcela",
            "1", "aih", "5", "aih_cirurgia");

    /** Nome de cada tipo para a tela e os avisos, na ordem do Python. */
    public static final Map<String, String> ROTULOS;

    static {
        Map<String, String> r = new LinkedHashMap<>();
        r.put(COMUM, "APAC comum (2)");
        r.put(OCI, "OCI (7)");
        r.put("cirurgia", "Cirurgia eletiva (6)");
        r.put("creditos", "Créditos Financeiros (9)");
        r.put("extra", "Série extra (8)");
        r.put("parcela", "Parcela única (0)");
        r.put("aih", "AIH comum (1)");
        r.put("aih_cirurgia", "AIH de cirurgia (5)");
        r.put(DESCONHECIDO, "Quinto dígito desconhecido");
        ROTULOS = Collections.unmodifiableMap(r);
    }

    private Tipos() {
    }

    /** {@code tipo_da_numeracao}: o tipo pelo quinto dígito de um número de 13 dígitos. */
    public static String daNumeracao(String numero) {
        if (Texto.tamanho(numero) != 13) {
            return DESCONHECIDO;
        }
        return PELO_QUINTO.getOrDefault(ComoPython.fatia(numero, 4, 5), DESCONHECIDO);
    }

    /**
     * {@code tipo_do_procedimento}: o tipo do número que o procedimento principal pede ({@link #COMUM}, {@link #OCI}),
     * ou {@code null} quando o faturamento digita o número.
     */
    public static String doProcedimento(Object codigo) {
        String texto = Numeros.verdadeiro(codigo) ? Texto.comoPython(codigo) : "";
        StringBuilder digitos = new StringBuilder();
        texto.codePoints().filter(ComoPython::eDigito).forEach(digitos::appendCodePoint);
        String base = ComoPython.fatia(digitos.toString(), 0, 9);
        if (Texto.tamanho(base) < 9) {
            return null;
        }
        if (base.startsWith("09")) {
            return OCI;
        }
        if (Indefinidos.IMAGEM_E_PMAE.contains(base) || Indefinidos.CIRURGIA_AMBULATORIAL.contains(base)
                || Indefinidos.RADIOTERAPIA.contains(base)) {
            return null;
        }
        return COMUM;
    }

    /** {@code ROTULOS.get(tipo, tipo)}. */
    public static String rotulo(String tipo) {
        return ROTULOS.getOrDefault(tipo, tipo);
    }
}
