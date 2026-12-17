package br.com.penna.web.web;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * A página da ficha numa única string: estilo, script e logo entram dentro do HTML ({@code ficha/ui/pagina.py}).
 *
 * <p>Os arquivos são cópias sem alteração de {@code ficha/ui/web/} (e do {@code penna_header.png} da raiz), em
 * {@code src/main/resources/static-ficha/}. O {@code app.js} não muda (contrato M-30). A única diferença visual é o
 * {@code visual.css}, que vai depois do estilo e só troca a aparência (cores e cantos do FisioViewer). Como o {@code read_text} do
 * Python, a leitura troca {@code \r\n} e {@code \r} por {@code \n}, então o HTML sai igual ao do Python byte a byte.
 */
public final class Pagina {

    /** A pasta dos arquivos da tela no classpath. */
    public static final String PASTA = "static-ficha/";

    /** O GIF de 1 pixel que o Python usa quando falta o logo. */
    static final String LOGO_VAZIO = "data:image/gif;base64,R0lGODlhAQABAAAAACH5BAEKAAEALAAAAAABAAEAAAICTAEAOw==";

    private Pagina() {
    }

    /** {@code montar()}: o HTML completo. */
    public static String montar() {
        String pagina = ler("pagina.html").replace("/*LOGO*/", logoEmTexto());
        return pagina.replace("/*ESTILO*/", (ler("estilo.css") + ler("visual.css")).replace("</style", "<\\/style"))
                .replace("/*SCRIPT*/", ler("app.js").replace("</script", "<\\/script"));
    }

    /** {@code logo_em_texto()}: o logo como {@code data:} (ou o GIF vazio). */
    static String logoEmTexto() {
        byte[] dados = bytes("penna_header.png");
        if (dados == null) {
            return LOGO_VAZIO;
        }
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(dados);
    }

    private static String ler(String nome) {
        byte[] dados = bytes(nome);
        if (dados == null) {
            throw new IllegalStateException("Arquivo da página não encontrado: " + PASTA + nome);
        }
        return new String(dados, StandardCharsets.UTF_8).replace("\r\n", "\n").replace('\r', '\n');
    }

    private static byte[] bytes(String nome) {
        try (InputStream entrada = Pagina.class.getClassLoader().getResourceAsStream(PASTA + nome)) {
            return entrada == null ? null : entrada.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
