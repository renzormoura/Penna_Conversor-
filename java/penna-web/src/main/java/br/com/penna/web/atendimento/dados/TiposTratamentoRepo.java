package br.com.penna.web.atendimento.dados;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Os tratamentos que cada setor oferece (Fisioterapia: 8; CI: 9), cada um com a sua fila e a sua cor no calendário. */
public final class TiposTratamentoRepo {

    /** Um tipo de tratamento. */
    public record Tipo(int id, int setorId, String nome, String cor, int ordem, boolean ativo,
            String numeroApac) {
    }

    private final JdbcClient jdbc;

    public TiposTratamentoRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Tipo linha(java.sql.ResultSet r, int n) throws java.sql.SQLException {
        return new Tipo(r.getInt("id"), r.getInt("setor_id"), r.getString("nome"), r.getString("cor"), r.getInt("ordem"),
                r.getBoolean("ativo"), r.getString("numero_apac"));
    }

    public int criar(Escopo escopo, String nome, String cor, int ordem) {
        return jdbc.sql("INSERT INTO atendimento.tipo_tratamento (setor_id, nome, cor, ordem) "
                + "VALUES (:setor, :nome, :cor, :ordem) RETURNING id")
                .param("setor", escopo.exigirSetor()).param("nome", nome.strip()).param("cor", cor).param("ordem", ordem)
                .query(Integer.class).single();
    }

    public List<Tipo> listar(Escopo escopo, boolean soAtivos) {
        String sql = "SELECT id, setor_id, nome, cor, ordem, ativo, numero_apac FROM atendimento.tipo_tratamento WHERE "
                + escopo.condicao("setor_id") + (soAtivos ? " AND ativo" : "") + " ORDER BY ordem, nome";
        return escopo.aplicar(jdbc.sql(sql)).query(TiposTratamentoRepo::linha).list();
    }

    /** Atualiza nome, cor e ordem (nome repetido no setor lança {@code DuplicateKeyException}). */
    public boolean atualizar(Escopo escopo, int id, String nome, String cor, int ordem) {
        return escopo.aplicar(jdbc.sql("UPDATE atendimento.tipo_tratamento SET nome = :nome, cor = :cor, ordem = :ordem "
                + "WHERE id = :id AND " + escopo.condicao("setor_id")).param("nome", nome.strip()).param("cor", cor)
                .param("ordem", ordem).param("id", id)).update() > 0;
    }

    public boolean definirAtivo(Escopo escopo, int id, boolean ativo) {
        return escopo.aplicar(jdbc.sql("UPDATE atendimento.tipo_tratamento SET ativo = :ativo WHERE id = :id AND "
                + escopo.condicao("setor_id")).param("ativo", ativo).param("id", id)).update() > 0;
    }

    /** Faixa do estoque de APAC usada por este tratamento (vazio = não é APAC). */
    public boolean definirApac(Escopo escopo, int id, String numeroApac) {
        return escopo.aplicar(jdbc.sql("UPDATE atendimento.tipo_tratamento SET numero_apac = :apac WHERE id = :id AND "
                + escopo.condicao("setor_id")).param("apac", numeroApac).param("id", id)).update() > 0;
    }

    public Optional<Tipo> obter(Escopo escopo, int id) {
        String sql = "SELECT id, setor_id, nome, cor, ordem, ativo, numero_apac FROM atendimento.tipo_tratamento WHERE id = :id AND "
                + escopo.condicao("setor_id");
        return escopo.aplicar(jdbc.sql(sql).param("id", id)).query(TiposTratamentoRepo::linha).optional();
    }
}
