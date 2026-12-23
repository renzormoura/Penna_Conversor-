package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.dados.SetoresRepo;
import br.com.penna.web.atendimento.dados.SetoresRepo.Setor;
import br.com.penna.web.atendimento.servicos.Retorno;
import br.com.penna.web.atendimento.servicos.SetoresServico;
import br.com.penna.web.web.ErroHttp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** A lista de setores, para o faturamento e o administrador. */
@Controller
@RequestMapping("/atendimento/configuracoes/setores")
public class SetoresControlador {

    private final ContextoWeb contexto;
    private final SetoresServico servico;
    private final SetoresRepo setores;

    public SetoresControlador(ContextoWeb contexto, SetoresServico servico, SetoresRepo setores) {
        this.contexto = contexto;
        this.servico = servico;
        this.setores = setores;
    }

    private ContextoWeb.Tela entrar(HttpServletRequest pedido, HttpServletResponse resposta) {
        if ("POST".equals(pedido.getMethod())) {
            ContextoWeb.exigirOrigemPropria(pedido);
        }
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (tela.seguir() && !tela.acesso().gereUsuarios()) {
            throw new ErroHttp(403, "Os setores são do faturamento.");
        }
        return tela;
    }

    private String pagina(ContextoWeb.Tela tela, String aviso, String erro, Map<String, String> digitado, Model modelo) {
        modelo.addAttribute("aviso", aviso);
        modelo.addAttribute("erro", erro);
        modelo.addAttribute("digitado", digitado);
        modelo.addAttribute("resumos", setores.resumos());
        contexto.preencher(modelo, tela, "configuracoes");
        return "atendimento/setores";
    }

    private String resposta(ContextoWeb.Tela tela, Retorno r, String aviso, Model modelo) {
        return pagina(tela, r.ok() ? aviso : null, r.ok() ? null : r.erros().values().iterator().next(), Map.of(), modelo);
    }

    /** Passa a ver o setor e abre os tratamentos dele. */
    private String abrir(int id, HttpServletResponse resposta) {
        resposta.addHeader(HttpHeaders.SET_COOKIE, contexto.cookie(ContextoWeb.COOKIE_DO_SETOR, String.valueOf(id)).toString());
        return "redirect:/atendimento/configuracoes?aba=listas";
    }

    @GetMapping
    public String lista(HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = entrar(pedido, resposta);
        return tela.seguir() ? pagina(tela, null, null, Map.of(), modelo) : tela.desvio();
    }

    @PostMapping("/novo")
    public String novo(@RequestParam(name = "nome", defaultValue = "") String nome,
            @RequestParam(name = "cnes", defaultValue = "") String cnes,
            @RequestParam(name = "copiar", required = false) Integer copiar, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = entrar(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        Retorno r = servico.criar(tela.acesso(), nome, cnes, copiar);
        return r.ok() ? abrir(r.id(), resposta)
                : pagina(tela, null, r.erros().values().iterator().next(), Map.of("nome", nome, "cnes", cnes), modelo);
    }

    @PostMapping("/{id}/editar")
    public String editar(@PathVariable("id") int id, @RequestParam(name = "nome", defaultValue = "") String nome,
            @RequestParam(name = "cnes", defaultValue = "") String cnes, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = entrar(pedido, resposta);
        return tela.seguir() ? resposta(tela, servico.editar(tela.acesso(), id, nome, cnes), "Setor atualizado.", modelo)
                : tela.desvio();
    }

    @PostMapping("/{id}/ativo")
    public String ativo(@PathVariable("id") int id, @RequestParam("ativo") boolean ativo, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = entrar(pedido, resposta);
        return tela.seguir() ? resposta(tela, servico.definirAtivo(tela.acesso(), id, ativo),
                ativo ? "Setor ativado." : "Setor desativado.", modelo) : tela.desvio();
    }

    @PostMapping("/{id}/abrir")
    public String abrir(@PathVariable("id") int id, HttpServletRequest pedido, HttpServletResponse resposta) {
        ContextoWeb.Tela tela = entrar(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        return abrir(setores.porId(id).filter(Setor::ativo).orElseThrow(() -> new ErroHttp(404, "Setor não encontrado.")).id(),
                resposta);
    }
}
