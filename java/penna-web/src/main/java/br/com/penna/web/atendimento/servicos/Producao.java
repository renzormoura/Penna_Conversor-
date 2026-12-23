package br.com.penna.web.atendimento.servicos;

import br.com.penna.web.atendimento.dados.BpaRepo.Atendido;
import br.com.penna.web.atendimento.dados.LancamentosRepo;
import br.com.penna.web.atendimento.dados.LancamentosRepo.Lancamento;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Uma produção de BPA, venha da agenda ou da digitação: os mesmos campos ({@link LancamentosRepo#CAMPOS}), para uma
 * conferência só.
 *
 * @param atendimentoId da agenda (ou nulo)
 * @param lancamentoId da digitação (ou nulo)
 * @param remessaId o arquivo em que já foi (ou nulo)
 * @param recusa por que o SIA recusou da última vez
 */
public record Producao(Integer atendimentoId, Integer lancamentoId, Integer pacienteId, String tratamento, String hora,
        String origem, Integer remessaId, String recusa, Map<String, String> campos) {

    private static final Pattern RUA_E_NUMERO = Pattern.compile("^(.+?)\\s*(?:,|\\bn[º°o]\\.?)\\s*(\\d{1,5}[a-z]?|s/?n)\\b(.*)$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    public String c(String campo) {
        return campos.getOrDefault(campo, "");
    }

    public boolean individual() {
        return "I".equals(c("instrumento"));
    }

    public boolean daAgenda() {
        return atendimentoId != null;
    }

    static LocalDate data(String iso) {
        try {
            return iso.isEmpty() ? null : LocalDate.parse(iso);
        } catch (DateTimeException e) {
            return null;
        }
    }

    public LocalDate dia() {
        return data(c("dia"));
    }

    public LocalDate nascimento() {
        return data(c("nascimento"));
    }

    /** Zero quando não é um número válido. */
    public int quantidade() {
        return c("quantidade").matches("\\d{1,6}") ? Integer.parseInt(c("quantidade")) : 0;
    }

    /** Anos completos no dia do atendimento; -1 se faltar data. */
    int idade() {
        return nascimento() == null || dia() == null ? -1 : (int) ChronoUnit.YEARS.between(nascimento(), dia());
    }

    /** Quem é o paciente, para contar o limite do mês e achar repetidos: CPF, senão CNS, senão o nome. */
    String paciente() {
        return !c("cpf").isEmpty() ? c("cpf") : !c("cns").isEmpty() ? c("cns") : ArquivoBpa.texto(c("nome"));
    }

    /** O paciente e o momento: na agenda, ninguém é atendido duas vezes ao mesmo tempo. */
    String horario() {
        return pacienteId + "|" + c("dia") + "|" + hora;
    }

    /** A mesma produção, em qualquer origem, tem a mesma chave. */
    String chave() {
        String base = c("instrumento") + "|" + c("cnes") + "|" + c("competencia") + "|" + c("procedimento") + "|" + c("cbo") + "|";
        return individual() ? base + c("prof_cns") + "|" + c("dia") + "|" + paciente()
                : base + c("idade") + "|" + c("quantidade");
    }

    /** Separa "Rua das Flores, 12 casa 2" em rua e número; sem número vira {@code SN}. */
    static String[] ruaENumero(String endereco) {
        Matcher m = RUA_E_NUMERO.matcher(endereco.strip());
        if (!m.matches()) {
            return new String[] {endereco.strip(), "SN"};
        }
        return new String[] {m.group(1), Character.isDigit(m.group(2).charAt(0)) ? m.group(2) : "SN"};
    }

    static String sexo(String nosso) {
        return nosso.isEmpty() ? "" : "M".equals(nosso) || "F".equals(nosso) ? nosso : "I";
    }

    static Producao de(Lancamento l) {
        return new Producao(null, l.id(), null, "", "", l.origem(), l.remessaId(), l.recusa(), l.campos());
    }

    /**
     * Um "Atendido" da agenda. Vai individualizado sempre que o procedimento aceita; se a tabela do SUS só aceita
     * consolidado, entra na soma do mês.
     */
    static Producao de(Atendido a, String cnes, String competencia, TabelaSigtap tabela) {
        TabelaSigtap.Procedimento pr = tabela == null ? null : tabela.procedimento(a.procedimento()).orElse(null);
        boolean consolidado = pr != null && !pr.aceitaBpaIndividualizado() && pr.aceitaBpaConsolidado();
        boolean pedeServico = pr != null && pr.pedeServico();
        LocalDate dia = a.inicio().toLocalDate();
        Map<String, String> m = new HashMap<>(a.bpa());
        m.put("instrumento", consolidado ? "C" : "I");
        m.put("competencia", competencia);
        m.put("cnes", cnes);
        m.put("procedimento", a.procedimento());
        m.put("cbo", a.profissionalCbo());
        m.put("quantidade", "1");
        m.put("prof_cns", a.profissionalCns());
        m.put("prof_nome", a.profissional());
        m.put("dia", dia.toString());
        m.put("servico", pedeServico ? a.servico() : "");
        m.put("classificacao", pedeServico ? a.classificacao() : "");
        m.put("cid", a.cid());
        m.put("carater", "01");
        m.put("nome", a.paciente());
        m.put("nascimento", a.nascimento() == null ? "" : a.nascimento().toString());
        m.put("sexo", sexo(a.sexo()));
        m.put("cpf", a.cpf());
        m.put("cns", a.cns());
        String[] rua = ruaENumero(a.endereco());
        m.put("endereco", rua[0]);
        m.put("numero", rua[1]);
        m.put("bairro", a.bairro());
        m.put("telefone", a.telefone());
        if (consolidado && a.nascimento() != null && pr.tem(TabelaSigtap.EXIGE_IDADE_NO_CONSOLIDADO)) {
            m.put("idade", String.valueOf(ChronoUnit.YEARS.between(a.nascimento(), dia)));
        }
        return new Producao(a.id(), null, a.pacienteId(), a.tratamento(),
                a.inicio().toLocalTime().toString().substring(0, 5), "", a.remessaId(), a.recusa(), m);
    }
}
