package br.com.penna.web.atendimento.servicos;

import br.com.penna.web.atendimento.dados.AgendaRepo;
import br.com.penna.web.atendimento.dados.AgendaRepo.Horario;
import br.com.penna.web.atendimento.dados.AgendaRepo.Visibilidade;
import br.com.penna.web.atendimento.dados.EncaminhamentosRepo;
import br.com.penna.web.atendimento.dados.EncaminhamentosRepo.EncaminhamentoDoPaciente;
import br.com.penna.web.atendimento.dados.EncaminhamentosRepo.NaFila;
import br.com.penna.web.atendimento.dados.Escopo;
import br.com.penna.web.atendimento.dados.EventosRepo;
import br.com.penna.web.atendimento.dados.NaoEncontrado;
import br.com.penna.web.atendimento.dados.PacientesRepo;
import br.com.penna.web.atendimento.dados.PacientesRepo.Paciente;
import br.com.penna.web.atendimento.dados.RelatoriosRepo;
import br.com.penna.web.atendimento.dados.RelatoriosRepo.Comprovante;
import br.com.penna.web.atendimento.dados.RelatoriosRepo.Producao;
import br.com.penna.web.atendimento.dados.TiposTratamentoRepo;
import br.com.penna.web.atendimento.dados.TiposTratamentoRepo.Tipo;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

/** Monta os relatórios em PDF. Cada método devolve os bytes do arquivo. */
public final class RelatoriosServico {

    private static final int MAXIMO_NA_LISTA = 50_000;

    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DATA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final String[] MESES = {"Janeiro", "Fevereiro", "Março", "Abril", "Maio", "Junho", "Julho", "Agosto",
        "Setembro", "Outubro", "Novembro", "Dezembro"};
    private static final String[] DIAS = {"segunda-feira", "terça-feira", "quarta-feira", "quinta-feira", "sexta-feira",
        "sábado", "domingo"};

    private final RelatoriosRepo repo;
    private final EncaminhamentosRepo encaminhamentos;
    private final PacientesRepo pacientes;
    private final EventosRepo eventos;
    private final AgendaRepo agenda;
    private final AgendaServico agendaServico;
    private final TiposTratamentoRepo tipos;
    private final DashboardServico dashboard;

    public RelatoriosServico(RelatoriosRepo repo, EncaminhamentosRepo encaminhamentos, PacientesRepo pacientes,
            EventosRepo eventos, AgendaRepo agenda, AgendaServico agendaServico, TiposTratamentoRepo tipos,
            DashboardServico dashboard) {
        this.repo = repo;
        this.encaminhamentos = encaminhamentos;
        this.pacientes = pacientes;
        this.eventos = eventos;
        this.agenda = agenda;
        this.agendaServico = agendaServico;
        this.tipos = tipos;
        this.dashboard = dashboard;
    }

    private static String data(LocalDate d) {
        return d == null ? "—" : d.format(DATA);
    }

    private static String texto(String s) {
        return s == null || s.isBlank() ? "—" : s;
    }

    private static String periodo(LocalDate de, LocalDate ate) {
        return data(de) + " a " + data(ate);
    }

    private static byte[] fechar(RelatorioPdf pdf) {
        return pdf.bytes(LocalDateTime.now());
    }

    private static String[] linha(String... c) {
        return c;
    }

    /** Uma tabela "nome | quantidade" a partir das listas {@code labels} e {@code valores} de um gráfico do Dashboard. */
    @SuppressWarnings("unchecked")
    private static List<String[]> contagem(Object grafico) {
        Map<String, Object> g = (Map<String, Object>) grafico;
        List<Object> rotulos = (List<Object>) g.get("labels");
        List<Object> valores = (List<Object>) g.get("valores");
        List<String[]> linhas = new ArrayList<>();
        for (int i = 0; i < rotulos.size(); i++) {
            linhas.add(linha(String.valueOf(rotulos.get(i)), String.valueOf(valores.get(i))));
        }
        return linhas;
    }

    private static <T> List<String[]> contar(List<T> itens, Function<T, String> chave) {
        Map<String, Long> m = new HashMap<>();
        itens.forEach(i -> m.merge(chave.apply(i), 1L, Long::sum));
        return m.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .map(e -> linha(e.getKey(), String.valueOf(e.getValue()))).toList();
    }

    // ------------------------------------------------------------------ comprovante

    public byte[] comprovante(Escopo escopo, int encaminhamentoId, String marca, String autor) {
        Comprovante c = repo.comprovante(escopo, encaminhamentoId).orElseThrow(() -> new NaoEncontrado("Encaminhamento"));
        RelatorioPdf pdf = new RelatorioPdf(marca, "Comprovante de encaminhamento", "Nº " + c.encaminhamentoId(), autor);
        pdf.paragrafo(c.paciente(), 14, true);
        pdf.paragrafo("Recebemos o seu encaminhamento em " + data(c.dataEntrega()) + ".");
        pdf.par("Indicação", c.diagnostico());
        pdf.secao("Tratamentos solicitados");
        List<String[]> linhas = new ArrayList<>();
        for (RelatoriosRepo.Item t : c.tratamentos()) {
            String posicao = "—";
            if ("AGUARDANDO".equals(t.situacao())) {
                List<NaFila> fila = encaminhamentos.fila(escopo, t.tipoId());
                for (int i = 0; i < fila.size(); i++) {
                    if (fila.get(i).tratamentoId() == t.tratamentoId()) {
                        posicao = (i + 1) + "º";
                    }
                }
            }
            linhas.add(linha(t.tipo(), FilaServico.rotuloSituacao(t.situacao()), posicao));
        }
        pdf.tabela(new String[] {"Tratamento", "Situação", "Posição na fila hoje"}, new float[] {3, 2, 2}, linhas);
        pdf.espaco(8);
        pdf.paragrafo("Você está na fila de espera. Quando chegar a sua vez, o setor " + c.setor()
                + " vai entrar em contato pelo telefone " + (c.telefone().isBlank() ? "(não informado)" : c.telefone())
                + ". Se mudar de telefone, avise o setor. A posição na fila pode mudar conforme a prioridade de cada caso.");
        pdf.assinatura("Setor " + c.setor() + " · Secretaria Municipal de Saúde de Mendes");
        return fechar(pdf);
    }

    // ------------------------------------------------------------------ fila

    public byte[] fila(Escopo escopo, Integer tipoId, String marca, String autor) {
        List<Tipo> lista = tipos.listar(escopo, true).stream().filter(t -> tipoId == null || t.id() == tipoId).toList();
        RelatorioPdf pdf = new RelatorioPdf(marca, "Fila de espera", "Situação em " + data(LocalDate.now())
                + (tipoId != null && !lista.isEmpty() ? " · " + lista.get(0).nome() : ""), autor);
        LocalDate hoje = LocalDate.now();
        for (Tipo t : lista) {
            List<NaFila> fila = encaminhamentos.fila(escopo, t.id());
            if (fila.isEmpty() && tipoId == null) {
                continue;
            }
            pdf.secao(t.nome() + " — " + fila.size() + " na fila");
            List<String[]> linhas = new ArrayList<>();
            int pos = 1;
            for (NaFila f : fila) {
                String espera = f.entradaNaFila() == null ? "—" : ChronoUnit.DAYS.between(f.entradaNaFila(), hoje) + " dias";
                linhas.add(linha(pos++ + "º", f.paciente(), FilaServico.rotuloPrioridade(f.prioridade()),
                        data(f.entradaNaFila()), espera, texto(f.telefone()), texto(f.diagnostico())));
            }
            pdf.tabela(new String[] {"Pos.", "Paciente", "Prioridade", "Entrada", "Espera", "Telefone", "Indicação"},
                    new float[] {0.7f, 3, 1.4f, 1.4f, 1.2f, 1.8f, 2.4f}, linhas);
        }
        return fechar(pdf);
    }

    // ------------------------------------------------------------------ agenda

    public byte[] agenda(Escopo escopo, Visibilidade vis, LocalDate dia, boolean semana, Integer tipoId, String marca,
            String autor) {
        LocalDate de = semana ? dia.minusDays(dia.getDayOfWeek().getValue() - 1L) : dia;
        LocalDate ate = semana ? de.plusDays(6) : dia;
        List<Horario> horarios = agenda.entre(escopo, vis, de.atStartOfDay(), ate.plusDays(1).atStartOfDay(), tipoId, null)
                .stream().filter(h -> !h.naoAcontece()).toList();
        RelatorioPdf pdf = new RelatorioPdf(marca, semana ? "Agenda da semana" : "Agenda do dia",
                semana ? periodo(de, ate) : data(dia), autor);
        Map<LocalDate, List<Horario>> porDia = new TreeMap<>();
        horarios.forEach(h -> porDia.computeIfAbsent(h.inicio().toLocalDate(), k -> new ArrayList<>()).add(h));
        if (porDia.isEmpty()) {
            pdf.paragrafo("Ninguém agendado neste período.");
        }
        porDia.forEach((d, hs) -> {
            pdf.secao(DIAS[d.getDayOfWeek().getValue() - 1] + ", " + data(d) + " — " + hs.size() + " paciente(s)");
            List<String[]> linhas = hs.stream().map(h -> linha(h.inicio().format(HORA), h.paciente(), h.tratamento(),
                    AgendaServico.rotuloTipo(h.tipo()), texto(h.profissional()), AgendaServico.rotuloResultado(h.resultado()),
                    texto(h.telefone()))).toList();
            pdf.tabela(new String[] {"Hora", "Paciente", "Tratamento", "Tipo", "Profissional", "Situação", "Telefone"},
                    new float[] {0.9f, 3, 2, 1.7f, 2.2f, 1.5f, 1.8f}, linhas);
        });
        return fechar(pdf);
    }

    // ------------------------------------------------------------------ ficha

    public byte[] ficha(Escopo escopo, int pacienteId, String marca, String autor) {
        Paciente p = pacientes.obter(escopo, pacienteId).orElseThrow(() -> new NaoEncontrado("Paciente"));
        LocalDate hoje = LocalDate.now();
        RelatorioPdf pdf = new RelatorioPdf(marca, "Ficha do paciente", p.nome(), autor);
        pdf.secao("Dados do paciente");
        pdf.par("Nome", p.nome());
        pdf.par("Nascimento", data(p.dataNascimento()) + (p.idade(hoje) == null ? "" : " (" + p.idade(hoje) + " anos)"));
        pdf.par("Sexo", p.sexo().isEmpty() ? "—" : p.sexo());
        pdf.par("CPF", p.cpf() == null ? "—" : Documentos.formatarCpf(p.cpf()));
        pdf.par("Cartão SUS", p.cns() == null ? "—" : Documentos.formatarCns(p.cns()));
        pdf.par("Mãe", p.nomeMae());
        pdf.par("Telefone", p.telefone() + (p.telefoneRecado().isBlank() ? "" : " · recado: " + p.telefoneRecado()));
        pdf.par("Endereço", p.endereco() + (p.bairro() == null ? "" : " — " + p.bairro()));
        if (!p.responsavelNome().isBlank()) {
            pdf.par("Responsável", p.responsavelNome() + " " + p.responsavelTelefone());
        }
        for (EncaminhamentoDoPaciente e : encaminhamentos.doPaciente(escopo, pacienteId)) {
            pdf.secao("Encaminhamento de " + data(e.dataEntrega()) + " · " + FilaServico.rotuloPrioridade(e.prioridade()));
            pdf.par("Indicação", e.diagnostico());
            pdf.par("Origem", texto(e.unidade()) + (e.medico().isBlank() ? "" : " · " + e.medico()));
            List<String[]> linhas = e.tratamentos().stream().map(t -> linha(t.tipo(), FilaServico.rotuloSituacao(t.situacao()),
                    data(t.entrada()), data(t.primeiroAtendimento()), data(t.saida()), texto(t.motivoSaida()))).toList();
            pdf.tabela(new String[] {"Tratamento", "Situação", "Entrada na fila", "1º atendimento", "Saída", "Motivo"},
                    new float[] {2.2f, 1.6f, 1.6f, 1.6f, 1.4f, 2.2f}, linhas);
        }
        pdf.secao("Histórico");
        List<String[]> hist = eventos.doPaciente(escopo, pacienteId).stream().limit(80)
                .map(ev -> linha(data(ev.data()), ev.descricao())).toList();
        pdf.tabela(new String[] {"Data", "O que aconteceu"}, new float[] {1.2f, 8}, hist);
        return fechar(pdf);
    }

    // ------------------------------------------------------------------ lista de pacientes

    public byte[] listaPacientes(Escopo escopo, String busca, String marca, String autor) {
        boolean semBusca = busca == null || busca.isBlank();
        List<Paciente> lista = semBusca ? pacientes.listar(escopo, MAXIMO_NA_LISTA) : pacientes.buscar(escopo, busca.strip(), MAXIMO_NA_LISTA);
        LocalDate hoje = LocalDate.now();
        RelatorioPdf pdf = new RelatorioPdf(marca, "Lista de pacientes",
                lista.size() + " paciente(s)" + (semBusca ? "" : " · busca: " + busca.strip()), autor);
        List<String[]> linhas = lista.stream().map(p -> linha(p.nome(),
                p.idade(hoje) == null ? "—" : String.valueOf(p.idade(hoje)), p.sexo().isEmpty() ? "—" : p.sexo(),
                texto(p.telefone()), texto(p.bairro()),
                p.cpf() != null ? Documentos.mascararCpf(p.cpf()) : p.cns() != null ? Documentos.formatarCns(p.cns()) : "—"))
                .toList();
        pdf.tabela(new String[] {"Paciente", "Idade", "Sexo", "Telefone", "Bairro", "Documento"},
                new float[] {3.6f, 0.8f, 0.7f, 1.8f, 2f, 2.2f}, linhas);
        return fechar(pdf);
    }

    // ------------------------------------------------------------------ faltas

    public byte[] faltas(Escopo escopo, LocalDate de, LocalDate ate, String marca, String autor) {
        RelatorioPdf pdf = new RelatorioPdf(marca, "Faltas e desistências", periodo(de, ate), autor);
        var faltas = repo.faltas(escopo, de, ate);
        pdf.secao("Faltas no período — " + faltas.size());
        pdf.tabela(new String[] {"Data e hora", "Paciente", "Tratamento", "Resultado"}, new float[] {2, 4, 2.5f, 2},
                faltas.stream().map(f -> linha(f.inicio().format(DATA_HORA), f.paciente(), f.tratamento(),
                        AgendaServico.rotuloResultado(f.resultado()))).toList());
        Map<String, Long> porPaciente = new LinkedHashMap<>();
        faltas.forEach(f -> porPaciente.merge(f.paciente(), 1L, Long::sum));
        pdf.secao("Quem faltou 2 vezes ou mais");
        pdf.tabela(new String[] {"Paciente", "Faltas"}, new float[] {6, 1},
                porPaciente.entrySet().stream().filter(e -> e.getValue() >= 2)
                        .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                        .map(e -> linha(e.getKey(), String.valueOf(e.getValue()))).toList());
        var saidas = repo.saidas(escopo, de, ate);
        pdf.secao("Saídas da fila no período — " + saidas.size());
        pdf.tabela(new String[] {"Data", "Paciente", "Tratamento", "Motivo"}, new float[] {1.5f, 4, 2.5f, 3},
                saidas.stream().map(s -> linha(data(s.data()), s.paciente(), s.tratamento(), texto(s.motivo()))).toList());
        pdf.secao("Na fila, já contatados");
        pdf.tabela(new String[] {"Paciente", "Tratamento", "Contatos"}, new float[] {4, 3, 1},
                repo.contatados(escopo).stream()
                        .map(c -> linha(c.paciente(), c.tratamento(), String.valueOf(c.contatos()))).toList());
        return fechar(pdf);
    }

    // ------------------------------------------------------------------ altas

    public byte[] altas(Escopo escopo, LocalDate de, LocalDate ate, String marca, String autor) {
        var altas = repo.altas(escopo, de, ate);
        RelatorioPdf pdf = new RelatorioPdf(marca, "Altas do período", periodo(de, ate) + " · " + altas.size() + " alta(s)",
                autor);
        Map<String, List<Long>> porTipo = new LinkedHashMap<>();
        altas.forEach(a -> porTipo.computeIfAbsent(a.tratamento(), k -> new ArrayList<>()).add(a.sessoes()));
        pdf.secao("Resumo por tratamento");
        pdf.tabela(new String[] {"Tratamento", "Altas", "Média de sessões"}, new float[] {4, 1.5f, 2.5f},
                porTipo.entrySet().stream().map(e -> linha(e.getKey(), String.valueOf(e.getValue().size()),
                        String.format("%.1f", e.getValue().stream().mapToLong(Long::longValue).average().orElse(0))
                                .replace('.', ','))).toList());
        pdf.secao("Altas");
        pdf.tabela(new String[] {"Data", "Paciente", "Tratamento", "Indicação", "Sessões", "Motivo"},
                new float[] {1.4f, 3.2f, 2f, 2.4f, 1f, 2.4f},
                altas.stream().map(a -> linha(data(a.data()), a.paciente(), a.tratamento(), texto(a.diagnostico()),
                        String.valueOf(a.sessoes()), texto(a.motivo()))).toList());
        return fechar(pdf);
    }

    // ------------------------------------------------------------------ produção

    public byte[] producao(Escopo escopo, YearMonth mes, String marca, String autor) {
        LocalDate de = mes.atDay(1);
        LocalDate ate = mes.atEndOfMonth();
        List<Producao> atendidos = repo.producao(escopo, de, ate);
        RelatorioPdf pdf = new RelatorioPdf(marca, "Produção mensal", MESES[mes.getMonthValue() - 1] + " de " + mes.getYear(),
                autor);
        pdf.par("Atendimentos realizados", String.valueOf(atendidos.size()));
        pdf.par("Tratamentos que começaram no mês", String.valueOf(repo.novosNoPeriodo(escopo, de, ate)));
        pdf.par("Encaminhamentos atendidos", String.valueOf(
                new HashSet<>(atendidos.stream().map(Producao::encaminhamentoId).toList()).size()));
        pdf.secao("Por tratamento");
        pdf.tabela(new String[] {"Tratamento", "Atendimentos"}, new float[] {6, 2}, contar(atendidos, Producao::tipoTratamento));
        pdf.secao("Por profissional");
        pdf.tabela(new String[] {"Profissional", "Atendimentos"}, new float[] {6, 2},
                contar(atendidos, a -> a.profissional() == null ? "Não informado" : a.profissional()));
        pdf.secao("Por tipo de atendimento");
        pdf.tabela(new String[] {"Tipo", "Atendimentos"}, new float[] {6, 2},
                contar(atendidos, a -> AgendaServico.rotuloTipo(a.tipoAtendimento())));
        pdf.secao("Por dia");
        Map<LocalDate, Long> porDia = new TreeMap<>();
        atendidos.forEach(a -> porDia.merge(a.inicio().toLocalDate(), 1L, Long::sum));
        pdf.tabela(new String[] {"Dia", "Atendimentos"}, new float[] {6, 2},
                porDia.entrySet().stream().map(e -> linha(
                        data(e.getKey()) + " · " + DIAS[e.getKey().getDayOfWeek().getValue() - 1],
                        String.valueOf(e.getValue()))).toList());
        return fechar(pdf);
    }

    // ------------------------------------------------------------------ gerencial

    @SuppressWarnings("unchecked")
    public byte[] gerencial(Escopo escopo, LocalDate de, LocalDate ate, Integer tipoId, String marca, String autor) {
        Map<String, Object> dados = dashboard.calcular(escopo, de, ate, tipoId, LocalDate.now());
        Map<String, Object> c = (Map<String, Object>) dados.get("cartoes");
        Map<String, Object> g = (Map<String, Object>) dados.get("graficos");
        RelatorioPdf pdf = new RelatorioPdf(marca, "Relatório gerencial", periodo(de, ate), autor);
        pdf.secao("Indicadores");
        pdf.tabela(new String[] {"Indicador", "Valor"}, new float[] {5, 2}, List.of(
                linha("Na fila agora", String.valueOf(c.get("naFila"))),
                linha("Espera média de quem está na fila (dias)", valor(c.get("esperaAtual"))),
                linha("Entradas na fila no período", String.valueOf(c.get("entradas"))),
                linha("Encaminhamentos no período", String.valueOf(c.get("encaminhamentos"))),
                linha("Começaram tratamento", String.valueOf(c.get("comecaram"))),
                linha("Atendimentos realizados", String.valueOf(c.get("sessoes"))),
                linha("Espera até o 1º atendimento (dias)", valor(c.get("esperaAteAtender"))),
                linha("Altas", String.valueOf(c.get("altas"))),
                linha("Taxa de faltas", c.get("taxaFaltas") == null ? "—" : c.get("taxaFaltas") + "%")));
        pdf.secao("Entradas na fila por mês");
        Map<String, Object> em = (Map<String, Object>) g.get("entradasMes");
        List<Object> rot = (List<Object>) em.get("labels");
        List<Object> atual = (List<Object>) em.get("atual");
        List<Object> ant = (List<Object>) em.get("anterior");
        List<String[]> linhasMes = new ArrayList<>();
        for (int i = 0; i < rot.size(); i++) {
            linhasMes.add(linha(String.valueOf(rot.get(i)), String.valueOf(atual.get(i)), String.valueOf(ant.get(i))));
        }
        pdf.tabela(new String[] {"Mês", "No período", "Ano anterior"}, new float[] {3, 2, 2}, linhasMes);
        pdf.secao("Na fila por tratamento");
        pdf.tabela(new String[] {"Tratamento", "Pessoas"}, new float[] {6, 2}, contagem(g.get("filaTratamento")));
        pdf.secao("Na fila por prioridade");
        pdf.tabela(new String[] {"Prioridade", "Pessoas"}, new float[] {6, 2}, contagem(g.get("filaPrioridade")));
        pdf.secao("Há quanto tempo estão esperando");
        pdf.tabela(new String[] {"Faixa", "Pessoas"}, new float[] {6, 2}, contagem(g.get("faixasEspera")));
        pdf.secao("Indicações mais comuns (quem entrou no período)");
        pdf.tabela(new String[] {"Indicação", "Encaminhamentos"}, new float[] {6, 2}, contagem(g.get("diagnosticos")));
        pdf.secao("Motivos de saída e alta");
        pdf.tabela(new String[] {"Motivo", "Quantidade"}, new float[] {6, 2}, contagem(g.get("motivosSaida")));
        pdf.secao("Faixa etária de quem entrou no período");
        Map<String, Object> pi = (Map<String, Object>) g.get("piramide");
        List<Object> faixas = (List<Object>) pi.get("labels");
        List<Object> mul = (List<Object>) pi.get("mulheres");
        List<Object> hom = (List<Object>) pi.get("homens");
        List<String[]> linhasIdade = new ArrayList<>();
        for (int i = faixas.size() - 1; i >= 0; i--) {
            linhasIdade.add(linha(String.valueOf(faixas.get(i)), String.valueOf(mul.get(i)),
                    String.valueOf(Math.abs((Long) hom.get(i)))));
        }
        pdf.tabela(new String[] {"Idade", "Mulheres", "Homens"}, new float[] {3, 2, 2}, linhasIdade);
        return fechar(pdf);
    }

    private static String valor(Object o) {
        return o == null ? "—" : String.valueOf(o);
    }

    /** A visibilidade da agenda para a pessoa (a mesma da tela). */
    public Visibilidade visibilidade(Acesso acesso) {
        return agendaServico.visibilidade(acesso);
    }
}
