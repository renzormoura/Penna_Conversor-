package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.dados.RecebidosRepo;
import br.com.penna.web.atendimento.dados.RecebidosRepo.Recebido;
import br.com.penna.web.atendimento.dados.TiposTratamentoRepo;
import br.com.penna.web.web.ErroHttp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * "Atendimentos recebidos": o que o faturamento recebe do Atendimento (só leitura; só "Atendido", de 2027 em diante).
 * Só a coordenação (e o administrador) vê, porque mostra os documentos dos pacientes.
 */
@Controller
@RequestMapping("/atendimento/recebidos")
public class RecebidosControlador {

    private static final DateTimeFormatter MES = DateTimeFormatter.ofPattern("yyyy-MM");
    private static final DateTimeFormatter DATA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final ContextoWeb contexto;
    private final RecebidosRepo recebidos;
    private final TiposTratamentoRepo tipos;

    public RecebidosControlador(ContextoWeb contexto, RecebidosRepo recebidos, TiposTratamentoRepo tipos) {
        this.contexto = contexto;
        this.recebidos = recebidos;
        this.tipos = tipos;
    }

    private static YearMonth mes(String valor) {
        try {
            return valor == null || valor.isBlank() ? YearMonth.now() : YearMonth.parse(valor.strip(), MES);
        } catch (DateTimeParseException e) {
            return YearMonth.now();
        }
    }

    private static Integer inteiro(String valor) {
        try {
            return valor == null || valor.isBlank() ? null : Integer.valueOf(valor.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @GetMapping
    public String tela(@RequestParam(name = "mes", required = false) String mesTexto,
            @RequestParam(name = "tratamento", required = false) String tratamento, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        exigirCoordenacao(tela);
        YearMonth m = mes(mesTexto);
        List<Recebido> lista = recebidos.listar(tela.escopo(), m.atDay(1), m.plusMonths(1).atDay(1), inteiro(tratamento));
        Map<String, Long> porTratamento = new LinkedHashMap<>();
        lista.forEach(r -> porTratamento.merge(r.tratamento(), 1L, Long::sum));
        modelo.addAttribute("mes", m.format(MES));
        modelo.addAttribute("antesDoCorte", m.atEndOfMonth().isBefore(RecebidosRepo.DATA_DE_CORTE));
        modelo.addAttribute("corte", RecebidosRepo.DATA_DE_CORTE);
        modelo.addAttribute("lista", lista);
        modelo.addAttribute("incompletos", lista.stream().filter(Recebido::dadosIncompletos).count());
        modelo.addAttribute("porTratamento", porTratamento);
        modelo.addAttribute("tipos", tipos.listar(tela.escopo(), true));
        modelo.addAttribute("tratamentoEscolhido", inteiro(tratamento));
        modelo.addAttribute("mostrarSetor", tela.escopo().veTudo());
        contexto.preencher(modelo, tela, "recebidos");
        return "atendimento/recebidos";
    }

    private static void exigirCoordenacao(ContextoWeb.Tela tela) {
        if (!tela.acesso().coordena()) {
            throw new ErroHttp(403, "Só a coordenação vê os atendimentos recebidos.");
        }
    }

    /** A mesma lista em CSV (separador ponto e vírgula, UTF-8 com marca, para abrir no Excel). */
    @GetMapping("/csv")
    public ResponseEntity<byte[]> csv(@RequestParam(name = "mes", required = false) String mesTexto,
            @RequestParam(name = "tratamento", required = false) String tratamento, HttpServletRequest pedido,
            HttpServletResponse resposta) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            throw new ErroHttp(401, "Entre de novo.");
        }
        exigirCoordenacao(tela);
        YearMonth m = mes(mesTexto);
        StringBuilder csv = new StringBuilder("\uFEFFData e hora;Setor;Paciente;CPF;Cartão SUS;Nascimento;Sexo;Tratamento;"
                + "Tipo;Profissional\r\n");
        for (Recebido r : recebidos.listar(tela.escopo(), m.atDay(1), m.plusMonths(1).atDay(1), inteiro(tratamento))) {
            csv.append(String.join(";", celula(r.inicio().format(DATA_HORA)), celula(r.setor()), celula(r.paciente()),
                    celula(r.cpf()), celula(r.cns()), celula(r.nascimento() == null ? "" : r.nascimento().toString()),
                    celula(r.sexo()), celula(r.tratamento()), celula(r.tipoAtendimento()), celula(r.profissional())))
                    .append("\r\n");
        }
        return ResponseEntity.ok().contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"atendimentos-" + m.format(MES) + ".csv\"")
                .body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** Uma célula do CSV: sem quebra de linha, entre aspas, e sem começar com caractere que o Excel leria como fórmula. */
    static String celula(String valor) {
        String v = valor == null ? "" : valor.replace("\r", " ").replace("\n", " ").replace("\"", "\"\"");
        if (!v.isEmpty() && "=+-@\t".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v;
        }
        return "\"" + v + "\"";
    }
}
