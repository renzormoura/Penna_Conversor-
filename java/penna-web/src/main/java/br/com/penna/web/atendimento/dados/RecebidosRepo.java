package br.com.penna.web.atendimento.dados;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Os atendimentos que o faturamento recebe: horários com resultado "Atendido", de pacientes não arquivados. É uma consulta
 * ao vivo (não há cópia): desfazer o "Atendido" tira o atendimento da lista na mesma hora.
 */
public final class RecebidosRepo {

    /** O dia em que o faturamento passa a receber atendimentos (nada anterior entra). */
    public static final LocalDate DATA_DE_CORTE = LocalDate.of(2027, 1, 1);

    /** Um atendimento realizado, com o que o faturamento precisa do paciente. */
    public record Recebido(int atendimentoId, LocalDateTime inicio, String tipoAtendimento, int pacienteId, String paciente,
            String cpf, String cns, LocalDate nascimento, String sexo, String setor, String tratamento,
            String profissional) {

        /** Falta algo que o faturamento exige do paciente (documento, nascimento ou sexo). */
        public boolean dadosIncompletos() {
            return (cpf == null && cns == null) || nascimento == null || sexo.isEmpty();
        }
    }

    private final JdbcClient jdbc;

    public RecebidosRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Atendidos entre as datas ({@code de} inclusive, {@code ate} exclusive), nunca antes do corte. */
    public List<Recebido> listar(Escopo escopo, LocalDate de, LocalDate ate, Integer tipoId) {
        LocalDate inicio = de.isBefore(DATA_DE_CORTE) ? DATA_DE_CORTE : de;
        String sql = "SELECT a.id, a.inicio, a.tipo, p.id AS paciente_id, p.nome, p.cpf, p.cns, p.data_nascimento, p.sexo, "
                + "s.nome AS setor, tt.nome AS tratamento, u.nome AS profissional "
                + "FROM atendimento.atendimento a JOIN atendimento.tratamento t ON t.id = a.tratamento_id "
                + "JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id JOIN atendimento.setor s ON s.id = p.setor_id "
                + "JOIN atendimento.tipo_tratamento tt ON tt.id = t.tipo_id LEFT JOIN public.usuario u ON u.id = a.profissional_id "
                + "WHERE a.resultado = 'ATENDIDO' AND NOT p.arquivado AND a.inicio >= :de AND a.inicio < :ate AND "
                + escopo.condicao("p.setor_id") + (tipoId == null ? "" : " AND tt.id = :tipo")
                + " ORDER BY a.inicio, p.nome_norm, a.id";
        JdbcClient.StatementSpec c = jdbc.sql(sql).param("de", inicio.atStartOfDay()).param("ate", ate.atStartOfDay());
        if (tipoId != null) {
            c = c.param("tipo", tipoId);
        }
        return escopo.aplicar(c).query((r, n) -> new Recebido(r.getInt("id"), r.getObject("inicio", LocalDateTime.class),
                r.getString("tipo"), r.getInt("paciente_id"), r.getString("nome"), r.getString("cpf"), r.getString("cns"),
                r.getObject("data_nascimento", LocalDate.class), r.getString("sexo"), r.getString("setor"),
                r.getString("tratamento"), r.getString("profissional"))).list();
    }
}
