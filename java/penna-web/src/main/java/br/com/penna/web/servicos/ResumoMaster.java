package br.com.penna.web.servicos;

import br.com.penna.nucleo.core.JsonPython;
import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Supplier;
import tools.jackson.databind.ObjectMapper;

/**
 * Resumo para o master (D-35): só totais. O analista monta e envia; o master lê o último envio de cada competência
 * ({@code ficha/servicos/resumo_master.py}). O resumo nunca leva nome, CPF, CNS, número de APAC nem qualquer dado de
 * paciente.
 */
public final class ResumoMaster {

    static final int LIMITE_PROCEDIMENTOS = 30;
    private static final ObjectMapper JSON = new ObjectMapper();
    /** Só para reaproveitar as consultas do painel (todos os setores). */
    private static final Usuario TODOS = new Usuario(0, "resumo", "Resumo", "analista", "");

    private final Escrita escrita;
    private final Supplier<LocalDateTime> relogio;
    private final Estoque estoque;
    private final Painel painel;

    public ResumoMaster(Escrita escrita, Supplier<LocalDateTime> relogio, Estoque estoque, Painel painel) {
        this.escrita = escrita;
        this.relogio = relogio;
        this.estoque = estoque;
        this.painel = painel;
    }

    /** {@code montar}: totais da competência, ao vivo (é o que seria enviado agora). */
    @SuppressWarnings("unchecked")
    public Map<String, Object> montar(String competencia, Map<String, String> nomes) {
        Map<String, String> n = nomes == null ? Map.of() : nomes;
        Map<String, Long> contagem = new LinkedHashMap<>();
        escrita.jdbc().sql("SELECT estado, COUNT(*) n FROM ficha WHERE competencia = ? AND estado != 'descartada' "
                + "GROUP BY estado").param(competencia).query().listOfRows()
                .forEach(r -> contagem.put((String) r.get("estado"), (Long) r.get("n")));
        List<Map<String, Object>> porSetor = escrita.jdbc().sql("SELECT setor, COUNT(*) n FROM ficha WHERE "
                + "competencia = ? AND estado != 'descartada' GROUP BY setor ORDER BY setor").param(competencia)
                .query().listOfRows().stream().map(r -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("setor", r.get("setor"));
                    m.put("total", r.get("n"));
                    return m;
                }).toList();
        Map<String, Long> quantidades = new TreeMap<>();
        for (Map<String, Object> linha : escrita.jdbc().sql("SELECT dados FROM ficha WHERE competencia = ? AND "
                + "estado != 'descartada'").param(competencia).query().listOfRows()) {
            Map<String, Object> dados = JSON.readValue(linha.get("dados").toString(), Map.class);
            Map<String, Object> entrada = dados.get("entrada") instanceof Map<?, ?> e ? (Map<String, Object>) e
                    : Map.of();
            if (entrada.get("procedimento") instanceof String p && !p.isEmpty()) {
                quantidades.merge(p, 1L, Long::sum);
            }
            if (entrada.get("secundarios") instanceof List<?> secundarios) {
                for (Object o : secundarios) {
                    Map<String, Object> s = (Map<String, Object>) o;
                    if (Boolean.TRUE.equals(s.get("marcado")) && s.get("codigo") instanceof String c && !c.isEmpty()) {
                        quantidades.merge(c, (long) Fichas.inteiro(s.get("quantidade"), 1), Long::sum);
                    }
                }
            }
        }
        Map<String, Long> numeros = estoque.resumoDoMes(competencia);
        List<Map.Entry<String, Long>> ordenados = new ArrayList<>(quantidades.entrySet());
        ordenados.sort((a, b) -> a.getValue().equals(b.getValue()) ? a.getKey().compareTo(b.getKey())
                : Long.compare(b.getValue(), a.getValue()));
        List<Map<String, Object>> procedimentos = new ArrayList<>();
        for (Map.Entry<String, Long> e : ordenados.subList(0, Math.min(LIMITE_PROCEDIMENTOS, ordenados.size()))) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("codigo", e.getKey());
            m.put("nome", n.getOrDefault(e.getKey(), ""));
            m.put("total", e.getValue());
            procedimentos.add(m);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("competencia", competencia);
        r.put("rotulo", Painel.rotuloDoMes(competencia));
        r.put("total_fichas", contagem.values().stream().mapToLong(Long::longValue).sum());
        r.put("total_procedimentos", quantidades.values().stream().mapToLong(Long::longValue).sum());
        r.put("estados", Painel.estados(contagem));
        r.put("setores", porSetor);
        r.put("procedimentos", procedimentos);
        r.put("serie", painel.serie(TODOS, competencia, 6));
        r.put("numeros_restantes", numeros.get("livres"));
        r.put("numeros_total", numeros.get("total"));
        return r;
    }

    /** {@code enviar}: guarda uma foto dos totais para o master. Só analista ou administrador. */
    public Map<String, Object> enviar(Usuario usuario, String competencia, Map<String, String> nomes) {
        if (!usuario.reabreFichas()) {
            throw new AcessoRecusado("Só o analista ou o administrador envia o resumo ao master.");
        }
        Map<String, Object> resumo = montar(competencia, nomes);
        escrita.rodar(jdbc -> {
            LocalDateTime agora = relogio.get();
            int id = jdbc.sql("INSERT INTO resumo_master (competencia, dados, enviado_por, enviado_em) VALUES "
                    + "(?, ?, ?, ?) RETURNING id").params(competencia, JsonPython.linha(resumo, false),
                    usuario.login(), Auditoria.carimbo(agora)).query(Integer.class).single();
            Map<String, Object> depois = new LinkedHashMap<>();
            depois.put("competencia", competencia);
            depois.put("fichas", resumo.get("total_fichas"));
            depois.put("procedimentos", resumo.get("total_procedimentos"));
            Auditoria.registrar(jdbc, agora, usuario.login(), "resumo", id, "enviar", null, depois);
        });
        return resumo;
    }

    /** {@code ultimo}: o último resumo enviado da competência. */
    @SuppressWarnings("unchecked")
    public Optional<Map<String, Object>> ultimo(String competencia) {
        return escrita.jdbc().sql("SELECT * FROM resumo_master WHERE competencia = ? ORDER BY id DESC LIMIT 1")
                .param(competencia).query().listOfRows().stream().findFirst().map(l -> {
                    Map<String, Object> m = new LinkedHashMap<>(JSON.readValue(l.get("dados").toString(), Map.class));
                    m.put("enviado_por", l.get("enviado_por"));
                    m.put("enviado_em", l.get("enviado_em"));
                    return m;
                });
    }

    /** {@code competencias_enviadas}: da mais recente para a mais antiga. */
    public List<String> competenciasEnviadas() {
        return escrita.jdbc().sql("SELECT DISTINCT competencia FROM resumo_master ORDER BY competencia DESC")
                .query((rs, i) -> rs.getString(1)).list();
    }

    /** {@code envios}: os últimos envios, do mais novo ao mais antigo. */
    public List<Map<String, Object>> envios(int limite) {
        return escrita.jdbc().sql("SELECT * FROM resumo_master ORDER BY id DESC LIMIT ?").param(limite).query()
                .listOfRows().stream().map(r -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("competencia", r.get("competencia"));
                    m.put("rotulo", Painel.rotuloDoMes((String) r.get("competencia")));
                    m.put("enviado_por", r.get("enviado_por"));
                    m.put("enviado_em", r.get("enviado_em"));
                    return m;
                }).toList();
    }
}
