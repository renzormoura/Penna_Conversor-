package br.com.penna.web.servicos;

import br.com.penna.nucleo.core.ComoPython;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * CIDs que o SIGTAP aceita em cada procedimento ({@code rl_procedimento_cid}), com o nome do CID ({@code tb_cid}), lidos
 * do ZIP do SIGTAP que o Conversor já guarda em {@code dados/sigtap_cache} ({@code ficha/servicos/cids.py}). Só
 * leitura.
 */
public final class Cids {

    private static final Charset CP1252 = Charset.forName("windows-1252");

    /** Um CID aceito no procedimento. */
    public record Cid(String codigo, String nome, boolean principal) {

        /** {@code {codigo, nome, principal}} como a tela recebe. */
        public Map<String, Object> comoMapa() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("codigo", codigo);
            m.put("nome", nome);
            m.put("principal", principal);
            return m;
        }
    }

    private record Tabelas(Map<String, List<Cid>> porProcedimento, Map<String, String> nomes) {
    }

    private final Path pastaCache;
    private final Supplier<List<String>> competenciasEmCache;
    private final Map<Path, Tabelas> memoria = new ConcurrentHashMap<>();

    /**
     * @param pastaCache onde ficam os {@code TabelaUnificada_AAAAMM.zip}
     * @param competenciasEmCache as competências que existem lá (pode lançar {@link UncheckedIOException})
     */
    public Cids(Path pastaCache, Supplier<List<String>> competenciasEmCache) {
        this.pastaCache = pastaCache;
        this.competenciasEmCache = competenciasEmCache;
    }

    /** {@code _zip_da_competencia}: o ZIP mais novo que não passa da competência (sem nenhum assim, o mais antigo). */
    private Optional<Path> zipDaCompetencia(String competencia) {
        List<String> emCache;
        try {
            emCache = new ArrayList<>(competenciasEmCache.get());
        } catch (UncheckedIOException e) {
            return Optional.empty();
        }
        if (emCache.isEmpty()) {
            return Optional.empty();
        }
        emCache.sort(ComoPython::comparar);
        List<String> ate = emCache.stream().filter(c -> ComoPython.comparar(c, competencia) <= 0).toList();
        String escolhida = !ate.isEmpty() ? ate.get(ate.size() - 1)
                : !competencia.isEmpty() ? emCache.get(0) : emCache.get(emCache.size() - 1);
        Path caminho = pastaCache.resolve("TabelaUnificada_" + escolhida + ".zip");
        return Files.exists(caminho) ? Optional.of(caminho) : Optional.empty();
    }

    /** {@code ler_txt_zip}: as linhas de um TXT dentro do ZIP (vazio se ausente ou ilegível). */
    private static List<String> linhas(ZipFile zip, String nome) {
        ZipEntry entrada = zip.getEntry(nome);
        if (entrada == null) {
            return List.of();
        }
        try (var in = zip.getInputStream(entrada)) {
            return List.of(new String(in.readAllBytes(), CP1252).split("\r\n|\r|\n", -1));
        } catch (IOException e) {
            return List.of();
        }
    }

    private Tabelas tabelas(Path caminho) {
        Tabelas pronta = memoria.get(caminho);
        if (pronta != null) {
            return pronta;
        }
        Map<String, List<Cid>> porProcedimento = new LinkedHashMap<>();
        Map<String, String> nomes = new LinkedHashMap<>();
        try (ZipFile zip = new ZipFile(caminho.toFile())) {
            for (String linha : linhas(zip, "rl_procedimento_cid.txt")) {
                String proc = ComoPython.strip(ComoPython.fatia(linha, 0, 10));
                String cid = ComoPython.strip(ComoPython.fatia(linha, 10, 14)).toUpperCase(Locale.ROOT);
                if (proc.codePointCount(0, proc.length()) == 10 && !cid.isEmpty()) {
                    porProcedimento.computeIfAbsent(proc, k -> new ArrayList<>()).add(new Cid(cid, "",
                            ComoPython.strip(ComoPython.fatia(linha, 14, 15)).toUpperCase(Locale.ROOT).equals("S")));
                }
            }
            for (String linha : linhas(zip, "tb_cid.txt")) {
                String cid = ComoPython.strip(ComoPython.fatia(linha, 0, 4)).toUpperCase(Locale.ROOT);
                if (!cid.isEmpty()) {
                    nomes.put(cid, ComoPython.strip(ComoPython.fatia(linha, 4, 104)));
                }
            }
        } catch (IOException e) {
            return new Tabelas(Map.of(), Map.of());
        }
        Tabelas t = new Tabelas(porProcedimento, nomes);
        memoria.put(caminho, t);
        return t;
    }

    /**
     * {@code do_procedimento}: os CIDs aceitos, ordenados por código; lista vazia quando o SIGTAP não restringe o CID
     * (ou não há tabela).
     */
    public List<Cid> doProcedimento(String codigo, String competencia) {
        Optional<Path> caminho = zipDaCompetencia(competencia);
        if (caminho.isEmpty()) {
            return List.of();
        }
        Tabelas t = tabelas(caminho.get());
        List<Cid> brutos = new ArrayList<>(t.porProcedimento().getOrDefault(Normalizacao.soDigitos(codigo),
                List.of()));
        brutos.sort((a, b) -> {
            int c = ComoPython.comparar(a.codigo(), b.codigo());
            return c != 0 ? c : Boolean.compare(a.principal(), b.principal());
        });
        return brutos.stream().map(c -> new Cid(c.codigo(), t.nomes().getOrDefault(c.codigo(), ""), c.principal()))
                .toList();
    }

    /** {@code limpar_cache}. */
    public void limparCache() {
        memoria.clear();
    }
}
