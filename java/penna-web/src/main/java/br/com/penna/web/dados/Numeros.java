package br.com.penna.web.dados;

import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * O estoque de números de APAC no banco ({@code ficha/servicos/estoque.py}): a tabela {@code numero}. Cada método
 * roda dentro da transação do chamador ({@link Escrita#executar}); a reserva depende da trava dela para dois
 * escritores nunca receberem o mesmo número.
 */
public final class Numeros {

    private Numeros() {
    }

    /** {@code livres}: quantos números livres há do tipo, no mês. */
    public static long livres(JdbcClient jdbc, String competencia, String tipo) {
        return jdbc.sql("SELECT COUNT(*) FROM numero WHERE competencia = ? AND tipo = ? AND estado = 'livre'")
                .params(competencia, tipo).query(Long.class).single();
    }

    /** O estado do número, ou vazio se ele não veio do estoque. */
    public static Optional<String> estado(JdbcClient jdbc, String numero) {
        return jdbc.sql("SELECT estado FROM numero WHERE numero = ?").param(numero).query(String.class).optional();
    }

    /**
     * O próximo número livre do tipo e do mês, na ordem em que foi importado ({@code ordem}, o {@code rowid} do
     * SQLite), já reservado para a ficha e o setor; vazio se não há.
     */
    public static Optional<String> reservarProximo(JdbcClient jdbc, String competencia, String tipo, String setor,
            Integer fichaId, LocalDateTime agora) {
        Optional<String> proximo = jdbc.sql("SELECT n.numero FROM numero n LEFT JOIN atendimento.numero_destino d ON d.numero = n.numero "
                + "WHERE n.competencia = ? AND n.tipo = ? AND n.estado = 'livre' AND (d.numero IS NULL OR d.setor = ?) "
                + "ORDER BY (d.numero IS NULL), n.ordem LIMIT 1").params(competencia, tipo, setor)
                .query(String.class)
                .optional();
        proximo.ifPresent(numero -> jdbc.sql("UPDATE numero SET estado = 'reservado', setor = ?, ficha_id = ?, "
                + "atualizado_em = ? WHERE numero = ?").params(setor, fichaId, Auditoria.carimbo(agora), numero)
                .update());
        return proximo;
    }

    /** Atendimento (a) com o seu paciente (p). */
    private static final String DO_ATENDIMENTO = "atendimento.atendimento a "
            + "JOIN atendimento.tratamento t ON t.id = a.tratamento_id "
            + "JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
            + "JOIN atendimento.paciente p ON p.id = e.paciente_id ";

    /**
     * O número que um "Atendido" do CEOF já reservou para este paciente (mesmo CPF ou CNS), do mesmo mês e tipo e
     * ainda sem ficha, agora ligado à ficha; vazio se não há.
     */
    public static Optional<String> tomarDoAtendimento(JdbcClient jdbc, String competencia, String tipo, int pacienteId,
            int fichaId, LocalDateTime agora) {
        Optional<String> numero = jdbc.sql("SELECT n.numero FROM " + DO_ATENDIMENTO
                + "JOIN atendimento.setor s ON s.id = p.setor_id "
                + "JOIN paciente pp ON pp.id = ? AND (pp.cpf = p.cpf OR pp.cns = p.cns) "
                + "JOIN numero n ON n.numero = a.numero_apac "
                + "WHERE s.slug = 'ceof' AND n.competencia = ? AND n.tipo = ? AND n.estado = 'reservado' "
                + "AND n.ficha_id IS NULL ORDER BY a.inicio, a.id LIMIT 1")
                .params(pacienteId, competencia, tipo).query(String.class).optional();
        numero.ifPresent(n -> jdbc.sql("UPDATE numero SET ficha_id = ?, atualizado_em = ? WHERE numero = ?")
                .params(fichaId, Auditoria.carimbo(agora), n).update());
        return numero;
    }

    /** Algum atendimento usa este número? */
    public static boolean noAtendimento(JdbcClient jdbc, String numero) {
        return jdbc.sql("SELECT COUNT(*) FROM atendimento.atendimento WHERE numero_apac = ?").param(numero)
                .query(Long.class).single() > 0;
    }

    /** O número está no atendimento de outra pessoa que não o paciente da ficha? */
    public static boolean noAtendimentoDeOutro(JdbcClient jdbc, String numero, int pacienteId) {
        return jdbc.sql("SELECT COUNT(*) FROM " + DO_ATENDIMENTO + "JOIN paciente pp ON pp.id = ? "
                + "WHERE a.numero_apac = ? AND (pp.cpf = p.cpf OR pp.cns = p.cns) IS NOT TRUE")
                .params(pacienteId, numero).query(Long.class).single() > 0;
    }

    /** A ficha deixa o número, que continua reservado para o atendimento. */
    public static void soltarDaFicha(JdbcClient jdbc, String numero, LocalDateTime agora) {
        jdbc.sql("UPDATE numero SET ficha_id = NULL, atualizado_em = ? WHERE numero = ?")
                .params(Auditoria.carimbo(agora), numero).update();
    }

    /** A ficha ligada ao número, se houver. */
    public static boolean temFicha(JdbcClient jdbc, String numero) {
        return jdbc.sql("SELECT COUNT(*) FROM numero WHERE numero = ? AND ficha_id IS NOT NULL").param(numero)
                .query(Long.class).single() > 0;
    }

    /** Devolve ao estoque um número reservado; {@code false} se ele não estava reservado. */
    public static boolean liberar(JdbcClient jdbc, String numero, LocalDateTime agora) {
        return jdbc.sql("UPDATE numero SET estado = 'livre', setor = '', ficha_id = NULL, atualizado_em = ? "
                + "WHERE numero = ? AND estado = 'reservado'").params(Auditoria.carimbo(agora), numero).update() > 0;
    }

    /** Trava o número para sempre (a ficha foi enviada); {@code false} se ele não estava reservado. */
    public static boolean marcarEnviado(JdbcClient jdbc, String numero, LocalDateTime agora) {
        return jdbc.sql("UPDATE numero SET estado = 'enviado', atualizado_em = ? WHERE numero = ? "
                + "AND estado = 'reservado'").params(Auditoria.carimbo(agora), numero).update() > 0;
    }
}
