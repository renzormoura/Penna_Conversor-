package br.com.penna.web.atendimento;

import br.com.penna.web.atendimento.dados.AgendaRepo;
import br.com.penna.web.atendimento.dados.BairrosRepo;
import br.com.penna.web.atendimento.dados.EncaminhamentosRepo;
import br.com.penna.web.atendimento.dados.EventosRepo;
import br.com.penna.web.atendimento.dados.ListasRepo;
import br.com.penna.web.atendimento.dados.PacientesRepo;
import br.com.penna.web.atendimento.dados.DashboardRepo;
import br.com.penna.web.atendimento.dados.AuditoriaRepo;
import br.com.penna.web.atendimento.dados.EquipeRepo;
import br.com.penna.web.atendimento.dados.PerfisRepo;
import br.com.penna.web.atendimento.servicos.ConfiguracoesServico;
import br.com.penna.web.atendimento.dados.RelatoriosRepo;
import br.com.penna.web.atendimento.servicos.RelatoriosServico;
import br.com.penna.web.atendimento.servicos.DashboardServico;
import br.com.penna.web.atendimento.dados.RecebidosRepo;
import br.com.penna.web.atendimento.dados.TiposTratamentoRepo;
import br.com.penna.web.atendimento.dados.SetoresRepo;
import br.com.penna.web.atendimento.servicos.Acessos;
import br.com.penna.web.atendimento.servicos.AgendaServico;
import br.com.penna.web.atendimento.servicos.FilaServico;
import br.com.penna.web.atendimento.servicos.PacientesServico;
import br.com.penna.web.atendimento.web.AbrirNoInicio;
import br.com.penna.web.atendimento.web.ContextoWeb;
import br.com.penna.web.atendimento.web.SoLeitura;
import br.com.penna.web.dados.Escrita;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Os componentes do módulo Atendimento (mesma conexão do resto do Penna Web). */
@Configuration(proxyBeanMethods = false)
public class MontagemDoAtendimento {

    /** O endereço do sistema abre no Início do Atendimento (o Penna fica em {@code /?penna}). */
    @Bean
    public WebMvcConfigurer abrirNoInicio(ContextoWeb contexto, br.com.penna.web.servicos.Usuarios usuarios) {
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry registro) {
                registro.addInterceptor(new AbrirNoInicio(contexto, usuarios)).addPathPatterns("/");
                registro.addInterceptor(new SoLeitura(contexto)).addPathPatterns("/atendimento/**");
            }
        };
    }

    @Bean
    public SetoresRepo setoresRepo(Escrita escrita) {
        return new SetoresRepo(escrita.jdbc());
    }

    @Bean
    public br.com.penna.web.atendimento.dados.ContasRepo contasRepo(Escrita escrita) {
        return new br.com.penna.web.atendimento.dados.ContasRepo(escrita.jdbc());
    }

    @Bean
    public PerfisRepo perfisRepo(Escrita escrita) {
        return new PerfisRepo(escrita.jdbc());
    }

    @Bean
    public Acessos acessos(PerfisRepo perfis) {
        return new Acessos(perfis);
    }

    @Bean
    public BairrosRepo bairrosRepo(Escrita escrita) {
        return new BairrosRepo(escrita.jdbc());
    }

    @Bean
    public ListasRepo listasRepo(Escrita escrita) {
        return new ListasRepo(escrita.jdbc());
    }

    @Bean
    public TiposTratamentoRepo tiposTratamentoRepo(Escrita escrita) {
        return new TiposTratamentoRepo(escrita.jdbc());
    }

    @Bean
    public PacientesRepo pacientesRepo(Escrita escrita) {
        return new PacientesRepo(escrita.jdbc());
    }

    @Bean
    public EncaminhamentosRepo encaminhamentosRepo(Escrita escrita) {
        return new EncaminhamentosRepo(escrita.jdbc());
    }

    @Bean
    public EventosRepo eventosRepo(Escrita escrita) {
        return new EventosRepo(escrita.jdbc());
    }

    @Bean
    public PacientesServico pacientesServico(Escrita escrita, PacientesRepo pacientes, BairrosRepo bairros,
            EventosRepo eventos, br.com.penna.web.atendimento.dados.BpaRepo bpa) {
        return new PacientesServico(escrita, pacientes, bairros, eventos, bpa);
    }

    @Bean
    public br.com.penna.web.atendimento.dados.BpaRepo bpaRepo(Escrita escrita) {
        return new br.com.penna.web.atendimento.dados.BpaRepo(escrita.jdbc());
    }

    /** As tabelas do SUS que o servidor já baixou. */
    @Bean
    public br.com.penna.web.atendimento.servicos.TabelasSigtap tabelasSigtap(br.com.penna.web.AmbienteDoServidor ambiente) {
        return new br.com.penna.web.atendimento.servicos.TabelasSigtap(ambiente.pastas().sigtapCache(), ambiente::competenciasEmCache);
    }

    @Bean
    public br.com.penna.web.atendimento.dados.LancamentosRepo lancamentosRepo(Escrita escrita) {
        return new br.com.penna.web.atendimento.dados.LancamentosRepo(escrita.jdbc());
    }

    @Bean
    public br.com.penna.web.atendimento.dados.CnesRepo cnesRepo(Escrita escrita) {
        return new br.com.penna.web.atendimento.dados.CnesRepo(escrita.jdbc());
    }

    @Bean
    public br.com.penna.web.atendimento.servicos.BpaServico bpaServico(Escrita escrita,
            br.com.penna.web.atendimento.dados.BpaRepo repo, br.com.penna.web.atendimento.dados.LancamentosRepo lancamentos,
            br.com.penna.web.atendimento.dados.CnesRepo cnes, br.com.penna.web.atendimento.servicos.TabelasSigtap tabelas,
            br.com.penna.web.servicos.Usuarios usuarios,
            @org.springframework.beans.factory.annotation.Qualifier("relogioDosServicos")
            java.util.function.Supplier<java.time.LocalDateTime> relogio, java.util.function.Supplier<java.time.LocalDate> hoje) {
        return new br.com.penna.web.atendimento.servicos.BpaServico(escrita, repo, lancamentos, cnes, tabelas, usuarios, relogio, hoje);
    }

    @Bean
    public br.com.penna.web.atendimento.servicos.LancamentosServico lancamentosServico(Escrita escrita,
            br.com.penna.web.atendimento.dados.LancamentosRepo lancamentos, br.com.penna.web.atendimento.dados.BpaRepo bpa,
            br.com.penna.web.atendimento.dados.CnesRepo cnes, br.com.penna.web.atendimento.servicos.BpaServico conferencia,
            br.com.penna.web.servicos.Usuarios usuarios,
            @org.springframework.beans.factory.annotation.Qualifier("relogioDosServicos")
            java.util.function.Supplier<java.time.LocalDateTime> relogio) {
        return new br.com.penna.web.atendimento.servicos.LancamentosServico(escrita, lancamentos, bpa, cnes, conferencia, usuarios,
                relogio);
    }

    @Bean
    public FilaServico filaServico(Escrita escrita, PacientesServico pacientesServico, PacientesRepo pacientes,
            EncaminhamentosRepo encaminhamentos, EventosRepo eventos, TiposTratamentoRepo tipos, ListasRepo listas) {
        return new FilaServico(escrita, pacientesServico, pacientes, encaminhamentos, eventos, tipos, listas);
    }

    @Bean
    public AgendaRepo agendaRepo(Escrita escrita) {
        return new AgendaRepo(escrita.jdbc());
    }

    @Bean
    public br.com.penna.web.atendimento.servicos.ApacServico apacServico(Escrita escrita,
            br.com.penna.web.servicos.Estoque estoque, br.com.penna.web.servicos.Usuarios usuarios) {
        return new br.com.penna.web.atendimento.servicos.ApacServico(escrita,
                new br.com.penna.web.atendimento.dados.ApacRepo(escrita.jdbc()), estoque, usuarios);
    }

    /** O dia de hoje, para barrar atendimento que ainda não aconteceu (os testes usam outro). */
    @Bean
    public java.util.function.Supplier<java.time.LocalDate> hojeDoAtendimento() {
        return java.time.LocalDate::now;
    }

    @Bean
    public AgendaServico agendaServico(Escrita escrita, AgendaRepo agenda, EncaminhamentosRepo encaminhamentos,
            EventosRepo eventos, PerfisRepo perfis, FilaServico fila,
            br.com.penna.web.atendimento.servicos.ApacServico apac, java.util.function.Supplier<java.time.LocalDate> hoje) {
        return new AgendaServico(escrita, agenda, encaminhamentos, eventos, perfis, fila, apac, hoje);
    }

    @Bean
    public br.com.penna.web.atendimento.servicos.InicioServico inicioServico(AgendaRepo agenda, DashboardRepo dashboard,
            TiposTratamentoRepo tipos) {
        return new br.com.penna.web.atendimento.servicos.InicioServico(agenda, dashboard, tipos);
    }

    @Bean
    public RecebidosRepo recebidosRepo(Escrita escrita) {
        return new RecebidosRepo(escrita.jdbc());
    }

    @Bean
    public br.com.penna.web.atendimento.dados.RotaRepo rotaRepo(Escrita escrita) {
        return new br.com.penna.web.atendimento.dados.RotaRepo(escrita.jdbc());
    }

    @Bean
    public br.com.penna.web.atendimento.servicos.RotaServico rotaServico(
            br.com.penna.web.atendimento.dados.RotaRepo repo) {
        return new br.com.penna.web.atendimento.servicos.RotaServico(repo);
    }

    @Bean
    public DashboardRepo dashboardRepo(Escrita escrita) {
        return new DashboardRepo(escrita.jdbc());
    }

    @Bean
    public DashboardServico dashboardServico(DashboardRepo repo, TiposTratamentoRepo tipos) {
        return new DashboardServico(repo, tipos);
    }

    @Bean
    public RelatoriosRepo relatoriosRepo(Escrita escrita) {
        return new RelatoriosRepo(escrita.jdbc());
    }

    @Bean
    public RelatoriosServico relatoriosServico(RelatoriosRepo repo, EncaminhamentosRepo encaminhamentos, PacientesRepo pacientes,
            EventosRepo eventos, AgendaRepo agenda, AgendaServico agendaServico, TiposTratamentoRepo tipos,
            DashboardServico dashboard) {
        return new RelatoriosServico(repo, encaminhamentos, pacientes, eventos, agenda, agendaServico, tipos, dashboard);
    }

    @Bean
    public EquipeRepo equipeRepo(Escrita escrita) {
        return new EquipeRepo(escrita.jdbc());
    }

    @Bean
    public br.com.penna.web.atendimento.servicos.DadosProfissionaisServico dadosProfissionaisServico(Escrita escrita,
            br.com.penna.web.servicos.Usuarios usuarios,
            @org.springframework.beans.factory.annotation.Qualifier("relogioDosServicos")
            java.util.function.Supplier<java.time.LocalDateTime> relogio) {
        return new br.com.penna.web.atendimento.servicos.DadosProfissionaisServico(escrita,
                new br.com.penna.web.atendimento.dados.DadosProfissionaisRepo(escrita.jdbc()), usuarios, relogio);
    }

    @Bean
    public AuditoriaRepo auditoriaRepo(Escrita escrita) {
        return new AuditoriaRepo(escrita.jdbc());
    }

    @Bean
    public br.com.penna.web.atendimento.servicos.SetoresServico setoresServico(Escrita escrita,
            br.com.penna.web.atendimento.dados.SetoresRepo setores, br.com.penna.web.servicos.Usuarios usuarios,
            @org.springframework.beans.factory.annotation.Qualifier("relogioDosServicos")
            java.util.function.Supplier<java.time.LocalDateTime> relogio) {
        return new br.com.penna.web.atendimento.servicos.SetoresServico(escrita, setores, usuarios, relogio);
    }

    @Bean
    public ConfiguracoesServico configuracoesServico(Escrita escrita, ListasRepo listas, TiposTratamentoRepo tipos,
            EquipeRepo equipe, br.com.penna.web.servicos.Usuarios usuarios,
            br.com.penna.web.atendimento.dados.BairrosRepo bairros,
            br.com.penna.web.atendimento.servicos.DadosProfissionaisServico dados) {
        return new ConfiguracoesServico(escrita, listas, tipos, equipe, usuarios, bairros, dados);
    }

    @Bean
    public br.com.penna.web.atendimento.servicos.AnexosServico anexosServico(Escrita escrita, EncaminhamentosRepo encaminhamentos,
            EventosRepo eventos, br.com.penna.web.Pastas pastas) {
        return new br.com.penna.web.atendimento.servicos.AnexosServico(escrita, encaminhamentos, eventos,
                pastas.dadosDoUsuario().resolve("atendimento").resolve("encaminhamentos"));
    }
}
