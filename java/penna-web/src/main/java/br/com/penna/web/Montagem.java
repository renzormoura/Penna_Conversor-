package br.com.penna.web;

import br.com.penna.web.dados.Banco;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.ponte.FabricaDePontes;
import br.com.penna.web.ponte.PonteWeb;
import br.com.penna.web.ponte.ServicosDaPonte;
import br.com.penna.web.servicos.Configuracao;
import br.com.penna.web.servicos.Estoque;
import br.com.penna.web.servicos.Pacientes;
import br.com.penna.web.servicos.Profissionais;
import br.com.penna.web.servicos.Usuarios;
import br.com.penna.web.web.ConfiguracaoWeb;
import br.com.penna.web.web.ListaBranca;
import br.com.penna.web.web.Saude;
import br.com.penna.web.web.Sessoes;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.servlet.MultipartConfigElement;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * A montagem do Penna Web: o que o {@code criar_app(provedor_do_ambiente(), Configuracao.do_ambiente())} de
 * {@code ficha/web/servidor.py} e {@code ficha/web/__main__.py} ligam no Python.
 *
 * <p>Configuração pelas variáveis de ambiente de sempre ({@link ConfiguracaoWeb}; o Spring também aceita a mesma chave
 * como propriedade), banco PostgreSQL com pool e o esquema do Flyway aplicado na partida, os serviços, as sessões e a
 * fábrica de pontes. Os serviços que a ponte usa e o ambiente do núcleo ficam na {@link MontagemDaPonte}; os dois
 * pontos de ligação com a ponte são {@link #listaBranca()} e {@link #fabricaDePontes}.
 */
@Configuration(proxyBeanMethods = false)
public class Montagem {

    /** {@code Configuracao.do_ambiente()} mais a URL do banco. */
    @Bean
    public ConfiguracaoWeb configuracaoWeb(Environment ambiente) {
        return ConfiguracaoWeb.doAmbiente(ambiente::getProperty);
    }

    /**
     * O pool de conexões (o {@code PoolPg} do Python: mínimo 1, máximo 10), já com o esquema migrado pelo Flyway.
     * Sem {@code PENNA_DATABASE_URL}, a partida para com a mensagem do Python.
     */
    public static HikariDataSource abrirBanco(ConfiguracaoWeb configuracao) {
        ConfiguracaoWeb.UrlDoBanco url = configuracao.exigirBanco();
        HikariDataSource dados = new HikariDataSource();
        dados.setPoolName("penna");
        dados.setJdbcUrl(url.jdbc());
        dados.setUsername(url.usuario());
        dados.setPassword(url.senha());
        dados.setMinimumIdle(1);
        dados.setMaximumPoolSize(10);
        try {
            Banco.migrar(dados);
        } catch (RuntimeException e) { // permitido: IllegalCatch - fecha o pool antes de repassar a falha da migração
            dados.close();
            throw e;
        }
        return dados;
    }

    @Bean(destroyMethod = "close")
    public HikariDataSource dataSource(ConfiguracaoWeb configuracao) {
        return abrirBanco(configuracao);
    }

    /** O {@code provedor.saudavel()}: {@code SELECT 1}. */
    @Bean
    public Saude saude(DataSource dados) {
        JdbcTemplate jdbc = new JdbcTemplate(dados);
        return () -> Integer.valueOf(1).equals(jdbc.queryForObject("SELECT 1", Integer.class));
    }

    @Bean
    public Escrita escrita(DataSource dados) {
        return new Escrita(dados);
    }

    /** O relógio dos serviços (data e hora locais, como o {@code datetime.now()} do Python). */
    @Bean
    public Supplier<LocalDateTime> relogioDosServicos() {
        return LocalDateTime::now;
    }

    @Bean
    public Usuarios usuarios(Escrita escrita, Supplier<LocalDateTime> relogio) {
        return new Usuarios(escrita, relogio);
    }

    @Bean
    public Configuracao configuracao(Escrita escrita, Supplier<LocalDateTime> relogio) {
        return new Configuracao(escrita, relogio);
    }

    @Bean
    public Pacientes pacientes(Escrita escrita, Supplier<LocalDateTime> relogio) {
        return new Pacientes(escrita, relogio);
    }

    @Bean
    public Profissionais profissionais(Escrita escrita, Supplier<LocalDateTime> relogio) {
        return new Profissionais(escrita, relogio);
    }

    @Bean
    public Estoque estoque(Escrita escrita, Supplier<LocalDateTime> relogio) {
        return new Estoque(escrita, relogio);
    }

    /**
     * A lista branca de {@code POST /api/{metodo}}: o {@code METODOS} do Python, que no Java é {@code PonteWeb.METODOS}.
     *
     * <p>É o ÚNICO ponto que liga a camada HTTP à lista da ponte.
     */
    @Bean
    @ConditionalOnMissingBean(ListaBranca.class)
    public ListaBranca listaBranca() {
        return () -> PonteWeb.METODOS;
    }

    /**
     * A fábrica das pontes das sessões (o {@code PonteWeb(pasta, erros_de_login, permitir_primeiro_acesso)} de
     * {@code Sessoes._nova}), com os serviços montados pela {@link MontagemDaPonte}. Um bean {@link FabricaDePontes}
     * declarado por um teste toma o lugar deste.
     */
    @Bean
    @ConditionalOnMissingBean(FabricaDePontes.class)
    public FabricaDePontes fabricaDePontes(ServicosDaPonte servicos, ConfiguracaoWeb configuracao) {
        return PonteWeb.fabrica(servicos, configuracao.permitirPrimeiroAcesso());
    }

    /** As sessões na memória; no desligamento todas são encerradas (o {@code lifespan} do Python). */
    @Bean(destroyMethod = "encerrarTodas")
    public Sessoes sessoes(ConfiguracaoWeb configuracao, FabricaDePontes fabrica) {
        return new Sessoes(Duration.ofMinutes(configuracao.sessaoMinutos()), configuracao.pastaTemp(), fabrica,
                System::nanoTime);
    }

    /** O limite do multipart: {@code PENNA_LIMITE_ENVIO_MB} mais uma folga (o limite exato é conferido na ponte). */
    @Bean
    public MultipartConfigElement multipartConfigElement(ConfiguracaoWeb configuracao) {
        return configuracao.multipart();
    }
}
