package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.dados.ContasRepo;
import br.com.penna.web.atendimento.dados.ContasRepo.Conta;
import br.com.penna.web.atendimento.dados.EquipeRepo;
import br.com.penna.web.atendimento.servicos.Acesso;
import br.com.penna.web.atendimento.servicos.DadosProfissionaisServico;
import br.com.penna.web.servicos.ErroUsuario;
import br.com.penna.web.web.ErroHttp;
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

/**
 * Os dados profissionais que vão no faturamento (CNS, CBO, conselho), pelos três caminhos: a própria pessoa em "Meu
 * perfil", a coordenação para a equipe dela e o faturamento para qualquer conta.
 */
@Controller
@RequestMapping("/atendimento")
public class PerfilControlador {

    private static final String DO_USUARIO = "/atendimento/usuarios";
    private static final String DA_EQUIPE = "/atendimento/configuracoes?aba=equipe";

    private final ContextoWeb contexto;
    private final ContasRepo contas;
    private final EquipeRepo equipe;
    private final DadosProfissionaisServico dados;

    public PerfilControlador(ContextoWeb contexto, ContasRepo contas, EquipeRepo equipe, DadosProfissionaisServico dados) {
        this.contexto = contexto;
        this.contas = contas;
        this.equipe = equipe;
        this.dados = dados;
    }

    /** O que foi digitado (menos a senha), para o formulário voltar preenchido quando há erro. */
    static Map<String, String> digitado(HttpServletRequest pedido) {
        Map<String, String> m = new HashMap<>();
        pedido.getParameterMap().forEach((nome, valores) -> {
            if (!"senha".equals(nome) && valores.length > 0) {
                m.put(nome, valores[0]);
            }
        });
        return m;
    }

    /** De quem são os dados e por onde se chegou a eles. */
    private record Alvo(int id, String nome, String login, String acao, String voltar, String menu) {

        boolean proprio() {
            return voltar == null;
        }
    }

    private String mostrar(ContextoWeb.Tela tela, Alvo alvo, Map<String, String> campos, String erro, boolean salvo,
            Model modelo) {
        modelo.addAttribute("pessoa", alvo);
        modelo.addAttribute("proprio", alvo.proprio());
        modelo.addAttribute("campos", campos);
        modelo.addAttribute("erro", erro);
        modelo.addAttribute("salvo", salvo);
        contexto.preencher(modelo, tela, alvo.menu());
        return "atendimento/perfil";
    }

    private String abrir(ContextoWeb.Tela tela, Alvo alvo, HttpServletRequest pedido, Model modelo) {
        return mostrar(tela, alvo, dados.obter(alvo.id()).campos(), null, pedido.getParameter("salvo") != null, modelo);
    }

    private String salvar(ContextoWeb.Tela tela, Alvo alvo, HttpServletRequest pedido, Model modelo) {
        try {
            dados.gravar(alvo.id(), DadosProfissionaisServico.ler(pedido::getParameter), tela.acesso().usuarioId());
        } catch (ErroUsuario e) {
            return mostrar(tela, alvo, digitado(pedido), e.getMessage(), false, modelo);
        }
        return "redirect:" + alvo.acao() + "?salvo";
    }

    private ContextoWeb.Tela entrar(HttpServletRequest pedido, HttpServletResponse resposta) {
        if ("POST".equals(pedido.getMethod())) {
            ContextoWeb.exigirOrigemPropria(pedido);
        }
        return contexto.tela(pedido, resposta);
    }

    // ------------------------------------------------------------------ a própria pessoa

    private Alvo eu(Acesso acesso) {
        Conta conta = contas.obter(acesso.usuarioId(), true)
                .orElseThrow(() -> new ErroHttp(404, "Usuário não encontrado."));
        return new Alvo(conta.id(), conta.nome(), conta.login(), "/atendimento/perfil", null, "perfil");
    }

    @GetMapping("/perfil")
    public String perfil(HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = entrar(pedido, resposta);
        return tela.seguir() ? abrir(tela, eu(tela.acesso()), pedido, modelo) : tela.desvio();
    }

    @PostMapping("/perfil")
    public String salvarPerfil(HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = entrar(pedido, resposta);
        return tela.seguir() ? salvar(tela, eu(tela.acesso()), pedido, modelo) : tela.desvio();
    }

    // ------------------------------------------------------------------ o faturamento, qualquer conta

    private Alvo conta(Acesso acesso, int id) {
        if (!acesso.gereUsuarios()) {
            throw new ErroHttp(403, "Só o faturamento e o administrador cadastram usuários.");
        }
        Conta conta = contas.obter(id, acesso.administrador())
                .orElseThrow(() -> new ErroHttp(404, "Usuário não encontrado."));
        if (!acesso.administrador() && "MASTER".equals(conta.tipo())) {
            throw new ErroHttp(403, "Só o administrador mexe na conta master.");
        }
        return new Alvo(id, conta.nome(), conta.login(), DO_USUARIO + "/" + id + "/profissional", DO_USUARIO, "usuarios");
    }

    @GetMapping("/usuarios/{id}/profissional")
    public String doUsuario(@PathVariable("id") int id, HttpServletRequest pedido, HttpServletResponse resposta,
            Model modelo) {
        ContextoWeb.Tela tela = entrar(pedido, resposta);
        return tela.seguir() ? abrir(tela, conta(tela.acesso(), id), pedido, modelo) : tela.desvio();
    }

    @PostMapping("/usuarios/{id}/profissional")
    public String salvarDoUsuario(@PathVariable("id") int id, HttpServletRequest pedido, HttpServletResponse resposta,
            Model modelo) {
        ContextoWeb.Tela tela = entrar(pedido, resposta);
        return tela.seguir() ? salvar(tela, conta(tela.acesso(), id), pedido, modelo) : tela.desvio();
    }

    // ------------------------------------------------------------------ a coordenação, a equipe dela

    private Alvo membro(ContextoWeb.Tela tela, int id) {
        if (!tela.acesso().coordena()) {
            throw new ErroHttp(403, "Só a coordenação mexe na equipe.");
        }
        EquipeRepo.Membro m = equipe.obter(tela.escopo(), id)
                .orElseThrow(() -> new ErroHttp(404, "Pessoa da equipe não encontrada."));
        return new Alvo(id, m.nome(), m.login(), "/atendimento/configuracoes/equipe/" + id + "/profissional", DA_EQUIPE,
                tela.acesso().administrador() ? "configuracoes" : "equipe");
    }

    @GetMapping("/configuracoes/equipe/{id}/profissional")
    public String daEquipe(@PathVariable("id") int id, HttpServletRequest pedido, HttpServletResponse resposta,
            Model modelo) {
        ContextoWeb.Tela tela = entrar(pedido, resposta);
        return tela.seguir() ? abrir(tela, membro(tela, id), pedido, modelo) : tela.desvio();
    }

    @PostMapping("/configuracoes/equipe/{id}/profissional")
    public String salvarDaEquipe(@PathVariable("id") int id, HttpServletRequest pedido, HttpServletResponse resposta,
            Model modelo) {
        ContextoWeb.Tela tela = entrar(pedido, resposta);
        return tela.seguir() ? salvar(tela, membro(tela, id), pedido, modelo) : tela.desvio();
    }
}
