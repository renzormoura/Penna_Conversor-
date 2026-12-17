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
import br.com.penna.web.dados.Escrita;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Os componentes do módulo Atendimento (mesma conexão do resto do Penna Web). */
@Configuration(proxyBeanMethods = false)
public class MontagemDoAtendimento {

    @Bean
    public SetoresRepo setoresRepo(Escrita escrita) {
        return new SetoresRepo(escrita.jdbc());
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
            EventosRepo eventos) {
        return new PacientesServico(escrita, pacientes, bairros, eventos);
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
    public AgendaServico agendaServico(Escrita escrita, AgendaRepo agenda, EncaminhamentosRepo encaminhamentos,
            EventosRepo eventos, PerfisRepo perfis, FilaServico fila) {
        return new AgendaServico(escrita, agenda, encaminhamentos, eventos, perfis, fila);
    }

    @Bean
    public RecebidosRepo recebidosRepo(Escrita escrita) {
        return new RecebidosRepo(escrita.jdbc());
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
    public AuditoriaRepo auditoriaRepo(Escrita escrita) {
        return new AuditoriaRepo(escrita.jdbc());
    }

    @Bean
    public ConfiguracoesServico configuracoesServico(Escrita escrita, ListasRepo listas, TiposTratamentoRepo tipos,
            EquipeRepo equipe, br.com.penna.web.servicos.Usuarios usuarios,
            br.com.penna.web.atendimento.dados.BairrosRepo bairros) {
        return new ConfiguracoesServico(escrita, listas, tipos, equipe, usuarios, bairros);
    }

    @Bean
    public br.com.penna.web.atendimento.servicos.AnexosServico anexosServico(Escrita escrita, EncaminhamentosRepo encaminhamentos,
            EventosRepo eventos, br.com.penna.web.Pastas pastas) {
        return new br.com.penna.web.atendimento.servicos.AnexosServico(escrita, encaminhamentos, eventos,
                pastas.dadosDoUsuario().resolve("atendimento").resolve("encaminhamentos"));
    }
}
