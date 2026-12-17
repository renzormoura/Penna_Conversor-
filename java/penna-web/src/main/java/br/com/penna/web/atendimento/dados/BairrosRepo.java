package br.com.penna.web.atendimento.dados;

import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Bairros e localidades: são da cidade, a mesma lista para todos os setores. */
@SemEscopo("bairros são da cidade, não de um setor")
public final class BairrosRepo {

    /** Um bairro. */
    public record Bairro(int id, String nome) {
    }

    private final JdbcClient jdbc;

    public BairrosRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Bairro> listar() {
        return jdbc.sql("SELECT id, nome FROM atendimento.bairro WHERE ativo ORDER BY nome")
                .query((r, n) -> new Bairro(r.getInt("id"), r.getString("nome"))).list();
    }

    /** O bairro com esse nome (ignorando maiúsculas); se ainda não existe, cria. */
    public int acharOuCriar(String nome) {
        String limpo = nome.strip();
        return jdbc.sql("SELECT id FROM atendimento.bairro WHERE lower(nome) = lower(:nome)").param("nome", limpo)
                .query(Integer.class).optional().orElseGet(() -> jdbc.sql("INSERT INTO atendimento.bairro (nome) "
                        + "VALUES (:nome) RETURNING id").param("nome", limpo).query(Integer.class).single());
    }
}
