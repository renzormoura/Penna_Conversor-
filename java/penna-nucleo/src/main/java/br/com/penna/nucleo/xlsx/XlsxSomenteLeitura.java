package br.com.penna.nucleo.xlsx;

import br.com.penna.nucleo.core.ComoPython;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Um {@code .xlsx} lido como o {@code openpyxl.load_workbook(read_only=True, data_only=True)} lê: o manifesto, os
 * estilos (só para saber quais são de data e de duração), os textos compartilhados, as abas com a dimensão de cada uma
 * e, sob demanda, as linhas de uma aba ({@code iter_rows(values_only=True)}).
 *
 * <p>Os valores vêm como o Python os teria: {@link String}, {@link BigInteger}, {@link Double}, {@link Boolean},
 * {@link LocalDateTime} ou {@link LocalDate}; hora e duração ({@code time} e {@code timedelta}) já vêm como o
 * {@code str()} do Python, porque só o texto delas importa.
 */
public final class XlsxSomenteLeitura implements Closeable {

    public static final String MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    public static final String REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final Set<String> FORMATOS = Set.of(".xlsx", ".xlsm", ".xltx", ".xltm");
    private static final Set<String> TIPOS_PASTA = Set.of(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml",
            "application/vnd.ms-excel.sheet.macroEnabled.main+xml",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.template.main+xml",
            "application/vnd.ms-excel.template.macroEnabled.main+xml");
    private static final String TIPO_TEXTOS =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml";
    private static final LocalDateTime EPOCA_WINDOWS = LocalDateTime.of(1899, 12, 30, 0, 0);
    private static final LocalDateTime EPOCA_MAC = LocalDateTime.of(1904, 1, 1, 0, 0);

    /** Uma aba: o nome e o arquivo dela no zip; a dimensão (mín. coluna, mín. linha, máx. coluna, máx. linha). */
    public record Aba(String nome, String caminho, Integer[] dimensao) {
    }

    private final ZipFile zip;
    private final List<Aba> abas = new ArrayList<>();
    private final List<String> textos = new ArrayList<>();
    private final Set<Integer> datas = new HashSet<>();
    private final Set<Integer> duracoes = new HashSet<>();
    private LocalDateTime epoca = EPOCA_WINDOWS;

    private XlsxSomenteLeitura(ZipFile zip) {
        this.zip = zip;
    }

    /**
     * Abre o arquivo como o {@code load_workbook}: confere a extensão, lê o manifesto, os textos, a pasta, os estilos
     * e a dimensão de cada aba.
     *
     * @throws FormatoNaoSuportadoException extensão que o openpyxl recusa
     * @throws IOException arquivo que não existe, que não é zip, ou parte que falta ou não é XML
     */
    public static XlsxSomenteLeitura abrir(Path caminho) throws IOException {
        String nome = caminho.getFileName() == null ? "" : caminho.getFileName().toString();
        if (!FORMATOS.contains(extensao(nome))) {
            throw new FormatoNaoSuportadoException("o openpyxl não abre arquivos " + extensao(nome));
        }
        return abrirSemConferirExtensao(caminho);
    }

    /**
     * Abre o arquivo como o pandas o entrega ao openpyxl: pelo conteúdo, sem olhar a extensão (um {@code .xls} que na
     * verdade é {@code .xlsx} abre).
     */
    public static XlsxSomenteLeitura abrirSemConferirExtensao(Path caminho) throws IOException {
        ZipFile zip = new ZipFile(caminho.toFile());
        XlsxSomenteLeitura x = new XlsxSomenteLeitura(zip);
        try {
            x.carregar();
        } catch (IOException | RuntimeException e) {  // permitido: IllegalCatch - fecha o zip e repassa o erro
            zip.close();
            throw e;
        }
        return x;
    }

    /** O {@code os.path.splitext(nome)[-1].lower()} do Python. */
    public static String extensao(String nome) {
        int barra = Math.max(nome.lastIndexOf('/'), nome.lastIndexOf('\\'));
        int ponto = nome.lastIndexOf('.');
        if (ponto <= barra + 1) {
            return "";
        }
        // pontos no começo do nome não contam (".xlsx" não tem extensão)
        for (int i = barra + 1; i < ponto; i++) {
            if (nome.charAt(i) != '.') {
                return nome.substring(ponto).toLowerCase(Locale.ROOT);
            }
        }
        return "";
    }

    @Override
    public void close() throws IOException {
        zip.close();
    }

    public List<Aba> abas() {
        return abas;
    }

    // ------------------------------------------------------------------ carga

    private void carregar() throws IOException {
        No manifesto = arvore("[Content_Types].xml");
        String pasta = null;
        String arquivoTextos = null;
        for (No o : manifesto.filhos) {
            if (o.local.equals("Override")) {
                String tipo = o.atributo("ContentType");
                String parte = o.atributo("PartName");
                if (parte == null) {
                    continue;
                }
                if (TIPO_TEXTOS.equals(tipo) && arquivoTextos == null) {
                    arquivoTextos = parte.substring(1);
                }
                if (TIPOS_PASTA.contains(tipo) && pasta == null) {
                    pasta = parte.substring(1);
                }
            }
        }
        if (arquivoTextos != null) {
            lerTextos(arquivoTextos);
        }
        if (pasta == null) {
            throw new IOException("File contains no valid workbook part");
        }
        lerPasta(pasta);
        lerEstilos();
    }

    private void lerTextos(String arquivo) throws IOException {
        for (No si : arvore(arquivo).todos("si")) {
            textos.add(conteudo(si).replace("x005F_", ""));
        }
    }

    /** {@code Text.content}: o {@code <t>} e o {@code <t>} de cada {@code <r>}, juntos (a fonética fica de fora). */
    static String conteudo(No texto) {
        StringBuilder sb = new StringBuilder();
        No simples = null;
        for (No f : texto.filhos) {
            if (f.local.equals("t")) {
                simples = f;
            }
        }
        if (simples != null && simples.texto != null) {
            sb.append(simples.texto);
        }
        for (No r : texto.filhos) {
            if (r.local.equals("r")) {
                No t = null;
                for (No f : r.filhos) {
                    if (f.local.equals("t")) {
                        t = f;
                    }
                }
                if (t != null && t.texto != null) {
                    sb.append(t.texto);
                }
            }
        }
        return sb.toString();
    }

    private void lerPasta(String arquivo) throws IOException {
        No pasta = arvore(arquivo);
        for (No pr : pasta.filhos) {
            if (pr.local.equals("workbookPr") && verdadeiro(pr.atributo("date1904"))) {
                epoca = EPOCA_MAC;
            }
        }
        int barra = arquivo.lastIndexOf('/');
        String dir = barra < 0 ? "" : arquivo.substring(0, barra);
        String rels = (dir.isEmpty() ? "" : dir + "/") + "_rels/" + arquivo.substring(barra + 1) + ".rels";
        Map<String, String> alvos = new LinkedHashMap<>();
        Set<String> graficos = new HashSet<>();
        if (zip.getEntry(rels) != null) {
            // get_dependents: o destino relativo é relativo à pasta acima de _rels (a da própria pasta de trabalho)
            for (No r : arvore(rels).filhos) {
                String alvo = r.atributo("Target");
                if (alvo == null || "External".equals(r.atributo("TargetMode"))) {
                    continue;
                }
                alvos.put(r.atributo("Id"), alvo.startsWith("/") ? alvo.substring(1) : normalizar(dir, alvo));
                if (r.atributo("Type") != null && r.atributo("Type").contains("chartsheet")) {
                    graficos.add(r.atributo("Id"));
                }
            }
        }
        for (No folhas : pasta.filhos) {
            if (!folhas.local.equals("sheets")) {
                continue;
            }
            for (No s : folhas.filhos) {
                if (!s.local.equals("sheet")) {
                    continue;
                }
                String alvo = alvos.get(s.atributo(REL, "id"));
                if (alvo == null || zip.getEntry(alvo) == null || graficos.contains(s.atributo(REL, "id"))) {
                    continue;  // read_worksheets: aba sem arquivo no zip ou de gráfico (chartsheet) não é planilha
                }
                abas.add(new Aba(s.atributo("name"), alvo, dimensao(alvo)));
            }
        }
    }

    private static String normalizar(String base, String alvo) {
        List<String> partes = new ArrayList<>();
        for (String p : ((base.isEmpty() ? "" : base + "/") + alvo).split("/", -1)) {
            if (p.isEmpty() || p.equals(".")) {
                continue;
            }
            if (p.equals("..") && !partes.isEmpty() && !partes.get(partes.size() - 1).equals("..")) {
                partes.remove(partes.size() - 1);
            } else {
                partes.add(p);
            }
        }
        return String.join("/", partes);
    }

    /** O {@code Bool} do openpyxl: {@code "false"}, {@code "f"} e {@code "0"} são falso; outro texto não vazio, não. */
    static boolean verdadeiro(String v) {
        return v != null && !v.isEmpty() && !v.equals("false") && !v.equals("f") && !v.equals("0");
    }

    private void lerEstilos() throws IOException {
        if (zip.getEntry("xl/styles.xml") == null) {
            return;
        }
        No estilos = arvore("xl/styles.xml");
        Map<Integer, String> proprios = new LinkedHashMap<>();
        List<Integer> xfs = new ArrayList<>();
        for (No f : estilos.filhos) {
            if (f.local.equals("numFmts")) {
                for (No n : f.filhos) {
                    if (n.local.equals("numFmt")) {
                        proprios.put(ComoPython.paraInt(n.atributo("numFmtId")).intValueExact(), n.atributo("formatCode"));
                    }
                }
            } else if (f.local.equals("cellXfs")) {
                for (No xf : f.filhos) {
                    if (xf.local.equals("xf")) {
                        String id = xf.atributo("numFmtId");
                        xfs.add(id == null ? 0 : ComoPython.paraInt(id).intValueExact());
                    }
                }
            }
        }
        for (int i = 0; i < xfs.size(); i++) {
            String fmt = proprios.containsKey(xfs.get(i)) ? proprios.get(xfs.get(i)) : FormatosNumericos.EMBUTIDOS
                    .get(xfs.get(i));
            if (FormatosNumericos.ehData(fmt)) {
                datas.add(i);
            }
            if (FormatosNumericos.ehDuracao(fmt)) {
                duracoes.add(i);
            }
        }
    }

    /** {@code parse_dimensions}: o {@code <dimension ref>} antes do fim do {@code <sheetData>}, se houver. */
    private Integer[] dimensao(String arquivo) throws IOException {
        try (InputStream in = zip.getInputStream(entrada(arquivo))) {
            XMLStreamReader x = Xml.leitor(in);
            try {
                while (x.hasNext()) {
                    if (x.next() == XMLStreamConstants.END_ELEMENT) {
                        if (MAIN.equals(x.getNamespaceURI()) && x.getLocalName().equals("sheetData")) {
                            return null;
                        }
                    } else if (x.getEventType() == XMLStreamConstants.START_ELEMENT
                            && MAIN.equals(x.getNamespaceURI()) && x.getLocalName().equals("dimension")) {
                        String ref = x.getAttributeValue(null, "ref");
                        // fim do elemento: o lxml só entrega o dimension inteiro
                        Xml.pular(x);
                        return Intervalos.limites(ref);
                    }
                }
                return null;
            } finally {
                x.close();
            }
        } catch (XMLStreamException e) {
            throw new XmlInvalidoException(arquivo, e);
        }
    }

    // ------------------------------------------------------------------ linhas

    /**
     * {@code ws.iter_rows(min_row=1, max_row=..., values_only=True)} entregando cada linha ao consumidor, que devolve
     * {@code false} para parar (o gerador do Python deixa de ser lido).
     *
     * @param maxLinha {@code null}: a da dimensão da aba
     */
    public void linhas(Aba aba, Integer maxLinha, Predicate<List<Object>> consumidor) throws IOException {
        linhas(aba, maxLinha, false, consumidor);
    }

    /**
     * Como {@link #linhas(Aba, Integer, Predicate)}, mas na leitura do pandas ({@code pandas=true}): a dimensão da aba
     * é descartada ({@code reset_dimensions}) e a célula de erro vem como {@link CelulaErro#ERRO} (o pandas a troca
     * por {@code NaN}).
     */
    public void linhas(Aba aba, Integer maxLinha, boolean pandas, Predicate<List<Object>> consumidor)
            throws IOException {
        Integer maxCol = aba.dimensao() == null || pandas ? null : aba.dimensao()[2];
        Integer maxRow = maxLinha != null ? maxLinha : aba.dimensao() == null || pandas ? null : aba.dimensao()[3];
        List<Object> vazia = new ArrayList<>();
        if (maxCol != null) {
            for (int i = 0; i < maxCol; i++) {
                vazia.add(null);
            }
        }
        int contador = 1;
        int idx = 1;
        try (InputStream in = zip.getInputStream(entrada(aba.caminho()))) {
            XMLStreamReader x = Xml.leitor(in);
            try {
                int linhaAtual = 0;
                while (x.hasNext()) {
                    if (x.next() != XMLStreamConstants.START_ELEMENT || !MAIN.equals(x.getNamespaceURI())
                            || !x.getLocalName().equals("row")) {
                        continue;
                    }
                    No row = No.ler(x);
                    linhaAtual = numeroDaLinha(row, linhaAtual);
                    List<Celula> celulas = new ArrayList<>();
                    int coluna = 0;
                    for (No c : row.filhos) {
                        Celula cel = celula(c, coluna, pandas);
                        coluna = cel.coluna;
                        celulas.add(cel);
                    }
                    idx = linhaAtual;
                    if (maxRow != null && idx > maxRow) {
                        break;
                    }
                    for (; contador < idx; contador++) {
                        if (!consumidor.test(vazia)) {
                            return;
                        }
                    }
                    if (contador <= idx) {
                        contador++;
                        if (!consumidor.test(linha(celulas, maxCol))) {
                            return;
                        }
                    }
                }
            } finally {
                x.close();
            }
        } catch (XMLStreamException e) {
            throw new XmlInvalidoException(aba.caminho(), e);
        }
        if (maxRow != null && maxRow < idx) {
            for (; contador <= maxRow; contador++) {
                if (!consumidor.test(vazia)) {
                    return;
                }
            }
        }
    }

    private static int numeroDaLinha(No row, int anterior) {
        String r = row.atributo("r");
        if (r == null) {
            return anterior + 1;
        }
        try {
            return ComoPython.paraInt(r).intValueExact();
        } catch (NumberFormatException e) {
            double v = Numeros.flutuante(r);
            if (v == Math.rint(v) && !Double.isInfinite(v)) {
                return (int) v;
            }
            throw new IllegalArgumentException(r + " is not a valid row number", e);
        }
    }

    /** {@code _get_row}: a linha com uma posição por coluna (até a última célula, ou até a da dimensão). */
    private static List<Object> linha(List<Celula> celulas, Integer maxCol) {
        if (celulas.isEmpty() && maxCol == null) {
            return List.of();
        }
        int max = maxCol != null ? maxCol : celulas.get(celulas.size() - 1).coluna;
        List<Object> nova = new ArrayList<>();
        for (int i = 0; i < max; i++) {
            nova.add(null);
        }
        for (Celula c : celulas) {
            if (c.coluna >= 1 && c.coluna <= max) {
                nova.set(c.coluna - 1, c.valor);
            }
        }
        return nova;
    }

    private record Celula(int coluna, Object valor) {
    }

    /** {@code parse_cell} com {@code data_only}: o valor guardado, convertido pelo tipo e pelo estilo da célula. */
    private Celula celula(No c, int colunaAnterior, boolean pandas) {
        String tipo = c.atributo("t") == null ? "n" : c.atributo("t");
        String ref = c.atributo("r");
        String estilo = c.atributo("s");
        // style_id = element.get('s', 0): sem "s" vale 0; "s" vazio fica "" e não é estilo de data nenhum
        int idEstilo = estilo == null || estilo.isEmpty() ? 0 : ComoPython.paraInt(estilo).intValueExact();
        boolean temEstilo = estilo == null || !estilo.isEmpty();
        String valor = null;
        if (!tipo.equals("inlineStr")) {
            No v = c.filho(MAIN, "v");
            valor = v == null || v.texto == null || v.texto.isEmpty() ? null : v.texto;
        }
        int coluna;
        if (ref != null && !ref.isEmpty()) {
            coluna = Intervalos.colunaDaCoordenada(ref);
        } else {
            coluna = colunaAnterior + 1;
        }
        Object resultado = valor;
        if (valor != null) {
            switch (tipo) {
                case "n" -> {
                    Object n = Numeros.doTexto(valor);
                    resultado = temEstilo && datas.contains(idEstilo)
                            ? DatasExcel.deExcel(n, epoca, duracoes.contains(idEstilo), epoca == EPOCA_WINDOWS) : n;
                    if (pandas && DatasExcel.ERRO_DE_VALOR.equals(resultado)) {  // a data fora dos limites vira célula de erro
                        resultado = CelulaErro.ERRO;
                    }
                }
                case "s" -> {
                    int i = ComoPython.paraInt(valor).intValueExact();
                    resultado = textos.get(i < 0 ? i + textos.size() : i);
                }
                case "b" -> resultado = ComoPython.paraInt(valor).signum() != 0;
                case "d" -> resultado = DatasExcel.deIso(valor);
                case "e" -> resultado = pandas ? CelulaErro.ERRO : valor;
                default -> resultado = valor;
            }
        } else if (tipo.equals("inlineStr")) {
            No is = c.filho(MAIN, "is");
            resultado = is == null ? null : conteudo(is);
        }
        return new Celula(coluna, resultado);
    }

    // ------------------------------------------------------------------ XML

    private ZipEntry entrada(String nome) throws IOException {
        ZipEntry e = zip.getEntry(nome);
        if (e == null) {
            throw new ParteAusenteException(nome);
        }
        return e;
    }

    private No arvore(String nome) throws IOException {
        try (InputStream in = zip.getInputStream(entrada(nome))) {
            XMLStreamReader x = Xml.leitor(in);
            try {
                while (x.hasNext()) {
                    if (x.next() == XMLStreamConstants.START_ELEMENT) {
                        return No.ler(x);
                    }
                }
                throw new XmlInvalidoException(nome, null);
            } finally {
                x.close();
            }
        } catch (XMLStreamException e) {
            throw new XmlInvalidoException(nome, e);
        }
    }

    /** Uma parte que a pasta de trabalho cita e o zip não tem (o {@code KeyError} do Python). */
    public static final class ParteAusenteException extends IOException {
        private static final long serialVersionUID = 1L;

        public ParteAusenteException(String nome) {
            super("There is no item named '" + nome + "' in the archive");
        }
    }

    /** Uma parte que não é XML bem formado (o {@code ParseError} do Python). */
    public static final class XmlInvalidoException extends IOException {
        private static final long serialVersionUID = 1L;

        public XmlInvalidoException(String nome, Throwable causa) {
            super(nome + " não é XML válido", causa);
        }
    }

    /** O {@code re.match} prefixo do Python, com {@code \d} de qualquer alfabeto. */
    static Matcher casar(Pattern p, String s) {
        Matcher m = p.matcher(s);
        return m.lookingAt() ? m : null;
    }
}
