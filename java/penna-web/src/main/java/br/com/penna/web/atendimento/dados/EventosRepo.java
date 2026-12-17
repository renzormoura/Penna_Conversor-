package br.com.penna.web.atendimento.dados;

import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;

/** A linha do tempo do paciente. Só se registra evento de paciente que o escopo enxerga. */
public final class EventosRepo {

    /** Um fato da linha do tempo. */
    public record Evento(int id, int pacienteId, String tipo, String descricao, LocalDate data) {
    }

    private final JdbcClient jdbc;

    public EventosRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Registra o fato; {@link NaoEncontrado} se o paciente não é do escopo. */
    public int registrar(Escopo escopo, int pacienteId, String tipo, String descricao, LocalDate data, Integer usuarioId) {
        String sql = "INSERT INTO atendimento.evento (paciente_id, tipo, descricao, data, usuario_id) "
                + "SELECT p.id, :tipo, :descricao, :data, :usuario FROM atendimento.paciente p WHERE p.id = :paciente AND "
                + escopo.condicao("p.setor_id") + " RETURNING id";
        return escopo.aplicar(jdbc.sql(sql).param("tipo", tipo).param("descricao", descricao).param("data", data)
                .param("usuario", usuarioId).param("paciente", pacienteId)).query(Integer.class).optional()
                .orElseThrow(() -> new NaoEncontrado("Paciente"));
    }

    /** Registra o fato ligando-o a um encaminhamento e a um tratamento (qualquer um pode ser nulo). */
    public int registrar(Escopo escopo, int pacienteId, Integer encaminhamentoId, Integer tratamentoId, String tipo,
            String descricao, LocalDate data, Integer usuarioId) {
        String sql = "INSERT INTO atendimento.evento (paciente_id, encaminhamento_id, tratamento_id, tipo, descricao, data, "
                + "usuario_id) SELECT p.id, :enc, :trat, :tipo, :descricao, :data, :usuario FROM atendimento.paciente p "
                + "WHERE p.id = :paciente AND " + escopo.condicao("p.setor_id") + " RETURNING id";
        return escopo.aplicar(jdbc.sql(sql).param("enc", encaminhamentoId).param("trat", tratamentoId)
                .param("tipo", tipo).param("descricao", descricao.length() > 255 ? descricao.substring(0, 255) : descricao)
                .param("data", data).param("usuario", usuarioId).param("paciente", pacienteId)).query(Integer.class)
                .optional().orElseThrow(() -> new NaoEncontrado("Paciente"));
    }

    public List<Evento> doPaciente(Escopo escopo, int pacienteId) {
        String sql = "SELECT e.id, e.paciente_id, e.tipo, e.descricao, e.data FROM atendimento.evento e "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id WHERE e.paciente_id = :paciente AND "
                + escopo.condicao("p.setor_id") + " ORDER BY e.data DESC NULLS LAST, e.registrado_em DESC, e.id DESC";
        return escopo.aplicar(jdbc.sql(sql).param("paciente", pacienteId)).query((r, n) -> new Evento(r.getInt("id"),
                r.getInt("paciente_id"), r.getString("tipo"), r.getString("descricao"),
                r.getObject("data", LocalDate.class))).list();
    }
}
