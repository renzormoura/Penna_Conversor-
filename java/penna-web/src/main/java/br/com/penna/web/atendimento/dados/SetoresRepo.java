package br.com.penna.web.atendimento.dados;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Os setores (Fisioterapia, CI, ...). A lista é a mesma para todos. */
@SemEscopo("a lista de setores é o que define os escopos")
public final class SetoresRepo {

    /** Um setor do Atendimento. */
    public record Setor(int id, String nome, String slug, boolean ativo) {
    }

    private final JdbcClient jdbc;

    public SetoresRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Setor linha(java.sql.ResultSet r, int n) throws java.sql.SQLException {
        return new Setor(r.getInt("id"), r.getString("nome"), r.getString("slug"), r.getBoolean("ativo"));
    }

    public List<Setor> listar() {
        return jdbc.sql("SELECT id, nome, slug, ativo FROM atendimento.setor ORDER BY nome").query(SetoresRepo::linha).list();
    }

    public Optional<Setor> porId(int id) {
        return jdbc.sql("SELECT id, nome, slug, ativo FROM atendimento.setor WHERE id = :id").param("id", id)
                .query(SetoresRepo::linha).optional();
    }

    public Optional<Setor> porSlug(String slug) {
        return jdbc.sql("SELECT id, nome, slug, ativo FROM atendimento.setor WHERE slug = :slug").param("slug", slug)
                .query(SetoresRepo::linha).optional();
    }
}
