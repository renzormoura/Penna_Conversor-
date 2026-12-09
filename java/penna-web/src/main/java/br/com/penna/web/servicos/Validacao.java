package br.com.penna.web.servicos;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.layout.Colunas;
import br.com.penna.nucleo.validacao.Contexto;
import br.com.penna.nucleo.validacao.Ocorrencia;
import br.com.penna.nucleo.validacao.ResultadoValidacao;
import br.com.penna.nucleo.validacao.Validador;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Conferência das fichas com <b>as mesmas regras do Conversor</b> ({@code ficha/servicos/validacao.py}): aceita as
 * linhas no formato da planilha e devolve o relatório de consistência.
 */
public final class Validacao {

    /**
     * Regras que o Conversor só avisa enquanto não há amostra do APAC (planilhas antigas); a ficha é dado novo e as
     * trata como erro.
     */
    public static final Set<String> CODIGOS_DE_IDENTIFICACAO = Set.of("010093", "010094", "010095", "010096");

    private final Function<String, Contexto.Opcoes> opcoes;
    private final Supplier<Set<String>> competenciasEmCache;

    /**
     * @param opcoes as opções da validação para a competência SIGTAP ({@code null} = as bases locais)
     * @param competenciasEmCache as competências SIGTAP já baixadas
     */
    public Validacao(Function<String, Contexto.Opcoes> opcoes, Supplier<Set<String>> competenciasEmCache) {
        this.opcoes = opcoes;
        this.competenciasEmCache = competenciasEmCache;
    }

    /** {@code tabela}: as linhas como o Conversor as lê do Excel: todas as colunas esperadas, tudo como texto. */
    static List<Map<String, Object>> tabela(List<? extends Map<String, ?>> linhas) {
        List<Map<String, Object>> r = new ArrayList<>();
        for (Map<String, ?> linha : linhas) {
            Map<String, Object> m = new LinkedHashMap<>();
            linha.forEach((k, v) -> m.put(k, v == null ? "" : ComoPython.str(v)));
            for (String c : Colunas.PLANILHA) {
                m.putIfAbsent(c, "");
            }
            r.add(m);
        }
        return r;
    }

    /** {@code validar}: o relatório (ERR bloqueia a geração do TXT; AVS só avisa). */
    public ResultadoValidacao validar(List<? extends Map<String, ?>> linhas, String competencia) {
        String sigtap = competencia.isEmpty() || !competenciasEmCache.get().contains(competencia) ? "" : competencia;
        ResultadoValidacao r = Validador.validar(tabela(linhas), opcoes.apply(sigtap.isEmpty() ? null : sigtap));
        List<Ocorrencia> promovidas = r.ocorrencias().stream().map(o -> CODIGOS_DE_IDENTIFICACAO.contains(o.cod())
                ? new Ocorrencia(o.cmpt(), o.numApac(), Ocorrencia.ERR, o.seq(), o.cod(), o.descricao()) : o).toList();
        return new ResultadoValidacao(promovidas, r.regrasDesativadas());
    }

    /** {@code como_dicts}: para a tela, erros primeiro e depois pelo número da APAC. */
    public static List<Map<String, Object>> comoDicts(List<Ocorrencia> ocorrencias) {
        return ocorrencias.stream().sorted(Comparator.comparing((Ocorrencia o) -> !o.tipo().equals("ERR"))
                .thenComparing(Ocorrencia::numApac, ComoPython::comparar)).map(o -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("tipo", o.tipo());
                    m.put("apac", o.numApac());
                    m.put("codigo", o.cod());
                    m.put("descricao", o.descricao());
                    m.put("bloqueia", o.bloqueia());
                    return m;
                }).toList();
    }

    /** {@code contagem}: erros e avisos. */
    public static Map<String, Object> contagem(List<Ocorrencia> ocorrencias) {
        Map<String, Object> m = new LinkedHashMap<>();
        int erros = (int) ocorrencias.stream().filter(o -> o.tipo().equals("ERR")).count();
        m.put("erros", erros);
        m.put("avisos", ocorrencias.size() - erros);
        return m;
    }
}
