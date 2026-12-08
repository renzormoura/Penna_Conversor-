package br.com.penna.nucleo.referencia.sigtap;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Texto;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.Charset;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Layouts de largura fixa dos TXT do SIGTAP e as conversões para o esquema dos DBF ({@code sigtap/layouts.py}).
 *
 * <p>As posições vêm do arquivo {@code <tabela>_layout.txt} do próprio ZIP quando ele existe
 * ({@code Coluna,Tamanho,Inicio,Fim,Tipo}); senão valem as padrão. Um layout é coluna → {@code [inicio, fim]}, para
 * fatiar a linha como o Python ({@code linha[inicio:fim]}, contando de zero).
 */
public final class LayoutSigtap {

    private static final Charset CP1252 = Charset.forName("windows-1252");

    private static final Map<String, Map<String, int[]>> PADRAO = Map.of(
            "tb_procedimento", layout(
                    "CO_PROCEDIMENTO", 0, 10, "NO_PROCEDIMENTO", 10, 260,
                    "TP_SEXO", 261, 262, "QT_MAXIMA_EXECUCAO", 262, 266,
                    "VL_IDADE_MINIMA", 274, 278, "VL_IDADE_MAXIMA", 278, 282,
                    "DT_COMPETENCIA", 330, 336),
            "tb_cid", layout("CO_CID", 0, 4, "TP_SEXO", 105, 106),
            "rl_procedimento_compativel", layout(
                    "CO_PROCEDIMENTO_PRINCIPAL", 0, 10, "CO_PROCEDIMENTO_COMPATIVEL", 12, 22,
                    "QT_PERMITIDA", 25, 29, "DT_COMPETENCIA", 29, 35),
            "rl_procedimento_habilitacao", layout(
                    "CO_PROCEDIMENTO", 0, 10, "CO_HABILITACAO", 10, 14, "DT_COMPETENCIA", 18, 24),
            "rl_procedimento_regra_cond", layout("CO_PROCEDIMENTO", 0, 10, "CO_REGRA_CONDICIONADA", 10, 14));

    private LayoutSigtap() {
    }

    private static Map<String, int[]> layout(Object... trios) {
        Map<String, int[]> m = new LinkedHashMap<>();
        for (int i = 0; i < trios.length; i += 3) {
            m.put((String) trios[i], new int[] {(Integer) trios[i + 1], (Integer) trios[i + 2]});
        }
        return m;
    }

    /** {@code LAYOUT_PADRAO[tabela]}: uma cópia, que pode ser alterada. */
    public static Map<String, int[]> padrao(String tabela) {
        return new LinkedHashMap<>(PADRAO.get(tabela));
    }

    /** {@code ler_txt_zip}: as linhas de um TXT do ZIP, em cp1252 ({@code []} se ausente ou ilegível). */
    static List<String> lerTxt(ZipFile zip, String nome) {
        ZipEntry entrada = zip.getEntry(nome);
        if (entrada == null || entrada.isDirectory()) {
            return List.of();
        }
        try (InputStream in = zip.getInputStream(entrada)) {
            return ComoPython.linhas(new String(in.readAllBytes(), CP1252));
        } catch (IOException e) {
            return List.of();
        }
    }

    /** {@code ler_layout}: o layout da tabela, com o {@code <tabela>_layout.txt} do ZIP por cima do padrão. */
    static Map<String, int[]> lerLayout(ZipFile zip, String tabela) {
        Map<String, int[]> layout = padrao(tabela);
        String alvo = (tabela + "_layout.txt").toLowerCase(Locale.ROOT);
        Enumeration<? extends ZipEntry> entradas = zip.entries();
        while (entradas.hasMoreElements()) {
            String nome = entradas.nextElement().getName();
            String minusculo = nome.toLowerCase(Locale.ROOT);
            if (minusculo.substring(minusculo.lastIndexOf('/') + 1).equals(alvo)) {
                for (String linha : lerTxt(zip, nome)) {
                    String[] partes = linha.split(",", -1);
                    for (int i = 0; i < partes.length; i++) {
                        partes[i] = ComoPython.strip(partes[i]);
                    }
                    if (partes.length >= 4 && ComoPython.soDigitos(partes[2]) && ComoPython.soDigitos(partes[3])) {
                        layout.put(partes[0].toUpperCase(Locale.ROOT),
                                new int[] {numero(partes[2]) - 1, numero(partes[3])});
                    }
                }
                break;
            }
        }
        return layout;
    }

    private static int numero(String digitos) {
        return ComoPython.inteiro(digitos).min(BigInteger.valueOf(Integer.MAX_VALUE)).intValue();
    }

    /** {@code campo}: o valor da coluna na linha, sem espaços nas pontas. */
    static String campo(String linha, Map<String, int[]> layout, String coluna) {
        int[] pos = layout.get(coluna);
        return ComoPython.strip(ComoPython.fatia(linha, pos[0], pos[1]));
    }

    // ------------------------------------------------------------------ SIGTAP para o esquema dos DBF

    /** {@code cod9}: código de procedimento sem o dígito verificador ({@code 0905010035} vira {@code 090501003}). */
    static String cod9(String valor) {
        String d = ComoPython.digitos(valor);
        return Texto.tamanho(d) >= 10 ? ComoPython.fatia(d, 0, 9) : d;
    }

    /** {@code idade_em_anos}: o SIGTAP dá meses (vazio ou 9999 = sem limite); o DBF guarda anos ({@code 999}). */
    static String idadeEmAnos(String meses) {
        if (!ComoPython.soDigitos(meses)) {
            return "999";
        }
        BigInteger m = ComoPython.inteiro(meses);
        if (m.compareTo(BigInteger.valueOf(9999)) >= 0) {
            return "999";
        }
        return m.divide(BigInteger.valueOf(12)).toString();
    }

    /** {@code sexo_procedimento}: M/F/I(gnorado) vira M/F/A, como no S_PA. */
    static String sexoProcedimento(String valor) {
        String v = valor.toUpperCase(Locale.ROOT);
        return v.equals("M") || v.equals("F") ? v : "A";
    }

    /** {@code sexo_cid}: M/F/I(gnorado) vira 1/2/5, como o RESTRSEXO do S_CID. */
    static String sexoCid(String valor) {
        return switch (valor.toUpperCase(Locale.ROOT)) {
            case "M" -> "1";
            case "F" -> "2";
            default -> "5";
        };
    }
}
