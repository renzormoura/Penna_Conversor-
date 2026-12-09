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
        Optional<String> proximo = jdbc.sql("SELECT numero FROM numero WHERE competencia = ? AND tipo = ? "
                + "AND estado = 'livre' ORDER BY ordem LIMIT 1").params(competencia, tipo).query(String.class)
                .optional();
        proximo.ifPresent(numero -> jdbc.sql("UPDATE numero SET estado = 'reservado', setor = ?, ficha_id = ?, "
                + "atualizado_em = ? WHERE numero = ?").params(setor, fichaId, Auditoria.carimbo(agora), numero)
                .update());
        return proximo;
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
