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

    /** Um setor com o que a tela de setores mostra. {@code semCodigo}: tratamentos ativos sem procedimento do BPA. */
    public record Resumo(int id, String nome, String slug, boolean ativo, String cnes, int tratamentos, int semCodigo,
            int pessoas) {
    }

    private static final String PESSOAS = "SELECT count(*) FROM atendimento.perfil_usuario p "
            + "JOIN public.usuario u ON u.id = p.usuario_id WHERE u.ativo <> 0 AND p.setor_id = ";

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

    public List<Resumo> resumos() {
        return jdbc.sql("SELECT s.id, s.nome, s.slug, s.ativo, s.cnes, "
                + "(SELECT count(*) FROM atendimento.tipo_tratamento t WHERE t.setor_id = s.id AND t.ativo) AS tratamentos, "
                + "(SELECT count(*) FROM atendimento.tipo_tratamento t WHERE t.setor_id = s.id AND t.ativo "
                + "AND t.bpa_procedimento = '') AS sem_codigo, (" + PESSOAS + "s.id) AS pessoas "
                + "FROM atendimento.setor s ORDER BY s.ativo DESC, s.nome")
                .query((r, n) -> new Resumo(r.getInt("id"), r.getString("nome"), r.getString("slug"), r.getBoolean("ativo"),
                        r.getString("cnes"), r.getInt("tratamentos"), r.getInt("sem_codigo"), r.getInt("pessoas"))).list();
    }

    public int pessoasAtivas(int id) {
        return jdbc.sql(PESSOAS + ":id").param("id", id).query(Integer.class).single();
    }

    /** Outro setor (que não o {@code id}) já tem este nome, sem ligar para maiúsculas? */
    public boolean nomeUsado(String nome, int id) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM atendimento.setor WHERE lower(nome) = lower(:n) AND id <> :id)")
                .param("n", nome).param("id", id).query(Boolean.class).single();
    }

    public int criar(String nome, String slug, String cnes) {
        return jdbc.sql("INSERT INTO atendimento.setor (nome, slug, cnes) VALUES (:n, :s, :c) RETURNING id").param("n", nome)
                .param("s", slug).param("c", cnes).query(Integer.class).single();
    }

    public void atualizar(int id, String nome, String cnes) {
        jdbc.sql("UPDATE atendimento.setor SET nome = :n, cnes = :c WHERE id = :id").param("n", nome).param("c", cnes)
                .param("id", id).update();
    }

    public void definirAtivo(int id, boolean ativo) {
        jdbc.sql("UPDATE atendimento.setor SET ativo = :a WHERE id = :id").param("a", ativo).param("id", id).update();
    }

    /** Copia indicações (com o CID), unidades que encaminham e motivos de saída ativos para um setor novo. */
    public void copiarListas(int de, int para) {
        for (String t : List.of("unidade_origem", "motivo_saida")) {
            jdbc.sql("INSERT INTO atendimento." + t + " (setor_id, nome) SELECT :para, nome FROM atendimento." + t
                    + " WHERE setor_id = :de AND ativo").param("para", para).param("de", de).update();
        }
        jdbc.sql("INSERT INTO atendimento.diagnostico (setor_id, nome, cid) SELECT :para, nome, cid FROM atendimento.diagnostico "
                + "WHERE setor_id = :de AND ativo").param("para", para).param("de", de).update();
    }
}
