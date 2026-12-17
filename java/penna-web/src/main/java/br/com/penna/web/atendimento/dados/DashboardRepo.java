package br.com.penna.web.atendimento.dados;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;

/** As linhas cruas que o Dashboard soma (o cálculo fica em {@code DashboardServico}) e o retrato diário da fila. */
public final class DashboardRepo {

    /** Um tratamento com o que o Dashboard precisa do encaminhamento e do paciente. */
    public record Linha(int tipoId, String situacao, LocalDate entrada, LocalDate primeiroAtendimento, LocalDate saida,
            String motivoSaida, int encaminhamentoId, String prioridade, String diagnostico, String unidade, int pacienteId,
            String sexo, LocalDate nascimento, String bairro) {
    }

    /** Um horário da agenda. */
    public record Sessao(String resultado, LocalDateTime inicio, int tipoId) {
    }

    /** Quantas pessoas estavam na fila de todos os tratamentos em um dia. */
    public record Retrato(LocalDate data, long quantidade) {
    }

    private final JdbcClient jdbc;

    public DashboardRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<Linha> tratamentos(Escopo escopo, Integer tipoId) {
        String sql = "SELECT t.tipo_id, t.situacao, t.data_entrada_fila, t.data_primeiro_atendimento, t.data_saida, "
                + "m.nome AS motivo, e.id AS enc_id, e.prioridade, d.nome AS diagnostico, u.nome AS unidade, p.id AS pac_id, "
                + "p.sexo, p.data_nascimento, b.nome AS bairro FROM atendimento.tratamento t "
                + "JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id "
                + "LEFT JOIN atendimento.motivo_saida m ON m.id = t.motivo_saida_id "
                + "LEFT JOIN atendimento.diagnostico d ON d.id = e.diagnostico_id "
                + "LEFT JOIN atendimento.unidade_origem u ON u.id = e.unidade_origem_id "
                + "LEFT JOIN atendimento.bairro b ON b.id = p.bairro_id "
                + "WHERE NOT p.arquivado AND " + escopo.condicao("p.setor_id") + (tipoId == null ? "" : " AND t.tipo_id = :tipo");
        JdbcClient.StatementSpec c = escopo.aplicar(jdbc.sql(sql));
        if (tipoId != null) {
            c = c.param("tipo", tipoId);
        }
        return c.query((r, n) -> new Linha(r.getInt("tipo_id"), r.getString("situacao"),
                r.getObject("data_entrada_fila", LocalDate.class), r.getObject("data_primeiro_atendimento", LocalDate.class),
                r.getObject("data_saida", LocalDate.class), r.getString("motivo"), r.getInt("enc_id"),
                r.getString("prioridade"), r.getString("diagnostico"), r.getString("unidade"), r.getInt("pac_id"),
                r.getString("sexo"), r.getObject("data_nascimento", LocalDate.class), r.getString("bairro"))).list();
    }

    public List<Sessao> sessoes(Escopo escopo, LocalDate de, LocalDate ate, Integer tipoId) {
        String sql = "SELECT a.resultado, a.inicio, t.tipo_id FROM atendimento.atendimento a "
                + "JOIN atendimento.tratamento t ON t.id = a.tratamento_id "
                + "JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id WHERE NOT p.arquivado AND a.inicio >= :de "
                + "AND a.inicio < :ate AND " + escopo.condicao("p.setor_id") + (tipoId == null ? "" : " AND t.tipo_id = :tipo");
        JdbcClient.StatementSpec c = escopo.aplicar(jdbc.sql(sql)).param("de", de.atStartOfDay())
                .param("ate", ate.plusDays(1).atStartOfDay());
        if (tipoId != null) {
            c = c.param("tipo", tipoId);
        }
        return c.query((r, n) -> new Sessao(r.getString("resultado"), r.getObject("inicio", LocalDateTime.class),
                r.getInt("tipo_id"))).list();
    }

    /** O tamanho da fila por dia (soma dos tratamentos do escopo), do mais antigo ao mais novo. */
    public List<Retrato> retratos(Escopo escopo, LocalDate de, LocalDate ate, Integer tipoId) {
        String sql = "SELECT r.data, SUM(r.quantidade) AS quantidade FROM atendimento.retrato_fila r "
                + "JOIN atendimento.tipo_tratamento tt ON tt.id = r.tipo_id WHERE r.data BETWEEN :de AND :ate AND "
                + escopo.condicao("tt.setor_id") + (tipoId == null ? "" : " AND tt.id = :tipo") + " GROUP BY r.data ORDER BY r.data";
        JdbcClient.StatementSpec c = escopo.aplicar(jdbc.sql(sql)).param("de", de).param("ate", ate);
        if (tipoId != null) {
            c = c.param("tipo", tipoId);
        }
        return c.query((r, n) -> new Retrato(r.getObject("data", LocalDate.class), r.getLong("quantidade"))).list();
    }

    /** Grava o retrato de hoje para os tratamentos do escopo que ainda não o têm (uma linha por tratamento e dia). */
    public void registrarRetrato(Escopo escopo, LocalDate hoje) {
        escopo.aplicar(jdbc.sql("INSERT INTO atendimento.retrato_fila (data, tipo_id, quantidade) "
                + "SELECT :hoje, tt.id, (SELECT COUNT(*) FROM atendimento.tratamento t "
                + "JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id "
                + "WHERE t.tipo_id = tt.id AND t.situacao = 'AGUARDANDO' AND NOT p.arquivado) "
                + "FROM atendimento.tipo_tratamento tt WHERE " + escopo.condicao("tt.setor_id")
                + " ON CONFLICT (data, tipo_id) DO NOTHING")).param("hoje", hoje).update();
    }
}
