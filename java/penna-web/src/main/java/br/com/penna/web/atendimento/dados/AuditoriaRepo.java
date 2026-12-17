package br.com.penna.web.atendimento.dados;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;

/** O que cada pessoa fez no Atendimento (os eventos que têm autor), do mais recente ao mais antigo. */
public final class AuditoriaRepo {

    /** Um registro da auditoria. */
    public record Registro(LocalDateTime quando, String usuario, int pacienteId, String paciente, String tipo,
            String descricao) {
    }

    /** O que filtrar (campos nulos ou vazios não filtram). */
    public record Filtro(Integer usuarioId, String tipo, LocalDate de, LocalDate ate, String paciente) {
    }

    private final JdbcClient jdbc;

    public AuditoriaRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static String onde(Escopo escopo, Filtro f) {
        StringBuilder w = new StringBuilder(" WHERE ev.usuario_id IS NOT NULL AND " + escopo.condicao("p.setor_id"));
        if (f.usuarioId() != null) {
            w.append(" AND ev.usuario_id = :usuario");
        }
        if (f.tipo() != null && !f.tipo().isBlank()) {
            w.append(" AND ev.tipo = :tipo");
        }
        if (f.de() != null) {
            w.append(" AND ev.registrado_em >= :de");
        }
        if (f.ate() != null) {
            w.append(" AND ev.registrado_em < :ate");
        }
        if (f.paciente() != null && !f.paciente().isBlank()) {
            w.append(" AND p.nome_norm LIKE :paciente");
        }
        return w.toString();
    }

    private static JdbcClient.StatementSpec ligar(Escopo escopo, JdbcClient.StatementSpec c, Filtro f) {
        c = escopo.aplicar(c);
        if (f.usuarioId() != null) {
            c = c.param("usuario", f.usuarioId());
        }
        if (f.tipo() != null && !f.tipo().isBlank()) {
            c = c.param("tipo", f.tipo());
        }
        if (f.de() != null) {
            c = c.param("de", f.de().atStartOfDay());
        }
        if (f.ate() != null) {
            c = c.param("ate", f.ate().plusDays(1).atStartOfDay());
        }
        if (f.paciente() != null && !f.paciente().isBlank()) {
            c = c.param("paciente", "%" + f.paciente().strip().toUpperCase(java.util.Locale.ROOT).replace("%", "") + "%");
        }
        return c;
    }

    public List<Registro> listar(Escopo escopo, Filtro filtro, int limite, int deslocamento) {
        String sql = "SELECT ev.registrado_em, u.nome AS usuario, p.id AS pac_id, p.nome, ev.tipo, ev.descricao "
                + "FROM atendimento.evento ev JOIN atendimento.paciente p ON p.id = ev.paciente_id "
                + "JOIN public.usuario u ON u.id = ev.usuario_id" + onde(escopo, filtro)
                + " ORDER BY ev.registrado_em DESC, ev.id DESC LIMIT :limite OFFSET :desl";
        return ligar(escopo, jdbc.sql(sql), filtro).param("limite", limite).param("desl", deslocamento)
                .query((r, n) -> new Registro(r.getObject("registrado_em", LocalDateTime.class), r.getString("usuario"),
                        r.getInt("pac_id"), r.getString("nome"), r.getString("tipo"), r.getString("descricao"))).list();
    }

    public long contar(Escopo escopo, Filtro filtro) {
        String sql = "SELECT COUNT(*) FROM atendimento.evento ev JOIN atendimento.paciente p ON p.id = ev.paciente_id "
                + "JOIN public.usuario u ON u.id = ev.usuario_id" + onde(escopo, filtro);
        return ligar(escopo, jdbc.sql(sql), filtro).query(Long.class).single();
    }
}
