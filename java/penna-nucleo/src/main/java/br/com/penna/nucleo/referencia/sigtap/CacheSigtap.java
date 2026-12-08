package br.com.penna.nucleo.referencia.sigtap;

import br.com.penna.nucleo.core.ComoPython;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

/**
 * O SIGTAP guardado: os ZIP em disco (para usar sem internet) e as tabelas já convertidas em memória
 * ({@code sigtap/store.py}).
 *
 * <p>Diferença de propósito: o ZIP baixado é gravado num arquivo temporário e só depois renomeado, para que um
 * download interrompido nunca vire cache (o Python gravava direto no nome final).
 */
public final class CacheSigtap {

    /** Abaixo disto o arquivo é um download incompleto, não um ZIP válido. */
    public static final long TAMANHO_MINIMO_ZIP = 100_000;

    private static final Pattern NOME_EM_CACHE = Pattern.compile("TabelaUnificada_(\\d{6})\\.zip",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);

    private final Path pasta;
    private final BaixadorSigtap baixador;
    private final Map<String, Map<String, List<Map<String, String>>>> memoria = new ConcurrentHashMap<>();

    /**
     * @param pasta onde os ZIP ficam guardados (criada quando preciso)
     * @param baixador quem busca no FTP, ou {@code null} para só usar o que já está em disco
     */
    public CacheSigtap(Path pasta, BaixadorSigtap baixador) {
        this.pasta = pasta;
        this.baixador = baixador;
    }

    private Path caminhoZip(String competencia) {
        return pasta.resolve("TabelaUnificada_" + competencia + ".zip");
    }

    private static boolean zipValido(Path arquivo) {
        try {
            return Files.isRegularFile(arquivo) && Files.size(arquivo) > TAMANHO_MINIMO_ZIP;
        } catch (IOException e) {
            return false;
        }
    }

    /** {@code listar_competencias_cache}: as competências já baixadas, da mais recente para a mais antiga. */
    public List<String> competenciasEmCache() {
        if (!Files.isDirectory(pasta)) {
            return List.of();
        }
        PathMatcher glob = FileSystems.getDefault().getPathMatcher("glob:TabelaUnificada_??????.zip");
        TreeSet<String> comps = new TreeSet<>(ComoPython::comparar);
        try (Stream<Path> itens = Files.list(pasta)) {
            itens.map(Path::getFileName).filter(glob::matches).forEach(nome -> {
                Matcher m = NOME_EM_CACHE.matcher(nome.toString());
                if (m.lookingAt()) {
                    comps.add(m.group(1));
                }
            });
        } catch (IOException e) {
            return List.of();
        }
        return List.copyOf(comps.descendingSet());
    }

    /** {@code baixar_competencia}: garante o ZIP da competência em disco e devolve o caminho. */
    public Optional<Path> baixar(String competencia, BaixadorSigtap.Progresso progresso) {
        Path destino = caminhoZip(competencia);
        if (zipValido(destino)) {
            return Optional.of(destino);
        }
        if (baixador == null) {
            return Optional.empty();
        }
        Optional<String> nome = baixador.nomeArquivo(competencia);
        if (nome.isEmpty()) {
            return Optional.empty();
        }
        try {
            byte[] conteudo = baixador.baixar(nome.get(), progresso);
            Files.createDirectories(pasta);
            Path temporario = Files.createTempFile(pasta, destino.getFileName().toString() + ".", ".tmp");
            try {
                Files.write(temporario, conteudo);
                Files.move(temporario, destino, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temporario);
            }
        } catch (IOException e) {
            return Optional.empty();
        }
        return Optional.of(destino);
    }

    /**
     * {@code carregar_sigtap_competencia}: as tabelas do SIGTAP da competência no esquema dos DBF (baixa o ZIP se
     * preciso e houver quem baixe). Chaves: S_PAREGR, S_PAPA, S_PAHA, S_PA e S_CID. Vazio se o ZIP não existe ou é
     * inválido.
     */
    public Optional<Map<String, List<Map<String, String>>>> carregar(String competencia) {
        Map<String, List<Map<String, String>>> emMemoria = memoria.get(competencia);
        if (emMemoria != null) {
            return Optional.of(emMemoria);
        }
        Path zip = caminhoZip(competencia);
        if (!zipValido(zip)) {
            zip = baixar(competencia, null).orElse(zip);
        }
        if (!zipValido(zip)) {
            return Optional.empty();
        }
        Map<String, List<Map<String, String>>> resultado = new LinkedHashMap<>();
        try (ZipFile zf = new ZipFile(zip.toFile())) {
            resultado.put("S_PAREGR", tabela(zf, "rl_procedimento_regra_cond", competencia,
                    ParserSigtap::regrasCondicionadas));
            resultado.put("S_PAPA", tabela(zf, "rl_procedimento_compativel", competencia,
                    ParserSigtap::paresCompativeis));
            resultado.put("S_PAHA", tabela(zf, "rl_procedimento_habilitacao", competencia,
                    ParserSigtap::habilitacoes));
            resultado.put("S_PA", tabela(zf, "tb_procedimento", competencia, ParserSigtap::procedimentos));
            resultado.put("S_CID", tabela(zf, "tb_cid", competencia, ParserSigtap::cids));
        } catch (IOException e) {
            return Optional.empty();
        }
        Map<String, List<Map<String, String>>> fixo = Collections.unmodifiableMap(resultado);
        memoria.put(competencia, fixo);
        return Optional.of(fixo);
    }

    /** As três entradas de cada conversor: linhas, competência e layout. */
    @FunctionalInterface
    private interface Conversor {
        List<Map<String, String>> converter(List<String> linhas, String competencia, Map<String, int[]> layout);
    }

    private static List<Map<String, String>> tabela(ZipFile zf, String nome, String competencia, Conversor conversor) {
        return conversor.converter(LayoutSigtap.lerTxt(zf, nome + ".txt"), competencia, LayoutSigtap.lerLayout(zf, nome));
    }

    /** {@code limpar_cache_memoria}: libera as tabelas em memória (ao trocar de competência). */
    public void limparMemoria() {
        memoria.clear();
    }
}
