package br.com.penna.web.atendimento.servicos;

import br.com.penna.web.atendimento.dados.AgendaRepo;
import br.com.penna.web.atendimento.dados.AgendaRepo.Horario;
import br.com.penna.web.atendimento.dados.AgendaRepo.Profissional;
import br.com.penna.web.atendimento.dados.AgendaRepo.Visibilidade;
import br.com.penna.web.atendimento.dados.DashboardRepo;
import br.com.penna.web.atendimento.dados.DashboardRepo.Linha;
import br.com.penna.web.atendimento.dados.DashboardRepo.Retrato;
import br.com.penna.web.atendimento.dados.Escopo;
import br.com.penna.web.atendimento.dados.TiposTratamentoRepo;
import br.com.penna.web.atendimento.dados.TiposTratamentoRepo.Tipo;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A tela Início, como era no FisioViewer: próximo atendimento, números do dia e da fila, a semana, o calendário do mês,
 * a lista do dia e um quadro (mini calendário + pacientes) para cada funcionário.
 */
public final class InicioServico {

    private static final List<String> DIAS = List.of("Seg", "Ter", "Qua", "Qui", "Sex", "Sáb", "Dom");

    /** Pedaço do nome do tratamento e o ícone (Bootstrap Icons); o que não estiver aqui usa o padrão. */
    private static final List<Map.Entry<String, String>> ICONES = List.of(Map.entry("ambulatorial", "person-arms-up"),
            Map.entry("hidroterapia", "droplet"), Map.entry("hidrogin", "water"), Map.entry("atividade", "bicycle"),
            Map.entry("massoterapia", "hand-index-thumb"), Map.entry("auriculo", "ear"),
            Map.entry("acupuntura", "bullseye"), Map.entry("domiciliar", "house-heart"));

    /** Um dia de um calendário. */
    public record Dia(LocalDate data, boolean fora, boolean tem) {
    }

    /** Um dia na curva da semana ({@code y} em pixels, num desenho de 130 de altura). */
    public record DiaDaSemana(String nome, LocalDate data, int n, long y) {
    }

    public record Semana(int total, String linha, String area, List<DiaDaSemana> dias) {
    }

    /** Um tipo de tratamento com quantos esperam por ele. */
    public record Azulejo(int id, String nome, String cor, String icone, long naFila) {
    }

    /** O quadro de um funcionário ({@code id} nulo: horários sem profissional). */
    public record Quadro(Integer id, String nome, String iniciais, boolean ativo, long total,
            List<List<Dia>> calendario, List<Horario> horarios) {
    }

    public record Inicio(LocalDate hoje, LocalDate dia, LocalDate mes, LocalDate mesAnterior, LocalDate mesSeguinte,
            List<List<Dia>> calendario, List<Horario> horarios, long totalDoDia, Horario proximo, long hojeTotal,
            long hojeAtendidos, long hojePercentual, long naFila, long mais90, long encaminhamentosNaSemana,
            String linhaDaFila, Semana semana, List<Azulejo> tipos, List<Quadro> quadros) {
    }

    private final AgendaRepo agenda;
    private final DashboardRepo dashboard;
    private final TiposTratamentoRepo tipos;

    public InicioServico(AgendaRepo agenda, DashboardRepo dashboard, TiposTratamentoRepo tipos) {
        this.agenda = agenda;
        this.dashboard = dashboard;
        this.tipos = tipos;
    }

    private static boolean aceitavel(LocalDate d) {
        return d != null && d.getYear() >= 2000 && d.getYear() <= 2100;
    }

    private static LocalDate segunda(LocalDate d) {
        return d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    public Inicio montar(Escopo escopo, Visibilidade vis, LocalDate diaPedido, YearMonth mesPedido, LocalDateTime agora) {
        LocalDate hoje = agora.toLocalDate();
        LocalDate dia = aceitavel(diaPedido) ? diaPedido : hoje;
        YearMonth mes = mesPedido != null && aceitavel(mesPedido.atDay(1)) ? mesPedido : YearMonth.from(dia);

        LocalDate de = segunda(mes.atDay(1));
        LocalDate ate = segunda(mes.atEndOfMonth()).plusDays(7);
        List<Horario> doMes = entre(escopo, vis, de, ate).stream().filter(h -> !h.naoAcontece()).toList();
        List<Horario> doDia = entre(escopo, vis, dia, dia.plusDays(1));
        List<Horario> deHoje = entre(escopo, vis, hoje, hoje.plusDays(1)).stream().filter(h -> !h.naoAcontece())
                .toList();
        List<Horario> daSemana = entre(escopo, vis, segunda(hoje), segunda(hoje).plusDays(7)).stream()
                .filter(h -> !h.naoAcontece()).toList();

        // próximo pendente de hoje (tolera quem está até meia hora atrasado)
        List<Horario> pendentes = deHoje.stream().filter(Horario::pendente).toList();
        Horario proximo = pendentes.stream().filter(h -> !h.inicio().isBefore(agora.minusMinutes(30))).findFirst()
                .orElse(pendentes.isEmpty() ? null : pendentes.get(0));
        long atendidos = deHoje.stream().filter(h -> "ATENDIDO".equals(h.resultado())).count();

        List<Linha> linhas = dashboard.tratamentos(escopo, null);
        List<Linha> fila = linhas.stream().filter(l -> "AGUARDANDO".equals(l.situacao())).toList();
        long mais90 = fila.stream().filter(l -> l.entrada() != null && l.entrada().isBefore(hoje.minusDays(90)))
                .count();
        long naSemana = linhas.stream().filter(l -> l.entrada() != null && !l.entrada().isBefore(segunda(hoje)))
                .map(Linha::encaminhamentoId).distinct().count();
        List<Azulejo> azulejos = new ArrayList<>();
        for (Tipo t : tipos.listar(escopo, true)) {
            azulejos.add(new Azulejo(t.id(), t.nome(), t.cor(), icone(t.nome()),
                    fila.stream().filter(l -> l.tipoId() == t.id()).count()));
        }

        Set<LocalDate> comHorario = new HashSet<>();
        doMes.forEach(h -> comHorario.add(h.inicio().toLocalDate()));
        return new Inicio(hoje, dia, mes.atDay(1), mes.minusMonths(1).atDay(1), mes.plusMonths(1).atDay(1),
                calendario(de, ate, mes, comHorario), doDia, doDia.stream().filter(h -> !h.naoAcontece()).count(),
                proximo, deHoje.size(), atendidos,
                deHoje.isEmpty() ? 0 : Math.round(100.0 * atendidos / deHoje.size()), fila.size(), mais90, naSemana,
                linhaDaFila(dashboard.retratos(escopo, hoje.minusDays(30), hoje, null)), semana(hoje, daSemana),
                azulejos, quadros(escopo, vis, de, ate, mes, doMes, doDia));
    }

    private List<Horario> entre(Escopo escopo, Visibilidade vis, LocalDate de, LocalDate ate) {
        return agenda.entre(escopo, vis, de.atStartOfDay(), ate.atStartOfDay(), null, null);
    }

    static String icone(String nome) {
        String texto = nome.toLowerCase(Locale.ROOT);
        return ICONES.stream().filter(i -> texto.contains(i.getKey())).map(Map.Entry::getValue).findFirst()
                .orElse("activity");
    }

    static String iniciais(String nome) {
        List<String> partes = List.of(nome.strip().split("\\s+"));
        List<String> longas = partes.stream().filter(p -> p.length() > 2).toList();
        List<String> usadas = longas.isEmpty() ? partes : longas;
        if (usadas.get(0).isEmpty()) {
            return "?";
        }
        String primeira = usadas.get(0).substring(0, 1);
        String ultima = usadas.size() > 1 ? usadas.get(usadas.size() - 1).substring(0, 1) : "";
        return (primeira + ultima).toUpperCase(Locale.ROOT);
    }

    private static List<List<Dia>> calendario(LocalDate de, LocalDate ate, YearMonth mes, Set<LocalDate> marcados) {
        List<List<Dia>> semanas = new ArrayList<>();
        for (LocalDate inicio = de; inicio.isBefore(ate); inicio = inicio.plusDays(7)) {
            List<Dia> semana = new ArrayList<>();
            for (int i = 0; i < 7; i++) {
                LocalDate d = inicio.plusDays(i);
                semana.add(new Dia(d, !YearMonth.from(d).equals(mes), marcados.contains(d)));
            }
            semanas.add(semana);
        }
        return semanas;
    }

    private static Semana semana(LocalDate hoje, List<Horario> horarios) {
        int[] contagem = new int[7];
        horarios.forEach(h -> contagem[h.inicio().getDayOfWeek().getValue() - 1]++);
        int quantos = contagem[5] + contagem[6] > 0 ? 7 : 5;
        int maior = 1;
        int total = 0;
        for (int i = 0; i < quantos; i++) {
            maior = Math.max(maior, contagem[i]);
            total += contagem[i];
        }
        List<DiaDaSemana> dias = new ArrayList<>();
        StringBuilder linha = new StringBuilder();
        long xAnterior = 0;
        long yAnterior = 0;
        long primeiro = 0;
        for (int i = 0; i < quantos; i++) {
            long x = Math.round((i + 0.5) * 1000 / quantos);
            long y = Math.round(112 - 80.0 * contagem[i] / maior);
            if (i == 0) {
                primeiro = x;
                linha.append('M').append(x).append(',').append(y);
            } else {
                long meio = (xAnterior + x) / 2;
                linha.append(" C").append(meio).append(',').append(yAnterior).append(' ').append(meio).append(',')
                        .append(y).append(' ').append(x).append(',').append(y);
            }
            xAnterior = x;
            yAnterior = y;
            dias.add(new DiaDaSemana(DIAS.get(i), segunda(hoje).plusDays(i), contagem[i], y));
        }
        String area = linha + " L" + xAnterior + ",130 L" + primeiro + ",130 Z";
        return new Semana(total, linha.toString(), area, dias);
    }

    /** Os pontos da linhazinha do total da fila nos últimos 30 dias (vazio com menos de 2 dias de registro). */
    private static String linhaDaFila(List<Retrato> retratos) {
        if (retratos.size() < 2) {
            return "";
        }
        long menor = retratos.stream().mapToLong(Retrato::quantidade).min().orElse(0);
        long faixa = Math.max(1, retratos.stream().mapToLong(Retrato::quantidade).max().orElse(0) - menor);
        List<String> pontos = new ArrayList<>();
        for (int i = 0; i < retratos.size(); i++) {
            pontos.add(String.format(Locale.ROOT, "%.1f,%.1f", i * 120.0 / (retratos.size() - 1),
                    30 - 24.0 * (retratos.get(i).quantidade() - menor) / faixa));
        }
        return String.join(" ", pontos);
    }

    /** Um quadro por funcionário visível, mais quem saiu mas ainda tem horário, e um para os sem profissional. */
    private List<Quadro> quadros(Escopo escopo, Visibilidade vis, LocalDate de, LocalDate ate, YearMonth mes,
            List<Horario> doMes, List<Horario> doDia) {
        Map<Integer, String> pessoas = new LinkedHashMap<>();
        Set<Integer> ativos = new HashSet<>();
        for (Profissional p : agenda.profissionais(escopo)) {
            if (!vis.ocultos().contains(p.id())) {
                pessoas.put(p.id(), p.nome());
                ativos.add(p.id());
            }
        }
        List<Horario> todos = new ArrayList<>(doMes);
        todos.addAll(doDia);
        for (Horario h : todos) {
            if (h.profissionalId() != null) {
                pessoas.putIfAbsent(h.profissionalId(), h.profissional());
            }
        }
        if (todos.stream().anyMatch(h -> h.profissionalId() == null)) {
            pessoas.put(null, "Sem profissional");
        }
        List<Quadro> quadros = new ArrayList<>();
        pessoas.forEach((id, nome) -> {
            Set<LocalDate> marcados = new HashSet<>();
            doMes.stream().filter(h -> java.util.Objects.equals(h.profissionalId(), id))
                    .forEach(h -> marcados.add(h.inicio().toLocalDate()));
            List<Horario> meus = doDia.stream().filter(h -> java.util.Objects.equals(h.profissionalId(), id)).toList();
            quadros.add(new Quadro(id, nome, id == null ? "?" : iniciais(nome), id != null && ativos.contains(id),
                    meus.stream().filter(h -> !h.naoAcontece()).count(), calendario(de, ate, mes, marcados), meus));
        });
        return quadros;
    }
}
