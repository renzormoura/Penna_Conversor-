package br.com.penna.nucleo.remessa;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Identificadores;
import br.com.penna.nucleo.core.Texto;
import br.com.penna.nucleo.layout.Txt;
import java.util.Map;

/** Formatação dos relatórios de remessa, com o mesmo visual dos relatórios do original ({@code formatting.py}). */
public final class Formatacao {

    public static final Map<String, String> SEXO = Map.of("M", "MASCULINO", "F", "FEMININO", "I", "INDETERMINADO");
    public static final Map<String, String> RACA = Map.of("01", "BRANCA", "02", "PRETA", "03", "PARDA",
            "04", "AMARELA", "05", "INDIGENA", "99", "SEM INFORMACAO");
    public static final Map<String, String> MOTIVO_SAIDA = Map.of("11", "ALTA CURADO");
    /** Descrições oficiais das regras condicionadas (impressas no R0201 do original). */
    public static final Map<String, String> DESCRICOES_REGRAS = Map.of(
            "0009", "PROCEDIMENTO PRINCIPAL IMPEDE VALOR NOS SECUNDARIOS");

    private Formatacao() {
    }

    /** {@code digitos}: só os dígitos de {@code valor}; {@code padrao} se não houver nenhum. */
    public static String digitos(Object valor, String padrao) {
        String d = Texto.digitos(valor);
        return d.isEmpty() ? padrao : d;
    }

    /** {@code com_dv}: {@code 1234567890} vira {@code 123456789-0}; separa o DV depois de {@code quantidade} dígitos. */
    public static String comDv(Object codigo, int quantidade) {
        String d = Texto.digitos(codigo);
        return Texto.tamanho(d) <= quantidade ? d
                : ComoPython.fatia(d, 0, quantidade) + "-" + ComoPython.fatia(d, quantidade);
    }

    /** {@code data}: {@code dd/mm/aaaa} a partir de DDMMAAAA (planilha) ou AAAAMMDD (layout); senão o texto. */
    public static String data(Object valor) {
        String d = Texto.digitos(valor);
        if (Texto.tamanho(d) == 8) {
            if (entre(d, 0, 2, 31) && entre(d, 2, 4, 12)) {
                return ComoPython.fatia(d, 0, 2) + "/" + ComoPython.fatia(d, 2, 4) + "/" + ComoPython.fatia(d, 4);
            }
            if (entre(d, 4, 6, 12) && entre(d, 6, 8, 31)) {
                return ComoPython.fatia(d, 6, 8) + "/" + ComoPython.fatia(d, 4, 6) + "/" + ComoPython.fatia(d, 0, 4);
            }
        }
        return Texto.texto(valor);
    }

    /** {@code 1 <= int(d[de:ate]) <= maximo}. */
    private static boolean entre(String d, int de, int ate, int maximo) {
        int n = ComoPython.paraInt(ComoPython.fatia(d, de, ate)).intValueExact();
        return n >= 1 && n <= maximo;
    }

    /** {@code cpf}: CPF formatado, completando o zero à esquerda que o Excel costuma comer. */
    public static String cpf(Object valor) {
        return Identificadores.formatarCpf(valor);
    }

    /** {@code cep}: {@code 00000-000}. */
    public static String cep(Object valor) {
        String d = ComoPython.fatia(ComoPython.zfill(Texto.digitos(valor), 8), 0, 8);
        return ComoPython.fatia(d, 0, 5) + "-" + ComoPython.fatia(d, 5);
    }

    /** {@code cgc}: {@code 00.000.000/0000-00}. */
    public static String cgc(Object valor) {
        String d = ComoPython.fatia(ComoPython.zfill(Texto.digitos(valor), 14), 0, 14);
        return ComoPython.fatia(d, 0, 2) + "." + ComoPython.fatia(d, 2, 5) + "." + ComoPython.fatia(d, 5, 8) + "/"
                + ComoPython.fatia(d, 8, 12) + "-" + ComoPython.fatia(d, 12);
    }

    /** {@code texto.encode("cp1252", errors="replace")}: o que não cabe no cp1252 vira {@code ?}. */
    public static byte[] cp1252Tolerante(String texto) {
        StringBuilder sb = new StringBuilder(texto.length());
        texto.codePoints().forEach(c -> {
            if (Txt.cabeNoCp1252(c)) {
                sb.appendCodePoint(c);
            } else {
                sb.append('?');
            }
        });
        return Txt.codificar(sb.toString());
    }

    /** A verdade do Python para os valores de uma linha: {@code None}, {@code ""}, {@code False} e zero são falsos. */
    static boolean verdadeiro(Object v) {
        return switch (v) {
            case null -> false;
            case CharSequence cs -> !cs.isEmpty();
            case Boolean b -> b;
            case Double d -> d != 0.0;
            case Float f -> f != 0.0f;
            case Number n -> n.longValue() != 0;
            default -> true;
        };
    }

    /** {@code a or b}. */
    static Object ou(Object a, Object b) {
        return verdadeiro(a) ? a : b;
    }
}
