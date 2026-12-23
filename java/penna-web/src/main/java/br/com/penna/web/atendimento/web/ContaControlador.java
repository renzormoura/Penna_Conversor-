package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.dados.PerfisRepo;
import br.com.penna.web.atendimento.servicos.Acesso;
import br.com.penna.web.ponte.PonteDaSessao;
import br.com.penna.web.servicos.ErroUsuario;
import br.com.penna.web.servicos.Usuario;
import br.com.penna.web.servicos.Usuarios;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Optional;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** O que é da própria pessoa: a ajuda do sistema e a troca de senha (obrigatória no primeiro acesso). */
@Controller
@RequestMapping("/atendimento")
public class ContaControlador {

    private final ContextoWeb contexto;
    private final Usuarios usuarios;
    private final PerfisRepo perfis;

    public ContaControlador(ContextoWeb contexto, Usuarios usuarios, PerfisRepo perfis) {
        this.contexto = contexto;
        this.usuarios = usuarios;
        this.perfis = perfis;
    }

    @GetMapping("/ajuda")
    public String ajuda(HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        contexto.preencher(modelo, tela, "ajuda");
        return "atendimento/ajuda";
    }

    private String formulario(Acesso acesso, Model modelo, String erro) {
        modelo.addAttribute("erro", erro);
        modelo.addAttribute("obrigatoria", acesso.deveTrocarSenha());
        contexto.preencher(modelo, new ContextoWeb.Tela(acesso, acesso.escopo(null), Optional.empty(), null), "senha");
        return "atendimento/senha";
    }

    @GetMapping("/senha")
    public String senha(HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        PonteDaSessao ponte = contexto.sessao(pedido, resposta).sessao().ponte();
        Optional<Acesso> acesso = ponte.entrou() ? contexto.acessoDe(ponte) : Optional.empty();
        if (acesso.isEmpty()) {
            return "redirect:/atendimento/entrar";
        }
        return formulario(acesso.get(), modelo, null);
    }

    @PostMapping("/senha")
    public String trocar(@RequestParam("atual") String atual, @RequestParam("nova") String nova,
            @RequestParam("repetir") String repetir, HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.exigirOrigemPropria(pedido);
        PonteDaSessao ponte = contexto.sessao(pedido, resposta).sessao().ponte();
        Optional<Usuario> usuario = ponte.entrou() ? ponte.usuarioLogado() : Optional.empty();
        Optional<Acesso> acesso = usuario.isEmpty() ? Optional.empty() : contexto.acessoDe(ponte);
        if (acesso.isEmpty()) {
            return "redirect:/atendimento/entrar";
        }
        if (!nova.equals(repetir)) {
            return formulario(acesso.get(), modelo, "A senha nova e a repetição são diferentes.");
        }
        if (nova.equals(atual)) {
            return formulario(acesso.get(), modelo, "Escolha uma senha diferente da atual.");
        }
        try {
            usuarios.trocarSenha(usuario.get().login(), atual, nova);
            ponte.senhaTrocada();
        } catch (ErroUsuario | br.com.penna.web.servicos.AcessoRecusado e) {
            return formulario(acesso.get(), modelo,
                    e instanceof br.com.penna.web.servicos.AcessoRecusado ? "A senha atual está incorreta." : e.getMessage());
        }
        perfis.senhaTrocada(acesso.get().usuarioId());
        return "redirect:/atendimento";
    }
}
