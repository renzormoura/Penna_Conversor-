package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.dados.TiposTratamentoRepo;
import br.com.penna.web.atendimento.servicos.DashboardServico;
import br.com.penna.web.atendimento.servicos.RelatoriosServico;
import br.com.penna.web.web.ErroHttp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Relatórios em PDF. Comprovante, ficha e agenda são de todos; os demais, da coordenação (mostram o setor inteiro).
 * Cada setor imprime só os seus dados.
 */
@Controller
@RequestMapping("/atendimento/relatorios")
public class RelatoriosControlador {

    private final ContextoWeb contexto;
    private final RelatoriosServico servico;
    private final TiposTratamentoRepo tipos;

    public RelatoriosControlador(ContextoWeb contexto, RelatoriosServico servico, TiposTratamentoRepo tipos) {
        this.contexto = contexto;
        this.servico = servico;
        this.tipos = tipos;
    }

    private static LocalDate data(String texto, LocalDate padrao) {
        try {
            return texto == null || texto.isBlank() ? padrao : LocalDate.parse(texto.strip());
        } catch (DateTimeParseException e) {
            return padrao;
        }
    }

    private static Integer inteiro(String texto) {
        try {
            return texto == null || texto.isBlank() ? null : Integer.valueOf(texto.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static ResponseEntity<byte[]> pdf(byte[] bytes, String nome) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + nome + ".pdf\"")
                .header(HttpHeaders.CACHE_CONTROL, "no-store").body(bytes);
    }

    private ContextoWeb.Tela entrar(HttpServletRequest pedido, HttpServletResponse resposta, boolean soCoordenacao) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            throw new ErroHttp(401, "Entre de novo.");
        }
        if (soCoordenacao && !tela.acesso().coordena() && !tela.acesso().veTudo()) {
            throw new ErroHttp(403, "Só a coordenação imprime este relatório.");
        }
        return tela;
    }

    private static String marca(ContextoWeb.Tela tela) {
        return tela.setor().map(s -> "Penna " + s.nome()).orElse("Penna");
    }

    private static String autor(ContextoWeb.Tela tela) {
        return tela.acesso().administrador() ? "Penna" : tela.acesso().nome();   // a conta escondida não assina
    }

    @GetMapping
    public String tela(HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        LocalDate hoje = LocalDate.now();
        modelo.addAttribute("tipos", tipos.listar(tela.escopo(), true));
        modelo.addAttribute("hoje", hoje);
        modelo.addAttribute("inicioMes", hoje.withDayOfMonth(1));
        modelo.addAttribute("umAno", hoje.minusDays(365));
        modelo.addAttribute("mesAtual", YearMonth.from(hoje).toString());
        modelo.addAttribute("inicioDashboard", DashboardServico.INICIO_PADRAO);
        contexto.preencher(modelo, tela, "relatorios");
        return "atendimento/relatorios";
    }

    @GetMapping("/comprovante/{encaminhamento}")
    public ResponseEntity<byte[]> comprovante(@PathVariable int encaminhamento, HttpServletRequest pedido,
            HttpServletResponse resposta) {
        ContextoWeb.Tela t = entrar(pedido, resposta, false);
        return pdf(servico.comprovante(t.escopo(), encaminhamento, marca(t), autor(t)), "comprovante_" + encaminhamento);
    }

    @GetMapping("/ficha/{paciente}")
    public ResponseEntity<byte[]> ficha(@PathVariable int paciente, HttpServletRequest pedido, HttpServletResponse resposta) {
        ContextoWeb.Tela t = entrar(pedido, resposta, false);
        return pdf(servico.ficha(t.escopo(), paciente, marca(t), autor(t)), "ficha_" + paciente);
    }

    @GetMapping("/agenda")
    public ResponseEntity<byte[]> agenda(@RequestParam(name = "data", required = false) String dia,
            @RequestParam(name = "semana", required = false) String semana,
            @RequestParam(name = "tratamento", required = false) String tratamento, HttpServletRequest pedido,
            HttpServletResponse resposta) {
        ContextoWeb.Tela t = entrar(pedido, resposta, false);
        LocalDate d = data(dia, LocalDate.now());
        return pdf(servico.agenda(t.escopo(), servico.visibilidade(t.acesso()), d, "1".equals(semana), inteiro(tratamento),
                marca(t), autor(t)), "agenda_" + d);
    }

    @GetMapping("/fila")
    public ResponseEntity<byte[]> fila(@RequestParam(name = "tratamento", required = false) String tratamento,
            HttpServletRequest pedido, HttpServletResponse resposta) {
        ContextoWeb.Tela t = entrar(pedido, resposta, true);
        return pdf(servico.fila(t.escopo(), inteiro(tratamento), marca(t), autor(t)), "fila_de_espera");
    }

    @GetMapping("/pacientes")
    public ResponseEntity<byte[]> pacientes(@RequestParam(name = "q", required = false) String q, HttpServletRequest pedido,
            HttpServletResponse resposta) {
        ContextoWeb.Tela t = entrar(pedido, resposta, true);
        return pdf(servico.listaPacientes(t.escopo(), q, marca(t), autor(t)), "lista_de_pacientes");
    }

    @GetMapping("/faltas")
    public ResponseEntity<byte[]> faltas(@RequestParam(name = "de", required = false) String de,
            @RequestParam(name = "ate", required = false) String ate, HttpServletRequest pedido, HttpServletResponse resposta) {
        ContextoWeb.Tela t = entrar(pedido, resposta, true);
        LocalDate fim = data(ate, LocalDate.now());
        LocalDate ini = data(de, fim.withDayOfMonth(1));
        return pdf(servico.faltas(t.escopo(), ini.isAfter(fim) ? fim : ini, ini.isAfter(fim) ? ini : fim, marca(t), autor(t)),
                "faltas_" + ini + "_" + fim);
    }

    @GetMapping("/altas")
    public ResponseEntity<byte[]> altas(@RequestParam(name = "de", required = false) String de,
            @RequestParam(name = "ate", required = false) String ate, HttpServletRequest pedido, HttpServletResponse resposta) {
        ContextoWeb.Tela t = entrar(pedido, resposta, true);
        LocalDate fim = data(ate, LocalDate.now());
        LocalDate ini = data(de, fim.withDayOfMonth(1));
        return pdf(servico.altas(t.escopo(), ini.isAfter(fim) ? fim : ini, ini.isAfter(fim) ? ini : fim, marca(t), autor(t)),
                "altas_" + ini + "_" + fim);
    }

    @GetMapping("/producao")
    public ResponseEntity<byte[]> producao(@RequestParam(name = "mes", required = false) String mes, HttpServletRequest pedido,
            HttpServletResponse resposta) {
        ContextoWeb.Tela t = entrar(pedido, resposta, true);
        YearMonth m;
        try {
            m = mes == null || mes.isBlank() ? YearMonth.now() : YearMonth.parse(mes.strip());
        } catch (DateTimeParseException e) {
            m = YearMonth.now();
        }
        return pdf(servico.producao(t.escopo(), m, marca(t), autor(t)), "producao_" + m);
    }

    @GetMapping("/gerencial")
    public ResponseEntity<byte[]> gerencial(@RequestParam(name = "de", required = false) String de,
            @RequestParam(name = "ate", required = false) String ate,
            @RequestParam(name = "tratamento", required = false) String tratamento, HttpServletRequest pedido,
            HttpServletResponse resposta) {
        ContextoWeb.Tela t = entrar(pedido, resposta, true);
        LocalDate fim = data(ate, LocalDate.now());
        LocalDate ini = data(de, fim.minusDays(365));
        return pdf(servico.gerencial(t.escopo(), ini.isAfter(fim) ? fim : ini, ini.isAfter(fim) ? ini : fim,
                inteiro(tratamento), marca(t), autor(t)), "gerencial_" + ini + "_" + fim);
    }
}
