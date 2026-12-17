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

    /** Um bairro na tela de configuração (os desativados também aparecem). */
    public record Linha(int id, String nome, boolean ativo) {
    }

    public List<Linha> todos() {
        return jdbc.sql("SELECT id, nome, ativo FROM atendimento.bairro ORDER BY ativo DESC, nome")
                .query((r, n) -> new Linha(r.getInt("id"), r.getString("nome"), r.getBoolean("ativo"))).list();
    }

    /** Cria o bairro; {@code false} se já existe um com esse nome (ignorando maiúsculas). */
    public boolean criar(String nome) {
        return jdbc.sql("INSERT INTO atendimento.bairro (nome) SELECT :n WHERE NOT EXISTS "
                + "(SELECT 1 FROM atendimento.bairro WHERE lower(nome) = lower(:n))").param("n", nome).update() > 0;
    }

    /** {@code false} se outro bairro já tem o nome; lança {@link NaoEncontrado} se o id não existe. */
    public boolean renomear(int id, String nome) {
        if (jdbc.sql("SELECT 1 FROM atendimento.bairro WHERE lower(nome) = lower(:n) AND id <> :id").param("n", nome)
                .param("id", id).query().listOfRows().size() > 0) {
            return false;
        }
        if (jdbc.sql("UPDATE atendimento.bairro SET nome = :n WHERE id = :id").param("n", nome).param("id", id).update() == 0) {
            throw new NaoEncontrado("Bairro");
        }
        return true;
    }

    public void definirAtivo(int id, boolean ativo) {
        if (jdbc.sql("UPDATE atendimento.bairro SET ativo = :a WHERE id = :id").param("a", ativo).param("id", id).update() == 0) {
            throw new NaoEncontrado("Bairro");
        }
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
