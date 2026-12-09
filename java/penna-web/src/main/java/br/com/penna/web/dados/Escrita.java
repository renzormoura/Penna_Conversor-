package br.com.penna.web.dados;

import java.util.function.Function;
import javax.sql.DataSource;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A transação de escrita do Penna Web: o equivalente do {@code transacao(con)} do Python ({@code ficha/dados}). No
 * PostgreSQL o Python faz {@code BEGIN} mais {@code pg_advisory_xact_lock(7001)}: dois escritores nunca se cruzam (por
 * exemplo, ao reservar número de APAC). O Java usa <b>a mesma trava, com o mesmo número</b>, para que o Python e o Java
 * nunca escrevam ao mesmo tempo durante a convivência.
 *
 * <p>Dentro de uma transação que já existe, participa dela (como o Python aninhado).
 */
public final class Escrita {

    /** A trava de aviso da escrita; é a {@code TRAVA_ESCRITA} do {@code ficha/dados/pg.py}. */
    public static final long TRAVA_ESCRITA = 7001;

    private final TransactionTemplate transacao;
    private final JdbcClient jdbc;
    private final JdbcTemplate modelo;

    public Escrita(DataSource dados) {
        this.transacao = new TransactionTemplate(new DataSourceTransactionManager(dados));
        this.jdbc = JdbcClient.create(dados);
        this.modelo = new JdbcTemplate(dados);
    }

    /** O cliente JDBC: dentro de {@link #executar} ele usa a conexão da transação. */
    public JdbcClient jdbc() {
        return jdbc;
    }

    /** O {@code executemany} do Python: o mesmo SQL para várias linhas, na transação corrente. */
    public void lote(String sql, List<Object[]> linhas) {
        modelo.batchUpdate(sql, linhas);
    }

    /** Roda o trabalho numa transação que primeiro pega a trava de escrita; desfaz tudo se ele lançar. */
    public <T> T executar(Function<JdbcClient, T> trabalho) {
        return transacao.execute(status -> {
            jdbc.sql("SELECT pg_advisory_xact_lock(?)").param(TRAVA_ESCRITA).query().singleRow();
            return trabalho.apply(jdbc);
        });
    }

    /** Sem resultado. */
    public void rodar(java.util.function.Consumer<JdbcClient> trabalho) {
        executar(c -> {
            trabalho.accept(c);
            return null;
        });
    }
}
