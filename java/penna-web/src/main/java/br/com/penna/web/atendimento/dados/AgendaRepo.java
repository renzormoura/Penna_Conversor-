package br.com.penna.web.atendimento.dados;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Os horários marcados. Além do escopo de setor, cada leitura respeita {@link Visibilidade}: agenda de profissional que a
 * coordenação ocultou para a pessoa responde como se o horário não existisse (horário sem profissional é de todos).
 */
public final class AgendaRepo {

    /** Quais profissionais a pessoa NÃO enxerga (vazio = todos). */
    public record Visibilidade(Set<Integer> ocultos) {

        public static Visibilidade tudo() {
            return new Visibilidade(Set.of());
        }

        /** O trecho SQL que corta os ocultos ({@code TRUE} se não há). */
        String condicao(String coluna) {
            return ocultos.isEmpty() ? "TRUE" : "(" + coluna + " IS NULL OR " + coluna + " NOT IN (:ocultos))";
        }

        JdbcClient.StatementSpec aplicar(JdbcClient.StatementSpec consulta) {
            return ocultos.isEmpty() ? consulta : consulta.param("ocultos", ocultos);
        }
    }

    /** Um horário da agenda, com o que as telas mostram. */
    public record Horario(int id, int tratamentoId, int pacienteId, String paciente, String telefone, int tipoTratamentoId,
            String tratamento, String cor, LocalDateTime inicio, int duracaoMin, String tipo, Integer profissionalId,
            String profissional, String resultado, String observacao, String situacaoDoTratamento) {

        public LocalDateTime fim() {
            return inicio.plusMinutes(duracaoMin);
        }

        /** Cancelado pela unidade ou desmarcado pelo paciente: o horário não conta no dia (e não é falta). */
        public boolean naoAcontece() {
            return "CANCELADO".equals(resultado) || "DESMARCADO".equals(resultado);
        }

        public boolean pendente() {
            return "AGENDADO".equals(resultado);
        }
    }

    /** Alguém que pode atender no setor (tem perfil nele). */
    public record Profissional(int id, String nome) {
    }

    private static final String SELECT = "SELECT a.id, a.tratamento_id, p.id AS paciente_id, p.nome AS paciente, "
            + "p.telefone, tt.id AS tipo_id, tt.nome AS tratamento, tt.cor, a.inicio, a.duracao_min, a.tipo, "
            + "a.profissional_id, u.nome AS profissional, a.resultado, a.observacao, t.situacao "
            + "FROM atendimento.atendimento a JOIN atendimento.tratamento t ON t.id = a.tratamento_id "
            + "JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
            + "JOIN atendimento.paciente p ON p.id = e.paciente_id "
            + "JOIN atendimento.tipo_tratamento tt ON tt.id = t.tipo_id "
            + "LEFT JOIN public.usuario u ON u.id = a.profissional_id ";

    private final JdbcClient jdbc;

    public AgendaRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Horario linha(java.sql.ResultSet r, int n) throws java.sql.SQLException {
        return new Horario(r.getInt("id"), r.getInt("tratamento_id"), r.getInt("paciente_id"), r.getString("paciente"),
                r.getString("telefone"), r.getInt("tipo_id"), r.getString("tratamento"), r.getString("cor"),
                r.getObject("inicio", LocalDateTime.class), r.getInt("duracao_min"), r.getString("tipo"),
                (Integer) r.getObject("profissional_id"), r.getString("profissional"), r.getString("resultado"),
                r.getString("observacao"), r.getString("situacao"));
    }

    /** Os profissionais do escopo (quem tem perfil de atendimento ali e está ativo). */
    public List<Profissional> profissionais(Escopo escopo) {
        String sql = "SELECT u.id, u.nome FROM public.usuario u JOIN atendimento.perfil_usuario pu ON pu.usuario_id = u.id "
                + "WHERE u.ativo = 1 AND " + escopo.condicao("pu.setor_id") + " ORDER BY u.nome";
        return escopo.aplicar(jdbc.sql(sql)).query((r, n) -> new Profissional(r.getInt("id"), r.getString("nome"))).list();
    }

    /** Horários entre as datas ({@code de} inclusive, {@code ate} exclusive), não de arquivados. */
    public List<Horario> entre(Escopo escopo, Visibilidade vis, LocalDateTime de, LocalDateTime ate, Integer tipoId,
            Integer profissionalId) {
        String sql = SELECT + "WHERE a.inicio >= :de AND a.inicio < :ate AND NOT p.arquivado AND "
                + escopo.condicao("p.setor_id") + " AND " + vis.condicao("a.profissional_id")
                + (tipoId == null ? "" : " AND tt.id = :tipo")
                + (profissionalId == null ? "" : " AND a.profissional_id = :prof") + " ORDER BY a.inicio, a.id";
        JdbcClient.StatementSpec c = jdbc.sql(sql).param("de", de).param("ate", ate);
        if (tipoId != null) {
            c = c.param("tipo", tipoId);
        }
        if (profissionalId != null) {
            c = c.param("prof", profissionalId);
        }
        return vis.aplicar(escopo.aplicar(c)).query(AgendaRepo::linha).list();
    }

    public Optional<Horario> obter(Escopo escopo, Visibilidade vis, int id) {
        String sql = SELECT + "WHERE a.id = :id AND NOT p.arquivado AND " + escopo.condicao("p.setor_id") + " AND "
                + vis.condicao("a.profissional_id");
        return vis.aplicar(escopo.aplicar(jdbc.sql(sql).param("id", id))).query(AgendaRepo::linha).optional();
    }

    /** Os próximos horários de um paciente (ainda agendados, de hoje em diante). */
    public List<Horario> proximosDoPaciente(Escopo escopo, Visibilidade vis, int pacienteId, LocalDateTime desde) {
        String sql = SELECT + "WHERE p.id = :paciente AND a.resultado = 'AGENDADO' AND a.inicio >= :desde AND "
                + escopo.condicao("p.setor_id") + " AND " + vis.condicao("a.profissional_id") + " ORDER BY a.inicio";
        return vis.aplicar(escopo.aplicar(jdbc.sql(sql).param("paciente", pacienteId).param("desde", desde)))
                .query(AgendaRepo::linha).list();
    }

    /** O tratamento de outro horário (agendado ou atendido) deste paciente no mesmo dia e hora, se houver. */
    public Optional<String> repetido(Escopo escopo, int pacienteId, LocalDateTime inicio, Integer exceto) {
        String sql = SELECT + "WHERE p.id = :paciente AND a.inicio = :inicio AND a.resultado IN ('AGENDADO', 'ATENDIDO') AND "
                + "a.id <> :exceto AND " + escopo.condicao("p.setor_id") + " ORDER BY a.id LIMIT 1";
        return escopo.aplicar(jdbc.sql(sql).param("paciente", pacienteId).param("inicio", inicio)
                .param("exceto", exceto == null ? 0 : exceto)).query(AgendaRepo::linha).optional().map(Horario::tratamento);
    }

    /**
     * Marca um horário para o tratamento (que deve ser do escopo, de paciente não arquivado e ainda ativo). O profissional,
     * se vier, deve ter perfil no setor do paciente.
     */
    public int criar(Escopo escopo, int tratamentoId, LocalDateTime inicio, int duracaoMin, String tipo,
            Integer profissionalId, String observacao, Integer usuarioId) {
        int setor = escopo.aplicar(jdbc.sql("SELECT p.setor_id FROM atendimento.tratamento t "
                + "JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id WHERE t.id = :id AND NOT p.arquivado "
                + "AND t.situacao IN ('AGUARDANDO', 'AGENDADO', 'ATENDIDO') AND " + escopo.condicao("p.setor_id"))
                .param("id", tratamentoId)).query(Integer.class).optional()
                .orElseThrow(() -> new NaoEncontrado("Tratamento"));
        if (profissionalId != null && jdbc.sql("SELECT count(*) FROM atendimento.perfil_usuario WHERE usuario_id = :u "
                + "AND setor_id = :s").param("u", profissionalId).param("s", setor).query(Integer.class).single() == 0) {
            throw new NaoEncontrado("Profissional");
        }
        return jdbc.sql("INSERT INTO atendimento.atendimento (tratamento_id, inicio, duracao_min, tipo, profissional_id, "
                + "observacao, criado_por_id) VALUES (:t, :inicio, :duracao, :tipo, :prof, :obs, :usuario) RETURNING id")
                .param("t", tratamentoId).param("inicio", inicio).param("duracao", duracaoMin).param("tipo", tipo)
                .param("prof", profissionalId).param("obs", observacao).param("usuario", usuarioId)
                .query(Integer.class).single();
    }

    /** Muda o resultado (e, se vier, a observação) de um horário visível. */
    public void mudarResultado(Escopo escopo, Visibilidade vis, int id, String resultado, String observacao) {
        obter(escopo, vis, id).orElseThrow(() -> new NaoEncontrado("Horário"));
        jdbc.sql("UPDATE atendimento.atendimento SET resultado = :r, observacao = CASE WHEN :obs = '' THEN observacao "
                + "ELSE :obs END, atualizado_em = now() WHERE id = :id").param("r", resultado)
                .param("obs", observacao == null ? "" : observacao).param("id", id).update();
    }

    /** Muda o dia e a hora de um horário visível. */
    public void remarcar(Escopo escopo, Visibilidade vis, int id, LocalDateTime inicio) {
        obter(escopo, vis, id).orElseThrow(() -> new NaoEncontrado("Horário"));
        jdbc.sql("UPDATE atendimento.atendimento SET inicio = :inicio, atualizado_em = now() WHERE id = :id")
                .param("inicio", inicio).param("id", id).update();
    }
}
