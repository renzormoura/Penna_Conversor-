package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.servicos.Documentos;
import br.com.penna.web.atendimento.servicos.FilaServico;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

/** Como as telas mostram datas, documentos, prioridades e situações (as mesmas palavras do FisioViewer). */
public final class Formatos {

    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    /** As regiões do corpo, na ordem da tela. */
    public static final Map<String, String> REGIOES = new LinkedHashMap<>();

    static {
        REGIOES.put("CERVICAL", "Coluna cervical");
        REGIOES.put("TORACICA", "Coluna torácica");
        REGIOES.put("LOMBAR", "Coluna lombar");
        REGIOES.put("OMBRO", "Ombro");
        REGIOES.put("COTOVELO", "Cotovelo");
        REGIOES.put("PUNHO_MAO", "Punho / mão");
        REGIOES.put("QUADRIL", "Quadril");
        REGIOES.put("JOELHO", "Joelho");
        REGIOES.put("TORNOZELO_PE", "Tornozelo / pé");
        REGIOES.put("NEUROLOGICO", "Neurológico / corpo todo");
        REGIOES.put("MULTIPLAS", "Várias regiões");
        REGIOES.put("OUTRA", "Outra");
    }

    public String data(LocalDate d) {
        return d == null ? "—" : d.format(DATA);
    }

    public String cpf(String valor) {
        return valor == null ? "—" : Documentos.formatarCpf(valor);
    }

    public String cpfMascarado(String valor) {
        return valor == null || valor.isEmpty() ? "—" : Documentos.mascararCpf(valor);
    }

    public String cns(String valor) {
        return valor == null ? "—" : Documentos.formatarCns(valor);
    }

    /** "há 12 dias", "hoje", ou um traço sem data. */
    public String espera(LocalDate entrada) {
        if (entrada == null) {
            return "—";
        }
        long dias = ChronoUnit.DAYS.between(entrada, LocalDate.now());
        return dias <= 0 ? "hoje" : dias == 1 ? "há 1 dia" : "há " + dias + " dias";
    }

    public String prioridade(String p) {
        return FilaServico.rotuloPrioridade(p);
    }

    /** A cor do Bootstrap da prioridade. */
    public String corPrioridade(String p) {
        return switch (p) {
            case "URGENTE" -> "danger";
            case "PRIORIDADE" -> "warning";
            case "CRONICO" -> "secondary";
            default -> "primary";
        };
    }

    public String situacao(String s) {
        return FilaServico.rotuloSituacao(s);
    }

    public String corSituacao(String s) {
        return switch (s) {
            case "AGUARDANDO" -> "warning";
            case "AGENDADO" -> "info";
            case "ATENDIDO" -> "success";
            default -> "secondary";
        };
    }

    public String regiao(String r) {
        return r == null || r.isEmpty() ? "" : REGIOES.getOrDefault(r, r);
    }

    public String lado(String l) {
        return switch (l == null ? "" : l) {
            case "D" -> "direito";
            case "E" -> "esquerdo";
            case "B" -> "bilateral";
            default -> "";
        };
    }

    public String hoje() {
        return LocalDate.now().toString();
    }
}
