package br.com.penna.nucleo.referencia;

import br.com.penna.nucleo.core.ComoPython;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Leitores das bases SIA: DBF (dBase III) e o backup {@code .ZBF}, que é um ZIP com o DBF dentro
 * ({@code penna/reference/dbf.py}).
 *
 * <p>Nada aqui lança por arquivo ausente ou estragado: volta {@link Optional#empty()} e quem chamou desativa a regra
 * (nunca falso positivo). Um registro é um mapa campo → valor, na ordem dos campos do arquivo.
 */
public final class Dbf {

    /** A codificação dos DBF do SIA (DOS, página 850). */
    private static final Charset CP850 = Charset.forName("IBM850");

    private Dbf() {
    }

    /** {@code ler_dbf}: os registros de um DBF a partir dos bytes; vazio se o arquivo não é um DBF III legível. */
    public static Optional<List<Map<String, String>>> ler(byte[] d) {
        if (d.length < 33 || d[0] != 0x03) {
            return Optional.empty();
        }
        long nrec = u16(d, 4) | (long) u16(d, 6) << 16;
        int hlen = u16(d, 8);
        int rlen = u16(d, 10);
        if (hlen < 33 || rlen <= 1) {
            return Optional.empty();
        }

        List<String> nomes = new ArrayList<>();
        List<Integer> tamanhos = new ArrayList<>();
        int i = 32;
        while (i < hlen) {
            if (i >= d.length) {
                return Optional.empty(); // cabeçalho diz mais do que o arquivo tem (o IndexError do Python)
            }
            if (d[i] == 0x0D) {
                break;
            }
            if (i + 16 >= d.length) {
                return Optional.empty();
            }
            int tamanho = d[i + 16] & 0xFF;
            if (tamanho == 0) {
                return Optional.empty();
            }
            nomes.add(nomeDoCampo(d, i));
            tamanhos.add(tamanho);
            i += 32;
        }
        if (nomes.isEmpty()) {
            return Optional.empty();
        }

        List<Map<String, String>> registros = new ArrayList<>();
        long off = hlen;
        for (long n = 0; n < nrec; n++) {
            // registro incompleto (arquivo truncado) ou indicador desconhecido: para aqui; " " e "*" (apagado) entram
            if (off + rlen > d.length || d[(int) off] != ' ' && d[(int) off] != '*') {
                break;
            }
            Map<String, String> valores = new LinkedHashMap<>();
            int pos = (int) off + 1;
            int fimDoRegistro = (int) off + rlen;
            for (int c = 0; c < nomes.size(); c++) {
                int ini = Math.min(pos, fimDoRegistro);
                int fim = Math.min(pos + tamanhos.get(c), fimDoRegistro);
                valores.put(nomes.get(c), ComoPython.strip(new String(d, ini, fim - ini, CP850)));
                pos += tamanhos.get(c);
            }
            registros.add(Collections.unmodifiableMap(valores));
            off += rlen;
        }
        return Optional.of(Collections.unmodifiableList(registros));
    }

    /** Nome do campo: até 11 bytes, até o primeiro zero; byte fora do ASCII vira U+FFFD, como no Python. */
    private static String nomeDoCampo(byte[] d, int i) {
        StringBuilder sb = new StringBuilder();
        for (int k = i; k < Math.min(i + 11, d.length) && d[k] != 0; k++) {
            sb.append(d[k] >= 0 ? (char) d[k] : '�');
        }
        return sb.toString();
    }

    private static int u16(byte[] d, int i) {
        return d[i] & 0xFF | (d[i + 1] & 0xFF) << 8;
    }

    /** {@code ler_arquivo_dbf}: os registros de um {@code .DBF}; vazio se ilegível. */
    public static Optional<List<Map<String, String>>> lerArquivo(Path arquivo) {
        try {
            return ler(Files.readAllBytes(arquivo));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /** {@code ler_zbf}: os registros de um {@code .ZBF} (o primeiro arquivo do ZIP); vazio se ilegível. */
    public static Optional<List<Map<String, String>>> lerZbf(Path arquivo) {
        try (ZipFile zip = new ZipFile(arquivo.toFile())) {
            Enumeration<? extends ZipEntry> entradas = zip.entries();
            if (!entradas.hasMoreElements()) {
                return Optional.empty();
            }
            try (InputStream in = zip.getInputStream(entradas.nextElement())) {
                return ler(in.readAllBytes());
            }
        } catch (IOException e) {
            return Optional.empty();
        }
    }
}
