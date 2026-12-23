package br.com.penna.web.atendimento.servicos;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

/**
 * Um relatório em PDF (A4 em pé), desenhado com o PDFBox e a fonte Liberation Sans embutida: igual no Windows e no
 * Docker, sem programa externo. Tem cabeçalho, títulos de seção, texto, pares "rótulo: valor", tabelas que repetem o
 * cabeçalho ao mudar de página, e rodapé com "Página x de y".
 */
public final class RelatorioPdf {

    private static final String FONTES = "/br/com/penna/nucleo/fichas/fontes/";
    private static final float MARGEM = 40f;
    private static final float LARGURA = PDRectangle.A4.getWidth();
    private static final float ALTURA = PDRectangle.A4.getHeight();
    private static final float TOPO_UTIL = ALTURA - 70f;
    private static final float BASE_UTIL = 50f;
    private static final Color VERDE = new Color(0x0E, 0x8C, 0x7F);
    private static final Color CINZA = new Color(0x6B, 0x72, 0x80);
    private static final Color FUNDO = new Color(0xEE, 0xF2, 0xF3);
    private static final Color LINHA = new Color(0xD9, 0xDE, 0xE2);
    private static final DateTimeFormatter GERADO = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final PDDocument doc = new PDDocument();
    private final PDType0Font normal;
    private final PDType0Font negrito;
    private final Map<Integer, Boolean> tem = new HashMap<>();
    /** A largura de cada letra: pedir o texto inteiro à fonte a cada tentativa de quebra fazia a lista grande levar minutos. */
    private final Map<Integer, Float> larguras = new HashMap<>();
    private final Map<Integer, Float> largurasDoNegrito = new HashMap<>();
    private final String marca;
    private final String titulo;
    private final String subtitulo;
    private final String geradoPor;
    private final List<PDPage> paginas = new ArrayList<>();
    private PDPageContentStream cs;
    private float y;

    /** Começa o relatório; {@code marca} aparece no topo de toda página (ex.: "Penna Fisioterapia"). */
    public RelatorioPdf(String marca, String titulo, String subtitulo, String geradoPor) {
        this.marca = marca;
        this.titulo = titulo;
        this.subtitulo = subtitulo;
        this.geradoPor = geradoPor;
        try {
            normal = carregar("LiberationSans-Regular.ttf");
            negrito = carregar("LiberationSans-Bold.ttf");
            novaPagina(true);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private PDType0Font carregar(String arquivo) throws IOException {
        try (InputStream in = RelatorioPdf.class.getResourceAsStream(FONTES + arquivo)) {
            if (in == null) {
                throw new IOException("Fonte não encontrada: " + arquivo);
            }
            TrueTypeFont fonte = new TTFParser(true).parse(new RandomAccessReadBuffer(in));
            fonte.setEnableGsub(false);    // sem juntar letras (fi, fl): não muda a leitura e pesava muito em lista grande
            return PDType0Font.load(doc, fonte, true);
        }
    }

    // ------------------------------------------------------------------ texto

    /** Tira quebras de linha e o que a fonte não desenha (vira "?"). */
    private String limpar(String texto) {
        if (texto == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        texto.codePoints().forEach(cp -> {
            int c = Character.isWhitespace(cp) || cp == 0xA0 ? ' ' : cp;
            sb.appendCodePoint(c < 32 ? ' ' : (desenha(c) ? c : '?'));
        });
        return sb.toString();
    }

    private boolean desenha(int cp) {
        return tem.computeIfAbsent(cp, c -> {
            try {
                normal.encode(new String(Character.toChars(c)));
                return true;
            } catch (IOException | IllegalArgumentException e) {
                return false;
            }
        });
    }

    private float largura(PDType0Font f, String s, float tamanho) {
        Map<Integer, Float> letras = f == negrito ? largurasDoNegrito : larguras;
        float soma = 0;
        for (int i = 0; i < s.length();) {
            int cp = s.codePointAt(i);
            Float l = letras.get(cp);
            if (l == null) {
                try {
                    l = f.getStringWidth(Character.toString(cp));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                letras.put(cp, l);
            }
            soma += l;
            i += Character.charCount(cp);
        }
        return soma / 1000f * tamanho;
    }

    /** Quebra o texto em linhas que cabem em {@code max} pontos. */
    private List<String> quebrar(PDType0Font f, String texto, float tamanho, float max) {
        List<String> linhas = new ArrayList<>();
        StringBuilder atual = new StringBuilder();
        for (String palavra : limpar(texto).split(" ")) {
            String tentativa = atual.length() == 0 ? palavra : atual + " " + palavra;
            if (largura(f, tentativa, tamanho) <= max) {
                atual = new StringBuilder(tentativa);
                continue;
            }
            if (atual.length() > 0) {
                linhas.add(atual.toString());
                atual = new StringBuilder();
            }
            String resto = palavra;
            while (largura(f, resto, tamanho) > max && resto.length() > 1) { // palavra maior que a coluna: corta
                int corte = resto.length() - 1;
                while (corte > 1 && largura(f, resto.substring(0, corte), tamanho) > max) {
                    corte--;
                }
                linhas.add(resto.substring(0, corte));
                resto = resto.substring(corte);
            }
            atual.append(resto);
        }
        linhas.add(atual.toString());
        return linhas;
    }

    private void escrever(PDType0Font f, float tamanho, Color cor, float x, float yy, String texto) {
        try {
            cs.beginText();
            cs.setFont(f, tamanho);
            cs.setNonStrokingColor(cor);
            cs.newLineAtOffset(x, yy);
            cs.showText(texto);
            cs.endText();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ------------------------------------------------------------------ páginas

    private void novaPagina(boolean primeira) throws IOException {
        if (cs != null) {
            cs.close();
        }
        PDPage p = new PDPage(PDRectangle.A4);
        doc.addPage(p);
        paginas.add(p);
        cs = new PDPageContentStream(doc, p);
        escrever(negrito, 9, VERDE, MARGEM, ALTURA - 32, limpar(marca));
        escrever(normal, 9, CINZA, LARGURA - MARGEM - largura(normal, limpar(titulo), 9), ALTURA - 32, limpar(titulo));
        cs.setStrokingColor(LINHA);
        cs.moveTo(MARGEM, ALTURA - 38);
        cs.lineTo(LARGURA - MARGEM, ALTURA - 38);
        cs.stroke();
        y = TOPO_UTIL;
        if (primeira) {
            escrever(negrito, 18, Color.BLACK, MARGEM, y, limpar(titulo));
            y -= 18;
            if (subtitulo != null && !subtitulo.isBlank()) {
                escrever(normal, 10, CINZA, MARGEM, y, limpar(subtitulo));
                y -= 14;
            }
            y -= 8;
        }
    }

    private void garantir(float altura) {
        if (y - altura < BASE_UTIL) {
            try {
                novaPagina(false);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    // ------------------------------------------------------------------ blocos

    public void espaco(float pontos) {
        y -= pontos;
    }

    public void secao(String texto) {
        garantir(40);
        y -= 12;
        escrever(negrito, 12, VERDE, MARGEM, y, limpar(texto));
        y -= 5;
        try {
            cs.setStrokingColor(VERDE);
            cs.moveTo(MARGEM, y);
            cs.lineTo(LARGURA - MARGEM, y);
            cs.stroke();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        y -= 12;
    }

    public void paragrafo(String texto) {
        paragrafo(texto, 10, false);
    }

    public void paragrafo(String texto, float tamanho, boolean destaque) {
        for (String linha : quebrar(destaque ? negrito : normal, texto, tamanho, LARGURA - 2 * MARGEM)) {
            garantir(tamanho + 4);
            escrever(destaque ? negrito : normal, tamanho, Color.BLACK, MARGEM, y, linha);
            y -= tamanho + 3;
        }
        y -= 3;
    }

    /** "Rótulo: valor" com o rótulo em negrito. */
    public void par(String rotulo, String valor) {
        String r = limpar(rotulo) + ": ";
        float wr = largura(negrito, r, 10);
        List<String> linhas = quebrar(normal, valor == null || valor.isBlank() ? "—" : valor, 10, LARGURA - 2 * MARGEM - wr);
        garantir(14);
        escrever(negrito, 10, Color.BLACK, MARGEM, y, r);
        for (int i = 0; i < linhas.size(); i++) {
            if (i > 0) {
                garantir(13);
            }
            escrever(normal, 10, Color.BLACK, MARGEM + wr, y, linhas.get(i));
            y -= 13;
        }
    }

    /** Uma tabela; {@code pesos} dão a largura relativa de cada coluna. Linhas vazias mostram "Nenhum registro". */
    public void tabela(String[] cabecalho, float[] pesos, List<String[]> linhas) {
        float total = 0;
        for (float p : pesos) {
            total += p;
        }
        float util = LARGURA - 2 * MARGEM;
        float[] larg = new float[pesos.length];
        for (int i = 0; i < pesos.length; i++) {
            larg[i] = util * pesos[i] / total;
        }
        desenharCabecalho(cabecalho, larg);
        if (linhas.isEmpty()) {
            garantir(18);
            escrever(normal, 9, CINZA, MARGEM + 4, y - 4, "Nenhum registro.");
            y -= 18;
            return;
        }
        for (String[] linha : linhas) {
            List<List<String>> celulas = new ArrayList<>();
            int maior = 1;
            for (int i = 0; i < larg.length; i++) {
                List<String> q = quebrar(normal, i < linha.length ? linha[i] : "", 9, larg[i] - 8);
                celulas.add(q);
                maior = Math.max(maior, q.size());
            }
            float altura = maior * 11f + 6f;
            if (y - altura < BASE_UTIL) {
                try {
                    novaPagina(false);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                desenharCabecalho(cabecalho, larg);
            }
            float x = MARGEM;
            for (int i = 0; i < larg.length; i++) {
                float yy = y - 11;
                for (String l : celulas.get(i)) {
                    escrever(normal, 9, Color.BLACK, x + 4, yy, l);
                    yy -= 11;
                }
                x += larg[i];
            }
            y -= altura;
            try {
                cs.setStrokingColor(LINHA);
                cs.moveTo(MARGEM, y);
                cs.lineTo(LARGURA - MARGEM, y);
                cs.stroke();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        y -= 6;
    }

    private void desenharCabecalho(String[] cabecalho, float[] larg) {
        garantir(30);
        try {
            cs.setNonStrokingColor(FUNDO);
            cs.addRect(MARGEM, y - 16, LARGURA - 2 * MARGEM, 16);
            cs.fill();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        float x = MARGEM;
        for (int i = 0; i < larg.length; i++) {
            escrever(negrito, 9, Color.BLACK, x + 4, y - 12, limpar(cabecalho[i]));
            x += larg[i];
        }
        y -= 16;
    }

    /** Linha para assinatura (carimbo e assinatura no papel). */
    public void assinatura(String legenda) {
        garantir(60);
        y -= 40;
        try {
            cs.setStrokingColor(Color.BLACK);
            cs.moveTo(MARGEM, y);
            cs.lineTo(MARGEM + 230, y);
            cs.stroke();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        y -= 12;
        escrever(normal, 9, CINZA, MARGEM, y, limpar(legenda));
        y -= 12;
    }

    // ------------------------------------------------------------------ saída

    /** Fecha o documento (rodapé com data, autor e "Página x de y") e devolve os bytes do PDF. */
    public byte[] bytes(LocalDateTime geradoEm) {
        try {
            cs.close();
            cs = null;
            String rodape = "Gerado em " + geradoEm.format(GERADO) + (geradoPor == null ? "" : " por " + limpar(geradoPor));
            for (int i = 0; i < paginas.size(); i++) {
                try (PDPageContentStream r = new PDPageContentStream(doc, paginas.get(i),
                        PDPageContentStream.AppendMode.APPEND, true)) {
                    cs = r;
                    escrever(normal, 8, CINZA, MARGEM, 28, limpar(rodape));
                    String pg = "Página " + (i + 1) + " de " + paginas.size();
                    escrever(normal, 8, CINZA, LARGURA - MARGEM - largura(normal, pg, 8), 28, pg);
                }
            }
            cs = null;
            ByteArrayOutputStream saida = new ByteArrayOutputStream();
            doc.save(saida);
            doc.close();
            return saida.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
