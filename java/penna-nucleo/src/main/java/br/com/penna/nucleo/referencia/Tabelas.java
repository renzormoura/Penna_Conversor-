package br.com.penna.nucleo.referencia;

import br.com.penna.nucleo.caminhos.Caminhos;
import br.com.penna.nucleo.referencia.sigtap.CacheSigtap;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * As tabelas SIA/SIGTAP ({@code S_PA}, {@code S_PAPA}, {@code S_CID}...), procuradas numa ordem fixa e guardadas em
 * memória ({@code penna/reference/tables.py}).
 *
 * <p>Ordem de busca de {@code NOME}, pasta por pasta:
 * <ol>
 *   <li>{@code NOME.DBF}, {@code NOME.dbf}, {@code NOME.ZBF}, {@code NOME.zbf} na pasta;</li>
 *   <li>os backups mensais {@code BACKUP/<AAAAMM>/NOME.ZBF}, do mais recente para o mais antigo;</li>
 *   <li>depois de todas as pastas, as tabelas do ZIP do SIGTAP (só se a competência do SIGTAP for informada).</li>
 * </ol>
 * Arquivo ilegível ou sem registro é pulado. O cache é por arquivo e data de modificação: só relê quando o arquivo
 * muda.
 *
 * <p>No Python a lista de candidatos também era memorizada; aqui ela é refeita a cada busca (é uma listagem de
 * pasta), o que não muda o resultado.
 */
public final class Tabelas {

    private static final List<String> SUFIXOS = List.of(".DBF", ".dbf", ".ZBF", ".zbf");
    private static final Set<String> TABELAS_SIGTAP = Set.of("S_PAREGR", "S_PAPA", "S_PAHA", "S_PA", "S_CID");
    /** As tabelas que dizem se a competência está coberta localmente, com o campo de competência de cada uma. */
    private static final Map<String, String> CAMPO_COMPETENCIA = Map.of(
            "S_PAREGR", "REG_CMP", "S_PAPA", "PAPA_CMP", "S_PAHA", "PAHA_CMP");

    private record EmCache(FileTime modificado, List<Map<String, String>> registros) {
    }

    private final List<Path> pastas;
    private final CacheSigtap sigtap;
    private final Map<Path, EmCache> cache = new ConcurrentHashMap<>();

    /**
     * @param pastas onde procurar, em ordem
     * @param sigtap o cache do SIGTAP, ou {@code null} para nunca usar o SIGTAP
     */
    public Tabelas(List<Path> pastas, CacheSigtap sigtap) {
        this.pastas = List.copyOf(pastas);
        this.sigtap = sigtap;
    }

    /** O padrão do programa: a instalação do APAC-MAG ({@code PENNA_APAC_DIR}) e depois as bases do projeto. */
    public static Tabelas padrao(Path basesDoProjeto, CacheSigtap sigtap) {
        return new Tabelas(List.of(Caminhos.instalacaoAntiga(), basesDoProjeto), sigtap);
    }

    /** Só uma pasta, sem SIGTAP (o {@code diretorio=} do Python). */
    public static Tabelas naPasta(Path pasta) {
        return new Tabelas(List.of(pasta), null);
    }

    /** {@code carregar_tabela(nome)}: os registros da tabela, ou vazio se não foi achada. */
    public Optional<List<Map<String, String>>> carregar(String nome) {
        return carregar(nome, null);
    }

    /** {@code carregar_tabela(nome, sigtap_competencia=...)}: como {@link #carregar(String)}, com o SIGTAP no fim. */
    public Optional<List<Map<String, String>>> carregar(String nome, String sigtapCompetencia) {
        for (Path caminho : candidatos(nome)) {
            FileTime modificado = modificado(caminho);
            if (modificado == null) {
                continue;
            }
            EmCache emCache = cache.get(caminho);
            if (emCache != null && emCache.modificado().equals(modificado)) {
                return Optional.of(emCache.registros());
            }
            boolean zbf = caminho.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zbf");
            Optional<List<Map<String, String>>> registros = zbf ? Dbf.lerZbf(caminho) : Dbf.lerArquivo(caminho);
            if (registros.isPresent() && !registros.get().isEmpty()) {
                cache.put(caminho, new EmCache(modificado, registros.get()));
                return registros;
            }
        }
        String maiusculo = nome.toUpperCase(Locale.ROOT);
        if (sigtap != null && sigtapCompetencia != null && !sigtapCompetencia.isEmpty()
                && TABELAS_SIGTAP.contains(maiusculo)) {
            // o ZIP já deve estar em disco: baixar é decisão de quem chama
            List<Map<String, String>> registros = sigtap.carregar(sigtapCompetencia)
                    .map(t -> t.get(maiusculo)).orElse(List.of());
            if (!registros.isEmpty()) {
                return Optional.of(registros);
            }
        }
        return Optional.empty();
    }

    /**
     * {@code competencia_disponivel_local}: as tabelas locais S_PAREGR, S_PAPA e S_PAHA cobrem a competência? Serve
     * para decidir se é preciso oferecer o download do SIGTAP.
     */
    public boolean competenciaDisponivelLocal(String competencia) {
        for (Map.Entry<String, String> e : CAMPO_COMPETENCIA.entrySet()) {
            Optional<List<Map<String, String>>> registros = carregar(e.getKey());
            if (registros.isEmpty() || Vigencia.porCompetencia(registros.get(), e.getValue(), competencia).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /** {@code _caminhos_candidatos}: os caminhos possíveis da tabela, por prioridade (podem não existir). */
    List<Path> candidatos(String nome) {
        String maiusculo = nome.toUpperCase(Locale.ROOT);
        List<Path> candidatos = new ArrayList<>();
        for (Path pasta : pastas) {
            for (String sufixo : SUFIXOS) {
                candidatos.add(pasta.resolve(maiusculo + sufixo));
            }
            Path backup = pasta.resolve("BACKUP");
            if (Files.exists(backup)) {
                List<Path> meses = meses(backup);
                for (String ext : List.of("ZBF", "zbf")) {
                    for (Path mes : meses) {
                        Path arquivo = mes.resolve(maiusculo + "." + ext);
                        if (Files.exists(arquivo)) {
                            candidatos.add(arquivo);
                        }
                    }
                }
            }
        }
        return candidatos;
    }

    /** As pastas dentro de BACKUP, do nome maior (mês mais recente) para o menor; nomes com ponto ficam de fora. */
    private static List<Path> meses(Path backup) {
        try (Stream<Path> itens = Files.list(backup)) {
            return itens.filter(p -> !p.getFileName().toString().startsWith("."))
                    .sorted(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed())
                    .toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    private static FileTime modificado(Path caminho) {
        try {
            return Files.exists(caminho) ? Files.getLastModifiedTime(caminho) : null;
        } catch (IOException e) {
            return null;
        }
    }
}
