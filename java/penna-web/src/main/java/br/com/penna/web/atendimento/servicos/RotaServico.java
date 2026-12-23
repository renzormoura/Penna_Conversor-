package br.com.penna.web.atendimento.servicos;

import br.com.penna.web.atendimento.dados.Escopo;
import br.com.penna.web.atendimento.dados.RotaRepo;
import br.com.penna.web.atendimento.dados.RotaRepo.Dados;
import br.com.penna.web.atendimento.dados.RotaRepo.Parada;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A rota dos carros: regras da digitação e os arquivos (PDF para baixar, CSV para o Excel). */
public final class RotaServico {

    public static final String[] DIAS = {"Segunda-feira", "Terça-feira", "Quarta-feira", "Quinta-feira", "Sexta-feira",
        "Sábado", "Domingo"};
    public static final Map<String, String> ACOES = new LinkedHashMap<>();

    static {
        ACOES.put("BUSCAR_LEVAR", "Buscar e levar");
        ACOES.put("BUSCAR", "Buscar");
        ACOES.put("LEVAR", "Levar");
        ACOES.put("SOMENTE_LEVAR", "Somente levar");
    }

    /** O que há num dia da rota. */
    public record Dia(int numero, String nome, List<Parada> paradas) {
    }

    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");

    private final RotaRepo repo;

    public RotaServico(RotaRepo repo) {
        this.repo = repo;
    }

    /** Segunda a sexta sempre aparecem; sábado e domingo só se tiverem parada. {@code dia} 0 = todos. */
    public List<Dia> dias(Escopo escopo, int dia) {
        List<Parada> todas = repo.listar(escopo);
        List<Dia> saida = new ArrayList<>();
        for (int d = 1; d <= 7; d++) {
            if (dia != 0 && dia != d) {
                continue;
            }
            int atual = d;
            List<Parada> doDia = todas.stream().filter(p -> p.dia() == atual).toList();
            if (d <= 5 || !doDia.isEmpty() || dia == d) {
                saida.add(new Dia(d, DIAS[d - 1], doDia));
            }
        }
        return saida;
    }

    /** Valida o que veio do formulário; a mensagem de erro é para a pessoa. */
    public static Dados dados(String dia, String saida, String veiculo, String passageiros, String horario,
            String local, String acao, String observacao) {
        int d;
        try {
            d = Integer.parseInt(dia == null ? "" : dia.strip());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Escolha o dia da semana.");
        }
        if (d < 1 || d > 7) {
            throw new IllegalArgumentException("Escolha o dia da semana.");
        }
        LocalTime hora = null;
        if (saida != null && !saida.isBlank()) {
            try {
                hora = LocalTime.parse(saida.strip());
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException("Hora de saída inválida.");
            }
        }
        String pass = passageiros == null ? "" : passageiros.replace("\r", "").strip();
        if (pass.isEmpty()) {
            throw new IllegalArgumentException("Escreva o nome de quem vai (um por linha).");
        }
        if (!ACOES.containsKey(acao)) {
            throw new IllegalArgumentException("Escolha se é para buscar, levar ou os dois.");
        }
        return new Dados(d, hora, limitar(veiculo, 40, "Veículo"), limitar(pass, 1500, "Passageiros"),
                limitar(horario, 60, "Horário do atendimento"), limitar(local, 400, "Local"), acao,
                limitar(observacao, 200, "Observação"));
    }

    private static String limitar(String texto, int max, String campo) {
        String t = texto == null ? "" : texto.replace("\r", "").strip();
        if (t.length() > max) {
            throw new IllegalArgumentException(campo + ": no máximo " + max + " caracteres.");
        }
        return t;
    }

    public static String hora(Parada p) {
        return p.saida() == null ? "" : p.saida().format(HORA);
    }

    private static String saidaEVeiculo(Parada p) {
        return (hora(p) + " " + p.veiculo()).strip();
    }

    private static String acaoEObs(Parada p) {
        String t = ACOES.get(p.acao());
        if (!p.observacao().isEmpty()) {
            t += " — " + p.observacao();
        }
        return p.suspensa() ? t + " (SUSPENSA)" : t;
    }

    public byte[] pdf(Escopo escopo, int dia, String marca, String setor, String autor) {
        RelatorioPdf pdf = new RelatorioPdf(marca, "Rota — " + setor, dia == 0 ? "Semana" : DIAS[dia - 1], autor);
        for (Dia d : dias(escopo, dia)) {
            pdf.secao(d.nome().toUpperCase(java.util.Locale.ROOT) + " — " + setor.toUpperCase(java.util.Locale.ROOT));
            List<String[]> linhas = d.paradas().stream().map(p -> new String[] {saidaEVeiculo(p),
                String.join("; ", p.listaDePassageiros()), p.horario(), p.local(), acaoEObs(p)}).toList();
            pdf.tabela(new String[] {"Saída / veículo", "Paciente", "Atendimento", "Bairro / local", "Ação"},
                    new float[] {1.5f, 3f, 1.5f, 3f, 1.7f}, linhas);
        }
        return pdf.bytes(LocalDateTime.now());
    }

    /** CSV com ponto e vírgula e marca de UTF-8, para abrir direto no Excel. */
    public byte[] csv(Escopo escopo, int dia) {
        StringBuilder s = new StringBuilder("\uFEFFDia;Saída;Veículo;Paciente;Atendimento;Bairro / local;Ação;"
                + "Observação;Situação\r\n");
        for (Dia d : dias(escopo, dia)) {
            for (Parada p : d.paradas()) {
                s.append(String.join(";", celula(d.nome()), celula(hora(p)), celula(p.veiculo()),
                        celula(String.join("; ", p.listaDePassageiros())), celula(p.horario()), celula(p.local()),
                        celula(ACOES.get(p.acao())), celula(p.observacao()), celula(p.suspensa() ? "Suspensa" : "Ativa")))
                        .append("\r\n");
            }
        }
        return s.toString().getBytes(StandardCharsets.UTF_8);
    }

    /** Uma célula do CSV: sem quebra de linha, entre aspas, sem começar com caractere que o Excel leria como fórmula. */
    static String celula(String valor) {
        String v = valor == null ? "" : valor.replace("\r", " ").replace("\n", " ").replace("\"", "\"\"");
        if (!v.isEmpty() && "=+-@\t".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v;
        }
        return "\"" + v + "\"";
    }
}
