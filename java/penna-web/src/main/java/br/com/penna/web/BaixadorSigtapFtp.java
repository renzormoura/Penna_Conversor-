package br.com.penna.web;

import br.com.penna.nucleo.referencia.sigtap.BaixadorSigtap;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * A conexão com o FTP público do DATASUS ({@code penna/reference/sigtap/ftp.py}): {@code LIST} do diretório e
 * {@code RETR} do ZIP, com login anônimo e modo passivo (o cliente de FTP do próprio Java, pelo {@code ftp://}).
 *
 * <p>As regras (reconhecer os nomes, escolher a competência) e o "falha de rede nunca lança" ficam no núcleo
 * ({@link BaixadorSigtap}); o cache em disco é o {@code CacheSigtap}. Tempos limite do Python: 15 s para listar,
 * 30 s para baixar.
 */
public final class BaixadorSigtapFtp implements BaixadorSigtap {

    private static final int LISTAR_MS = 15_000;
    private static final int BAIXAR_MS = 30_000;
    private static final int BLOCO = 65_536;

    private final String base;

    /** O FTP do DATASUS. */
    public BaixadorSigtapFtp() {
        this("ftp://" + FTP_HOST + FTP_DIR + "/");
    }

    /** @param base a URL {@code ftp://} do diretório, terminada em {@code /} (os testes apontam para outro lugar) */
    BaixadorSigtapFtp(String base) {
        this.base = base;
    }

    private static URLConnection abrir(String url, int tempo) throws IOException {
        URLConnection c = URI.create(url).toURL().openConnection();
        c.setConnectTimeout(tempo);
        c.setReadTimeout(tempo);
        c.setUseCaches(false);
        return c;
    }

    @Override
    public List<String> listar() throws IOException {
        List<String> linhas = new ArrayList<>();
        URLConnection c = abrir(base, LISTAR_MS);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(),
                StandardCharsets.ISO_8859_1))) {
            for (String linha = r.readLine(); linha != null; linha = r.readLine()) {
                linhas.add(linha);
            }
        }
        return linhas;
    }

    @Override
    public byte[] baixar(String nome, Progresso progresso) throws IOException {
        if (nome.contains("/") || nome.contains(";")) {
            throw new IOException("nome de arquivo inválido: " + nome);
        }
        URLConnection c = abrir(base + nome + ";type=i", BAIXAR_MS);
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        try (InputStream in = c.getInputStream()) {
            long total = Math.max(0, c.getContentLengthLong());     // o SIZE do Python; 0 se o servidor não diz
            byte[] bloco = new byte[BLOCO];
            long recebidos = 0;
            for (int n = in.read(bloco); n >= 0; n = in.read(bloco)) {
                saida.write(bloco, 0, n);
                recebidos += n;
                if (progresso != null) {
                    progresso.atualizar(recebidos, total);
                }
            }
        }
        return saida.toByteArray();
    }
}
