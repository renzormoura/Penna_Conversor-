package br.com.penna.web.atendimento.dados;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;

/** A base do CNES do município: as unidades, quem trabalha em cada uma (com o CBO), os serviços e as equipes. */
@SemEscopo("é o cadastro oficial das unidades do município, igual para todos os setores")
public final class CnesRepo {

    public record Unidade(String cnes, String nome) {
    }

    public record Profissional(String cnes, String cns, String cbo, String nome) {
    }

    public record Servico(String cnes, String servico, String classificacao) {
    }

    public record Equipe(String cnes, String ine, String tipo, String nome) {
    }

    /** Uma base inteira, como veio dos arquivos. */
    public record Base(List<Unidade> unidades, List<Profissional> profissionais, List<Servico> servicos, List<Equipe> equipes) {
    }

    /** O que a conferência consulta. {@code vazia()}: nada foi importado, e então nada se afirma. */
    public record Retrato(Set<String> unidades, Set<String> profissionais, Set<String> ocupacoes, Set<String> servicos) {
        public boolean vazia() {
            return unidades.isEmpty();
        }
    }

    private final JdbcClient jdbc;

    public CnesRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void substituir(Base b, int usuarioId, LocalDateTime quando) {
        for (String t : List.of("cnes_equipe", "cnes_servico", "cnes_profissional", "cnes_unidade")) {
            jdbc.sql("DELETE FROM atendimento." + t).update();
        }
        for (Unidade u : b.unidades()) {
            jdbc.sql("INSERT INTO atendimento.cnes_unidade VALUES (:c, :n) ON CONFLICT DO NOTHING").param("c", u.cnes())
                    .param("n", u.nome()).update();
        }
        for (Profissional p : b.profissionais()) {
            jdbc.sql("INSERT INTO atendimento.cnes_profissional VALUES (:c, :s, :o, :n) ON CONFLICT DO NOTHING").param("c", p.cnes())
                    .param("s", p.cns()).param("o", p.cbo()).param("n", p.nome()).update();
        }
        for (Servico s : b.servicos()) {
            jdbc.sql("INSERT INTO atendimento.cnes_servico VALUES (:c, :s, :k) ON CONFLICT DO NOTHING").param("c", s.cnes())
                    .param("s", s.servico()).param("k", s.classificacao()).update();
        }
        for (Equipe e : b.equipes()) {
            jdbc.sql("INSERT INTO atendimento.cnes_equipe VALUES (:c, :i, :t, :n) ON CONFLICT DO NOTHING").param("c", e.cnes())
                    .param("i", e.ine()).param("t", e.tipo()).param("n", e.nome()).update();
        }
        jdbc.sql("INSERT INTO atendimento.cnes_base VALUES (1, :q, :u) ON CONFLICT (id) DO UPDATE SET importada_em = "
                + "EXCLUDED.importada_em, importada_por_id = EXCLUDED.importada_por_id").param("q", quando).param("u", usuarioId).update();
    }

    public Optional<LocalDateTime> importadaEm() {
        return jdbc.sql("SELECT importada_em FROM atendimento.cnes_base WHERE id = 1").query(LocalDateTime.class).optional();
    }

    private Set<String> conjunto(String sql) {
        return new HashSet<>(jdbc.sql(sql).query(String.class).list());
    }

    public Retrato retrato() {
        return new Retrato(conjunto("SELECT cnes FROM atendimento.cnes_unidade"),
                conjunto("SELECT cnes || '|' || cns || '|' || cbo FROM atendimento.cnes_profissional"),
                conjunto("SELECT DISTINCT cnes || '|' || cbo FROM atendimento.cnes_profissional"),
                conjunto("SELECT cnes || '|' || servico || classificacao FROM atendimento.cnes_servico"));
    }

    public List<Unidade> unidades() {
        return jdbc.sql("SELECT cnes, nome FROM atendimento.cnes_unidade ORDER BY nome")
                .query((r, n) -> new Unidade(r.getString(1), r.getString(2))).list();
    }

    /** Busca por nome, Cartão SUS ou CBO; {@code cnes} vazio = todas as unidades. */
    public List<Profissional> profissionais(String cnes, String busca, int limite) {
        return jdbc.sql("SELECT cnes, cns, cbo, nome FROM atendimento.cnes_profissional WHERE (:c = '' OR cnes = :c) AND "
                + "(nome ILIKE :b OR cns LIKE :b OR cbo LIKE :b) ORDER BY nome, cbo LIMIT :l").param("c", cnes)
                .param("b", "%" + busca.replaceAll("[%_\\\\]", "") + "%").param("l", limite)
                .query((r, n) -> new Profissional(r.getString(1), r.getString(2), r.getString(3), r.getString(4))).list();
    }

    public List<Equipe> equipes(String cnes) {
        return jdbc.sql("SELECT cnes, ine, tipo, nome FROM atendimento.cnes_equipe WHERE (:c = '' OR cnes = :c) ORDER BY nome")
                .param("c", cnes).query((r, n) -> new Equipe(r.getString(1), r.getString(2), r.getString(3), r.getString(4))).list();
    }

    /** Nome e CBO de um Cartão SUS, de preferência na unidade dada. */
    public Map<String, String> profissional(String cns, String cnes) {
        return jdbc.sql("SELECT nome, cbo FROM atendimento.cnes_profissional WHERE cns = :s ORDER BY (cnes = :c) DESC, cbo LIMIT 1")
                .param("s", cns).param("c", cnes).query((r, n) -> Map.of("prof_nome", r.getString(1), "cbo", r.getString(2)))
                .optional().orElse(Map.of());
    }
}
