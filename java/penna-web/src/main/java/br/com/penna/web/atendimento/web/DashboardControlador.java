package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.servicos.DashboardServico;
import br.com.penna.web.atendimento.dados.TiposTratamentoRepo;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import tools.jackson.databind.ObjectMapper;

/** O Dashboard: indicadores e gráficos do setor (ou de todos, para o administrador). */
@Controller
@RequestMapping("/atendimento/dashboard")
public class DashboardControlador {

    /** Um atalho de período. */
    public record Atalho(String rotulo, LocalDate de, LocalDate ate, boolean ativo) {
    }

    private final ContextoWeb contexto;
    private final DashboardServico servico;
    private final TiposTratamentoRepo tipos;
    private final ObjectMapper json;

    public DashboardControlador(ContextoWeb contexto, DashboardServico servico, TiposTratamentoRepo tipos, ObjectMapper json) {
        this.contexto = contexto;
        this.servico = servico;
        this.tipos = tipos;
        this.json = json;
    }

    private static LocalDate data(String texto) {
        try {
            return texto == null || texto.isBlank() ? null : LocalDate.parse(texto.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Integer inteiro(String texto) {
        try {
            return texto == null || texto.isBlank() ? null : Integer.valueOf(texto.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @GetMapping
    public String tela(@RequestParam(name = "de", required = false) String deTexto,
            @RequestParam(name = "ate", required = false) String ateTexto,
            @RequestParam(name = "tratamento", required = false) String tratamento, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        LocalDate hoje = LocalDate.now();
        servico.registrarRetratoHoje(hoje);
        LocalDate padraoDe = DashboardServico.INICIO_PADRAO;
        LocalDate padraoAte = hoje.isAfter(padraoDe) ? hoje : padraoDe;
        LocalDate de = data(deTexto) == null ? padraoDe : data(deTexto);
        LocalDate ate = data(ateTexto) == null ? padraoAte : data(ateTexto);
        if (de.isAfter(ate)) {
            LocalDate troca = de;
            de = ate;
            ate = troca;
        }
        var lista = tipos.listar(tela.escopo(), true);
        Integer pedido1 = inteiro(tratamento);
        Integer tipoId = pedido1 != null && lista.stream().anyMatch(t -> t.id() == pedido1) ? pedido1 : null;
        LocalDate dd = de;
        LocalDate aa = ate;
        Map<String, Object> dados = servico.calcular(tela.escopo(), dd, aa, tipoId, hoje);
        LocalDate de12 = hoje.getMonthValue() > 11 ? hoje.withMonth(hoje.getMonthValue() - 11).withDayOfMonth(1)
                : hoje.minusYears(1).withMonth(hoje.getMonthValue() + 1).withDayOfMonth(1);
        List<Atalho> atalhos = List.of(new Atalho("Este mês", hoje.withDayOfMonth(1), hoje, false),
                new Atalho("Desde " + padraoDe.getYear(), padraoDe, padraoAte, false),
                new Atalho("Últimos 12 meses", de12, hoje, false),
                new Atalho("Este ano", hoje.withDayOfYear(1), hoje, false),
                new Atalho("Ano passado", hoje.minusYears(1).withDayOfYear(1), hoje.minusYears(1).withMonth(12).withDayOfMonth(31), false),
                new Atalho("Histórico (desde 2021)", LocalDate.of(2021, 1, 1), hoje, false)).stream()
                .map(a -> new Atalho(a.rotulo(), a.de(), a.ate(), a.de().equals(dd) && a.ate().equals(aa))).toList();
        modelo.addAttribute("de", de);
        modelo.addAttribute("ate", ate);
        modelo.addAttribute("tipos", lista);
        modelo.addAttribute("tratamentoEscolhido", tipoId);
        modelo.addAttribute("atalhos", atalhos);
        modelo.addAttribute("cartoes", dados.get("cartoes"));
        // JSON dentro de <script>: "<" vira < para nada fechar a tag antes da hora
        modelo.addAttribute("graficosJson", json.writeValueAsString(dados.get("graficos")).replace("<", "\\u003c"));
        contexto.preencher(modelo, tela, "dashboard");
        return "atendimento/dashboard";
    }
}
