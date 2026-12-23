package br.com.penna.web.atendimento.dados;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/** O número de APAC de cada atendimento e o envio ao faturamento. */
public final class ApacRepo {

    /**
     * A situação de um atendimento para o APAC. {@code tipo}: faixa do estoque que o tratamento usa no CEOF, ou vazio
     * (não é APAC); {@code numero}: vazio enquanto não reservado.
     */
    public record Situacao(int id, LocalDateTime inicio, String tipo, String numero, boolean enviado) {
    }

    private static final String BASE = "SELECT a.id, a.inicio, CASE WHEN s.slug = 'ceof' THEN tt.numero_apac ELSE '' END "
            + "AS tipo, a.numero_apac, "
            + "(a.envio_id IS NOT NULL OR a.bpa_remessa_id IS NOT NULL) AS enviado FROM atendimento.atendimento a "
            + "JOIN atendimento.tratamento t ON t.id = a.tratamento_id "
            + "JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
            + "JOIN atendimento.paciente p ON p.id = e.paciente_id JOIN atendimento.setor s ON s.id = p.setor_id "
            + "JOIN atendimento.tipo_tratamento tt ON tt.id = t.tipo_id WHERE ";

    private final JdbcClient jdbc;

    public ApacRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Situacao linha(java.sql.ResultSet r, int n) throws java.sql.SQLException {
        return new Situacao(r.getInt("id"), r.getObject("inicio", LocalDateTime.class), r.getString("tipo"),
                r.getString("numero_apac"), r.getBoolean("enviado"));
    }

    public Optional<Situacao> obter(Escopo escopo, int atendimentoId) {
        return escopo.aplicar(jdbc.sql(BASE + escopo.condicao("p.setor_id") + " AND a.id = :id")
                .param("id", atendimentoId)).query(ApacRepo::linha).optional();
    }

    /** Atendidos de APAC ainda não enviados; {@code profissionalId} nulo = o setor inteiro. */
    public List<Situacao> aEnviar(Escopo escopo, LocalDate de, LocalDate ate, Integer profissionalId) {
        JdbcClient.StatementSpec c = jdbc.sql(BASE + escopo.condicao("p.setor_id")
                + " AND s.slug = 'ceof' AND tt.numero_apac <> '' AND a.resultado = 'ATENDIDO' AND a.envio_id IS NULL "
                + "AND NOT p.arquivado AND a.inicio >= :de AND a.inicio < :ate"
                + (profissionalId == null ? "" : " AND a.profissional_id = :profissional") + " ORDER BY a.inicio, a.id")
                .param("de", de.atStartOfDay()).param("ate", ate.atStartOfDay());
        if (profissionalId != null) {
            c = c.param("profissional", profissionalId);
        }
        return escopo.aplicar(c).query(ApacRepo::linha).list();
    }

    /**
     * O número de uma ficha do CEOF do mesmo paciente (CPF ou CNS), mês e tipo que nenhum atendimento usa ainda: a
     * ficha foi digitada antes do "Atendido".
     */
    public Optional<String> numeroDeFicha(Escopo escopo, int atendimentoId, String competencia, String tipo) {
        return escopo.aplicar(jdbc.sql("SELECT n.numero FROM atendimento.atendimento a "
                + "JOIN atendimento.tratamento t ON t.id = a.tratamento_id "
                + "JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id "
                + "JOIN public.paciente pp ON pp.cpf = p.cpf OR pp.cns = p.cns "
                + "JOIN public.ficha f ON f.paciente_id = pp.id AND upper(f.setor) = 'CEOF' AND f.estado <> 'descartada' "
                + "JOIN public.numero n ON n.numero = f.numero_apac "
                + "WHERE a.id = :id AND " + escopo.condicao("p.setor_id") + " AND n.competencia = :competencia "
                + "AND n.tipo = :tipo AND n.estado <> 'livre' AND NOT EXISTS "
                + "(SELECT 1 FROM atendimento.atendimento o WHERE o.numero_apac = n.numero) ORDER BY f.id LIMIT 1")
                .param("id", atendimentoId).param("competencia", competencia).param("tipo", tipo))
                .query(String.class).optional();
    }

    public void gravarNumero(Escopo escopo, int atendimentoId, String numero) {
        escopo.aplicar(jdbc.sql("UPDATE atendimento.atendimento a SET numero_apac = :numero WHERE a.id = :id AND EXISTS "
                + "(SELECT 1 FROM atendimento.tratamento t JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id WHERE t.id = a.tratamento_id AND "
                + escopo.condicao("p.setor_id") + ")").param("numero", numero).param("id", atendimentoId)).update();
    }

    public int criarEnvio(Escopo escopo, int usuarioId, LocalDateTime quando) {
        return jdbc.sql("INSERT INTO atendimento.envio (setor_id, enviado_por_id, enviado_em) VALUES (:setor, :u, :q) "
                + "RETURNING id").param("setor", escopo.exigirSetor()).param("u", usuarioId).param("q", quando)
                .query(Integer.class).single();
    }

    public void marcarEnviado(Escopo escopo, int atendimentoId, int envioId) {
        escopo.aplicar(jdbc.sql("UPDATE atendimento.atendimento a SET envio_id = :envio WHERE a.id = :id AND EXISTS "
                + "(SELECT 1 FROM atendimento.envio v WHERE v.id = :envio AND " + escopo.condicao("v.setor_id") + ")")
                .param("envio", envioId).param("id", atendimentoId)).update();
    }
}
