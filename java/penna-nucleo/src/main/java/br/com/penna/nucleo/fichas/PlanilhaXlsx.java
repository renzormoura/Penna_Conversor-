package br.com.penna.nucleo.fichas;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.poi.ss.usermodel.BuiltinFormats;
import org.apache.poi.xssf.model.SharedStringsTable;
import org.apache.poi.xssf.model.ThemesTable;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTBorder;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTBorderPr;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTCell;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTCellAlignment;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTCfRule;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTCol;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTCols;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTColor;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTConditionalFormatting;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTDxf;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTFill;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTFont;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTMergeCell;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTNumFmt;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTPageMargins;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTPatternFill;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTRElt;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTRow;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTRst;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTSheetFormatPr;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTStylesheet;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTWorksheet;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTXf;

/**
 * Uma aba do {@code .xlsx} vista como o openpyxl a vê ({@code load_workbook(data_only=True)}): o POI só lê o XML, e as
 * regras são as do openpyxl. Faz diferença em:
 *
 * <ul>
 *   <li>{@code <col min max>}: a largura vale só para a coluna {@code min} (o openpyxl guarda a dimensão pela letra
 *       da primeira coluna; as outras do intervalo ficam com a largura padrão);
 *   <li>célula mesclada: as que não são a do canto viram {@code MergedCell} (sem valor, estilo padrão), e as da borda
 *       da mesclagem herdam a borda da célula do canto;
 *   <li>cor: {@code indexed} vale mais que {@code theme}, que vale mais que {@code auto}, que vale mais que
 *       {@code rgb}; cor ausente num preenchimento é o preto ({@code 00000000});
 *   <li>célula que não está no arquivo: a fonte, o preenchimento e a borda de índice 0 (não o estilo 0).
 * </ul>
 */
final class PlanilhaXlsx {

    /** Uma cor como o {@code openpyxl.styles.colors.Color}: {@code tipo} rgb, theme, indexed ou auto. */
    record Cor(String tipo, String rgb, long indice, double tint) {
        static final Cor PRETO = new Cor("rgb", "00000000", 0, 0.0);
    }

    /** Um lado da borda ({@code Side}): estilo e cor, cada um pode faltar. */
    record Lado(String estilo, Cor cor) {
        static final Lado VAZIO = new Lado(null, null);

        /** {@code Side + Side} do openpyxl: o primeiro estilo e a primeira cor que existirem. */
        Lado mais(Lado outro) {
            return new Lado(estilo != null ? estilo : outro.estilo, cor != null ? cor : outro.cor);
        }
    }

    /** Estado de uma célula: valor e estilo (índices de fonte e preenchimento, alinhamento, os quatro lados). */
    static final class Celula {
        Object valor;          // String, BigInteger, Double, Boolean, LocalDateTime ou null
        int fonte;
        int preenchimento;
        String horizontal;
        String vertical;
        boolean quebra;
        Lado esquerda;
        Lado direita;
        Lado cima;
        Lado baixo;
    }

    /** Uma regra de formatação condicional: tipo, formato diferencial ({@code dxf}) e fórmulas. */
    record Regra(String tipo, CTDxf dxf, List<String> formulas) {
    }

    /**
     * As regras de uma mesma área. As áreas de um {@code sqref} com várias faixas ficam na ordem do XML (o openpyxl
     * as guarda num {@code set}; o modelo só tem faixas únicas).
     */
    record Condicional(List<int[]> areas, List<Regra> regras) {
    }

    private static final Pattern REF = Pattern.compile("^\\$?([A-Z]{1,3})\\$?(\\d+)$");

    final String temaBruto;
    final Double larguraPadrao;
    final double alturaPadrao;
    final Map<Integer, CTCol> colunas = new HashMap<>();
    final Map<Integer, CTRow> linhas = new HashMap<>();
    final int maxLinha;
    final List<int[]> mesclagens = new ArrayList<>();
    final double[] margens;
    final String cabecalho;
    final String rodape;
    final List<Condicional> condicionais = new ArrayList<>();

    private final CTStylesheet estilos;
    private final Map<Long, Celula> celulas = new HashMap<>();

    private PlanilhaXlsx(XSSFWorkbook wb, XSSFSheet aba) throws IOException {
        estilos = wb.getStylesSource().getCTStylesheet();
        temaBruto = lerTema(wb.getTheme());
        CTWorksheet ws = aba.getCTWorksheet();

        CTSheetFormatPr fmt = ws.isSetSheetFormatPr() ? ws.getSheetFormatPr() : null;
        larguraPadrao = fmt != null && fmt.isSetDefaultColWidth() && fmt.getDefaultColWidth() != 0
                ? fmt.getDefaultColWidth() : null;
        alturaPadrao = fmt != null && fmt.getDefaultRowHeight() != 0 ? fmt.getDefaultRowHeight() : 15.0;
        for (CTCols cols : ws.getColsArray()) {
            for (CTCol col : cols.getColArray()) {
                colunas.put((int) col.getMin(), col);   // o openpyxl guarda pela primeira coluna do intervalo
            }
        }

        SharedStringsTable sst = wb.getSharedStringSource();
        CTNumFmt[] formatos = estilos.isSetNumFmts() ? estilos.getNumFmts().getNumFmtArray() : new CTNumFmt[0];
        int maior = 0;
        int linha = 0;
        for (CTRow row : ws.getSheetData().getRowArray()) {
            linha = row.isSetR() ? (int) row.getR() : linha + 1;
            linhas.put(linha, row);
            int coluna = 0;
            for (CTCell c : row.getCArray()) {
                if (c.isSetR()) {
                    Matcher m = REF.matcher(c.getR());
                    if (m.matches()) {
                        coluna = Constantes.coluna(m.group(1));
                    } else {
                        coluna++;
                    }
                } else {
                    coluna++;
                }
                Celula cel = estilo(c.isSetS() ? (int) c.getS() : 0);
                cel.valor = valor(c, sst, formatos);
                celulas.put(chave(linha, coluna), cel);
                maior = Math.max(maior, linha);
            }
        }

        if (ws.isSetMergeCells()) {
            for (CTMergeCell mc : ws.getMergeCells().getMergeCellArray()) {
                int[] f = faixa(mc.getRef());
                if (f != null) {
                    mesclar(f);
                    mesclagens.add(f);
                    maior = Math.max(maior, f[2]);
                }
            }
        }
        maxLinha = Math.max(1, maior);   // max_row do openpyxl: 1 sem células

        if (ws.isSetPageMargins()) {
            CTPageMargins pm = ws.getPageMargins();
            margens = new double[] {pm.getLeft(), pm.getRight(), pm.getTop(), pm.getBottom(), pm.getHeader(),
                pm.getFooter()};
        } else {
            margens = new double[] {0.75, 0.75, 1.0, 1.0, 0.5, 0.5};   // PageMargins() do openpyxl
        }
        String cab = null;
        String rod = null;
        if (ws.isSetHeaderFooter()) {
            cab = ws.getHeaderFooter().isSetOddHeader() ? ws.getHeaderFooter().getOddHeader() : null;
            rod = ws.getHeaderFooter().isSetOddFooter() ? ws.getHeaderFooter().getOddFooter() : null;
        }
        cabecalho = cab;
        rodape = rod;

        // o openpyxl agrupa as regras pela área (sqref), na ordem em que cada área aparece primeiro
        Map<String, Condicional> porArea = new LinkedHashMap<>();
        for (CTConditionalFormatting cf : ws.getConditionalFormattingArray()) {
            List<int[]> areas = new ArrayList<>();
            List<String> chaves = new ArrayList<>();
            for (Object ref : cf.getSqref()) {
                int[] f = faixa(String.valueOf(ref));
                if (f != null) {
                    areas.add(f);
                    chaves.add(f[0] + ":" + f[1] + ":" + f[2] + ":" + f[3]);
                }
            }
            chaves.sort(null);
            Condicional grupo = porArea.computeIfAbsent(String.join(" ", chaves),
                    k -> new Condicional(areas, new ArrayList<>()));
            for (CTCfRule regra : cf.getCfRuleArray()) {
                CTDxf dxf = regra.isSetDxfId() && estilos.isSetDxfs()
                        && regra.getDxfId() < estilos.getDxfs().sizeOfDxfArray()
                        ? estilos.getDxfs().getDxfArray((int) regra.getDxfId()) : null;
                grupo.regras().add(new Regra(regra.getType() == null ? "" : regra.getType().toString(), dxf,
                        List.of(regra.getFormulaArray())));
            }
        }
        condicionais.addAll(porArea.values());
    }

    /** Abre o arquivo e a aba; aba ausente é {@link IllegalArgumentException} (o {@code ValueError} do Python). */
    static PlanilhaXlsx ler(Path caminho, String folha) throws IOException {
        try (InputStream in = Files.newInputStream(caminho); XSSFWorkbook wb = new XSSFWorkbook(in)) {
            XSSFSheet aba = wb.getSheet(folha);
            if (aba == null) {
                throw new IllegalArgumentException("aba '" + folha + "' ausente em " + caminho.getFileName());
            }
            return new PlanilhaXlsx(wb, aba);
        }
    }

    private static String lerTema(ThemesTable tema) throws IOException {
        if (tema == null) {
            return "";
        }
        try (InputStream in = tema.getPackagePart().getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static long chave(int linha, int coluna) {
        return ((long) linha << 20) | coluna;
    }

    /** A célula (linha, coluna) como o openpyxl a entrega; a que não existe vem com o estilo padrão. */
    Celula celula(int linha, int coluna) {
        Celula c = celulas.get(chave(linha, coluna));
        return c != null ? c : padrao();
    }

    /** {@code "A1:B2"} -> {min_linha, min_coluna, max_linha, max_coluna}. */
    static int[] faixa(String ref) {
        String[] partes = ref.trim().split(":");
        Matcher a = REF.matcher(partes[0]);
        Matcher b = REF.matcher(partes[partes.length - 1]);
        if (partes.length > 2 || !a.matches() || !b.matches()) {
            return null;
        }
        int r1 = Integer.parseInt(a.group(2));
        int c1 = Constantes.coluna(a.group(1));
        int r2 = Integer.parseInt(b.group(2));
        int c2 = Constantes.coluna(b.group(1));
        return new int[] {Math.min(r1, r2), Math.min(c1, c2), Math.max(r1, r2), Math.max(c1, c2)};
    }

    // ------------------------------------------------------------------ mesclagens (MergedCellRange do openpyxl)

    private void mesclar(int[] f) {
        long ini = chave(f[0], f[1]);
        Celula canto = celulas.computeIfAbsent(ini, k -> padrao());
        Celula fim = celulas.get(chave(f[2], f[3]));
        if (fim != null) {
            canto.direita = canto.direita.mais(fim.direita);
            canto.baixo = canto.baixo.mais(fim.baixo);
        }
        for (int r = f[0]; r <= f[2]; r++) {
            for (int c = f[1]; c <= f[3]; c++) {
                if (r != f[0] || c != f[1]) {
                    celulas.put(chave(r, c), padrao());     // MergedCell: sem valor, estilo padrão
                }
            }
        }
        Lado cima = canto.cima;
        if (cima.estilo() != null) {
            for (int c = f[1]; c <= f[3]; c++) {
                Celula cel = celulas.get(chave(f[0], c));
                cel.cima = cel.cima.mais(cima);
            }
        }
        Lado esquerda = canto.esquerda;
        if (esquerda.estilo() != null) {
            for (int r = f[0]; r <= f[2]; r++) {
                Celula cel = celulas.get(chave(r, f[1]));
                cel.esquerda = cel.esquerda.mais(esquerda);
            }
        }
        Lado direita = canto.direita;
        if (direita.estilo() != null) {
            for (int r = f[0]; r <= f[2]; r++) {
                Celula cel = celulas.get(chave(r, f[3]));
                cel.direita = cel.direita.mais(direita);
            }
        }
        Lado baixo = canto.baixo;
        if (baixo.estilo() != null) {
            for (int c = f[1]; c <= f[3]; c++) {
                Celula cel = celulas.get(chave(f[2], c));
                cel.baixo = cel.baixo.mais(baixo);
            }
        }
    }

    // ------------------------------------------------------------------ estilos

    private Celula padrao() {
        Celula c = new Celula();
        c.fonte = 0;
        c.preenchimento = 0;
        lados(c, 0);
        return c;
    }

    private Celula estilo(int indiceXf) {
        CTXf[] xfs = estilos.getCellXfs() == null ? new CTXf[0] : estilos.getCellXfs().getXfArray();
        if (indiceXf >= xfs.length) {
            return padrao();
        }
        CTXf xf = xfs[indiceXf];
        Celula c = new Celula();
        c.fonte = (int) xf.getFontId();
        c.preenchimento = (int) xf.getFillId();
        lados(c, (int) xf.getBorderId());
        if (xf.isSetAlignment()) {
            CTCellAlignment al = xf.getAlignment();
            c.horizontal = al.isSetHorizontal() ? al.getHorizontal().toString() : null;
            c.vertical = al.isSetVertical() ? al.getVertical().toString() : null;
            c.quebra = al.isSetWrapText() && al.getWrapText();
        }
        return c;
    }

    private void lados(Celula c, int indiceBorda) {
        CTBorder[] bordas = estilos.getBorders() == null ? new CTBorder[0] : estilos.getBorders().getBorderArray();
        CTBorder b = indiceBorda < bordas.length ? bordas[indiceBorda] : null;
        c.esquerda = lado(b != null && b.isSetLeft() ? b.getLeft() : null);
        c.direita = lado(b != null && b.isSetRight() ? b.getRight() : null);
        c.cima = lado(b != null && b.isSetTop() ? b.getTop() : null);
        c.baixo = lado(b != null && b.isSetBottom() ? b.getBottom() : null);
    }

    private static Lado lado(CTBorderPr pr) {
        if (pr == null) {
            return Lado.VAZIO;
        }
        String estilo = pr.isSetStyle() ? pr.getStyle().toString() : null;
        if ("none".equals(estilo)) {
            estilo = null;
        }
        return new Lado(estilo, pr.isSetColor() ? cor(pr.getColor()) : null);
    }

    /** A cor do XML como o {@code Color} do openpyxl. */
    static Cor cor(CTColor c) {
        if (c == null) {
            return null;
        }
        double tint = c.isSetTint() ? c.getTint() : 0.0;
        if (c.isSetIndexed()) {
            return new Cor("indexed", null, c.getIndexed(), tint);
        }
        if (c.isSetTheme()) {
            return new Cor("theme", null, c.getTheme(), tint);
        }
        if (c.isSetAuto()) {
            return new Cor("auto", null, 0, tint);
        }
        if (c.isSetRgb()) {
            StringBuilder sb = new StringBuilder();
            for (byte x : c.getRgb()) {
                sb.append(String.format("%02X", x & 0xFF));
            }
            return new Cor("rgb", sb.toString(), 0, tint);
        }
        return new Cor("rgb", "00000000", 0, tint);
    }

    CTFont fonte(int indice) {
        CTFont[] fontes = estilos.getFonts() == null ? new CTFont[0] : estilos.getFonts().getFontArray();
        return indice < fontes.length ? fontes[indice] : null;
    }

    /** O preenchimento de padrão (tipo e cor da frente), ou {@code null} sem preenchimento. */
    CTPatternFill preenchimento(int indice) {
        CTFill[] fills = estilos.getFills() == null ? new CTFill[0] : estilos.getFills().getFillArray();
        if (indice >= fills.length || !fills[indice].isSetPatternFill()) {
            return null;
        }
        CTPatternFill pf = fills[indice].getPatternFill();
        if (!pf.isSetPatternType() || "none".equals(pf.getPatternType().toString())) {
            return null;
        }
        return pf;
    }

    // ------------------------------------------------------------------ valores

    private Object valor(CTCell c, SharedStringsTable sst, CTNumFmt[] formatos) {
        String t = c.isSetT() ? c.getT().toString() : "n";
        if (t.equals("inlineStr")) {
            return c.isSetIs() ? texto(c.getIs()) : null;
        }
        if (!c.isSetV()) {
            return null;
        }
        String v = c.getV();
        switch (t) {
            case "s":
                return sst.getItemAt(Integer.parseInt(v.trim())).getString();
            case "str":
            case "e":
                return v;
            case "b":
                return new BigInteger(v.trim()).signum() != 0;
            case "d":
                return LocalDateTime.parse(v.length() == 10 ? v + "T00:00:00" : v.replace("Z", ""));
            default:
                Object n = v.contains(".") || v.contains("E") || v.contains("e") ? (Object) Double.parseDouble(v)
                        : new BigInteger(v.trim());
                return data(c, formatos) ? deExcel(((Number) n).doubleValue()) : n;
        }
    }

    private static final Pattern TIRAR_FORMATO = Pattern.compile("\".*?\"|\\[(?!hh?\\]|mm?\\]|ss?\\])[^\\]]*\\]");
    private static final Pattern LETRA_DATA = Pattern.compile("(?<![_\\\\])[dmhysDMHYS]");

    /** {@code is_date_format} do openpyxl sobre o formato numérico do estilo da célula. */
    private boolean data(CTCell c, CTNumFmt[] formatos) {
        CTXf[] xfs = estilos.getCellXfs() == null ? new CTXf[0] : estilos.getCellXfs().getXfArray();
        int s = c.isSetS() ? (int) c.getS() : 0;
        if (s >= xfs.length) {
            return false;
        }
        String fmt = formatoDoId((int) xfs[s].getNumFmtId(), formatos);
        if (fmt == null) {
            return false;
        }
        fmt = TIRAR_FORMATO.matcher(fmt.split(";", -1)[0]).replaceAll("");
        return LETRA_DATA.matcher(fmt).find();
    }

    /** {@code from_excel} do openpyxl (época do Windows, com o dia 29/02/1900 que não existiu). */
    private static LocalDateTime deExcel(double valor) {
        double dia = Math.floor(valor);
        long ms = Math.round((valor - dia) * 86_400_000L);
        if (valor >= 0 && valor < 60) {
            dia += 1;
        }
        return LocalDateTime.of(1899, 12, 30, 0, 0).plusDays((long) dia).plusNanos(ms * 1_000_000L);
    }

    /** O texto de um {@code <is>} ou {@code <si>}: o texto simples e o de cada trecho formatado, juntos. */
    static String texto(CTRst rst) {
        StringBuilder sb = new StringBuilder();
        if (rst.isSetT()) {
            sb.append(rst.getT());
        }
        for (CTRElt r : rst.getRArray()) {
            if (r.getT() != null) {
                sb.append(r.getT());
            }
        }
        return sb.toString();
    }

    private static String formatoDoId(int id, CTNumFmt[] formatos) {
        for (CTNumFmt f : formatos) {
            if (f.getNumFmtId() == id) {
                return f.getFormatCode();
            }
        }
        return BuiltinFormats.getBuiltinFormat(id);
    }
}
