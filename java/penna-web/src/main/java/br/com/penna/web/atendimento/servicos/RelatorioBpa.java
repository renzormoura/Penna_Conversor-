package br.com.penna.web.atendimento.servicos;

import br.com.penna.web.atendimento.dados.Escopo;
import br.com.penna.web.atendimento.servicos.BpaServico.Conferencia;
import br.com.penna.web.atendimento.servicos.BpaServico.Item;
import br.com.penna.web.atendimento.servicos.TabelaSigtap.Procedimento;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Os relatórios do BPA-Mag: a produção do mês (individual e consolidada), só os erros, as glosas e a prévia de valor. */
public final class RelatorioBpa {

    /** O que mostrar. */
    public enum Filtro { TUDO, ERROS, PRONTOS, LIMITE, EM_ARQUIVO }

    public record Linha(Producao p, String procedimento, String financiamento, long centavos, List<String> erros,
            List<String> alertas) {
    }

    /** Um subtotal. */
    public record Total(String codigo, String nome, long quantidade, long centavos) {
    }

    public record Relatorio(List<Linha> individuais, List<Linha> consolidadas, List<Total> porProcedimento,
            List<Total> porFinanciamento, long quantidade, long centavos) {
        public List<Linha> linhas() {
            List<Linha> l = new ArrayList<>(consolidadas);
            l.addAll(individuais);
            return l;
        }
    }

    private RelatorioBpa() {
    }

    /** @param instrumento {@code I}, {@code C} ou vazio (os dois); {@code cnes} vazio = todas as unidades */
    public static Relatorio montar(BpaServico servico, Escopo escopo, YearMonth mes, String instrumento, String cnes,
            Filtro filtro) {
        Conferencia c = servico.conferir(escopo, mes);
        TabelaSigtap tabela = servico.tabela(mes).orElse(null);
        List<Linha> linhas = new ArrayList<>();
        for (Item i : c.itens()) {
            boolean entra = switch (filtro) {
                case TUDO -> true;
                case ERROS -> !i.pronto();
                case PRONTOS -> i.pronto();
                case LIMITE -> i.pendencias().stream().anyMatch(x -> x.startsWith(BpaServico.PASSA_DO_LIMITE));
                case EM_ARQUIVO -> false;
            };
            if (entra) {
                linhas.add(linha(i.p(), tabela, i.pendencias(), i.alertas()));
            }
        }
        if (filtro == Filtro.TUDO || filtro == Filtro.EM_ARQUIVO) {
            c.faturados().forEach(p -> linhas.add(linha(p, tabela, List.of(), List.of())));
        }
        linhas.removeIf(l -> !instrumento.isEmpty() && !instrumento.equals(l.p().c("instrumento"))
                || !cnes.isEmpty() && !cnes.equals(l.p().c("cnes")));
        return new Relatorio(linhas.stream().filter(l -> l.p().individual()).toList(),
                linhas.stream().filter(l -> !l.p().individual()).toList(),
                totais(linhas, true), totais(linhas, false),
                linhas.stream().mapToLong(l -> l.p().quantidade()).sum(), linhas.stream().mapToLong(Linha::centavos).sum());
    }

    private static Linha linha(Producao p, TabelaSigtap tabela, List<String> erros, List<String> alertas) {
        Procedimento pr = tabela == null ? null : tabela.procedimento(p.c("procedimento")).orElse(null);
        return pr == null ? new Linha(p, "", "", 0, erros, alertas) : new Linha(p, pr.nome(),
                tabela.lista("financiamento").getOrDefault(pr.financiamento(), pr.financiamento()),
                pr.centavos() * p.quantidade(), erros, alertas);
    }

    private static List<Total> totais(List<Linha> linhas, boolean porProcedimento) {
        Map<String, Total> m = new TreeMap<>();
        for (Linha l : linhas) {
            String chave = porProcedimento ? l.p().c("procedimento") : l.financiamento();
            m.merge(chave, new Total(porProcedimento ? chave : "", porProcedimento ? l.procedimento() : chave, l.p().quantidade(),
                    l.centavos()), (a, b) -> new Total(a.codigo(), a.nome(), a.quantidade() + b.quantidade(), a.centavos() + b.centavos()));
        }
        return new ArrayList<>(m.values());
    }

    public static String reais(long centavos) {
        return String.format(java.util.Locale.forLanguageTag("pt-BR"), "%,.2f", centavos / 100.0);
    }
}
