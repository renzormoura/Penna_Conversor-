package br.com.penna.nucleo.fichas;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import org.apache.pdfbox.util.Matrix;

/**
 * O PDF de verdade (PDFBox), com as fontes embutidas (só os glifos usados).
 *
 * <p>Diferença de propósito: caractere que a fonte não tem sai como {@code ?} (o reportlab desenha o glifo 0, a
 * "caixinha"); a posição e a largura do texto não mudam, porque a medida usa a do glifo 0 nos dois.
 */
public final class TelaPdf implements Tela {

    private final Path caminho;
    private final PDDocument doc = new PDDocument();
    private final PDRectangle tamanho;
    private final Map<String, PDType0Font> fontes = new HashMap<>();
    private final Map<String, PDPage> marcadores = new HashMap<>();
    private final PDDocumentOutline indice = new PDDocumentOutline();

    private PDPage pagina;
    private PDPageContentStream cs;
    private String fonte;
    private float tamanhoFonte;

    /** Abre o documento; cada página tem {@code tamanho[0]} x {@code tamanho[1]} pontos. */
    public TelaPdf(Path caminho, double[] tamanho) throws IOException {
        this.caminho = caminho;
        this.tamanho = new PDRectangle((float) tamanho[0], (float) tamanho[1]);
        doc.getDocumentCatalog().setDocumentOutline(indice);
    }

    private PDPageContentStream cs() {
        if (cs == null) {
            pagina = new PDPage(tamanho);
            doc.addPage(pagina);
            try {
                cs = new PDPageContentStream(doc, pagina);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return cs;
    }

    private interface Acao {
        void executar(PDPageContentStream s) throws IOException;
    }

    private void em(Acao a) {
        try {
            a.executar(cs());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static float[] rgb(String hexa) {
        int v = Integer.parseInt(hexa.substring(1), 16);
        return new float[] {((v >> 16) & 0xFF) / 255f, ((v >> 8) & 0xFF) / 255f, (v & 0xFF) / 255f};
    }

    private PDDocumentInformation info() {
        return doc.getDocumentInformation();
    }

    @Override
    public void titulo(String texto) {
        info().setTitle(texto);
    }

    @Override
    public void autor(String texto) {
        info().setAuthor(texto);
    }

    @Override
    public void assunto(String texto) {
        info().setSubject(texto);
    }

    @Override
    public void salvar() {
        em(PDPageContentStream::saveGraphicsState);
    }

    @Override
    public void restaurar() {
        em(PDPageContentStream::restoreGraphicsState);
    }

    @Override
    public void transladar(double x, double y) {
        em(s -> s.transform(Matrix.getTranslateInstance((float) x, (float) y)));
    }

    @Override
    public void escalar(double x, double y) {
        em(s -> s.transform(Matrix.getScaleInstance((float) x, (float) y)));
    }

    @Override
    public void corFundo(String hexa) {
        float[] c = rgb(hexa);
        em(s -> s.setNonStrokingColor(c[0], c[1], c[2]));
    }

    @Override
    public void corLinha(String hexa) {
        float[] c = rgb(hexa);
        em(s -> s.setStrokingColor(c[0], c[1], c[2]));
    }

    @Override
    public void espessura(double largura) {
        em(s -> s.setLineWidth((float) largura));
    }

    @Override
    public void retangulo(double x, double y, double largura, double altura, boolean contorno, boolean preenchido) {
        if (!contorno && !preenchido) {
            return;
        }
        em(s -> {
            s.addRect((float) x, (float) y, (float) largura, (float) altura);
            if (contorno && preenchido) {
                s.fillAndStroke();
            } else if (contorno) {
                s.stroke();
            } else {
                s.fill();
            }
        });
    }

    @Override
    public void linha(double x0, double y0, double x1, double y1) {
        em(s -> {
            s.moveTo((float) x0, (float) y0);
            s.lineTo((float) x1, (float) y1);
            s.stroke();
        });
    }

    @Override
    public void recorte(double x, double y, double largura, double altura) {
        em(s -> {
            s.addRect((float) x, (float) y, (float) largura, (float) altura);
            s.clip();
        });
    }

    @Override
    public void fonte(String nome, double tamanho) {
        fonte = nome;
        tamanhoFonte = (float) tamanho;
    }

    private PDType0Font pdf(String alias) throws IOException {
        PDType0Font f = fontes.get(alias);
        if (f == null) {
            f = PDType0Font.load(doc, new ByteArrayInputStream(semLigaduras(Fontes.bytes(alias))), true);
            fontes.put(alias, f);
        }
        return f;
    }

    /**
     * A fonte sem a tabela {@code GSUB}: o PDFBox 3 aplicaria as ligaduras latinas da Carlito ("ti" vira um glifo só,
     * mais estreito, e some da extração de texto); o reportlab não aplica nenhuma. A etiqueta da tabela muda no
     * diretório da fonte e o PDFBox deixa de achá-la (o subconjunto embutido não leva essa tabela de qualquer jeito).
     */
    static byte[] semLigaduras(byte[] ttf) {
        byte[] b = ttf.clone();
        int tabelas = (b[4] & 0xFF) << 8 | b[5] & 0xFF;
        for (int i = 0; i < tabelas; i++) {
            int p = 12 + 16 * i;
            if (b[p] == 'G' && b[p + 1] == 'S' && b[p + 2] == 'U' && b[p + 3] == 'B') {
                b[p] = 'X';
            }
        }
        return b;
    }

    /** O texto com o que a fonte não tem trocado por {@code ?} (o espaço sem quebra vira espaço). */
    private String desenhavel(String texto) {
        Fontes.Face face = Fontes.face(fonte);
        StringBuilder sb = new StringBuilder();
        texto.codePoints().forEach(cp -> {
            if (face.glifo(cp) > 0) {
                sb.appendCodePoint(cp);
            } else if (cp == 0xA0 && face.glifo(' ') > 0) {
                sb.append(' ');
            } else {
                sb.append('?');
            }
        });
        return sb.toString();
    }

    private void escrever(double x, double y, String texto) {
        if (texto.isEmpty() || fonte == null) {
            return;
        }
        em(s -> {
            s.beginText();
            s.setFont(pdf(fonte), tamanhoFonte);
            s.newLineAtOffset((float) x, (float) y);
            s.showText(desenhavel(texto));
            s.endText();
        });
    }

    @Override
    public void texto(double x, double y, String texto) {
        escrever(x, y, texto);
    }

    @Override
    public void textoCentro(double x, double y, String texto) {
        escrever(x - Fontes.medir(texto, fonte, tamanhoFonte) / 2, y, texto);
    }

    @Override
    public void textoDireita(double x, double y, String texto) {
        escrever(x - Fontes.medir(texto, fonte, tamanhoFonte), y, texto);
    }

    @Override
    public void novaPagina() {
        cs();
        fecharPagina();
    }

    private void fecharPagina() {
        if (cs != null) {
            try {
                cs.close();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            cs = null;
        }
    }

    @Override
    public void marcador(String chave) {
        cs();
        marcadores.put(chave, pagina);
    }

    @Override
    public void indice(String titulo, String chave, int nivel) {
        PDOutlineItem item = new PDOutlineItem();
        item.setTitle(titulo);
        PDPage destino = marcadores.get(chave);
        if (destino != null) {
            PDPageFitDestination d = new PDPageFitDestination();
            d.setPage(destino);
            item.setDestination(d);
        }
        indice.addLast(item);
    }

    @Override
    public void fim() throws IOException {
        fecharPagina();
        try (doc) {
            doc.save(caminho.toFile());
        }
    }
}
