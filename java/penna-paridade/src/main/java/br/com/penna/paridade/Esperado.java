package br.com.penna.paridade;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * As saídas de referência do Python ({@code paridade/esperado} na raiz do repositório).
 *
 * <p>A pasta é achada subindo a partir da pasta atual, então funciona rodando de {@code java/}, de um módulo ou da
 * raiz. Também aceita o caminho explícito na variável {@code PENNA_PARIDADE_ESPERADO}.
 */
public final class Esperado {

    private final Path pasta;

    private Esperado(Path pasta) {
        this.pasta = pasta;
    }

    public static Esperado localizar() {
        String explicito = System.getenv("PENNA_PARIDADE_ESPERADO");
        if (explicito != null && !explicito.isBlank()) {
            return new Esperado(Path.of(explicito));
        }
        for (Path p = Path.of("").toAbsolutePath(); p != null; p = p.getParent()) {
            Path candidato = p.resolve("paridade").resolve("esperado");
            if (Files.isRegularFile(candidato.resolve("MANIFESTO.json"))) {
                return new Esperado(candidato);
            }
        }
        throw new IllegalStateException("pasta paridade/esperado não encontrada acima de " + Path.of("").toAbsolutePath());
    }

    public Path pasta() {
        return pasta;
    }

    /** Os casos do corpus (uma pasta por planilha), em ordem. */
    public List<String> casos() {
        try (Stream<Path> itens = Files.list(pasta)) {
            return itens.filter(Files::isDirectory)
                    .map(p -> p.getFileName().toString())
                    .filter(nome -> !nome.equals("vetores"))
                    .sorted()
                    .toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Bytes exatos de um arquivo de referência ({@code caso/arquivo}). */
    public byte[] bytes(String caso, String arquivo) {
        try {
            return Files.readAllBytes(pasta.resolve(caso).resolve(arquivo));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
