package br.com.penna.web.dados;

import javax.sql.DataSource;
import org.flywaydb.core.Flyway;

/**
 * O banco do Penna Web (PostgreSQL): o esquema vem do Flyway, versão 1 = o esquema que o Python cria hoje
 * ({@code ficha/dados/esquema_pg.py}).
 *
 * <p>Convivência com o Python (M-05): se o banco já existe e foi criado por ele (tem tabelas e nenhum histórico do
 * Flyway), o Flyway o <em>adota</em> na versão 1 sem recriar nada ({@code baselineOnMigrate}); e se o banco foi criado
 * pelo Flyway, a tabela {@code esquema_versao} do Python já diz versão 1, então o Python não refaz nada.
 */
public final class Banco {

    /** A versão do esquema que o Python conhece; o Flyway adota o banco dele nessa versão. */
    public static final String VERSAO_ADOTADA = "1";

    private Banco() {
    }

    /** O Flyway configurado: migrações em {@code db/migration}, banco existente adotado e histórico validado. */
    public static Flyway flyway(DataSource dados) {
        return Flyway.configure()
                .dataSource(dados)
                .locations("classpath:db/migration")
                .baselineOnMigrate(true)
                .baselineVersion(VERSAO_ADOTADA)
                .validateOnMigrate(true)
                .load();
    }

    /** Cria ou atualiza o esquema (ou adota o que o Python criou). */
    public static void migrar(DataSource dados) {
        flyway(dados).migrate();
    }
}
