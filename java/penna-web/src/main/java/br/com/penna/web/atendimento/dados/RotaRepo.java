package br.com.penna.web.atendimento.dados;

import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/** A rota dos carros: uma parada por linha, de um setor (hoje só o Centro Integrado usa). */
public final class RotaRepo {

    /** Uma parada da rota. {@code dia}: 1 = segunda-feira. {@code passageiros}: um por linha. */
    public record Parada(int id, int dia, LocalTime saida, String veiculo, String passageiros, String horario,
            String local, String acao, String observacao, boolean suspensa) {

        public List<String> listaDePassageiros() {
            return passageiros.lines().map(String::strip).filter(l -> !l.isEmpty()).toList();
        }
    }

    /** O que se digita numa parada. */
    public record Dados(int dia, LocalTime saida, String veiculo, String passageiros, String horario, String local,
            String acao, String observacao) {
    }

    private static final String COLUNAS = "id, dia_semana, saida, veiculo, passageiros, horario_atendimento, local, "
            + "acao, observacao, suspensa";

    private final JdbcClient jdbc;

    public RotaRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Parada linha(java.sql.ResultSet r, int n) throws java.sql.SQLException {
        return new Parada(r.getInt("id"), r.getInt("dia_semana"), r.getObject("saida", LocalTime.class),
                r.getString("veiculo"), r.getString("passageiros"), r.getString("horario_atendimento"),
                r.getString("local"), r.getString("acao"), r.getString("observacao"), r.getBoolean("suspensa"));
    }

    public List<Parada> listar(Escopo escopo) {
        return escopo.aplicar(jdbc.sql("SELECT " + COLUNAS + " FROM atendimento.rota_parada WHERE "
                + escopo.condicao("setor_id") + " ORDER BY dia_semana, saida NULLS LAST, id")).query(RotaRepo::linha).list();
    }

    public Optional<Parada> obter(Escopo escopo, int id) {
        return escopo.aplicar(jdbc.sql("SELECT " + COLUNAS + " FROM atendimento.rota_parada WHERE id = :id AND "
                + escopo.condicao("setor_id")).param("id", id)).query(RotaRepo::linha).optional();
    }

    /** Os veículos já usados (para sugerir ao digitar). */
    public List<String> veiculos(Escopo escopo) {
        return escopo.aplicar(jdbc.sql("SELECT DISTINCT veiculo FROM atendimento.rota_parada WHERE veiculo <> '' AND "
                + escopo.condicao("setor_id") + " ORDER BY veiculo")).query(String.class).list();
    }

    public int criar(Escopo escopo, int usuarioId, Dados d) {
        return jdbc.sql("INSERT INTO atendimento.rota_parada (setor_id, dia_semana, saida, veiculo, passageiros, "
                + "horario_atendimento, local, acao, observacao, atualizado_por_id) VALUES (:setor, :dia, :saida, "
                + ":veiculo, :passageiros, :horario, :local, :acao, :obs, :por) RETURNING id")
                .param("setor", escopo.exigirSetor()).param("dia", d.dia()).param("saida", d.saida())
                .param("veiculo", d.veiculo()).param("passageiros", d.passageiros()).param("horario", d.horario())
                .param("local", d.local()).param("acao", d.acao()).param("obs", d.observacao())
                .param("por", usuarioId).query(Integer.class).single();
    }

    public void atualizar(Escopo escopo, int usuarioId, int id, Dados d) {
        int n = escopo.aplicar(jdbc.sql("UPDATE atendimento.rota_parada SET dia_semana = :dia, saida = :saida, "
                + "veiculo = :veiculo, passageiros = :passageiros, horario_atendimento = :horario, local = :local, "
                + "acao = :acao, observacao = :obs, atualizado_em = now(), atualizado_por_id = :por WHERE id = :id AND "
                + escopo.condicao("setor_id")).param("dia", d.dia()).param("saida", d.saida())
                .param("veiculo", d.veiculo()).param("passageiros", d.passageiros()).param("horario", d.horario())
                .param("local", d.local()).param("acao", d.acao()).param("obs", d.observacao())
                .param("por", usuarioId).param("id", id)).update();
        if (n == 0) {
            throw new NaoEncontrado("Parada");
        }
    }

    public void definirSuspensa(Escopo escopo, int usuarioId, int id, boolean suspensa) {
        int n = escopo.aplicar(jdbc.sql("UPDATE atendimento.rota_parada SET suspensa = :s, atualizado_em = now(), "
                + "atualizado_por_id = :por WHERE id = :id AND " + escopo.condicao("setor_id"))
                .param("s", suspensa).param("por", usuarioId).param("id", id)).update();
        if (n == 0) {
            throw new NaoEncontrado("Parada");
        }
    }

    public void excluir(Escopo escopo, int id) {
        int n = escopo.aplicar(jdbc.sql("DELETE FROM atendimento.rota_parada WHERE id = :id AND "
                + escopo.condicao("setor_id")).param("id", id)).update();
        if (n == 0) {
            throw new NaoEncontrado("Parada");
        }
    }
}
