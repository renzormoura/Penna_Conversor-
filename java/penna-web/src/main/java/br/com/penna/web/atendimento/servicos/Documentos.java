package br.com.penna.web.atendimento.servicos;

/** CPF e Cartão Nacional de Saúde (CNS): validação e formatação (as mesmas regras do FisioViewer). */
public final class Documentos {

    private Documentos() {
    }

    public static String soDigitos(String valor) {
        return valor == null ? "" : valor.replaceAll("\\D", "");
    }

    public static boolean cpfValido(String valor) {
        String cpf = soDigitos(valor);
        if (cpf.length() != 11 || cpf.chars().distinct().count() == 1) {
            return false;
        }
        for (int tamanho = 9; tamanho <= 10; tamanho++) {
            int soma = 0;
            for (int i = 0; i < tamanho; i++) {
                soma += (cpf.charAt(i) - '0') * (tamanho + 1 - i);
            }
            if ((soma * 10) % 11 % 10 != cpf.charAt(tamanho) - '0') {
                return false;
            }
        }
        return true;
    }

    /** 15 dígitos, começa com 1, 2, 7, 8 ou 9 e a soma ponderada (15..1) é múltipla de 11. */
    public static boolean cnsValido(String valor) {
        String cns = soDigitos(valor);
        if (cns.length() != 15 || "12789".indexOf(cns.charAt(0)) < 0) {
            return false;
        }
        int soma = 0;
        for (int i = 0; i < 15; i++) {
            soma += (cns.charAt(i) - '0') * (15 - i);
        }
        return soma % 11 == 0;
    }

    public static String formatarCpf(String valor) {
        String c = soDigitos(valor);
        return c.length() == 11 ? c.substring(0, 3) + "." + c.substring(3, 6) + "." + c.substring(6, 9) + "-" + c.substring(9)
                : c;
    }

    /** Mostra só o miolo do CPF nas listas (LGPD): {@code ***.456.789-**}. */
    public static String mascararCpf(String valor) {
        String c = soDigitos(valor);
        return c.length() == 11 ? "***." + c.substring(3, 6) + "." + c.substring(6, 9) + "-**" : "";
    }

    public static String formatarCns(String valor) {
        String c = soDigitos(valor);
        return c.length() == 15 ? c.substring(0, 3) + " " + c.substring(3, 7) + " " + c.substring(7, 11) + " " + c.substring(11)
                : c;
    }
}
