package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.dados.RecebidosRepo;
import br.com.penna.web.atendimento.dados.RecebidosRepo.Recebido;
import br.com.penna.web.atendimento.dados.PerfisRepo.Perfil;
import br.com.penna.web.atendimento.dados.TiposTratamentoRepo;
import br.com.penna.web.atendimento.servicos.ApacServico;
import br.com.penna.web.web.ErroHttp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * A aba "Faturamento": os atendimentos marcados como "Atendido" (de 2027 em diante), só leitura. O envio ao faturamento
 * vale para o APAC (CEOF); o de BPA (CI e Fisioterapia) entra depois.
 */
@Controller
@RequestMapping("/atendimento/recebidos")
public class RecebidosControlador {

    private static final DateTimeFormatter MES = DateTimeFormatter.ofPattern("yyyy-MM");
    private static final DateTimeFormatter DATA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final ContextoWeb contexto;
    private final RecebidosRepo recebidos;
    private final TiposTratamentoRepo tipos;
    private final ApacServico apac;

    public RecebidosControlador(ContextoWeb contexto, RecebidosRepo recebidos, TiposTratamentoRepo tipos, ApacServico apac) {
        this.contexto = contexto;
        this.recebidos = recebidos;
        this.tipos = tipos;
        this.apac = apac;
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
        YearMonth m = mes(mesTexto);
        List<Recebido> lista = recebidos.listar(tela.escopo(), m.atDay(1), m.plusMonths(1).atDay(1), inteiro(tratamento),
                soDe(tela));
        if (tela.acesso().perfil() == Perfil.FATURAMENTO) {
            // do CEOF, o faturamento só recebe o que foi enviado; BPA (CI, Fisioterapia) ainda não tem envio
            lista = lista.stream().filter(r -> !r.ceof() || r.enviadoEm() != null).toList();
        }
        boolean ceof = tela.setor().map(s -> "ceof".equals(s.slug())).orElse(false);
        modelo.addAttribute("ceof", ceof);
        modelo.addAttribute("podeEnviar", ceof && !tela.acesso().somenteLeitura());
        Map<String, Long> porTratamento = new LinkedHashMap<>();
        lista.forEach(r -> porTratamento.merge(r.tratamento(), 1L, Long::sum));
        modelo.addAttribute("mes", m.format(MES));
        modelo.addAttribute("antesDoCorte", m.atEndOfMonth().isBefore(RecebidosRepo.DATA_DE_CORTE));
        modelo.addAttribute("corte", RecebidosRepo.DATA_DE_CORTE);
        modelo.addAttribute("lista", lista);
        modelo.addAttribute("incompletos", lista.stream().filter(Recebido::dadosIncompletos).count());
        modelo.addAttribute("semProfissional", lista.stream().filter(Recebido::profissionalIncompleto).count());
        modelo.addAttribute("porTratamento", porTratamento);
        modelo.addAttribute("tipos", tipos.listar(tela.escopo(), true));
        modelo.addAttribute("tratamentoEscolhido", inteiro(tratamento));
        modelo.addAttribute("mostrarSetor", tela.escopo().veTudo());
        contexto.preencher(modelo, tela, "recebidos");
        return "atendimento/recebidos";
    }

    /** O funcionário vê só o que ele atendeu; a coordenação, o setor; quem vê tudo, o setor escolhido ou todos. */
    private static Integer soDe(ContextoWeb.Tela tela) {
        return tela.acesso().coordena() || tela.acesso().veTudo() ? null : tela.acesso().usuarioId();
    }

    /** "Enviar Faturamento": o que é APAC, atendido no mês e ainda não enviado. */
    @PostMapping("/enviar")
    public String enviar(@RequestParam(name = "mes", required = false) String mesTexto, HttpServletRequest pedido,
            HttpServletResponse resposta) {
        ContextoWeb.exigirOrigemPropria(pedido);
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        YearMonth m = mes(mesTexto);
        LocalDate de = m.atDay(1).isBefore(RecebidosRepo.DATA_DE_CORTE) ? RecebidosRepo.DATA_DE_CORTE : m.atDay(1);
        ApacServico.Envio envio = apac.enviar(tela.acesso(), tela.escopo(), de, m.plusMonths(1).atDay(1));
        return "redirect:/atendimento/recebidos?mes=" + m.format(MES) + "&enviados=" + envio.enviados() + "&semNumero="
                + envio.semNumero();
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
        YearMonth m = mes(mesTexto);
        StringBuilder csv = new StringBuilder("\uFEFFData e hora;Setor;Paciente;CPF;Cartão SUS;Nascimento;Sexo;Tratamento;"
                + "Tipo;Profissional;CNS do profissional;CBO\r\n");
        for (Recebido r : recebidos.listar(tela.escopo(), m.atDay(1), m.plusMonths(1).atDay(1), inteiro(tratamento),
                soDe(tela))) {
            csv.append(String.join(";", celula(r.inicio().format(DATA_HORA)), celula(r.setor()), celula(r.paciente()),
                    celula(r.cpf()), celula(r.cns()), celula(r.nascimento() == null ? "" : r.nascimento().toString()),
                    celula(r.sexo()), celula(r.tratamento()), celula(r.tipoAtendimento()), celula(r.profissional()),
                    celula(r.profissionalCns()), celula(r.profissionalCbo())))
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
