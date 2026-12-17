package br.com.penna.web.atendimento.servicos;

import br.com.penna.web.atendimento.dados.DashboardRepo;
import br.com.penna.web.atendimento.dados.DashboardRepo.Linha;
import br.com.penna.web.atendimento.dados.DashboardRepo.Retrato;
import br.com.penna.web.atendimento.dados.DashboardRepo.Sessao;
import br.com.penna.web.atendimento.dados.Escopo;
import br.com.penna.web.atendimento.dados.TiposTratamentoRepo;
import br.com.penna.web.atendimento.dados.TiposTratamentoRepo.Tipo;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/** Os números e gráficos do Dashboard (mesmas regras do FisioViewer). Tudo calculado em memória, de forma direta. */
public final class DashboardServico {

    /** O Dashboard abre mostrando a partir desta data (início do uso do sistema, sem o histórico das planilhas). */
    public static final LocalDate INICIO_PADRAO = LocalDate.of(2027, 1, 1);

    private static final String[] MESES = {"jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez"};
    private static final String[] DIAS_SEMANA = {"Seg", "Ter", "Qua", "Qui", "Sex", "Sáb"};
    private static final Object[][] FAIXAS_ESPERA = {{0, 30, "até 30 dias"}, {31, 60, "31–60"}, {61, 90, "61–90"},
        {91, 180, "91–180"}, {181, 365, "181–365"}, {366, null, "mais de 1 ano"}};
    private static final Object[][] FAIXAS_IDADE = {{0, 11, "0–11"}, {12, 17, "12–17"}, {18, 29, "18–29"}, {30, 39, "30–39"},
        {40, 49, "40–49"}, {50, 59, "50–59"}, {60, 69, "60–69"}, {70, 79, "70–79"}, {80, null, "80+"}};
    private static final String[] PRIORIDADES = {"URGENTE", "PRIORIDADE", "NORMAL", "CRONICO"};
    private static final String[] ROTULO_PRIORIDADE = {"Urgente", "Prioridade", "Normal", "Crônico"};
    private static final String[] COR_PRIORIDADE = {"#dc2626", "#f59e0b", "#0f766e", "#6b7280"};

    private final DashboardRepo repo;
    private final TiposTratamentoRepo tipos;

    public DashboardServico(DashboardRepo repo, TiposTratamentoRepo tipos) {
        this.repo = repo;
        this.tipos = tipos;
    }

    /** Grava o retrato de hoje da fila de todos os setores (qualquer que seja o setor de quem abriu a tela). */
    public void registrarRetratoHoje(LocalDate hoje) {
        repo.registrarRetrato(Escopo.todos(), hoje);
    }

    private static boolean valida(LocalDate d, LocalDate hoje) {
        return d != null && !d.isBefore(LocalDate.of(2000, 1, 1)) && !d.isAfter(hoje.plusDays(366));
    }

    private static boolean noPeriodo(LocalDate d, LocalDate de, LocalDate ate, LocalDate hoje) {
        return valida(d, hoje) && !d.isBefore(de) && !d.isAfter(ate);
    }

    private static LocalDate saidaDaFila(Linha t, LocalDate hoje) {
        if (valida(t.primeiroAtendimento(), hoje)) {
            return t.primeiroAtendimento();
        }
        return valida(t.saida(), hoje) ? t.saida() : null;
    }

    private static String faixa(long valor, Object[][] faixas) {
        for (Object[] f : faixas) {
            if (valor >= (int) f[0] && (f[1] == null || valor <= (int) f[1])) {
                return (String) f[2];
            }
        }
        return null;
    }

    private static Integer media(List<Long> lista) {
        return lista.isEmpty() ? null : (int) Math.round(lista.stream().mapToLong(Long::longValue).average().orElse(0));
    }

    private static Map<String, Object> top(Map<String, Long> contagem, int n) {
        List<Map.Entry<String, Long>> itens = contagem.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(n).toList();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("labels", itens.stream().map(Map.Entry::getKey).toList());
        r.put("valores", itens.stream().map(Map.Entry::getValue).toList());
        return r;
    }

    private static <T> Map<String, Long> contar(Iterable<T> itens, java.util.function.Function<T, String> chave) {
        Map<String, Long> m = new HashMap<>();
        for (T i : itens) {
            String k = chave.apply(i);
            if (k != null) {
                m.merge(k, 1L, Long::sum);
            }
        }
        return m;
    }

    private static String rotuloMes(YearMonth m) {
        return MESES[m.getMonthValue() - 1] + "/" + String.valueOf(m.getYear()).substring(2);
    }

    /** Tudo o que a tela mostra: {@code cartoes} e {@code graficos}. */
    public Map<String, Object> calcular(Escopo escopo, LocalDate de, LocalDate ate, Integer tipoId, LocalDate hoje) {
        List<YearMonth> meses = new ArrayList<>();
        for (YearMonth m = YearMonth.from(de); !m.isAfter(YearMonth.from(ate)); m = m.plusMonths(1)) {
            meses.add(m);
        }
        List<String> rotulos = meses.stream().map(DashboardServico::rotuloMes).toList();
        List<Tipo> ativos = tipos.listar(escopo, true);
        List<Linha> linhas = repo.tratamentos(escopo, tipoId);
        List<Linha> naFila = linhas.stream().filter(t -> "AGUARDANDO".equals(t.situacao())).toList();

        List<Linha> entradas = linhas.stream().filter(t -> noPeriodo(t.entrada(), de, ate, hoje)).toList();
        List<Linha> comecaram = linhas.stream().filter(t -> noPeriodo(t.primeiroAtendimento(), de, ate, hoje)).toList();
        List<Long> esperasAteAtender = comecaram.stream()
                .filter(t -> valida(t.entrada(), hoje) && !t.primeiroAtendimento().isBefore(t.entrada()))
                .map(t -> ChronoUnit.DAYS.between(t.entrada(), t.primeiroAtendimento())).toList();
        List<Long> esperasAtuais = naFila.stream().filter(t -> valida(t.entrada(), hoje) && !t.entrada().isAfter(hoje))
                .map(t -> ChronoUnit.DAYS.between(t.entrada(), hoje)).toList();
        long altas = linhas.stream().filter(t -> "ALTA".equals(t.situacao()) && noPeriodo(t.saida(), de, ate, hoje)).count();

        List<Sessao> sessoes = repo.sessoes(escopo, de, ate, tipoId);
        long atendidos = sessoes.stream().filter(s -> "ATENDIDO".equals(s.resultado())).count();
        Predicate<Sessao> falta = s -> "FALTOU".equals(s.resultado()) || "JUSTIFICADA".equals(s.resultado());
        long faltas = sessoes.stream().filter(falta).count();

        Map<String, Object> cartoes = new LinkedHashMap<>();
        cartoes.put("naFila", naFila.size());
        cartoes.put("entradas", entradas.size());
        cartoes.put("encaminhamentos", entradas.stream().map(Linha::encaminhamentoId).distinct().count());
        cartoes.put("comecaram", comecaram.size());
        cartoes.put("sessoes", atendidos);
        cartoes.put("esperaAtual", media(esperasAtuais));
        cartoes.put("esperaAteAtender", media(esperasAteAtender));
        cartoes.put("nEsperaAteAtender", esperasAteAtender.size());
        cartoes.put("altas", altas);
        cartoes.put("taxaFaltas", atendidos + faltas == 0 ? null : (int) Math.round(100.0 * faltas / (atendidos + faltas)));

        Map<YearMonth, Long> entradasMes = new HashMap<>();
        Map<YearMonth, Long> saidasMes = new HashMap<>();
        Map<YearMonth, List<Long>> esperaMes = new HashMap<>();
        for (Linha t : linhas) {
            if (valida(t.entrada(), hoje)) {
                entradasMes.merge(YearMonth.from(t.entrada()), 1L, Long::sum);
            }
            LocalDate s = saidaDaFila(t, hoje);
            if (s != null) {
                saidasMes.merge(YearMonth.from(s), 1L, Long::sum);
            }
        }
        for (Linha t : comecaram) {
            if (valida(t.entrada(), hoje) && !t.primeiroAtendimento().isBefore(t.entrada())) {
                esperaMes.computeIfAbsent(YearMonth.from(t.primeiroAtendimento()), k -> new ArrayList<>())
                        .add(ChronoUnit.DAYS.between(t.entrada(), t.primeiroAtendimento()));
            }
        }
        Map<String, Object> g = new LinkedHashMap<>();
        g.put("entradasMes", Map.of("labels", rotulos,
                "atual", meses.stream().map(m -> entradasMes.getOrDefault(m, 0L)).toList(),
                "anterior", meses.stream().map(m -> entradasMes.getOrDefault(m.minusYears(1), 0L)).toList()));
        g.put("entradasSaidas", Map.of("labels", rotulos,
                "entradas", meses.stream().map(m -> entradasMes.getOrDefault(m, 0L)).toList(),
                "saidas", meses.stream().map(m -> saidasMes.getOrDefault(m, 0L)).toList()));
        List<Integer> esperas = new ArrayList<>();
        meses.forEach(m -> esperas.add(media(esperaMes.getOrDefault(m, List.of()))));
        Map<String, Object> espera = new LinkedHashMap<>();
        espera.put("labels", rotulos);
        espera.put("valores", esperas);
        g.put("esperaMes", espera);

        List<Retrato> retratos = repo.retratos(escopo, de, ate, tipoId);
        g.put("filaTempo", Map.of("labels", retratos.stream().map(r -> r.data().format(DateTimeFormatter.ofPattern("dd/MM/yy"))).toList(),
                "valores", retratos.stream().map(Retrato::quantidade).toList()));

        Map<Integer, Tipo> porId = ativos.stream().collect(Collectors.toMap(Tipo::id, t -> t, (a, b) -> a));
        Map<Integer, Long> filaTipo = new HashMap<>();
        naFila.forEach(t -> filaTipo.merge(t.tipoId(), 1L, Long::sum));
        List<Map.Entry<Integer, Long>> ordem = filaTipo.entrySet().stream()
                .sorted(Map.Entry.<Integer, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey())).toList();
        g.put("filaTratamento", Map.of("labels", ordem.stream().map(e -> porId.containsKey(e.getKey()) ? porId.get(e.getKey()).nome() : "?").toList(),
                "valores", ordem.stream().map(Map.Entry::getValue).toList(),
                "cores", ordem.stream().map(e -> porId.containsKey(e.getKey()) ? porId.get(e.getKey()).cor() : "#999999").toList()));
        Map<String, Long> filaPrio = contar(naFila, Linha::prioridade);
        g.put("filaPrioridade", Map.of("labels", List.of(ROTULO_PRIORIDADE),
                "valores", java.util.Arrays.stream(PRIORIDADES).map(p -> filaPrio.getOrDefault(p, 0L)).toList(),
                "cores", List.of(COR_PRIORIDADE)));
        Map<String, Long> hist = contar(esperasAtuais, e -> faixa(e, FAIXAS_ESPERA));
        g.put("faixasEspera", Map.of("labels", java.util.Arrays.stream(FAIXAS_ESPERA).map(f -> (String) f[2]).toList(),
                "valores", java.util.Arrays.stream(FAIXAS_ESPERA).map(f -> hist.getOrDefault((String) f[2], 0L)).toList()));

        long[] porDia = new long[7];
        sessoes.stream().filter(s -> "ATENDIDO".equals(s.resultado()))
                .forEach(s -> porDia[s.inicio().getDayOfWeek().getValue() - 1]++);
        g.put("diaSemana", Map.of("labels", List.of(DIAS_SEMANA),
                "valores", java.util.stream.LongStream.range(0, 6).mapToObj(i -> porDia[(int) i]).toList()));
        Map<Integer, long[]> compar = new HashMap<>();
        for (Sessao s : sessoes) {
            if ("ATENDIDO".equals(s.resultado())) {
                compar.computeIfAbsent(s.tipoId(), k -> new long[2])[0]++;
            } else if (falta.test(s)) {
                compar.computeIfAbsent(s.tipoId(), k -> new long[2])[1]++;
            }
        }
        List<Tipo> comDados = ativos.stream().filter(t -> compar.containsKey(t.id())).toList();
        g.put("comparecimento", Map.of("labels", comDados.stream().map(Tipo::nome).toList(),
                "valores", comDados.stream().map(t -> Math.round(100.0 * compar.get(t.id())[0]
                        / (compar.get(t.id())[0] + compar.get(t.id())[1]))).toList()));

        // Perfil de quem entrou na fila no período
        Map<Integer, Linha> pacientes = new LinkedHashMap<>();
        entradas.forEach(t -> pacientes.put(t.pacienteId(), t));
        Map<String, Long> mulheres = new HashMap<>();
        Map<String, Long> homens = new HashMap<>();
        long semIdade = 0;
        for (Linha t : pacientes.values()) {
            if (t.nascimento() == null || !("F".equals(t.sexo()) || "M".equals(t.sexo()))) {
                semIdade++;
                continue;
            }
            long idade = ChronoUnit.YEARS.between(t.nascimento(), hoje);
            (("F".equals(t.sexo())) ? mulheres : homens).merge(faixa(idade, FAIXAS_IDADE), 1L, Long::sum);
        }
        List<String> faixasIdade = new ArrayList<>(java.util.Arrays.stream(FAIXAS_IDADE).map(f -> (String) f[2]).toList());
        java.util.Collections.reverse(faixasIdade);
        Map<String, Object> piramide = new LinkedHashMap<>();
        piramide.put("labels", faixasIdade);
        piramide.put("mulheres", faixasIdade.stream().map(f -> mulheres.getOrDefault(f, 0L)).toList());
        piramide.put("homens", faixasIdade.stream().map(f -> -homens.getOrDefault(f, 0L)).toList());
        piramide.put("semDados", semIdade);
        piramide.put("total", pacientes.size());
        g.put("piramide", piramide);

        Map<Integer, Linha> encs = new LinkedHashMap<>();
        entradas.forEach(t -> encs.put(t.encaminhamentoId(), t));
        g.put("diagnosticos", top(contar(encs.values(), t -> t.diagnostico() == null ? "Não informado" : t.diagnostico()), 10));
        Map<String, Object> bairros = top(contar(pacientes.values(), Linha::bairro), 10);
        bairros.put("semDados", pacientes.values().stream().filter(t -> t.bairro() == null).count());
        g.put("bairros", bairros);
        Map<String, Object> unidades = top(contar(encs.values(), Linha::unidade), 10);
        unidades.put("semDados", encs.values().stream().filter(t -> t.unidade() == null).count());
        g.put("unidades", unidades);
        Set<String> saiu = new HashSet<>(List.of("SAIU", "ALTA"));
        g.put("motivosSaida", top(contar(linhas.stream().filter(t -> saiu.contains(t.situacao()) && noPeriodo(t.saida(), de, ate, hoje)).toList(),
                t -> t.motivoSaida() == null ? "Não informado" : t.motivoSaida()), 10));

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("cartoes", cartoes);
        r.put("graficos", g);
        return r;
    }
}
