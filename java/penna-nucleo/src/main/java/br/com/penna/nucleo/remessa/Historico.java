package br.com.penna.nucleo.remessa;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Linhas;
import br.com.penna.nucleo.core.Texto;
import br.com.penna.nucleo.layout.Txt;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Histórico das remessas exportadas ({@code history.py}): cada remessa fica numa pasta com a cópia do TXT, o
 * {@code remessa.json} e o {@code apacs.txt}, que alimenta o aviso "APAC já enviada".
 *
 * <p>Diferente do Python, a pasta base é sempre informada por quem chama (o Python usa a pasta padrão do programa).
 */
public final class Historico {

    /** A pasta das remessas sem competência. */
    public static final String SEM_COMPETENCIA = "SEMCOMP";
    public static final String APACS = "apacs.txt";
    public static final String REGISTRO = "remessa.json";

    private static final DateTimeFormatter CARIMBO = DateTimeFormatter.ofPattern("uuuuMMdd_HHmmss");
    private static final DateTimeFormatter DATA_HORA = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

    private Historico() {
    }

    /** {@code _numero13}: os dígitos com 13 posições (zeros à esquerda, corta o excesso). */
    static String numero13(Object valor) {
        return ComoPython.fatia(ComoPython.zfill(Texto.digitos(valor), 13), 0, 13);
    }

    /**
     * {@code registrar_remessa}: registra a remessa depois da exportação (cópia do TXT, metadados e APACs) e devolve o
     * que gravou, que o comprovante usa.
     *
     * <p>Os arquivos de texto usam o fim de linha do sistema, como o modo texto do Python. Uma APAC com dígito fora do
     * cp1252 quebra como no Python ({@link Txt.ForaDoCp1252Exception}), deixando o {@code apacs.txt} vazio e sem o
     * {@code remessa.json}.
     *
     * @param tipo {@code 1} normal, {@code 2} correção, {@code 3} substituição (o padrão do RELEXP)
     * @param base a pasta das remessas
     * @param agora o relógio (a pasta e o {@code datahora})
     */
    public static Remessa registrar(Path txt, List<? extends Map<String, ?>> planilha, Configuracao config, String tipo,
            String substituida, Path base, LocalDateTime agora) throws IOException {
        Resumo resumo = Resumo.calcular(planilha, config);
        String competencia = resumo.competencia().isEmpty() ? SEM_COMPETENCIA : resumo.competencia();
        Path pasta = base.resolve(competencia).resolve(CARIMBO.format(agora));
        Files.createDirectories(pasta);

        String arquivo = txt.getFileName() == null ? "" : txt.getFileName().toString();
        Path copia = pasta.resolve(arquivo);
        String copiado;
        try {
            Files.copy(txt, copia, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
            copiado = copia.toString();
        } catch (IOException e) {
            // sem cópia o registro continua, mas o JSON não mente: "copia" só aponta para arquivo que existe
            copiado = "";
        }

        List<String> numeros = new ArrayList<>();
        for (Map<String, ?> linha : planilha) {
            String n = Texto.digitos(Linhas.valor(linha, "Numero_Apac"));
            if (!n.isEmpty()) {
                numeros.add(numero13(n));
            }
        }
        Path apacs = pasta.resolve(APACS);
        String conteudo = numeros.isEmpty() ? "" : String.join("\n", numeros) + "\n";
        byte[] bytes;
        try {
            bytes = Txt.codificar(modoTexto(conteudo));
        } catch (Txt.ForaDoCp1252Exception e) {
            Files.write(apacs, new byte[0]);  // o Python cria o arquivo antes de codificar
            throw e;
        }
        Files.write(apacs, bytes);

        Remessa remessa = new Remessa(resumo, arquivo, copiado, pasta.toString(), DATA_HORA.format(agora), tipo,
                substituida, Remessa.ORIGEM);
        Files.write(pasta.resolve(REGISTRO), modoTexto(remessa.json()).getBytes(StandardCharsets.UTF_8));
        return remessa;
    }

    /** O {@code \n} vira o fim de linha do sistema, como na escrita em modo texto do Python. */
    private static String modoTexto(String s) {
        return s.replace("\n", System.lineSeparator());
    }

    /**
     * {@code apacs_exportadas}: os números de APAC já exportados, de todas as competências.
     *
     * <p>Lê os dois layouts de pasta: {@code <base>/<pasta>/apacs.txt} (antigo) e
     * {@code <base>/<competencia>/<carimbo>/apacs.txt} (atual). Pasta ou arquivo ilegível é pulado: nunca trava.
     */
    public static Set<String> apacsExportadas(Path base) {
        Set<String> numeros = new HashSet<>();
        if (!Files.exists(base)) {
            return numeros;
        }
        for (Path nivel1 : subpastas(base)) {
            ler(nivel1.resolve(APACS), numeros);
            for (Path nivel2 : subpastas(nivel1)) {
                ler(nivel2.resolve(APACS), numeros);
            }
        }
        return numeros;
    }

    private static List<Path> subpastas(Path pasta) {
        List<Path> l = new ArrayList<>();
        if (!Files.isDirectory(pasta)) {
            return l;
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(pasta, Files::isDirectory)) {
            ds.forEach(l::add);
        } catch (IOException e) {
            return l;  // pasta ilegível: como o glob do Python, segue com o que leu
        }
        return l;
    }

    private static void ler(Path apacs, Set<String> numeros) {
        if (!Files.exists(apacs)) {
            return;
        }
        String texto;
        try {
            texto = new String(Files.readAllBytes(apacs), Txt.CODIFICACAO);
        } catch (IOException e) {
            return;  // arquivo ilegível: as demais remessas continuam contando
        }
        for (String linha : ComoPython.linhas(texto)) {
            if (!Texto.digitos(linha).isEmpty()) {
                numeros.add(numero13(linha));
            }
        }
    }
}
