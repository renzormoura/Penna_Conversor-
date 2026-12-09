package br.com.penna.nucleo.fichas;

import br.com.penna.nucleo.core.ComoPython;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.fontbox.ttf.CmapLookup;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBuffer;

/**
 * As fontes da ficha ({@code penna.cards.pdf_text}): nome no PDF, largura do texto e quebra de linha.
 *
 * <p>Diferença de propósito: o Python usa a Calibri e a Arial do Windows (e cai para a Helvetica sem elas, ou no
 * negrito itálico da Calibri, porque procura {@code calibribi.ttf} e o arquivo se chama {@code calibriz.ttf}); o Java
 * embute a Carlito e a Liberation Sans, de mesma métrica, e o negrito itálico é a Carlito Bold Italic. Qualquer nome
 * que não seja "Arial" vira Carlito.
 *
 * <p>A largura é a do reportlab: a soma, código a código, do avanço do glifo ({@code hmtx}) em milésimos de ponto; o
 * código sem glifo vale o glifo 0; o espaço sem quebra ({@code U+00A0}) vale o espaço.
 */
public final class Fontes {

    private static final String PASTA = "/br/com/penna/nucleo/fichas/fontes/";
    private static final Map<String, Face> CARREGADAS = new ConcurrentHashMap<>();

    private Fontes() {
    }

    /** Uma fonte lida: o arquivo, a tabela de glifos e as larguras. */
    static final class Face {
        final byte[] bytes;
        final CmapLookup cmap;
        final double[] avancos;     // largura de cada glifo, em milésimos
        final double padrao;
        final double larguraEspaco;

        private Face(byte[] bytes) throws IOException {
            this.bytes = bytes;
            try (TrueTypeFont ttf = new TTFParser().parse(new RandomAccessReadBuffer(bytes))) {
                cmap = ttf.getUnicodeCmapLookup(false);
                int upm = ttf.getHeader().getUnitsPerEm();
                double mult = 1000.0 / upm;
                int n = ttf.getNumberOfGlyphs();
                avancos = new double[n];
                for (int g = 0; g < n; g++) {
                    avancos[g] = ttf.getHorizontalMetrics().getAdvanceWidth(g) * mult;
                }
            }
            padrao = avancos.length > 0 ? avancos[0] : 0.0;
            larguraEspaco = bruta(' ');
        }

        int glifo(int cp) {
            return cmap == null ? 0 : cmap.getGlyphId(cp);
        }

        private double bruta(int cp) {
            int g = glifo(cp);
            return g > 0 && g < avancos.length ? avancos[g] : padrao;
        }

        /** Largura do código, em milésimos de ponto. */
        double largura(int cp) {
            if (cp == 0xA0 && glifo(' ') > 0) {
                return larguraEspaco;
            }
            return bruta(cp);
        }

        /** O código tem glifo próprio na fonte (o espaço sem quebra conta como o espaço). */
        boolean tem(int cp) {
            return glifo(cp == 0xA0 ? ' ' : cp) > 0;
        }
    }

    /** O nome da fonte no PDF ({@code fonte} do Python): {@code Penna-Calibri-10} é a Calibri em negrito. */
    public static String fonte(String nome, boolean negrito, boolean italico) {
        String familia = "Arial".equals(nome) ? "Arial" : "Calibri";
        return "Penna-" + familia + "-" + (negrito ? 1 : 0) + (italico ? 1 : 0);
    }

    private static String arquivo(String alias) {
        String[] p = alias.split("-");
        if (p.length != 3 || !p[0].equals("Penna") || p[2].length() != 2) {
            return null;
        }
        boolean negrito = p[2].charAt(0) == '1';
        boolean italico = p[2].charAt(1) == '1';
        String estilo = negrito && italico ? "BoldItalic" : negrito ? "Bold" : italico ? "Italic" : "Regular";
        return switch (p[1]) {
            case "Calibri" -> "Carlito-" + estilo + ".ttf";
            case "Arial" -> "LiberationSans-" + estilo + ".ttf";
            default -> null;
        };
    }

    /** A fonte de um nome do PDF, ou {@code null} se o nome não é de uma fonte do Penna. */
    static Face face(String alias) {
        String arquivo = arquivo(alias);
        if (arquivo == null) {
            return null;
        }
        return CARREGADAS.computeIfAbsent(alias, a -> {
            try (InputStream in = Fontes.class.getResourceAsStream(PASTA + arquivo)) {
                if (in == null) {
                    throw new IllegalStateException("fonte ausente nos recursos: " + arquivo);
                }
                return new Face(in.readAllBytes());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    /** Os bytes do arquivo da fonte, para embutir no PDF. */
    static byte[] bytes(String alias) {
        Face f = face(alias);
        if (f == null) {
            throw new IllegalArgumentException("fonte desconhecida: " + alias);
        }
        return f.bytes;
    }

    /** {@code preparar_texto}: quebra de linha e tabulação viram espaço; somem os caracteres de controle. */
    public static String prepararTexto(String texto, String alias) {
        StringBuilder sb = new StringBuilder();
        texto.codePoints().map(c -> c == '\r' || c == '\n' || c == '\t' ? ' ' : c).filter(c -> c >= 32)
                .forEach(sb::appendCodePoint);
        return sb.toString();
    }

    /** {@code medir}: largura do texto em pontos ({@code stringWidth} do reportlab). */
    public static double medir(String texto, String alias, double tamanho) {
        Face f = face(alias);
        if (f == null) {
            return texto.codePointCount(0, texto.length()) * tamanho * 0.5;
        }
        double soma = 0;
        for (int i = 0; i < texto.length(); ) {
            int cp = texto.codePointAt(i);
            soma += f.largura(cp);
            i += Character.charCount(cp);
        }
        return 0.001 * tamanho * soma;
    }

    /** A largura (milésimos) de um código na fonte: para conferir a tabela inteira contra a do reportlab. */
    public static double largura(String alias, int cp) {
        return face(alias).largura(cp);
    }

    /** A largura do glifo 0 (a dos códigos sem glifo), em milésimos. */
    public static double larguraPadrao(String alias) {
        return face(alias).padrao;
    }

    /** {@code quebrar}: quebra por palavra (o {@code wrap_text} do Excel); palavra maior que a largura é cortada. */
    public static List<String> quebrar(String texto, String alias, double tamanho, double largura) {
        List<String> linhas = new ArrayList<>();
        if (texto.isEmpty()) {
            linhas.add("");
            return linhas;
        }
        String atual = "";
        for (String palavra : texto.split(" ", -1)) {
            String tentativa = ComoPython.strip(atual + " " + palavra);
            if (!atual.isEmpty() && medir(tentativa, alias, tamanho) > largura) {
                linhas.add(atual);
                atual = palavra;
            } else {
                atual = tentativa;
            }
            while (medir(atual, alias, tamanho) > largura && tamanho(atual) > 1) {
                int corte = tamanho(atual);
                while (corte > 1 && medir(inicio(atual, corte), alias, tamanho) > largura) {
                    corte--;
                }
                linhas.add(inicio(atual, corte));
                atual = atual.substring(atual.offsetByCodePoints(0, corte));
            }
        }
        if (!atual.isEmpty() || linhas.isEmpty()) {
            linhas.add(atual);
        }
        return linhas;
    }

    private static int tamanho(String s) {
        return s.codePointCount(0, s.length());
    }

    private static String inicio(String s, int n) {
        return s.substring(0, s.offsetByCodePoints(0, n));
    }
}
