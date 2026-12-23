package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.dados.BairrosRepo;
import br.com.penna.web.atendimento.dados.EncaminhamentosRepo;
import br.com.penna.web.atendimento.dados.EncaminhamentosRepo.NaFila;
import br.com.penna.web.atendimento.dados.EncaminhamentosRepo.ResumoDoTipo;
import br.com.penna.web.atendimento.dados.EncaminhamentosRepo.Tratamento;
import br.com.penna.web.atendimento.dados.ListasRepo;
import br.com.penna.web.atendimento.dados.ListasRepo.Lista;
import br.com.penna.web.atendimento.dados.NaoEncontrado;
import br.com.penna.web.atendimento.dados.PacientesRepo;
import br.com.penna.web.atendimento.dados.PacientesRepo.Paciente;
import br.com.penna.web.atendimento.dados.TiposTratamentoRepo;
import br.com.penna.web.atendimento.dados.TiposTratamentoRepo.Tipo;
import br.com.penna.web.atendimento.servicos.FilaServico;
import br.com.penna.web.atendimento.servicos.Retorno;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** A fila de espera de cada tratamento, o novo encaminhamento e as ações sobre quem está na fila. */
@Controller
@RequestMapping("/atendimento")
public class FilaControlador {

    private final ContextoWeb contexto;
    private final TiposTratamentoRepo tipos;
    private final EncaminhamentosRepo encaminhamentos;
    private final PacientesRepo pacientes;
    private final ListasRepo listas;
    private final BairrosRepo bairros;
    private final FilaServico servico;
    private final br.com.penna.web.atendimento.dados.BpaRepo bpa;

    public FilaControlador(ContextoWeb contexto, TiposTratamentoRepo tipos, EncaminhamentosRepo encaminhamentos,
            PacientesRepo pacientes, ListasRepo listas, BairrosRepo bairros, FilaServico servico,
            br.com.penna.web.atendimento.dados.BpaRepo bpa) {
        this.contexto = contexto;
        this.tipos = tipos;
        this.encaminhamentos = encaminhamentos;
        this.pacientes = pacientes;
        this.listas = listas;
        this.bairros = bairros;
        this.servico = servico;
        this.bpa = bpa;
    }

    // ------------------------------------------------------------------ a fila

    @GetMapping("/fila")
    public String fila(@RequestParam(name = "tipo", required = false) Integer tipo, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        List<Tipo> todos = tipos.listar(tela.escopo(), true);
        Tipo escolhido = todos.stream().filter(t -> tipo != null && t.id() == tipo).findFirst()
                .orElse(todos.isEmpty() ? null : todos.get(0));
        Map<Integer, ResumoDoTipo> resumo = new HashMap<>();
        encaminhamentos.resumoPorTipo(tela.escopo(), LocalDate.now()).forEach(r -> resumo.put(r.tipoId(), r));
        List<NaFila> fila = escolhido == null ? List.of() : encaminhamentos.fila(tela.escopo(), escolhido.id());
        modelo.addAttribute("tipos", todos);
        modelo.addAttribute("escolhido", escolhido);
        modelo.addAttribute("resumo", resumo);
        modelo.addAttribute("fila", fila);
        contexto.preencher(modelo, tela, "fila");
        return "atendimento/fila";
    }

    /** A janela de ações de um tratamento (um pedaço da tela, via HTMX). */
    @GetMapping("/tratamentos/{id}/acoes")
    public String acoes(@PathVariable int id, HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        Tratamento t = encaminhamentos.tratamento(tela.escopo(), id).orElseThrow(() -> new NaoEncontrado("Tratamento"));
        Paciente p = pacientes.obter(tela.escopo(), t.pacienteId()).orElseThrow(() -> new NaoEncontrado("Paciente"));
        modelo.addAttribute("t", t);
        modelo.addAttribute("paciente", p);
        modelo.addAttribute("motivos", listas.listar(tela.escopo(), Lista.MOTIVO_SAIDA, true));
        modelo.addAttribute("situacoes", FilaServico.SITUACOES);
        modelo.addAttribute("prioridades", FilaServico.PRIORIDADES);
        modelo.addAttribute("fmt", new Formatos());
        modelo.addAttribute("hoje", LocalDate.now().toString());
        return "atendimento/fila :: acoes";
    }

    private String voltar(Retorno r, ContextoWeb.Tela tela, int tratamentoId) {
        if (r.ok()) {
            return "redirect:/atendimento/pacientes/" + r.id() + "?aviso=situacao";
        }
        return "redirect:/atendimento/fila";
    }

    @PostMapping("/tratamentos/{id}/situacao")
    public String situacao(@PathVariable int id, @RequestParam("situacao") String situacao,
            @RequestParam Map<String, String> form, HttpServletRequest pedido, HttpServletResponse resposta) {
        ContextoWeb.exigirOrigemPropria(pedido);
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        return voltar(servico.mudarSituacao(tela.acesso(), tela.escopo(), id, situacao, form), tela, id);
    }

    @PostMapping("/tratamentos/{id}/contato")
    public String contato(@PathVariable int id, @RequestParam Map<String, String> form, HttpServletRequest pedido,
            HttpServletResponse resposta) {
        ContextoWeb.exigirOrigemPropria(pedido);
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        return voltar(servico.registrarContato(tela.acesso(), tela.escopo(), id, form), tela, id);
    }

    @PostMapping("/tratamentos/{id}/prioridade")
    public String prioridade(@PathVariable int id, @RequestParam("prioridade") String prioridade,
            HttpServletRequest pedido, HttpServletResponse resposta) {
        ContextoWeb.exigirOrigemPropria(pedido);
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        return voltar(servico.mudarPrioridade(tela.acesso(), tela.escopo(), id, prioridade), tela, id);
    }

    // ------------------------------------------------------------------ novo encaminhamento

    @GetMapping("/encaminhamentos/novo")
    public String novo(@RequestParam(name = "paciente", required = false) Integer pacienteId,
            @RequestParam(name = "novo", required = false) String novoPaciente,
            @RequestParam(name = "q", required = false) String q, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        Paciente paciente = pacientes.obter(tela.escopo(), pacienteId == null ? -1 : pacienteId)
                .filter(p -> !p.arquivado()).orElse(null);
        if (pacienteId != null && paciente == null) {
            throw new NaoEncontrado("Paciente");
        }
        if (paciente == null && novoPaciente == null) {
            contexto.preencher(modelo, tela, "encaminhamento");
            return "atendimento/encaminhamento-busca";
        }
        Map<String, String> v = new HashMap<>();
        v.put("data_entrega", LocalDate.now().toString());
        v.put("prioridade", "NORMAL");
        if (paciente == null && q != null && !q.isBlank()) {
            String digitos = br.com.penna.web.atendimento.servicos.Documentos.soDigitos(q);
            if (digitos.length() == 11) {
                v.put("p_cpf", digitos);
            } else if (digitos.length() == 15) {
                v.put("p_cns", digitos);
            } else if (digitos.isEmpty()) {
                v.put("p_nome", q.strip());
            }
        }
        if (paciente == null) {
            modelo.addAttribute("completado", PacientesControlador.completar(v,
                    bpa.doBanco(tela.escopo(), v.get("p_cpf"), v.get("p_cns")), "p_"));
            PacientesControlador.completar(v, PacientesControlador.iniciais(bpa, tela.escopo()), "p_");
        }
        formulario(modelo, tela, paciente, v, Map.of(), List.of());
        return "atendimento/encaminhamento-form";
    }

    @PostMapping("/encaminhamentos/novo")
    public String gravar(@RequestParam(name = "paciente", required = false) Integer pacienteId,
            @RequestParam(name = "tratamentos", required = false) List<Integer> pedidos,
            @RequestParam Map<String, String> form, HttpServletRequest pedido, HttpServletResponse resposta,
            Model modelo) {
        ContextoWeb.exigirOrigemPropria(pedido);
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        List<Integer> escolhidos = pedidos == null ? List.of() : pedidos;
        Retorno r = servico.novoEncaminhamento(tela.acesso(), tela.escopo(), pacienteId, form, escolhidos);
        if (r.ok()) {
            return "redirect:/atendimento/pacientes/" + r.id() + "?aviso=encaminhado";
        }
        Paciente paciente = pacienteId == null ? null : pacientes.obter(tela.escopo(), pacienteId).orElse(null);
        formulario(modelo, tela, paciente, form, r.erros(), escolhidos);
        return "atendimento/encaminhamento-form";
    }

    private void formulario(Model modelo, ContextoWeb.Tela tela, Paciente paciente, Map<String, String> valores,
            Map<String, String> erros, List<Integer> escolhidos) {
        Map<Integer, ResumoDoTipo> resumo = new HashMap<>();
        encaminhamentos.resumoPorTipo(tela.escopo(), LocalDate.now()).forEach(r -> resumo.put(r.tipoId(), r));
        modelo.addAttribute("paciente", paciente);
        modelo.addAttribute("v", valores);
        modelo.addAttribute("erros", erros);
        modelo.addAttribute("escolhidos", escolhidos);
        modelo.addAttribute("tipos", tipos.listar(tela.escopo(), true));
        modelo.addAttribute("resumo", resumo);
        modelo.addAttribute("unidades", listas.listar(tela.escopo(), Lista.UNIDADE_ORIGEM, true));
        modelo.addAttribute("diagnosticos", listas.listar(tela.escopo(), Lista.DIAGNOSTICO, true));
        modelo.addAttribute("bairros", bairros.listar());
        modelo.addAttribute("prioridades", FilaServico.PRIORIDADES);
        modelo.addAttribute("regioes", Formatos.REGIOES);
        contexto.preencher(modelo, tela, "encaminhamento");
    }
}
