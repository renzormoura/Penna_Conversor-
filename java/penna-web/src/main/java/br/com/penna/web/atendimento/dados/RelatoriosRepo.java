package br.com.penna.web.atendimento.dados;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/** As consultas que só os relatórios usam (as demais vêm dos repositórios das telas). */
public final class RelatoriosRepo {

    /** O encaminhamento do comprovante. */
    public record Comprovante(int encaminhamentoId, int pacienteId, String paciente, String telefone, String setor,
            LocalDate dataEntrega, String diagnostico, List<Item> tratamentos) {
    }

    /** Um tratamento do comprovante. */
    public record Item(int tratamentoId, int tipoId, String tipo, String situacao) {
    }

    /** Uma falta ou falta justificada. */
    public record Falta(LocalDateTime inicio, int pacienteId, String paciente, String tratamento, String resultado) {
    }

    /** Alguém que saiu da fila. */
    public record Saida(LocalDate data, String paciente, String tratamento, String motivo) {
    }

    /** Alguém na fila já contatado. */
    public record Contatado(String paciente, String tratamento, long contatos) {
    }

    /** Uma alta. */
    public record Alta(LocalDate data, String paciente, String tratamento, String diagnostico, String motivo, long sessoes) {
    }

    /** Um atendimento realizado (para a produção). */
    public record Producao(LocalDateTime inicio, String tipoTratamento, String tipoAtendimento, String profissional,
            int encaminhamentoId) {
    }

    private record Cabeca(int id, LocalDate entrega, int pacienteId, String nome, String telefone, String setor,
            String diagnostico) {
    }

    private final JdbcClient jdbc;

    public RelatoriosRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    public Optional<Comprovante> comprovante(Escopo escopo, int encaminhamentoId) {
        Optional<Cabeca> cab = escopo.aplicar(jdbc.sql("SELECT e.id, e.data_entrega, p.id AS pac_id, p.nome, p.telefone, "
                + "s.nome AS setor, d.nome AS diagnostico FROM atendimento.encaminhamento e "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id JOIN atendimento.setor s ON s.id = p.setor_id "
                + "LEFT JOIN atendimento.diagnostico d ON d.id = e.diagnostico_id WHERE e.id = :enc AND "
                + escopo.condicao("p.setor_id")).param("enc", encaminhamentoId))
                .query((r, n) -> new Cabeca(r.getInt("id"), r.getObject("data_entrega", LocalDate.class), r.getInt("pac_id"),
                        r.getString("nome"), nz(r.getString("telefone")), r.getString("setor"), nz(r.getString("diagnostico"))))
                .optional();
        if (cab.isEmpty()) {
            return Optional.empty();
        }
        Cabeca c = cab.get();
        List<Item> itens = jdbc.sql("SELECT t.id, t.tipo_id, tt.nome, t.situacao FROM atendimento.tratamento t "
                + "JOIN atendimento.tipo_tratamento tt ON tt.id = t.tipo_id WHERE t.encaminhamento_id = :enc "
                + "ORDER BY tt.ordem, t.id").param("enc", encaminhamentoId)
                .query((r, n) -> new Item(r.getInt("id"), r.getInt("tipo_id"), r.getString("nome"), r.getString("situacao")))
                .list();
        return Optional.of(new Comprovante(c.id(), c.pacienteId(), c.nome(), c.telefone(), c.setor(), c.entrega(),
                c.diagnostico(), itens));
    }

    public List<Falta> faltas(Escopo escopo, LocalDate de, LocalDate ate) {
        return escopo.aplicar(jdbc.sql("SELECT a.inicio, p.id AS pac_id, p.nome, tt.nome AS tratamento, a.resultado "
                + "FROM atendimento.atendimento a JOIN atendimento.tratamento t ON t.id = a.tratamento_id "
                + "JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id "
                + "JOIN atendimento.tipo_tratamento tt ON tt.id = t.tipo_id WHERE a.resultado IN ('FALTOU', 'JUSTIFICADA') "
                + "AND a.inicio >= :de AND a.inicio < :ate AND " + escopo.condicao("p.setor_id") + " ORDER BY a.inicio")
                .param("de", de.atStartOfDay()).param("ate", ate.plusDays(1).atStartOfDay()))
                .query((r, n) -> new Falta(r.getObject("inicio", LocalDateTime.class), r.getInt("pac_id"), r.getString("nome"),
                        r.getString("tratamento"), r.getString("resultado"))).list();
    }

    public List<Saida> saidas(Escopo escopo, LocalDate de, LocalDate ate) {
        return escopo.aplicar(jdbc.sql("SELECT t.data_saida, p.nome, tt.nome AS tratamento, m.nome AS motivo "
                + "FROM atendimento.tratamento t JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id "
                + "JOIN atendimento.tipo_tratamento tt ON tt.id = t.tipo_id "
                + "LEFT JOIN atendimento.motivo_saida m ON m.id = t.motivo_saida_id WHERE t.situacao = 'SAIU' "
                + "AND t.data_saida BETWEEN :de AND :ate AND " + escopo.condicao("p.setor_id")
                + " ORDER BY t.data_saida, p.nome").param("de", de).param("ate", ate))
                .query((r, n) -> new Saida(r.getObject("data_saida", LocalDate.class), r.getString("nome"),
                        r.getString("tratamento"), r.getString("motivo"))).list();
    }

    public List<Contatado> contatados(Escopo escopo) {
        return escopo.aplicar(jdbc.sql("SELECT p.nome, tt.nome AS tratamento, COUNT(ev.id) AS contatos "
                + "FROM atendimento.tratamento t JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id "
                + "JOIN atendimento.tipo_tratamento tt ON tt.id = t.tipo_id "
                + "JOIN atendimento.evento ev ON ev.tratamento_id = t.id AND ev.tipo = 'CONTATO' "
                + "WHERE t.situacao = 'AGUARDANDO' AND NOT p.arquivado AND " + escopo.condicao("p.setor_id")
                + " GROUP BY p.nome, tt.nome ORDER BY contatos DESC, p.nome"))
                .query((r, n) -> new Contatado(r.getString("nome"), r.getString("tratamento"), r.getLong("contatos"))).list();
    }

    public List<Alta> altas(Escopo escopo, LocalDate de, LocalDate ate) {
        return escopo.aplicar(jdbc.sql("SELECT t.data_saida, p.nome, tt.nome AS tratamento, d.nome AS diagnostico, "
                + "m.nome AS motivo, (SELECT COUNT(*) FROM atendimento.atendimento a WHERE a.tratamento_id = t.id "
                + "AND a.resultado = 'ATENDIDO') AS sessoes "
                + "FROM atendimento.tratamento t JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id "
                + "JOIN atendimento.tipo_tratamento tt ON tt.id = t.tipo_id "
                + "LEFT JOIN atendimento.diagnostico d ON d.id = e.diagnostico_id "
                + "LEFT JOIN atendimento.motivo_saida m ON m.id = t.motivo_saida_id WHERE t.situacao = 'ALTA' "
                + "AND t.data_saida BETWEEN :de AND :ate AND " + escopo.condicao("p.setor_id")
                + " ORDER BY tt.ordem, t.data_saida, p.nome").param("de", de).param("ate", ate))
                .query((r, n) -> new Alta(r.getObject("data_saida", LocalDate.class), r.getString("nome"),
                        r.getString("tratamento"), nz(r.getString("diagnostico")), nz(r.getString("motivo")),
                        r.getLong("sessoes"))).list();
    }

    public List<Producao> producao(Escopo escopo, LocalDate de, LocalDate ate) {
        return escopo.aplicar(jdbc.sql("SELECT a.inicio, tt.nome AS tratamento, a.tipo, u.nome AS profissional, "
                + "t.encaminhamento_id FROM atendimento.atendimento a JOIN atendimento.tratamento t ON t.id = a.tratamento_id "
                + "JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id "
                + "JOIN atendimento.tipo_tratamento tt ON tt.id = t.tipo_id "
                + "LEFT JOIN public.usuario u ON u.id = a.profissional_id "
                + "WHERE a.resultado = 'ATENDIDO' AND a.inicio >= :de AND a.inicio < :ate AND " + escopo.condicao("p.setor_id")
                + " ORDER BY a.inicio").param("de", de.atStartOfDay()).param("ate", ate.plusDays(1).atStartOfDay()))
                .query((r, n) -> new Producao(r.getObject("inicio", LocalDateTime.class), r.getString("tratamento"),
                        r.getString("tipo"), r.getString("profissional"), r.getInt("encaminhamento_id"))).list();
    }

    /** Quantos tratamentos começaram a ser atendidos no período. */
    public long novosNoPeriodo(Escopo escopo, LocalDate de, LocalDate ate) {
        return escopo.aplicar(jdbc.sql("SELECT COUNT(*) FROM atendimento.tratamento t "
                + "JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id "
                + "WHERE t.data_primeiro_atendimento BETWEEN :de AND :ate AND " + escopo.condicao("p.setor_id"))
                .param("de", de).param("ate", ate)).query(Long.class).single();
    }
}
