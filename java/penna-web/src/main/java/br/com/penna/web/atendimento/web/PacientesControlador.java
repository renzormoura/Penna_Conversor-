package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.dados.BairrosRepo;
import br.com.penna.web.atendimento.dados.BpaRepo;
import br.com.penna.web.atendimento.dados.EncaminhamentosRepo;
import br.com.penna.web.atendimento.dados.EventosRepo;
import br.com.penna.web.atendimento.dados.NaoEncontrado;
import br.com.penna.web.atendimento.dados.PacientesRepo;
import br.com.penna.web.atendimento.dados.PacientesRepo.Paciente;
import br.com.penna.web.atendimento.servicos.Documentos;
import br.com.penna.web.atendimento.servicos.PacientesServico;
import br.com.penna.web.atendimento.servicos.Retorno;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Lista, ficha, cadastro, edição e arquivamento de pacientes. Tudo dentro do escopo de setor da pessoa. */
@Controller
@RequestMapping("/atendimento/pacientes")
public class PacientesControlador {

    private static final int LIMITE_DA_LISTA = 100;
    private static final Map<String, String> AVISOS = Map.of("cadastrado", "Paciente cadastrado.",
            "atualizado", "Dados do paciente atualizados.", "encaminhado", "Encaminhamento registrado! O paciente já está na fila.",
            "situacao", "Situação atualizada.", "anexado", "Foto/PDF do encaminhamento guardado.");
    private static final Map<String, String> ERROS = Map.of("anexo-vazio", "Escolha o arquivo.",
            "anexo-grande", "O arquivo passa de 10 MB.", "anexo-tipo", "Envie uma foto (JPG ou PNG) ou um PDF.",
            "anexo-disco", "Não consegui guardar o arquivo no servidor.");

    private final ContextoWeb contexto;
    private final PacientesRepo pacientes;
    private final BairrosRepo bairros;
    private final EncaminhamentosRepo encaminhamentos;
    private final EventosRepo eventos;
    private final PacientesServico servico;
    private final BpaRepo bpa;

    public PacientesControlador(ContextoWeb contexto, PacientesRepo pacientes, BairrosRepo bairros,
            EncaminhamentosRepo encaminhamentos, EventosRepo eventos, PacientesServico servico, BpaRepo bpa) {
        this.contexto = contexto;
        this.pacientes = pacientes;
        this.bairros = bairros;
        this.encaminhamentos = encaminhamentos;
        this.eventos = eventos;
        this.servico = servico;
        this.bpa = bpa;
    }

    @GetMapping
    public String lista(@RequestParam(name = "q", defaultValue = "") String q, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        String termo = q.strip();
        modelo.addAttribute("q", termo);
        modelo.addAttribute("lista", termo.isEmpty() ? pacientes.listar(tela.escopo(), LIMITE_DA_LISTA)
                : pacientes.buscar(tela.escopo(), termo, LIMITE_DA_LISTA));
        modelo.addAttribute("total", pacientes.contar(tela.escopo()));
        modelo.addAttribute("limite", LIMITE_DA_LISTA);
        contexto.preencher(modelo, tela, "pacientes");
        boolean parcial = "true".equals(pedido.getHeader("HX-Request")) && pedido.getHeader("HX-Boosted") == null;
        return parcial ? "atendimento/pacientes :: tabela" : "atendimento/pacientes";
    }

    /** O resultado da busca do "Novo encaminhamento" (um pedaço da tela, via HTMX). */
    @GetMapping("/buscar")
    public String buscar(@RequestParam(name = "q", defaultValue = "") String q, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        String termo = q.strip();
        modelo.addAttribute("q", termo);
        modelo.addAttribute("resultados", termo.length() < 3 ? java.util.List.<Paciente>of()
                : pacientes.buscar(tela.escopo(), termo, 10));
        modelo.addAttribute("fmt", new Formatos());
        return "atendimento/pacientes :: resultados";
    }

    /** O cadastro do Penna de um CPF ou CNS inteiro, para completar o formulário enquanto se digita. */
    @PostMapping("/do-banco")
    @org.springframework.web.bind.annotation.ResponseBody
    public Map<String, String> doBanco(@RequestParam(name = "cpf", defaultValue = "") String cpf,
            @RequestParam(name = "cns", defaultValue = "") String cns, HttpServletRequest pedido, HttpServletResponse resposta) {
        ContextoWeb.exigirOrigemPropria(pedido);
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        resposta.setHeader("Cache-Control", "no-store");
        return tela.seguir() ? bpa.doBanco(tela.escopo(), Documentos.soDigitos(cpf), Documentos.soDigitos(cns)) : Map.of();
    }

    /** O que já vem escrito no cadastro novo: brasileiro, rua, e o município informado nos códigos do BPA. */
    static Map<String, String> iniciais(BpaRepo bpa, br.com.penna.web.atendimento.dados.Escopo escopo) {
        Map<String, String> v = new HashMap<>(Map.of("nacionalidade", "010", "cod_logradouro", "081"));
        v.put("municipio_ibge", bpa.orgao(escopo).municipioIbge());
        return v;
    }

    /** Preenche em {@code v} (com o prefixo) só o que está vazio; devolve se preencheu algo. */
    static boolean completar(Map<String, String> v, Map<String, String> de, String prefixo) {
        boolean mudou = false;
        for (Map.Entry<String, String> x : de.entrySet()) {
            String atual = v.get(prefixo + x.getKey());
            if ((atual == null || atual.isBlank()) && !x.getValue().isBlank()) {
                v.put(prefixo + x.getKey(), x.getValue());
                mudou = true;
            }
        }
        return mudou;
    }

    private void listasDoFormulario(Model modelo) {
        modelo.addAttribute("bairros", bairros.listar());
    }

    @GetMapping("/novo")
    public String novo(HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        formulario(modelo, tela, null, iniciais(bpa, tela.escopo()), Map.of());
        return "atendimento/paciente-form";
    }

    @PostMapping("/novo")
    public String gravarNovo(@RequestParam Map<String, String> form, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.exigirOrigemPropria(pedido);
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        Retorno r = servico.cadastrar(tela.acesso(), tela.escopo(), form);
        if (r.ok()) {
            return "redirect:/atendimento/pacientes/" + r.id() + "?aviso=cadastrado";
        }
        formulario(modelo, tela, null, form, r.erros());
        return "atendimento/paciente-form";
    }

    @GetMapping("/{id}")
    public String ficha(@PathVariable int id, @RequestParam(name = "aviso", required = false) String aviso,
            @RequestParam(name = "erro", required = false) String erro, HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        Paciente p = pacientes.obter(tela.escopo(), id).orElseThrow(() -> new NaoEncontrado("Paciente"));
        modelo.addAttribute("paciente", p);
        modelo.addAttribute("encaminhamentos", encaminhamentos.doPaciente(tela.escopo(), id));
        modelo.addAttribute("eventos", eventos.doPaciente(tela.escopo(), id));
        modelo.addAttribute("aviso", aviso == null ? null : AVISOS.get(aviso));
        modelo.addAttribute("erro", erro == null ? null : ERROS.get(erro));
        contexto.preencher(modelo, tela, "pacientes");
        return "atendimento/paciente";
    }

    @GetMapping("/{id}/editar")
    public String editar(@PathVariable int id, HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        Paciente p = pacientes.obter(tela.escopo(), id).filter(x -> !x.arquivado())
                .orElseThrow(() -> new NaoEncontrado("Paciente"));
        Map<String, String> v = valores(p);
        v.putAll(bpa.dadosDoPaciente(tela.escopo(), id));
        modelo.addAttribute("completado", completar(v, bpa.doBanco(tela.escopo(), p.cpf(), p.cns()), ""));
        completar(v, iniciais(bpa, tela.escopo()), "");
        formulario(modelo, tela, p, v, Map.of());
        return "atendimento/paciente-form";
    }

    @PostMapping("/{id}/editar")
    public String gravarEdicao(@PathVariable int id, @RequestParam Map<String, String> form, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.exigirOrigemPropria(pedido);
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        Retorno r = servico.editar(tela.acesso(), tela.escopo(), id, form);
        if (r.ok()) {
            return "redirect:/atendimento/pacientes/" + id + "?aviso=atualizado";
        }
        Paciente p = pacientes.obter(tela.escopo(), id).orElseThrow(() -> new NaoEncontrado("Paciente"));
        formulario(modelo, tela, p, form, r.erros());
        return "atendimento/paciente-form";
    }

    @PostMapping("/{id}/arquivar")
    public String arquivar(@PathVariable int id, HttpServletRequest pedido, HttpServletResponse resposta) {
        ContextoWeb.exigirOrigemPropria(pedido);
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        servico.arquivar(tela.acesso(), tela.escopo(), id);
        return "redirect:/atendimento/pacientes";
    }

    private void formulario(Model modelo, ContextoWeb.Tela tela, Paciente paciente, Map<String, String> valores,
            Map<String, String> erros) {
        modelo.addAttribute("paciente", paciente);
        modelo.addAttribute("v", valores);
        modelo.addAttribute("erros", erros);
        listasDoFormulario(modelo);
        contexto.preencher(modelo, tela, "pacientes");
    }

    /** Os campos do paciente como o formulário os usa (para preencher a edição). */
    static Map<String, String> valores(Paciente p) {
        Map<String, String> v = new HashMap<>();
        v.put("nome", p.nome());
        v.put("nome_social", p.nomeSocial());
        v.put("data_nascimento", p.dataNascimento() == null ? "" : p.dataNascimento().toString());
        v.put("sexo", p.sexo());
        v.put("cpf", p.cpf() == null ? "" : p.cpf());
        v.put("cns", p.cns() == null ? "" : p.cns());
        v.put("nome_mae", p.nomeMae());
        v.put("telefone", p.telefone());
        v.put("telefone_recado", p.telefoneRecado());
        v.put("endereco", p.endereco());
        v.put("bairro", p.bairro() == null ? "" : p.bairro());
        v.put("ponto_referencia", p.pontoReferencia());
        v.put("responsavel_nome", p.responsavelNome());
        v.put("responsavel_telefone", p.responsavelTelefone());
        v.put("observacoes", p.observacoes());
        return v;
    }
}
