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

    /** Um fato do Penna (fichas, arquivos, contas, entradas). */
    public record FatoDoPenna(String quando, String usuario, String entidade, String entidadeId, String acao) {
    }

    private static final String SEM_OCULTOS =
            " AND NOT EXISTS (SELECT 1 FROM atendimento.usuario_oculto o WHERE o.usuario_id = %s)";

    private static String noPenna(Escopo escopo, Filtro f, boolean comOcultos) {
        return " FROM public.auditoria a LEFT JOIN public.usuario u ON u.login = a.usuario "
                + "LEFT JOIN atendimento.perfil_usuario p ON p.usuario_id = u.id WHERE " + escopo.condicao("p.setor_id")
                + (f.usuarioId() == null ? "" : " AND u.id = :usuario") + (f.de() == null ? "" : " AND a.quando >= :de")
                + (f.ate() == null ? "" : " AND a.quando < :ate") + (comOcultos ? "" : SEM_OCULTOS.formatted("u.id"));
    }

    private static JdbcClient.StatementSpec ligarPenna(Escopo escopo, JdbcClient.StatementSpec c, Filtro f) {
        c = escopo.aplicar(c);
        if (f.usuarioId() != null) {
            c = c.param("usuario", f.usuarioId());
        }
        if (f.de() != null) {
            c = c.param("de", f.de().toString());
        }
        if (f.ate() != null) {
            c = c.param("ate", f.ate().plusDays(1).toString());
        }
        return c;
    }

    public List<FatoDoPenna> listarPenna(Escopo escopo, Filtro filtro, boolean comOcultos, int limite, int deslocamento) {
        String sql = "SELECT a.quando, COALESCE(u.nome, a.usuario) AS nome, a.entidade, a.entidade_id, a.acao"
                + noPenna(escopo, filtro, comOcultos) + " ORDER BY a.id DESC LIMIT :limite OFFSET :desl";
        return ligarPenna(escopo, jdbc.sql(sql), filtro).param("limite", limite).param("desl", deslocamento)
                .query((r, n) -> new FatoDoPenna(r.getString("quando").replace('T', ' '), r.getString("nome"),
                        r.getString("entidade"), r.getString("entidade_id"), r.getString("acao"))).list();
    }

    public long contarPenna(Escopo escopo, Filtro filtro, boolean comOcultos) {
        return ligarPenna(escopo, jdbc.sql("SELECT COUNT(*)" + noPenna(escopo, filtro, comOcultos)), filtro)
                .query(Long.class).single();
    }

    public List<Registro> listar(Escopo escopo, Filtro filtro, int limite, int deslocamento) {
        return listar(escopo, filtro, false, limite, deslocamento);
    }

    public List<Registro> listar(Escopo escopo, Filtro filtro, boolean comOcultos, int limite, int deslocamento) {
        String sql = "SELECT ev.registrado_em, u.nome AS usuario, p.id AS pac_id, p.nome, ev.tipo, ev.descricao "
                + "FROM atendimento.evento ev JOIN atendimento.paciente p ON p.id = ev.paciente_id "
                + "JOIN public.usuario u ON u.id = ev.usuario_id" + onde(escopo, filtro)
                + (comOcultos ? "" : SEM_OCULTOS.formatted("u.id")) + " ORDER BY ev.registrado_em DESC, ev.id DESC LIMIT :limite OFFSET :desl";
        return ligar(escopo, jdbc.sql(sql), filtro).param("limite", limite).param("desl", deslocamento)
                .query((r, n) -> new Registro(r.getObject("registrado_em", LocalDateTime.class), r.getString("usuario"),
                        r.getInt("pac_id"), r.getString("nome"), r.getString("tipo"), r.getString("descricao"))).list();
    }

    public long contar(Escopo escopo, Filtro filtro) {
        return contar(escopo, filtro, false);
    }

    public long contar(Escopo escopo, Filtro filtro, boolean comOcultos) {
        String sql = "SELECT COUNT(*) FROM atendimento.evento ev JOIN atendimento.paciente p ON p.id = ev.paciente_id "
                + "JOIN public.usuario u ON u.id = ev.usuario_id" + onde(escopo, filtro)
                + (comOcultos ? "" : SEM_OCULTOS.formatted("u.id"));
        return ligar(escopo, jdbc.sql(sql), filtro).query(Long.class).single();
    }
}
