package br.com.penna.web.atendimento.dados;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/** As listas de apoio de cada setor: unidades de origem, diagnósticos e motivos de saída. */
public final class ListasRepo {

    /** Qual lista (o nome da tabela vem daqui, nunca de fora). */
    public enum Lista {
        UNIDADE_ORIGEM("unidade_origem"), DIAGNOSTICO("diagnostico"), MOTIVO_SAIDA("motivo_saida");

        private final String tabela;

        Lista(String tabela) {
            this.tabela = "atendimento." + tabela;
        }
    }

    /** Um item de lista. */
    public record Item(int id, int setorId, String nome, boolean ativo) {
    }

    private final JdbcClient jdbc;

    public ListasRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Item linha(java.sql.ResultSet r, int n) throws java.sql.SQLException {
        return new Item(r.getInt("id"), r.getInt("setor_id"), r.getString("nome"), r.getBoolean("ativo"));
    }

    /** Cria no setor do escopo; nome repetido no mesmo setor lança {@code DuplicateKeyException}. */
    public int criar(Escopo escopo, Lista lista, String nome) {
        return jdbc.sql("INSERT INTO " + lista.tabela + " (setor_id, nome) VALUES (:setor, :nome) RETURNING id")
                .param("setor", escopo.exigirSetor()).param("nome", nome.strip()).query(Integer.class).single();
    }

    public List<Item> listar(Escopo escopo, Lista lista, boolean soAtivos) {
        String sql = "SELECT id, setor_id, nome, ativo FROM " + lista.tabela + " WHERE " + escopo.condicao("setor_id")
                + (soAtivos ? " AND ativo" : "") + " ORDER BY nome";
        return escopo.aplicar(jdbc.sql(sql)).query(ListasRepo::linha).list();
    }

    /** Muda o nome (nome repetido no setor lança {@code DuplicateKeyException}). Devolve se achou no escopo. */
    public boolean renomear(Escopo escopo, Lista lista, int id, String nome) {
        return escopo.aplicar(jdbc.sql("UPDATE " + lista.tabela + " SET nome = :nome WHERE id = :id AND "
                + escopo.condicao("setor_id")).param("nome", nome.strip()).param("id", id)).update() > 0;
    }

    /** Liga ou desliga o item (some das escolhas, mas continua nos cadastros que já o usam). */
    public boolean definirAtivo(Escopo escopo, Lista lista, int id, boolean ativo) {
        return escopo.aplicar(jdbc.sql("UPDATE " + lista.tabela + " SET ativo = :ativo WHERE id = :id AND "
                + escopo.condicao("setor_id")).param("ativo", ativo).param("id", id)).update() > 0;
    }

    public Optional<Item> obter(Escopo escopo, Lista lista, int id) {
        String sql = "SELECT id, setor_id, nome, ativo FROM " + lista.tabela + " WHERE id = :id AND "
                + escopo.condicao("setor_id");
        return escopo.aplicar(jdbc.sql(sql).param("id", id)).query(ListasRepo::linha).optional();
    }
}
