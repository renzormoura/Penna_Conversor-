package br.com.penna.nucleo.fichas;

import br.com.penna.nucleo.core.ComoPython;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.poi.ooxml.POIXMLException;
import org.apache.poi.openxml4j.exceptions.OpenXML4JRuntimeException;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTBooleanProperty;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTCol;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTDxf;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTFont;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTPatternFill;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTRow;

/**
 * O layout da aba OCI OFTALMOLOGIA ({@code penna.cards.template.Modelo}): geometria, estilos, mesclagens, realces,
 * seções e as listas do formulário. Lido do {@code .xlsx} com as regras do openpyxl (ver {@link PlanilhaXlsx}).
 *
 * <p>Diferença de propósito: o Python acha sozinho o modelo e o "original" (ao lado do executável, na raiz do projeto,
 * na pasta de trabalho); aqui quem chama passa os dois caminhos.
 */
public final class Modelo {

    /** Fonte de uma célula: nome, tamanho, negrito e itálico. */
    public record Fonte(String nome, double tamanho, boolean negrito, boolean italico) {
    }

    /** Alinhamento: horizontal e vertical (podem faltar) e quebra de texto. */
    public record Alinhamento(String horizontal, String vertical, boolean quebra) {
    }

    /** Um lado de borda: estilo ({@code thin}, {@code medium}...) e cor {@code #RRGGBB}. */
    public record Borda(String estilo, String cor) {
    }

    /** O que se desenha de uma célula; {@code bordas} na ordem left, right, top, bottom. */
    public record Celula(String valor, Fonte fonte, String corFonte, Alinhamento al, String fill,
            Map<String, Borda> bordas) {

        Celula comValor(String novo) {
            return new Celula(novo, fonte, corFonte, al, fill, bordas);
        }
    }

    /** Uma regra "contém texto": área, texto procurado (maiúsculo) e cor do realce. */
    public record Realce(int linha1, int coluna1, int linha2, int coluna2, String procurado, String cor) {
    }

    /** Um bloco do formulário: título e linhas. */
    public record Secao(String titulo, int inicio, int fim) {
    }

    /** Uma linha de lista do formulário e o código (procedimento de 9 dígitos ou CID). */
    public record LinhaCodigo(int linha, String codigo) {
    }

    private static final double MM = 72 / 2.54 * 0.1;
    private static final double[] A4 = {210 * MM, 297 * MM};   // reportlab: A4 = (210*mm, 297*mm), mm = cm*0.1
    private static final String D = Constantes.D;
    private static final Pattern CODIGO = Pattern.compile(
            "(" + D + "{2})\\.(" + D + "{2})\\.(" + D + "{2})\\.(" + D + "{3})-(" + D + ")");
    private static final Pattern CID = Pattern.compile("^[A-Z]" + D + "{2,3}$", Pattern.UNIX_LINES);
    private static final Pattern REF_SOBRESCRITA = Pattern.compile("^([A-Z]{1,2})" + D + "+$", Pattern.UNIX_LINES);
    private static final Pattern REF_CELULA = Pattern.compile("^([A-Z]+)(\\d+)$");
    private static final Pattern SEARCH = Pattern.compile("SEARCH\\(\"([^\"]*)\"");
    private static final Pattern CLR_SCHEME = Pattern.compile("<a:clrScheme.*?</a:clrScheme>", Pattern.DOTALL);
    private static final Pattern COR_TEMA = Pattern.compile(
            "<a:(dk1|lt1|dk2|lt2|accent[1-6]|hlink|folHlink)>.*?(?:lastClr|val)=\"([0-9A-Fa-f]{6})\"", Pattern.DOTALL);
    private static final Pattern ESCAPE_XML = Pattern.compile("_x([0-9A-Fa-f]{4})_");
    private static final Pattern PARTES = Pattern.compile("(&L(.+?))?(&C(.+?))?(&R(.+?))?$", Pattern.DOTALL);
    private static final Pattern FORMATO_CABECALHO = Pattern.compile(
            "&\"(.+)\"|&K([A-F0-9]{6})|&(" + Constantes.D + "+" + Constantes.S + "?)", Pattern.UNIX_LINES);
    private static final DateTimeFormatter AAAAMMDD = DateTimeFormatter.ofPattern("uuuuMMdd");

    private final Path caminho;
    private final int nc;
    private final boolean enxuto;
    private final Map<Integer, String> tema;
    private final Map<String, String> valoresOriginais = new LinkedHashMap<>();
    private final List<Double> larguras = new ArrayList<>();
    private final List<Double> xs = new ArrayList<>();
    private final List<Double> alturas = new ArrayList<>();
    private final List<Double> ys = new ArrayList<>();
    private final int linhasTotal;
    private final double[] margens;
    private final String cabecalhoCentro;
    private final String rodapeDireita;
    private final Map<Long, int[]> merges = new HashMap<>();
    private final TreeMap<Long, Celula> celulas = new TreeMap<>();
    private final int nColunas;
    private final List<Realce> condicionais = new ArrayList<>();
    private final List<Secao> secoes;
    private final double escala = 1.0;
    private List<int[]> paginas;
    private final List<LinhaCodigo> procLinhas = new ArrayList<>();
    private final List<LinhaCodigo> geralLinhas = new ArrayList<>();
    private final List<LinhaCodigo> cidEsq = new ArrayList<>();
    private final List<LinhaCodigo> cidDir = new ArrayList<>();

    /**
     * Lê o modelo. {@code enxuto} é o modelo limpo do projeto (sem a amostra); dele os textos com acento vêm do
     * {@code original} (pode ser {@code null}). Sem {@code enxuto} explícito, vale o nome do arquivo.
     */
    public static Modelo ler(Path caminho, Path original) throws IOException {
        return new Modelo(caminho, original, Constantes.NOME_TEMPLATE.equals(nome(caminho)), Constantes.FOLHA,
                Constantes.NC);
    }

    /** Como {@link #ler(Path, Path)}, dizendo se o modelo é o enxuto. */
    public static Modelo ler(Path caminho, Path original, boolean enxuto) throws IOException {
        return new Modelo(caminho, original, enxuto, Constantes.FOLHA, Constantes.NC);
    }

    /** O modelo de outra aba e de outra quantidade de colunas (o do prontuário), sem o "original". */
    public static Modelo ler(Path caminho, String folha, int colunas, boolean enxuto) throws IOException {
        return new Modelo(caminho, null, enxuto, folha, colunas);
    }

    private static String nome(Path p) {
        return p.getFileName() == null ? "" : p.getFileName().toString();
    }

    private Modelo(Path caminho, Path original, boolean enxuto, String folha, int colunas) throws IOException {
        this.caminho = caminho;
        this.nc = colunas;
        this.enxuto = enxuto;
        PlanilhaXlsx ws = PlanilhaXlsx.ler(caminho, folha);
        tema = lerTema(ws.temaBruto);
        if (enxuto && Constantes.FOLHA.equals(folha)) {
            carregarValoresOriginais(original);
        }

        // geometria
        double padrao = ws.larguraPadrao != null ? ws.larguraPadrao : 8.43;
        for (int i = 1; i <= nc; i++) {
            CTCol dim = ws.colunas.get(i);
            double larg = padrao;
            if (dim != null) {
                double w = dim.isSetWidth() ? dim.getWidth() : 13.0;   // DEFAULT_COLUMN_WIDTH do openpyxl
                if (w != 0) {
                    larg = w;
                }
            }
            boolean escondida = dim != null && dim.isSetHidden() && dim.getHidden();
            larguras.add(escondida ? 0.0 : Math.rint(larg * 7) * Constantes.PT_PX_COLUNA + Constantes.PAD_COLUNA);
        }
        xs.add(0.0);
        for (double l : larguras) {
            xs.add(xs.get(xs.size() - 1) + l);
        }
        for (int i = 1; i <= ws.maxLinha; i++) {
            CTRow dim = ws.linhas.get(i);
            if (dim != null && dim.isSetHidden() && dim.getHidden()) {
                alturas.add(0.0);
            } else {
                double h = dim != null && dim.isSetHt() && dim.getHt() != 0 ? dim.getHt() : ws.alturaPadrao;
                alturas.add(h * Constantes.FATOR_ALTURA);
            }
        }
        linhasTotal = alturas.size();
        ys.add(0.0);
        for (double a : alturas) {
            ys.add(ys.get(ys.size() - 1) + a);
        }

        margens = new double[6];
        for (int i = 0; i < 6; i++) {
            margens[i] = ws.margens[i] * 72;
        }
        cabecalhoCentro = parte(ws.cabecalho, 4);
        rodapeDireita = parte(ws.rodape, 6);

        for (int[] f : ws.mesclagens) {
            for (int r = f[0]; r <= f[2]; r++) {
                for (int c = f[1]; c <= f[3]; c++) {
                    merges.put(chave(r, c), f);
                }
            }
        }

        for (int r = 1; r <= linhasTotal; r++) {
            for (int c = 1; c <= nc; c++) {
                Celula info = lerCelula(ws, ws.celula(r, c));
                if (info != null) {
                    celulas.put(chave(r, c), info);
                }
            }
        }
        if (!enxuto) {
            esvaziarDadosDaAmostra();
        }

        int maior = Integer.MIN_VALUE;
        for (Map.Entry<Long, Celula> e : celulas.entrySet()) {
            Celula i = e.getValue();
            if (!i.valor().isEmpty() || i.fill() != null || !i.bordas().isEmpty()) {
                maior = Math.max(maior, (int) (e.getKey() & 0xFFFFF));
            }
        }
        for (int[] f : merges.values()) {
            maior = Math.max(maior, f[3]);
        }
        nColunas = Math.max(1, Math.min(nc, maior == Integer.MIN_VALUE ? nc : maior));

        carregarFormatosCondicionais(ws);
        secoes = calcularSecoes();
        paginas = List.of(new int[] {1, linhasTotal});

        for (int r = 36; r < 46; r++) {
            String cod = codigo(valor(r, 4));
            if (!cod.isEmpty()) {
                procLinhas.add(new LinhaCodigo(r, cod));
            }
        }
        for (int r : new int[] {52, 53}) {
            String cod = codigo(valor(r, 2));
            if (!cod.isEmpty()) {
                geralLinhas.add(new LinhaCodigo(r, cod));
            }
        }
        for (int r = 75; r < 104; r++) {
            String cod = ComoPython.upper(valor(r, 3));
            if (CID.matcher(cod).find()) {
                cidEsq.add(new LinhaCodigo(r, cod));
            }
            cod = ComoPython.upper(valor(r, 14));
            if (CID.matcher(cod).find()) {
                cidDir.add(new LinhaCodigo(r, cod));
            }
        }
    }

    static long chave(int linha, int coluna) {
        return ((long) linha << 20) | coluna;
    }

    // ------------------------------------------------------------------ leitura

    private static Map<Integer, String> lerTema(String bruto) {
        List<String> cores = new ArrayList<>();
        Matcher m = CLR_SCHEME.matcher(bruto);
        if (m.find()) {
            Matcher filho = COR_TEMA.matcher(m.group());
            while (filho.find()) {
                cores.add(filho.group(2).toUpperCase(java.util.Locale.ROOT));
            }
        }
        Map<Integer, String> t = new HashMap<>();
        for (int i = 0; i < Math.min(cores.size(), Constantes.TEMA_MAPA.length); i++) {
            t.put(Constantes.TEMA_MAPA[i], cores.get(i));
        }
        return t;
    }

    /** O texto de uma parte (grupo 2 = esquerda, 4 = centro, 6 = direita) do cabeçalho/rodapé, como o openpyxl. */
    private static String parte(String bruto, int grupo) {
        if (bruto == null || bruto.isEmpty()) {
            return "";
        }
        String texto = bruto;
        if (texto.contains("_x")) {
            Matcher e = ESCAPE_XML.matcher(texto);
            StringBuilder sb = new StringBuilder();
            while (e.find()) {
                e.appendReplacement(sb, Matcher.quoteReplacement(
                        String.valueOf((char) Integer.parseInt(e.group(1), 16))));
            }
            e.appendTail(sb);
            texto = sb.toString();
        }
        Matcher m = PARTES.matcher(texto);
        if (!m.lookingAt() || m.group(grupo) == null) {
            return "";
        }
        return FORMATO_CABECALHO.matcher(m.group(grupo)).replaceAll("");
    }

    private Celula lerCelula(PlanilhaXlsx ws, PlanilhaXlsx.Celula cel) {
        boolean temValor = cel.valor != null;
        Map<String, PlanilhaXlsx.Lado> lados = new LinkedHashMap<>();
        lados.put("left", cel.esquerda);
        lados.put("right", cel.direita);
        lados.put("top", cel.cima);
        lados.put("bottom", cel.baixo);
        boolean temBorda = lados.values().stream().anyMatch(l -> l.estilo() != null && !l.estilo().isEmpty());
        CTPatternFill fill = ws.preenchimento(cel.preenchimento);
        boolean temFill = fill != null;
        if (!(temValor || temBorda || temFill)) {
            return null;
        }
        CTFont f = ws.fonte(cel.fonte);
        String nome = f != null && f.sizeOfNameArray() > 0 ? f.getNameArray(0).getVal() : null;
        double tamanho = f != null && f.sizeOfSzArray() > 0 ? f.getSzArray(0).getVal() : 0;
        Fonte fonte = new Fonte(nome == null || nome.isEmpty() ? "Calibri" : nome, tamanho == 0 ? 11.0 : tamanho,
                f != null && f.sizeOfBArray() > 0 && ligado(f.getBArray(0)),
                f != null && f.sizeOfIArray() > 0 && ligado(f.getIArray(0)));
        String corFonte = f != null && f.sizeOfColorArray() > 0 ? cor(PlanilhaXlsx.cor(f.getColorArray(0))) : null;
        String corFill = null;
        if (temFill) {
            corFill = cor(fill.isSetFgColor() ? PlanilhaXlsx.cor(fill.getFgColor()) : PlanilhaXlsx.Cor.PRETO);
        }
        Map<String, Borda> bordas = new LinkedHashMap<>();
        for (Map.Entry<String, PlanilhaXlsx.Lado> e : lados.entrySet()) {
            PlanilhaXlsx.Lado l = e.getValue();
            if (l.estilo() != null && !l.estilo().isEmpty()) {
                String c = cor(l.cor());
                bordas.put(e.getKey(), new Borda(l.estilo(), c != null ? c : "#000000"));
            }
        }
        if (!temValor && bordas.isEmpty() && corFill == null) {
            return null;
        }
        return new Celula(temValor ? strValor(cel.valor) : "", fonte, corFonte != null ? corFonte : "#000000",
                new Alinhamento(cel.horizontal, cel.vertical, cel.quebra), corFill,
                Collections.unmodifiableMap(bordas));
    }

    private static boolean ligado(CTBooleanProperty p) {
        return !p.isSetVal() || p.getVal();
    }

    private static String strValor(Object valor) {
        if (valor instanceof LocalDateTime d) {
            return TextoFicha.formatarData(d.format(AAAAMMDD));
        }
        if (valor instanceof LocalDate d) {
            return TextoFicha.formatarData(d.format(AAAAMMDD));
        }
        return TextoFicha.valorTexto(valor);
    }

    /** {@code _cor} do Python: {@code #RRGGBB} ou {@code null}. */
    private String cor(PlanilhaXlsx.Cor c) {
        if (c == null) {
            return null;
        }
        switch (c.tipo()) {
            case "rgb":
                String v = c.rgb();
                return "#" + v.substring(Math.max(0, v.length() - 6)).toUpperCase(java.util.Locale.ROOT);
            case "theme":
                String hexa = tema.get((int) c.indice());
                return hexa == null || hexa.isEmpty() ? null : aplicarTint("#" + hexa, c.tint());
            case "indexed":
                return c.indice() == 64 || c.indice() == 65 ? "#000000" : null;
            default:
                return null;
        }
    }

    static String aplicarTint(String hexa, double t) {
        int[] v = new int[3];
        for (int i = 0; i < 3; i++) {
            int x = Integer.parseInt(hexa.substring(1 + 2 * i, 3 + 2 * i), 16);
            v[i] = t >= 0 ? (int) (x + (255 - x) * t) : (int) (x * (1 + t));
        }
        return String.format("#%02X%02X%02X", v[0], v[1], v[2]);
    }

    private void carregarValoresOriginais(Path origem) {
        if (origem == null || origem.equals(caminho)) {
            return;
        }
        PlanilhaXlsx ws;
        try {
            ws = PlanilhaXlsx.ler(origem, Constantes.FOLHA);
        } catch (IOException | IllegalArgumentException | POIXMLException | OpenXML4JRuntimeException e) {
            return;   // modelo original ilegível ou sem a aba: segue só com o enxuto
        }
        Object c5 = ws.celula(5, 3).valor;
        if (verdadeiro(c5)) {
            valoresOriginais.put("C5", TextoFicha.str(c5));
        }
        for (int r = 36; r < 46; r++) {
            Object v = ws.celula(r, 4).valor;
            if (verdadeiro(v)) {
                valoresOriginais.put("D" + r, TextoFicha.str(v));
            }
        }
        for (int r = 36; r < 46; r++) {
            Object v = ws.celula(r, 3).valor;
            if (verdadeiro(v)) {
                valoresOriginais.put("C" + r, TextoFicha.str(v));
            }
        }
    }

    /** Verdade do Python para um valor de célula. */
    private static boolean verdadeiro(Object v) {
        if (v == null) {
            return false;
        }
        if (v instanceof String s) {
            return !s.isEmpty();
        }
        if (v instanceof Boolean b) {
            return b;
        }
        if (v instanceof Double d) {
            return d != 0.0;
        }
        if (v instanceof java.math.BigInteger b) {
            return b.signum() != 0;
        }
        return true;
    }

    private void esvaziarDadosDaAmostra() {
        for (String ref : Constantes.CELULAS_DADOS) {
            Matcher m = REF_CELULA.matcher(ref);
            if (m.matches()) {
                long k = chave(Integer.parseInt(m.group(2)), Constantes.coluna(m.group(1)));
                Celula info = celulas.get(k);
                if (info != null) {
                    celulas.put(k, info.comValor(""));
                }
            }
        }
        for (int r = 36; r < 46; r++) {
            Celula info = celulas.get(chave(r, 2));
            if (info != null) {
                celulas.put(chave(r, 2), info.comValor("(       )"));
            }
        }
    }

    private String corDxf(CTDxf dxf) {
        if (dxf == null || !dxf.isSetFill() || !dxf.getFill().isSetPatternFill()) {
            return null;
        }
        CTPatternFill f = dxf.getFill().getPatternFill();
        PlanilhaXlsx.Cor[] cores = {
            f.isSetBgColor() ? PlanilhaXlsx.cor(f.getBgColor()) : null,
            f.isSetFgColor() ? PlanilhaXlsx.cor(f.getFgColor()) : null,
        };
        for (PlanilhaXlsx.Cor c : cores) {
            if (c != null && Set.of("rgb", "theme", "indexed").contains(c.tipo())) {
                String v = cor(c);
                if (v != null && !v.isEmpty() && !v.equals("#000000")) {
                    return v;
                }
            }
        }
        return null;
    }

    private void carregarFormatosCondicionais(PlanilhaXlsx ws) {
        for (PlanilhaXlsx.Condicional area : ws.condicionais) {
            for (PlanilhaXlsx.Regra regra : area.regras()) {
                if (!"containsText".equals(regra.tipo()) || regra.dxf() == null) {
                    continue;
                }
                String c = corDxf(regra.dxf());
                if (c == null) {
                    continue;
                }
                String procurado = "";
                for (String termo : regra.formulas()) {
                    Matcher m = SEARCH.matcher(termo);
                    if (m.find()) {
                        procurado = TextoFicha.valorTexto(m.group(1));
                        break;
                    }
                }
                if (procurado.isEmpty()) {
                    continue;
                }
                for (int[] f : area.areas()) {
                    condicionais.add(new Realce(f[0], f[1], f[2], f[3], ComoPython.upper(procurado), c));
                }
            }
        }
    }

    private List<Secao> calcularSecoes() {
        List<int[]> linhas = new ArrayList<>();
        List<String> titulos = new ArrayList<>();
        for (int linha = 1; linha <= linhasTotal; linha++) {
            for (int coluna = 1; coluna < 4; coluna++) {
                Celula info = celulas.get(chave(linha, coluna));
                if (info == null) {
                    continue;
                }
                String texto = ComoPython.strip(info.valor());
                if (texto.isEmpty()) {
                    continue;
                }
                String alto = ComoPython.upper(texto);
                if (Constantes.TITULOS_SECAO.stream().anyMatch(alto::startsWith)
                        && titulos.stream().noneMatch(texto::startsWith)) {
                    linhas.add(new int[] {linha});
                    titulos.add(texto);
                    break;
                }
            }
        }
        List<Secao> s = new ArrayList<>();
        for (int i = 0; i < titulos.size(); i++) {
            int fim = i + 1 < titulos.size() ? linhas.get(i + 1)[0] - 1 : linhasTotal;
            s.add(new Secao(titulos.get(i), linhas.get(i)[0], fim));
        }
        return Collections.unmodifiableList(s);
    }

    private static String codigo(String texto) {
        Matcher m = CODIGO.matcher(texto == null ? "" : texto);
        if (!m.find()) {
            return "";
        }
        String s = m.group(1) + m.group(2) + m.group(3) + m.group(4) + m.group(5);
        return s.substring(0, Math.min(9, s.length()));
    }

    // ------------------------------------------------------------------ consultas

    /** Cor de realce para o texto da célula, se alguma regra condicional casar. */
    public String realceCondicional(int linha, int coluna, String texto) {
        if (texto == null || texto.isEmpty() || condicionais.isEmpty()) {
            return null;
        }
        String alvo = ComoPython.upper(texto);
        for (Realce r : condicionais) {
            if (r.linha1() <= linha && linha <= r.linha2() && r.coluna1() <= coluna && coluna <= r.coluna2()
                    && alvo.contains(r.procurado())) {
                return r.cor();
            }
        }
        return null;
    }

    /** Altura (unidades do modelo) das linhas que saem na ficha. */
    public double alturaVisivel(Set<Integer> ocultar) {
        double soma = 0;
        for (int i = 0; i < alturas.size(); i++) {
            double alt = alturas.get(i);
            if (alt > 0 && !ocultar.contains(i + 1)) {
                soma += alt;
            }
        }
        return soma;
    }

    /** O valor (texto) da célula, ou vazio. */
    public String valor(int linha, int coluna) {
        Celula c = celulas.get(chave(linha, coluna));
        return c != null ? c.valor() : "";
    }

    /** A célula (linha, coluna) com valor ou estilo, ou {@code null}. */
    public Celula celula(int linha, int coluna) {
        return celulas.get(chave(linha, coluna));
    }

    /** Célula âncora {linha, coluna} da mesclagem que contém (linha, coluna). */
    public int[] ancre(int linha, int coluna) {
        int[] f = merges.get(chave(linha, coluna));
        return f != null ? new int[] {f[0], f[1]} : new int[] {linha, coluna};
    }

    /** A mesclagem {r1, c1, r2, c2} que contém (linha, coluna), ou {@code null}. */
    public int[] mesclagem(int linha, int coluna) {
        int[] f = merges.get(chave(linha, coluna));
        return f == null ? null : f.clone();
    }

    public double larguraTotal() {
        return xs.get(xs.size() - 1);
    }

    /** Maior coluna a desenhar: a usada no modelo e as das sobrescritas. */
    public int colunasPara(Iterable<String> sobrescritas) {
        int ultima = nColunas;
        for (String ref : sobrescritas) {
            Matcher m = REF_SOBRESCRITA.matcher(ref);
            if (m.find()) {
                ultima = Math.max(ultima, Constantes.coluna(m.group(1)));
            }
        }
        return Math.min(ultima, nc);
    }

    public double alturaIntervalo(int r1, int r2) {
        int a = Math.max(1, r1);
        int b = Math.min(linhasTotal, r2);
        return ys.get(b) - ys.get(a - 1);
    }

    /** O texto do modelo "original" (com acentos) de uma célula ({@code C5}, {@code D36}...), ou {@code null}. */
    public String valorOriginal(String ref) {
        return valoresOriginais.get(ref);
    }

    // ------------------------------------------------------------------ leitura dos campos

    public Path caminho() {
        return caminho;
    }

    public boolean enxuto() {
        return enxuto;
    }

    public int nc() {
        return nc;
    }

    public int nColunas() {
        return nColunas;
    }

    public int linhasTotal() {
        return linhasTotal;
    }

    public List<Double> larguras() {
        return Collections.unmodifiableList(larguras);
    }

    public List<Double> xs() {
        return Collections.unmodifiableList(xs);
    }

    public List<Double> alturas() {
        return Collections.unmodifiableList(alturas);
    }

    public List<Double> ys() {
        return Collections.unmodifiableList(ys);
    }

    /** Margens esquerda, direita, topo, base, cabeçalho e rodapé, em pontos. */
    public double[] margens() {
        return margens.clone();
    }

    public double margemEsq() {
        return margens[0];
    }

    public double margemDir() {
        return margens[1];
    }

    public double margemTopo() {
        return margens[2];
    }

    public double margemBase() {
        return margens[3];
    }

    public double altCabecalho() {
        return margens[4];
    }

    public double altRodape() {
        return margens[5];
    }

    /** A folha A4 retrato, em pontos. */
    public double[] pagina() {
        return A4.clone();
    }

    public String cabecalhoCentro() {
        return cabecalhoCentro;
    }

    public String rodapeDireita() {
        return rodapeDireita;
    }

    /** As cores do tema por índice, em ordem. */
    public Map<Integer, String> tema() {
        return Collections.unmodifiableMap(new TreeMap<>(tema));
    }

    public Map<String, String> valoresOriginais() {
        return Collections.unmodifiableMap(valoresOriginais);
    }

    /** As mesclagens célula a célula: {linha, coluna, r1, c1, r2, c2}, em ordem. */
    public List<int[]> merges() {
        TreeSet<Long> chaves = new TreeSet<>(merges.keySet());
        List<int[]> l = new ArrayList<>();
        for (long k : chaves) {
            int[] f = merges.get(k);
            l.add(new int[] {(int) (k >> 20), (int) (k & 0xFFFFF), f[0], f[1], f[2], f[3]});
        }
        return l;
    }

    /** As células com valor ou estilo, por linha e coluna: {linha, coluna} -> célula. */
    public Map<int[], Celula> celulasEmOrdem() {
        Map<int[], Celula> m = new LinkedHashMap<>();
        for (Map.Entry<Long, Celula> e : celulas.entrySet()) {
            long k = e.getKey();
            m.put(new int[] {(int) (k >> 20), (int) (k & 0xFFFFF)}, e.getValue());
        }
        return m;
    }

    public List<Realce> condicionais() {
        return Collections.unmodifiableList(condicionais);
    }

    public List<Secao> secoes() {
        return secoes;
    }

    public List<int[]> paginas() {
        return paginas;
    }

    /** Troca os intervalos de linhas de cada página (o prontuário tem duas: frente e verso). */
    public void paginas(List<int[]> intervalos) {
        paginas = List.copyOf(intervalos);
    }

    public List<LinhaCodigo> procLinhas() {
        return Collections.unmodifiableList(procLinhas);
    }

    public List<LinhaCodigo> geralLinhas() {
        return Collections.unmodifiableList(geralLinhas);
    }

    public List<LinhaCodigo> cidEsq() {
        return Collections.unmodifiableList(cidEsq);
    }

    public List<LinhaCodigo> cidDir() {
        return Collections.unmodifiableList(cidDir);
    }

    public double escala() {
        return escala;
    }
}
