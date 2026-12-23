package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.dados.AgendaRepo;
import br.com.penna.web.atendimento.dados.AgendaRepo.Horario;
import br.com.penna.web.atendimento.dados.AgendaRepo.Profissional;
import br.com.penna.web.atendimento.dados.AgendaRepo.Visibilidade;
import br.com.penna.web.atendimento.dados.EncaminhamentosRepo;
import br.com.penna.web.atendimento.dados.EncaminhamentosRepo.Tratamento;
import br.com.penna.web.atendimento.dados.ListasRepo;
import br.com.penna.web.atendimento.dados.ListasRepo.Lista;
import br.com.penna.web.atendimento.dados.NaoEncontrado;
import br.com.penna.web.atendimento.dados.PacientesRepo;
import br.com.penna.web.atendimento.dados.TiposTratamentoRepo;
import br.com.penna.web.atendimento.servicos.AgendaServico;
import br.com.penna.web.atendimento.servicos.Documentos;
import br.com.penna.web.atendimento.servicos.Retorno;
import br.com.penna.web.servicos.Normalizacao;
import br.com.penna.web.web.ErroHttp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.ModelAndView;

/** O calendário, a lista do dia, agendar, "Atendido" e falta, e remarcar. */
@Controller
@RequestMapping("/atendimento/agenda")
public class AgendaControlador {

    private static final Map<String, String> SIMBOLO = Map.of("ATENDIDO", "✔ ", "FALTOU", "✖ ", "JUSTIFICADA", "✖ ",
            "DESMARCADO", "⊘ ", "CANCELADO", "⊘ ");

    private final ContextoWeb contexto;
    private final AgendaRepo agenda;
    private final AgendaServico servico;
    private final TiposTratamentoRepo tipos;
    private final EncaminhamentosRepo encaminhamentos;
    private final ListasRepo listas;

    public AgendaControlador(ContextoWeb contexto, AgendaRepo agenda, AgendaServico servico, TiposTratamentoRepo tipos,
            EncaminhamentosRepo encaminhamentos, ListasRepo listas, PacientesRepo pacientes) {
        this.contexto = contexto;
        this.agenda = agenda;
        this.servico = servico;
        this.tipos = tipos;
        this.encaminhamentos = encaminhamentos;
        this.listas = listas;
    }

    private static LocalDate dia(String valor) {
        try {
            return valor == null || valor.isBlank() ? LocalDate.now() : LocalDate.parse(valor.strip());
        } catch (DateTimeParseException e) {
            return LocalDate.now();
        }
    }

    private static LocalDateTime instante(String valor, LocalDateTime padrao) {
        if (valor == null || valor.isBlank()) {
            return padrao;
        }
        try {
            return OffsetDateTime.parse(valor).toLocalDateTime();
        } catch (DateTimeParseException e) {
            try {
                return LocalDateTime.parse(valor);
            } catch (DateTimeParseException e2) {
                return padrao;
            }
        }
    }

    private static Integer inteiro(String valor) {
        try {
            return valor == null || valor.isBlank() ? null : Integer.valueOf(valor);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Termina um pedido do HTMX: recarrega a página de origem (ou a agenda no dia do horário). */
    private static ModelAndView recarregar(HttpServletResponse resposta, String destino) {
        resposta.setStatus(HttpServletResponse.SC_NO_CONTENT);
        resposta.setHeader("HX-Redirect", destino);
        return null;
    }

    private static String agendaNoDia(String data) {
        return "/atendimento/agenda?data=" + dia(data);
    }

    // ------------------------------------------------------------------ página e dados

    @GetMapping
    public String pagina(@RequestParam(name = "data", required = false) String data,
            @RequestParam(name = "tratamento", required = false) Integer abrir, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        Visibilidade vis = servico.visibilidade(tela.acesso());
        List<Profissional> profissionais = agenda.profissionais(tela.escopo()).stream()
                .filter(p -> !vis.ocultos().contains(p.id())).toList();
        modelo.addAttribute("tipos", tipos.listar(tela.escopo(), true));
        modelo.addAttribute("profissionais", profissionais);
        modelo.addAttribute("hoje", LocalDate.now());
        modelo.addAttribute("diaInicial", dia(data));
        modelo.addAttribute("abrir", abrir);
        contexto.preencher(modelo, tela, "agenda");
        return "atendimento/agenda";
    }

    /** Os horários no formato do FullCalendar. */
    @GetMapping("/eventos")
    @ResponseBody
    public List<Map<String, Object>> eventos(@RequestParam(name = "start", required = false) String inicio,
            @RequestParam(name = "end", required = false) String fim,
            @RequestParam(name = "tratamento", required = false) String tipo,
            @RequestParam(name = "profissional", required = false) String profissional, HttpServletRequest pedido,
            HttpServletResponse resposta) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            throw new ErroHttp(401, "Entre de novo.");
        }
        LocalDateTime de = instante(inicio, LocalDate.now().minusDays(31).atStartOfDay());
        LocalDateTime ate = instante(fim, LocalDate.now().plusDays(31).atStartOfDay());
        List<Map<String, Object>> dados = new ArrayList<>();
        for (Horario h : agenda.entre(tela.escopo(), servico.visibilidade(tela.acesso()), de, ate, inteiro(tipo),
                inteiro(profissional))) {
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("id", h.id());
            e.put("title", SIMBOLO.getOrDefault(h.resultado(), "") + h.paciente());
            e.put("start", h.inicio().toString());
            e.put("end", h.fim().toString());
            e.put("backgroundColor", h.cor());
            e.put("borderColor", h.cor());
            e.put("classNames", List.of("fv-ev-" + h.resultado().toLowerCase()));
            e.put("editable", h.pendente());
            e.put("extendedProps", Map.of("tratamento", h.tratamento(), "resultado", AgendaServico.rotuloResultado(h.resultado())));
            dados.add(e);
        }
        return dados;
    }

    /** A lista de pacientes de um dia (um pedaço da tela, via HTMX). */
    @GetMapping("/dia")
    public String dia(@RequestParam(name = "data", required = false) String data,
            @RequestParam(name = "tratamento", required = false) String tipo, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        LocalDate d = dia(data);
        List<Horario> horarios = agenda.entre(tela.escopo(), servico.visibilidade(tela.acesso()), d.atStartOfDay(),
                d.plusDays(1).atStartOfDay(), inteiro(tipo), null);
        modelo.addAttribute("data", d);
        modelo.addAttribute("horarios", horarios);
        modelo.addAttribute("total", horarios.stream().filter(h -> !h.naoAcontece()).count());
        modelo.addAttribute("atendidos", horarios.stream().filter(h -> "ATENDIDO".equals(h.resultado())).count());
        modelo.addAttribute("anterior", d.minusDays(1));
        modelo.addAttribute("seguinte", d.plusDays(1));
        modelo.addAttribute("hoje", LocalDate.now());
        modelo.addAttribute("fmt", new Formatos());
        return "atendimento/agenda :: dia";
    }

    // ------------------------------------------------------------------ agendar

    @GetMapping("/buscar")
    public String buscar(@RequestParam(name = "q", defaultValue = "") String q, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        String termo = q.strip();
        modelo.addAttribute("q", termo);
        modelo.addAttribute("resultados", termo.length() < 3 ? List.of()
                : encaminhamentos.ativosDe(tela.escopo(), Normalizacao.normalizarNome(termo), Documentos.soDigitos(termo), 15));
        modelo.addAttribute("fmt", new Formatos());
        return "atendimento/agenda :: busca";
    }

    private void janelaNovo(Model modelo, ContextoWeb.Tela tela, Tratamento t, Map<String, String> v,
            Map<String, String> erros, String origem) {
        Visibilidade vis = servico.visibilidade(tela.acesso());
        modelo.addAttribute("t", t);
        modelo.addAttribute("v", v);
        modelo.addAttribute("erros", erros);
        modelo.addAttribute("origem", origem);
        modelo.addAttribute("profissionais", agenda.profissionais(tela.escopo()).stream()
                .filter(p -> !vis.ocultos().contains(p.id())).toList());
        modelo.addAttribute("tiposAtendimento", AgendaServico.TIPOS);
        modelo.addAttribute("rotulo", new Formatos());
    }

    @GetMapping("/novo")
    public String novo(@RequestParam(name = "tratamento", required = false) Integer tratamentoId,
            @RequestParam(name = "data", required = false) String data,
            @RequestParam(name = "hora", required = false) String hora,
            @RequestParam(name = "profissional", required = false) String profissional,
            @RequestParam(name = "origem", required = false) String origem, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        Tratamento t = tratamentoId == null ? null : encaminhamentos.tratamento(tela.escopo(), tratamentoId)
                .orElseThrow(() -> new NaoEncontrado("Tratamento"));
        Map<String, String> v = new HashMap<>();
        v.put("data", dia(data).toString());
        v.put("hora", hora == null ? "" : hora);
        v.put("profissional", profissional == null ? "" : profissional);
        v.put("tipo", t != null && "ATENDIDO".equals(t.situacao()) ? "SESSAO" : "AVALIACAO");
        janelaNovo(modelo, tela, t, v, Map.of(), origem);
        return "atendimento/agenda :: novo";
    }

    @PostMapping("/novo")
    public ModelAndView gravarNovo(@RequestParam(name = "tratamento") int tratamentoId,
            @RequestParam(name = "datas_extras", required = false) List<String> extras,
            @RequestParam(name = "origem", required = false) String origem, @RequestParam Map<String, String> form,
            HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.exigirOrigemPropria(pedido);
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return new ModelAndView(tela.desvio());
        }
        Retorno r = servico.agendar(tela.acesso(), tela.escopo(), tratamentoId, form, extras == null ? List.of() : extras);
        if (r.ok()) {
            return recarregar(resposta, destino(origem, form.get("data")));
        }
        Tratamento t = encaminhamentos.tratamento(tela.escopo(), tratamentoId)
                .orElseThrow(() -> new NaoEncontrado("Tratamento"));
        janelaNovo(modelo, tela, t, form, r.erros(), origem);
        return new ModelAndView("atendimento/agenda :: novo", modelo.asMap());
    }

    /** Só volta para dentro do Atendimento (nunca para um endereço de fora). */
    private static String destino(String origem, String data) {
        if (origem != null && origem.startsWith("/atendimento/") && !origem.startsWith("//")) {
            return origem;
        }
        return agendaNoDia(data);
    }

    // ------------------------------------------------------------------ detalhe, resultado, remarcar

    private void janelaDetalhe(Model modelo, ContextoWeb.Tela tela, Horario h, Map<String, String> erros, String aba,
            String origem) {
        modelo.addAttribute("h", h);
        modelo.addAttribute("erros", erros);
        modelo.addAttribute("aba", aba);
        modelo.addAttribute("origem", origem);
        modelo.addAttribute("motivos", listas.listar(tela.escopo(), Lista.MOTIVO_SAIDA, true));
        modelo.addAttribute("depoisPadrao", "AGENDADO".equals(h.situacaoDoTratamento()) ? "FILA" : "CONTINUA");
        modelo.addAttribute("fmt", new Formatos());
    }

    @GetMapping("/{id}")
    public String detalhe(@PathVariable int id, @RequestParam(name = "aba", required = false) String aba,
            @RequestParam(name = "origem", required = false) String origem, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        Horario h = agenda.obter(tela.escopo(), servico.visibilidade(tela.acesso()), id)
                .orElseThrow(() -> new NaoEncontrado("Horário"));
        janelaDetalhe(modelo, tela, h, Map.of(), "remarcar".equals(aba) ? "remarcar" : "resultado", origem);
        return "atendimento/agenda :: detalhe";
    }

    /** Nestas ações não há formulário para mostrar o erro: ele vai para o aviso no canto da tela. */
    private static void exigir(Retorno r) {
        if (!r.ok()) {
            throw new ErroHttp(400, r.erros().values().iterator().next());
        }
    }

    @PostMapping("/{id}/atendido")
    public ModelAndView atendido(@PathVariable int id, HttpServletRequest pedido, HttpServletResponse resposta) {
        ContextoWeb.exigirOrigemPropria(pedido);
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return new ModelAndView(tela.desvio());
        }
        exigir(servico.atendido(tela.acesso(), tela.escopo(), id));
        resposta.setStatus(HttpServletResponse.SC_NO_CONTENT);
        resposta.setHeader("HX-Refresh", "true");
        return null;
    }

    @PostMapping("/{id}/resultado")
    public ModelAndView resultado(@PathVariable int id, @RequestParam("resultado") String resultado,
            @RequestParam(name = "origem", required = false) String origem, @RequestParam Map<String, String> form,
            HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.exigirOrigemPropria(pedido);
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return new ModelAndView(tela.desvio());
        }
        Retorno r = servico.registrarResultado(tela.acesso(), tela.escopo(), id, resultado, form);
        if (r.ok()) {
            return recarregar(resposta, destino(origem, null));
        }
        Horario h = agenda.obter(tela.escopo(), servico.visibilidade(tela.acesso()), id)
                .orElseThrow(() -> new NaoEncontrado("Horário"));
        janelaDetalhe(modelo, tela, h, r.erros(), "resultado", origem);
        return new ModelAndView("atendimento/agenda :: detalhe", modelo.asMap());
    }

    @PostMapping("/{id}/remarcar")
    @ResponseBody
    public Object remarcar(@PathVariable int id, @RequestParam Map<String, String> form,
            @RequestParam(name = "origem", required = false) String origem, HttpServletRequest pedido,
            HttpServletResponse resposta) {
        ContextoWeb.exigirOrigemPropria(pedido);
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            throw new ErroHttp(401, "Entre de novo.");
        }
        if (form.get("inicio") != null) {
            // arrastar no calendário: só o que ainda está agendado
            Horario h = agenda.obter(tela.escopo(), servico.visibilidade(tela.acesso()), id)
                    .orElseThrow(() -> new NaoEncontrado("Horário"));
            if (!h.pendente()) {
                throw new ErroHttp(400, "Só é possível remarcar o que ainda está agendado.");
            }
            LocalDateTime novo = instante(form.get("inicio"), null);
            if (novo == null) {
                throw new ErroHttp(400, "Data inválida.");
            }
            exigir(servico.remarcar(tela.acesso(), tela.escopo(), id, novo));
            return Map.of("ok", true);
        }
        Retorno r = servico.remarcar(tela.acesso(), tela.escopo(), id, form);
        exigir(r);
        resposta.setStatus(HttpServletResponse.SC_NO_CONTENT);
        resposta.setHeader("HX-Redirect", destino(origem, form.get("data")));
        return null;
    }
}
