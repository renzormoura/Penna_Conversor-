package br.com.penna.web;

import br.com.penna.web.dados.Escrita;
import br.com.penna.web.ponte.ServicosDaPonte;
import br.com.penna.web.servicos.Cids;
import br.com.penna.web.servicos.Configuracao;
import br.com.penna.web.servicos.Estoque;
import br.com.penna.web.servicos.Exportacao;
import br.com.penna.web.servicos.Fichas;
import br.com.penna.web.servicos.Importador;
import br.com.penna.web.servicos.ImportadorBanco;
import br.com.penna.web.servicos.ImportadorProfissionais;
import br.com.penna.web.servicos.Pacientes;
import br.com.penna.web.servicos.Painel;
import br.com.penna.web.servicos.Profissionais;
import br.com.penna.web.servicos.ResumoMaster;
import br.com.penna.web.servicos.Usuarios;
import br.com.penna.web.servicos.Validacao;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.function.Supplier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * O que a ponte aciona ({@code ficha/ui/ponte.py} importa {@code ficha.servicos}, {@code penna.services},
 * {@code penna.reference.sigtap} e {@code penna.prontuarios}): os serviços da ficha que dependem do núcleo e o
 * ambiente do núcleo, juntos no {@link ServicosDaPonte} que a {@code Montagem} entrega à fábrica de pontes.
 *
 * <p>As pastas e o {@code penna_config.json} seguem o Docker do Python (veja {@link Pastas}).
 */
@Configuration(proxyBeanMethods = false)
public class MontagemDaPonte {

    /** As pastas, das variáveis {@code PENNA_APP_DIR}, {@code PENNA_CONFIG_DIR}, {@code PENNA_DADOS} e afins. */
    @Bean
    public Pastas pastas(Environment ambiente) {
        return Pastas.doAmbiente(ambiente::getProperty, Path.of("").toAbsolutePath(),
                Path.of(System.getProperty("user.home")));
    }

    /** Config, tabelas, SIGTAP (com o FTP do DATASUS) e modelos. */
    @Bean
    public AmbienteDoServidor ambienteDoServidor(Pastas pastas, Supplier<LocalDateTime> relogio) {
        return AmbienteDoServidor.ler(pastas, new BaixadorSigtapFtp(), relogio);
    }

    /** {@code ficha/servicos/validacao.py}: as regras do Conversor, com o SIGTAP da competência se já baixado. */
    @Bean
    public Validacao validacao(AmbienteDoServidor ambiente) {
        return new Validacao(ambiente::opcoes, ambiente::competenciasEmCacheConjunto);
    }

    @Bean
    public Fichas fichas(Escrita escrita, Supplier<LocalDateTime> relogio, Pacientes pacientes,
            Profissionais profissionais, Configuracao configuracao, Estoque estoque, Validacao validacao) {
        return new Fichas(escrita, relogio, pacientes, profissionais, configuracao, estoque, validacao);
    }

    @Bean
    public Exportacao exportacao(Escrita escrita, Supplier<LocalDateTime> relogio, Validacao validacao,
            Estoque estoque, AmbienteDoServidor ambiente) {
        return new Exportacao(escrita, relogio, validacao, estoque, ambiente::ambiente);
    }

    @Bean
    public Importador importador(Escrita escrita, Pacientes pacientes, Supplier<LocalDateTime> relogio) {
        return new Importador(escrita, pacientes, relogio);
    }

    @Bean
    public ImportadorBanco importadorBanco(Escrita escrita, Pacientes pacientes, Supplier<LocalDateTime> relogio) {
        return new ImportadorBanco(escrita, pacientes, relogio);
    }

    @Bean
    public ImportadorProfissionais importadorProfissionais(Escrita escrita, Profissionais profissionais,
            Supplier<LocalDateTime> relogio) {
        return new ImportadorProfissionais(escrita, profissionais, relogio);
    }

    @Bean
    public Painel painel(Escrita escrita, Estoque estoque, Fichas fichas, Pacientes pacientes,
            Profissionais profissionais, Usuarios usuarios) {
        return new Painel(escrita, estoque, fichas, pacientes, profissionais, usuarios);
    }

    @Bean
    public ResumoMaster resumoMaster(Escrita escrita, Supplier<LocalDateTime> relogio, Estoque estoque,
            Painel painel) {
        return new ResumoMaster(escrita, relogio, estoque, painel);
    }

    /** {@code ficha/servicos/cids.py}: os CIDs do procedimento, do ZIP do SIGTAP em cache. */
    @Bean
    public Cids cids(AmbienteDoServidor ambiente) {
        return new Cids(ambiente.pastas().sigtapCache(), ambiente::competenciasEmCache);
    }

    /** Tudo o que a ponte aciona; o catálogo é memorizado por competência ({@code catalogo._cache}). */
    @Bean
    public ServicosDaPonte servicosDaPonte(Escrita escrita, Supplier<LocalDateTime> relogio, Usuarios usuarios,
            Pacientes pacientes, Profissionais profissionais, Estoque estoque, Fichas fichas, Exportacao exportacao,
            Importador importador, ImportadorBanco importadorBanco, ImportadorProfissionais importadorProfissionais,
            Painel painel, ResumoMaster resumoMaster, Configuracao configuracao, Cids cids,
            AmbienteDoServidor ambiente) {
        return new ServicosDaPonte(escrita, relogio, usuarios, pacientes, profissionais, estoque, fichas, exportacao,
                importador, importadorBanco, importadorProfissionais, painel, resumoMaster, configuracao, cids,
                ServicosDaPonte.memorizado(ambiente::catalogo), ambiente::ambiente, ambiente::baixarSigtap,
                ambiente::limparSigtap, ambiente::modeloProntuario);
    }
}
