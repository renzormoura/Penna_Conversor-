package br.com.penna.nucleo.fichas;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Constantes do modelo da ficha, geometria e tabelas de referência ({@code cards/constants.py}). */
public final class Constantes {

    public static final String NOME_TEMPLATE = "modelo_ficha_oci_oftalmologia.xlsx";
    static final String FOLHA = "OCI OFTALMOLOGIA";
    static final int NC = 29;                 // colunas A..AC
    static final int CID_COL_DIR = 13;        // coluna M: início do bloco direito da tabela de CIDs
    static final int CONSULTAS_INI = 50;      // título/nota da lista de consultas do encerramento
    static final int CONSULTAS_FIM = 58;

    static final List<String> TITULOS_SECAO = List.of("DADOS DO PACIENTE", "DADOS DO SOLICITANTE", "EMISSOR DA OCI",
            "PROCEDIMENTOS", "DIAGNOSE EM OFTALMOLOGIA", "ENCERRAMENTO DA APAC", "MÉDICO AUTORIZADOR DA APAC");

    // calibração da geometria contra a impressão do próprio modelo pelo Excel
    static final double PT_PX_COLUNA = 0.798;
    static final double PAD_COLUNA = 0.234;
    static final double FATOR_ALTURA = 0.968;

    /** Células com dados do paciente de exemplo: em branco quando o modelo original (com amostra) é usado. */
    static final List<String> CELULAS_DADOS = List.of("I2", "J3", "U3", "C5", "C9", "K9", "S9", "G10", "C12", "D12",
            "K12", "U12", "V12", "F13", "C15", "J15", "K15", "L15", "X15", "F16", "J16", "U16", "C21", "K21", "K22",
            "J23", "Q23", "H24", "G29", "V29", "F30", "N30", "N35", "T35", "R52", "R53", "J59", "W59", "F60", "V60",
            "I70", "J71", "U71", "C73", "I110", "H111");

    public static final Map<String, String> SEXOS = Map.of("M", "MASCULINO", "F", "FEMININO");
    public static final Map<String, String> RACAS = Map.ofEntries(
            Map.entry("1", "BRANCO"), Map.entry("01", "BRANCO"), Map.entry("2", "PRETO"), Map.entry("02", "PRETO"),
            Map.entry("3", "PARDO"), Map.entry("03", "PARDO"), Map.entry("4", "INDIGENA"), Map.entry("04", "INDIGENA"),
            Map.entry("5", "AMARELO"), Map.entry("05", "AMARELO"), Map.entry("99", "SEM INFORMACAO"));
    public static final Map<String, String> TIPOS_LOGRADOURO = Map.of("8", "AV.", "81", "RUA", "31", "EST.");

    static final String GRADE_COR = "#D9D9D9";
    static final double GRADE_ESP = 0.55;
    static final Map<String, Double> BORDA_ESP = Map.of("thin", 0.6, "medium", 1.25, "hair", 0.35, "double", 1.25,
            "thick", 1.6, "dashed", 0.6, "mediumDashed", 1.25);
    static final double INSET = 1.5;
    /** Índice de tema do arquivo -> posição no {@code clrScheme} do tema. */
    static final int[] TEMA_MAPA = {1, 0, 3, 2, 4, 5, 6, 7, 8, 9, 10, 11};

    /** O {@code \s} do Python (o que o {@code str.isspace()} aceita). */
    public static final String S = "[\\t\\n\\x0B\\f\\r\\x1C-\\x20\\x85\\xA0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F"
            + "\\u205F\\u3000]";
    /** O {@code \d} do Python. */
    static final String D = "\\p{Nd}";
    /** O {@code \w} do Python: letras, números e {@code _}. */
    static final String W = "[\\p{L}\\p{N}_]";

    static final Set<String> RESERVADOS_WINDOWS = Set.of("CON", "PRN", "AUX", "NUL", "COM1", "COM2", "COM3", "COM4",
            "COM5", "COM6", "COM7", "COM8", "COM9", "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8",
            "LPT9");

    private Constantes() {
    }

    /** O {@code max(a, b)} do Python: devolve {@code a} a menos que {@code b} seja maior. */
    static double max(double a, double b) {
        return b > a ? b : a;
    }

    /** O {@code min(a, b)} do Python: devolve {@code a} a menos que {@code b} seja menor. */
    static double min(double a, double b) {
        return b < a ? b : a;
    }

    /** O {@code str.isalnum()} do Python para um caractere: letra ou número de qualquer alfabeto. */
    static boolean alfanumerico(int c) {
        return switch (Character.getType(c)) {
            case Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER,
                 Character.MODIFIER_LETTER, Character.OTHER_LETTER, Character.DECIMAL_DIGIT_NUMBER,
                 Character.LETTER_NUMBER, Character.OTHER_NUMBER -> true;
            default -> false;
        };
    }

    /** Letra(s) da coluna, como no Excel ({@code 1} = {@code A}). */
    static String letra(int coluna) {
        StringBuilder sb = new StringBuilder();
        for (int n = coluna; n > 0; n = (n - 1) / 26) {
            sb.insert(0, (char) ('A' + (n - 1) % 26));
        }
        return sb.toString();
    }

    /** Número da coluna pelas letras ({@code A} = 1). */
    static int coluna(String letras) {
        int n = 0;
        for (int i = 0; i < letras.length(); i++) {
            n = n * 26 + (letras.charAt(i) - 'A' + 1);
        }
        return n;
    }

    static String ref(int linha, int coluna) {
        return letra(coluna) + linha;
    }
}
