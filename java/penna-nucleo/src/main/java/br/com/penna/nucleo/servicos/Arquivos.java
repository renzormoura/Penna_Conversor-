package br.com.penna.nucleo.servicos;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

/** {@code penna/services/files.py}: arquivos da planilha (o que é sem interface). */
public final class Arquivos {

    private static final Set<String> EXTENSOES_EXCEL = Set.of(".xlsx", ".xlsm", ".xls");

    private Arquivos() {
    }

    /** {@code eh_planilha_excel}: {@code true} se o caminho existe e tem extensão de planilha Excel. */
    public static boolean ehPlanilhaExcel(Path caminho) {
        if (!Files.exists(caminho)) {
            return false;
        }
        Path nome = caminho.getFileName();
        String n = nome == null ? "" : nome.toString();
        int ponto = n.lastIndexOf('.');
        // Path.suffix do Python: o nome que só tem ponto no começo (".xlsx") não tem extensão
        String extensao = ponto <= 0 || ponto == n.length() - 1 ? "" : n.substring(ponto).toLowerCase(Locale.ROOT);
        return EXTENSOES_EXCEL.contains(extensao);
    }

    /** {@code formatar_tamanho_bytes}: tamanho legível (B, KB ou MB), com uma casa decimal arredondada como o Python. */
    public static String formatarTamanhoBytes(long tamanho) {
        if (tamanho < 1024) {
            return tamanho + " B";
        }
        if (tamanho < 1024L * 1024) {
            return umaCasa(tamanho / 1024.0) + " KB";
        }
        return umaCasa(tamanho / (1024.0 * 1024)) + " MB";
    }

    /** {@code f"{x:.1f}"}: o valor exato do {@code double}, arredondado para o par mais próximo nos empates. */
    private static String umaCasa(double x) {
        return new BigDecimal(x).setScale(1, RoundingMode.HALF_EVEN).toPlainString();
    }
}
