package br.com.penna.nucleo.referencia;

import br.com.penna.nucleo.core.ComoPython;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.Stream;

/** Habilitações ativas de um CNES, pela tabela XUPSHA e a competência ({@code penna/reference/cnes.py}). */
public final class HabilitacoesCnes {

    private static final String ARQUIVO = "XUPSHA.DBF";

    private HabilitacoesCnes() {
    }

    /**
     * {@code carregar_habilitacoes_cnes}: as habilitações (HA) ativas do CNES na competência.
     *
     * <p>Vazio quando nenhuma XUPSHA legível com registros existe: a regra fica desativada, para não gerar falso
     * positivo. Competência vazia aceita todas as habilitações do CNES.
     *
     * @param diretorio pasta que tem prioridade (pode ser {@code null})
     * @param basesDoProjeto as bases versionadas ({@code dados/bases_sia})
     * @param instalacao a instalação do APAC-MAG, onde a XUPSHA fica em {@code TXTCNES/<AAAAMM>/}
     */
    public static Optional<SortedSet<String>> carregar(String cnes, String competencia, Path diretorio,
            Path basesDoProjeto, Path instalacao) {
        String comp = competencia == null ? "" : competencia;
        String cnes7 = sete(cnes);
        List<Map<String, String>> registros = null;
        for (Path caminho : candidatos(comp, diretorio, basesDoProjeto, instalacao)) {
            if (Files.exists(caminho)) {
                Optional<List<Map<String, String>>> lidos = Dbf.lerArquivo(caminho);
                if (lidos.isPresent()) {
                    registros = lidos.get();
                    break;
                }
            }
        }
        if (registros == null || registros.isEmpty()) {
            return Optional.empty();
        }
        SortedSet<String> ativas = new TreeSet<>(ComoPython::comparar);
        for (Map<String, String> r : registros) {
            if (!sete(r.get("UPSHA_UPS")).equals(cnes7)) {
                continue;
            }
            String ini = Vigencia.valor(r, "UPSHA_INI");
            String fim = Vigencia.valor(r, "UPSHA_FIM");
            String ha = Vigencia.valor(r, "UPSHA_HA");
            boolean naFaixa = comp.isEmpty()
                    || ComoPython.comparar(ini.isEmpty() ? "000000" : ini, comp) <= 0
                    && ComoPython.comparar(comp, fim.isEmpty() ? "999999" : fim) <= 0;
            if (!ha.isEmpty() && naFaixa) {
                ativas.add(ha);
            }
        }
        return Optional.of(ativas);
    }

    /** {@code (valor or "").zfill(7)[:7]}. */
    private static String sete(String valor) {
        return ComoPython.fatia(ComoPython.zfill(valor == null ? "" : valor, 7), 0, 7);
    }

    /** Onde procurar a XUPSHA: a pasta pedida, as bases do projeto e o TXTCNES do programa original. */
    private static List<Path> candidatos(String competencia, Path diretorio, Path basesDoProjeto, Path instalacao) {
        List<Path> candidatos = new ArrayList<>();
        if (diretorio != null) {
            candidatos.add(diretorio.resolve(ARQUIVO));
        }
        candidatos.add(basesDoProjeto.resolve(ARQUIVO));
        if (Files.exists(instalacao)) {
            Path pastaTxt = instalacao.resolve("TXTCNES");
            if (!competencia.isEmpty()) {
                candidatos.add(pastaTxt.resolve(competencia).resolve(ARQUIVO));
            }
            try (Stream<Path> meses = Files.list(pastaTxt)) {
                meses.filter(p -> !p.getFileName().toString().startsWith("."))
                        .sorted(Comparator.comparing((Path p) -> p.getFileName().toString()).reversed())
                        .map(p -> p.resolve(ARQUIVO))
                        .filter(Files::exists)
                        .forEach(candidatos::add);
            } catch (IOException e) {
                // sem TXTCNES: ficam só os outros lugares
            }
        }
        return candidatos;
    }
}
