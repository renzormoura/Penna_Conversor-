package br.com.penna.nucleo.prontuarios;

import java.util.Map;
import java.util.regex.Pattern;

/** Os formatos numéricos do openpyxl: os embutidos e o {@code is_date_format} / {@code is_timedelta_format}. */
final class FormatosNumericos {

    /** {@code BUILTIN_FORMATS} do openpyxl 3.1 (o POI tem outra tabela, com códigos diferentes). */
    static final Map<Integer, String> EMBUTIDOS = Map.ofEntries(
            Map.entry(0, "General"), Map.entry(1, "0"), Map.entry(2, "0.00"), Map.entry(3, "#,##0"),
            Map.entry(4, "#,##0.00"), Map.entry(5, "\"$\"#,##0_);(\"$\"#,##0)"),
            Map.entry(6, "\"$\"#,##0_);[Red](\"$\"#,##0)"), Map.entry(7, "\"$\"#,##0.00_);(\"$\"#,##0.00)"),
            Map.entry(8, "\"$\"#,##0.00_);[Red](\"$\"#,##0.00)"), Map.entry(9, "0%"), Map.entry(10, "0.00%"),
            Map.entry(11, "0.00E+00"), Map.entry(12, "# ?/?"), Map.entry(13, "# ??/??"), Map.entry(14, "mm-dd-yy"),
            Map.entry(15, "d-mmm-yy"), Map.entry(16, "d-mmm"), Map.entry(17, "mmm-yy"), Map.entry(18, "h:mm AM/PM"),
            Map.entry(19, "h:mm:ss AM/PM"), Map.entry(20, "h:mm"), Map.entry(21, "h:mm:ss"),
            Map.entry(22, "m/d/yy h:mm"), Map.entry(37, "#,##0_);(#,##0)"), Map.entry(38, "#,##0_);[Red](#,##0)"),
            Map.entry(39, "#,##0.00_);(#,##0.00)"), Map.entry(40, "#,##0.00_);[Red](#,##0.00)"),
            Map.entry(41, "_(* #,##0_);_(* \\(#,##0\\);_(* \"-\"_);_(@_)"),
            Map.entry(42, "_(\"$\"* #,##0_);_(\"$\"* \\(#,##0\\);_(\"$\"* \"-\"_);_(@_)"),
            Map.entry(43, "_(* #,##0.00_);_(* \\(#,##0.00\\);_(* \"-\"??_);_(@_)"),
            Map.entry(44, "_(\"$\"* #,##0.00_)_(\"$\"* \\(#,##0.00\\)_(\"$\"* \"-\"??_)_(@_)"),
            Map.entry(45, "mm:ss"), Map.entry(46, "[h]:mm:ss"), Map.entry(47, "mmss.0"), Map.entry(48, "##0.0E+0"),
            Map.entry(49, "@"));

    private static final Pattern TIRAR = Pattern.compile("\".*?\"|\\[(?!hh?\\]|mm?\\]|ss?\\])[^\\]]*\\]");
    private static final Pattern LETRA_DATA = Pattern.compile("(?<![_\\\\])[dmhysDMHYS]");
    private static final Pattern DURACAO = Pattern.compile(
            "\\[hh?\\](:mm(:ss(\\.0*)?)?)?|\\[mm?\\](:ss(\\.0*)?)?|\\[ss?\\](\\.0*)?", Pattern.CASE_INSENSITIVE);

    private FormatosNumericos() {
    }

    static boolean ehData(String fmt) {
        if (fmt == null) {
            return false;
        }
        String primeiro = TIRAR.matcher(fmt.split(";", -1)[0]).replaceAll("");
        return LETRA_DATA.matcher(primeiro).find();
    }

    static boolean ehDuracao(String fmt) {
        return fmt != null && DURACAO.matcher(fmt.split(";", -1)[0]).find();
    }
}
