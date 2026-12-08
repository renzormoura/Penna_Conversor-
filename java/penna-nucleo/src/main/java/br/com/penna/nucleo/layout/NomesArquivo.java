package br.com.penna.nucleo.layout;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Competencia;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

/**
 * Nome do arquivo de saída: o final é fixo pelo mês da competência ({@code APCEO26P.JUN}) ({@code
 * penna/layout/filenames.py}).
 *
 * <p>Extensão e nome-base seguem as regras do {@code pathlib} do Python 3.10: {@code a.} e {@code .oculto} não têm
 * extensão; {@code a.b.c} tem {@code .c}.
 */
public final class NomesArquivo {

    private static final Map<String, String> MESES = Map.ofEntries(
            Map.entry("01", "JAN"), Map.entry("02", "FEV"), Map.entry("03", "MAR"), Map.entry("04", "ABR"),
            Map.entry("05", "MAI"), Map.entry("06", "JUN"), Map.entry("07", "JUL"), Map.entry("08", "AGO"),
            Map.entry("09", "SET"), Map.entry("10", "OUT"), Map.entry("11", "NOV"), Map.entry("12", "DEZ"));

    private NomesArquivo() {
    }

    /** {@code sigla_mes_competencia}: {@code 202606} vira {@code JUN}; vazio se a competência não identifica o mês. */
    public static String sigla(Object competencia) {
        String c = Competencia.normalizar(competencia);
        return c.isEmpty() ? "" : MESES.getOrDefault(ComoPython.fatia(c, 4, 6), "");
    }

    /** {@code extensao_mes_competencia}: {@code 202606} vira {@code .JUN}, o final fixo do nome do arquivo. */
    public static String extensao(Object competencia) {
        String s = sigla(competencia);
        return s.isEmpty() ? "" : "." + s;
    }

    /**
     * {@code forcar_extensao_mes}: garante que o arquivo termine com a extensão do mês ({@code meu.txt} vira
     * {@code meu.JUN}). O nome é livre; sem competência identificada o caminho volta intacto.
     */
    public static Path forcarExtensao(Path caminho, Object competencia) {
        String ext = extensao(competencia);
        if (ext.isEmpty()) {
            return caminho;
        }
        Path nome = caminho.getFileName();
        if (nome == null || nome.toString().isEmpty()) {
            return caminho.resolve(ext); // o Python: caminho.parent / (caminho.name + ext)
        }
        return caminho.resolveSibling(trocarExtensao(nome.toString(), ext));
    }

    /** {@code normalize_output_name}: o nome-base sugerido a partir da planilha. */
    public static String nomeBase(Path planilha) {
        String nome = nomeDe(planilha);
        if (nome.toLowerCase(Locale.ROOT).equals("base exemplo.xlsx")) {
            return "base_exemplo_formatado.txt";
        }
        String ext = extensaoDoNome(nome);
        return nome.substring(0, nome.length() - ext.length()) + "_formatado.txt";
    }

    /** {@code nome_saida_sugerido}: o nome sugerido ao salvar: nome livre + extensão do mês (ou {@code .txt}). */
    public static String nomeSugerido(Path planilha, Object competencia) {
        String nome = nomeBase(planilha);
        String ext = extensao(competencia);
        return ext.isEmpty() ? nome : trocarExtensao(nome, ext);
    }

    private static String nomeDe(Path p) {
        Path nome = p.getFileName();
        return nome == null ? "" : nome.toString();
    }

    /** {@code PurePath.suffix} do Python 3.10. */
    static String extensaoDoNome(String nome) {
        int i = nome.lastIndexOf('.');
        return i > 0 && i < nome.length() - 1 ? nome.substring(i) : "";
    }

    /** {@code PurePath.with_suffix} do Python 3.10, para um nome não vazio. */
    static String trocarExtensao(String nome, String extensao) {
        String atual = extensaoDoNome(nome);
        return nome.substring(0, nome.length() - atual.length()) + extensao;
    }
}
