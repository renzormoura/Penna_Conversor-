package br.com.penna.nucleo.core;

/** CPF, CNS e códigos numéricos ({@code penna/core/identifiers.py}). */
public final class Identificadores {

    private Identificadores() {
    }

    /** {@code normalize_cpf}: CPF com 11 dígitos, sem pontuação; vazio se não houver dígitos. */
    public static String normalizarCpf(Object valor) {
        return completar(Texto.digitos(valor), 11);
    }

    /**
     * {@code format_cpf}: {@code 000.000.000-00}, completando com zeros o CPF que o Excel gravou como número.
     *
     * <p>Com 1 a 11 dígitos devolve o CPF formatado ({@code 1234567890} vira {@code 012.345.678-90}); sem dígitos ou com
     * mais de 11 não é CPF, e o texto original volta como está.
     */
    public static String formatarCpf(Object valor) {
        String d = Texto.digitos(valor);
        if (d.isEmpty() || Texto.tamanho(d) > 11) {
            return Texto.texto(valor);
        }
        d = Texto.zeros(d, 11);
        return Texto.pedaco(d, 0, 3) + "." + Texto.pedaco(d, 3, 6) + "." + Texto.pedaco(d, 6, 9) + "-"
                + Texto.pedaco(d, 9, 11);
    }

    /** {@code normalize_cns}: CNS com 15 dígitos; vazio se não houver dígitos. */
    public static String normalizarCns(Object valor) {
        return completar(Texto.digitos(valor), 15);
    }

    /** {@code normalize_code}: código numérico completado com zeros à esquerda até {@code largura}. */
    public static String normalizarCodigo(Object valor, int largura) {
        return completar(Texto.digitos(valor), largura);
    }

    private static String completar(String digitos, int largura) {
        return digitos.isEmpty() ? "" : Texto.zeros(digitos, largura);
    }

    /** {@code cpf_valido}: 11 dígitos, não todos iguais, e os dois verificadores certos (módulo 11). */
    public static boolean cpfValido(Object valor) {
        int[] c = normalizarCpf(valor).codePoints().toArray();
        if (c.length != 11 || todosIguais(c)) {
            return false;
        }
        for (int tamanho = 9; tamanho <= 10; tamanho++) {
            int soma = 0;
            for (int i = 0; i < tamanho; i++) {
                soma += valor(c[i]) * (tamanho + 1 - i);
            }
            if (soma * 10 % 11 % 10 != valor(c[tamanho])) {
                return false;
            }
        }
        return true;
    }

    /**
     * {@code cns_valido}: CNS de 15 dígitos, definitivo (começa com 1 ou 2, derivado do PIS) ou provisório (7, 8 ou 9).
     *
     * <p>Como no Python, o primeiro dígito, o sufixo ({@code 000} ou {@code 001}) e o verificador do definitivo são
     * comparados como texto ASCII; as somas aceitam dígitos de qualquer alfabeto.
     */
    public static boolean cnsValido(Object valor) {
        int[] c = normalizarCns(valor).codePoints().toArray();
        if (c.length != 15) {
            return false;
        }
        if (c[0] == '1' || c[0] == '2') {
            int soma = 0;
            for (int i = 0; i < 11; i++) {
                soma += valor(c[i]) * (15 - i);
            }
            int digito = 11 - soma % 11;
            if (digito == 11) {
                digito = 0;
            }
            String sufixo = "000";
            if (digito == 10) {
                soma += 2;
                digito = 11 - soma % 11;
                sufixo = "001";
            }
            // digito 10 ou 11 vira dois caracteres no Python e nunca confere
            return digito < 10 && c[11] == sufixo.charAt(0) && c[12] == sufixo.charAt(1) && c[13] == sufixo.charAt(2)
                    && c[14] == '0' + digito;
        }
        if (c[0] == '7' || c[0] == '8' || c[0] == '9') {
            int soma = 0;
            for (int i = 0; i < 15; i++) {
                soma += valor(c[i]) * (15 - i);
            }
            return soma % 11 == 0;
        }
        return false;
    }

    private static int valor(int digito) {
        return Character.digit(digito, 10);
    }

    private static boolean todosIguais(int[] d) {
        for (int x : d) {
            if (x != d[0]) {
                return false;
            }
        }
        return true;
    }
}
