package br.com.penna.paridade;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;

/**
 * A comparação de PDF da seção 9.3 do plano: o mesmo número de páginas, o mesmo texto por página (extraído com o
 * PDFBox nos dois) e a imagem de cada página (100 dpi) igual dentro de uma tolerância. Página fora da tolerância
 * gera uma imagem lado a lado (Python | Java | diferença) em {@code target/paridade-pdf/} para revisão humana.
 */
final class ComparaPdf {

    /** Diferença por pixel (no pior canal, 0 a 255) a partir da qual o pixel conta como diferente. */
    static final int LIMIAR_PIXEL = 96;
    /** Fração máxima de pixels diferentes numa página. */
    static final double TOLERANCIA = 0.002;

    private ComparaPdf() {
    }

    /** Uma página: texto extraído e imagem. */
    record Pagina(String texto, BufferedImage imagem) {
    }

    static List<Pagina> paginas(Path pdf) throws IOException {
        List<Pagina> l = new ArrayList<>();
        try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
            PDFRenderer render = new PDFRenderer(doc);
            PDFTextStripper extrator = new PDFTextStripper();
            for (int i = 0; i < doc.getNumberOfPages(); i++) {
                extrator.setStartPage(i + 1);
                extrator.setEndPage(i + 1);
                l.add(new Pagina(extrator.getText(doc), render.renderImageWithDPI(i, 100, ImageType.RGB)));
            }
        }
        return l;
    }

    /** Fração de pixels diferentes (acima do limiar); tamanhos diferentes contam como tudo diferente. */
    static double diferenca(BufferedImage a, BufferedImage b, BufferedImage mapa) {
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) {
            return 1.0;
        }
        long diferentes = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                int p = a.getRGB(x, y);
                int q = b.getRGB(x, y);
                int d = Math.max(Math.abs(((p >> 16) & 0xFF) - ((q >> 16) & 0xFF)),
                        Math.max(Math.abs(((p >> 8) & 0xFF) - ((q >> 8) & 0xFF)), Math.abs((p & 0xFF) - (q & 0xFF))));
                if (d >= LIMIAR_PIXEL) {
                    diferentes++;
                    if (mapa != null) {
                        mapa.setRGB(x, y, Color.RED.getRGB());
                    }
                }
            }
        }
        return (double) diferentes / ((long) a.getWidth() * a.getHeight());
    }

    private static Path ladoALado(BufferedImage python, BufferedImage java, BufferedImage mapa, String nome)
            throws IOException {
        int w = python.getWidth() + java.getWidth() + mapa.getWidth();
        int h = Math.max(python.getHeight(), Math.max(java.getHeight(), mapa.getHeight()));
        BufferedImage junta = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = junta.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);
        g.drawImage(python, 0, 0, null);
        g.drawImage(java, python.getWidth(), 0, null);
        g.drawImage(mapa, python.getWidth() + java.getWidth(), 0, null);
        g.dispose();
        Path pasta = Path.of("target", "paridade-pdf");
        Files.createDirectories(pasta);
        Path saida = pasta.resolve(nome);
        ImageIO.write(junta, "png", saida.toFile());
        return saida.toAbsolutePath();
    }

    /** Confere o PDF do Java contra o do Python (página a página: texto e imagem). */
    static void conferir(Path java, Path python, Path temp) throws IOException {
        List<Pagina> pj = paginas(java);
        List<Pagina> pp = paginas(python);
        assertThat(pj.size()).as("páginas").isEqualTo(pp.size());
        for (int i = 0; i < pp.size(); i++) {
            assertThat(pj.get(i).texto()).as("texto da página " + (i + 1)).isEqualTo(pp.get(i).texto());
        }
        for (int i = 0; i < pp.size(); i++) {
            BufferedImage a = pp.get(i).imagem();
            BufferedImage b = pj.get(i).imagem();
            BufferedImage mapa = new BufferedImage(a.getWidth(), a.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = mapa.createGraphics();
            g.drawImage(a, 0, 0, null);
            g.dispose();
            double d = diferenca(a, b, mapa);
            if (Boolean.getBoolean("paridade.pdf.imagens")) {     // -Dparidade.pdf.imagens=true: revisão humana
                Path img = ladoALado(a, b, mapa, "pagina_" + (i + 1) + ".png");
                System.out.printf("página %d: %.4f%% dos pixels diferentes (%s); texto %d caracteres%n", i + 1,
                        d * 100, img, pp.get(i).texto().length());
            }
            if (d > TOLERANCIA) {
                Path img = ladoALado(a, b, mapa, "pagina_" + (i + 1) + ".png");
                assertThat(d).as("página " + (i + 1) + ": " + String.format("%.4f", d * 100)
                        + "% dos pixels diferentes; lado a lado em " + img).isLessThanOrEqualTo(TOLERANCIA);
            }
        }
    }
}
