package br.com.penna.web.atendimento.servicos;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Escolhe a tabela do SUS de uma competência entre as que o servidor já baixou: a do mês; sem ela, a mais nova anterior;
 * sem nenhuma anterior, a mais antiga. Quem usa compara a competência devolvida e avisa quando não é a do mês.
 */
public final class TabelasSigtap implements Function<String, Optional<TabelaSigtap>> {

    private final Path pasta;
    private final Supplier<List<String>> emCache;
    private final Map<String, TabelaSigtap> memoria = new ConcurrentHashMap<>();

    public TabelasSigtap(Path pasta, Supplier<List<String>> emCache) {
        this.pasta = pasta;
        this.emCache = emCache;
    }

    @Override
    public Optional<TabelaSigtap> apply(String competencia) {
        List<String> tem = emCache.get().stream().sorted().toList();
        if (tem.isEmpty()) {
            return Optional.empty();
        }
        String escolhida = tem.stream().filter(c -> c.compareTo(competencia) <= 0).reduce((a, b) -> b).orElse(tem.get(0));
        Path zip = pasta.resolve("TabelaUnificada_" + escolhida + ".zip");
        return Files.exists(zip) ? Optional.of(memoria.computeIfAbsent(escolhida, c -> TabelaSigtap.ler(zip, c)))
                : Optional.empty();
    }
}
