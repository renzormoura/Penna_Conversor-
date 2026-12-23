package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.dados.ContasRepo;
import br.com.penna.web.atendimento.dados.ContasRepo.Conta;
import br.com.penna.web.atendimento.dados.EquipeRepo;
import br.com.penna.web.atendimento.dados.Escopo;
import br.com.penna.web.atendimento.dados.PerfisRepo.Perfil;
import br.com.penna.web.atendimento.dados.SetoresRepo;
import br.com.penna.web.atendimento.dados.SetoresRepo.Setor;
import br.com.penna.web.atendimento.servicos.Acesso;
import br.com.penna.web.atendimento.servicos.DadosProfissionaisServico;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.servicos.ErroUsuario;
import br.com.penna.web.servicos.Usuario;
import br.com.penna.web.servicos.Usuarios;
import br.com.penna.web.web.ErroHttp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Cadastro de usuários de todo o sistema. O faturamento cria funcionários, coordenações e faturamento; o administrador,
 * também o master; o master só olha. A coordenação cria os funcionários dela em Configurações.
 */
@Controller
@RequestMapping("/atendimento/usuarios")
public class UsuariosControlador {

    private static final Pattern LOGIN = Pattern.compile("[a-z0-9._-]{3,40}");

    private final ContextoWeb contexto;
    private final ContasRepo contas;
    private final SetoresRepo setores;
    private final EquipeRepo equipe;
    private final Usuarios usuarios;
    private final Escrita escrita;
    private final DadosProfissionaisServico dados;

    public UsuariosControlador(ContextoWeb contexto, ContasRepo contas, SetoresRepo setores, EquipeRepo equipe,
            Usuarios usuarios, Escrita escrita, DadosProfissionaisServico dados) {
        this.dados = dados;
        this.contexto = contexto;
        this.contas = contas;
        this.setores = setores;
        this.equipe = equipe;
        this.usuarios = usuarios;
        this.escrita = escrita;
    }

    private ContextoWeb.Tela entrar(HttpServletRequest pedido, HttpServletResponse resposta, boolean gravando) {
        if (gravando) {
            ContextoWeb.exigirOrigemPropria(pedido);
        }
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (tela.seguir() && !(gravando ? tela.acesso().gereUsuarios() : tela.acesso().veTudo())) {
            throw new ErroHttp(403, "Só o faturamento e o administrador cadastram usuários.");
        }
        return tela;
    }

    private String pagina(ContextoWeb.Tela tela, Model modelo, String aviso, String erro) {
        modelo.addAttribute("contas", contas.listar(tela.acesso().administrador()));
        modelo.addAttribute("setoresAtivos", setores.listar().stream().filter(Setor::ativo).toList());
        modelo.addAttribute("prontos", dados.prontos());
        if (!modelo.containsAttribute("digitado")) {
            modelo.addAttribute("digitado", java.util.Map.of());
        }
        modelo.addAttribute("aviso", aviso);
        modelo.addAttribute("erro", erro);
        contexto.preencher(modelo, tela, "usuarios");
        return "atendimento/usuarios";
    }

    @GetMapping
    public String lista(HttpServletRequest pedido, HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = entrar(pedido, resposta, false);
        return tela.seguir() ? pagina(tela, modelo, null, null) : tela.desvio();
    }

    @PostMapping("/novo")
    public String criar(@RequestParam("login") String login, @RequestParam("nome") String nome,
            @RequestParam("senha") String senha, @RequestParam("tipo") String tipo,
            @RequestParam(name = "setor", defaultValue = "") String setor, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        Acesso acesso = tela.acesso();
        String l = login.strip().toLowerCase(Locale.ROOT);
        if (!LOGIN.matcher(l).matches()) {
            modelo.addAttribute("digitado", PerfilControlador.digitado(pedido));
            return pagina(tela, modelo, null, "Login: de 3 a 40 letras minúsculas, números, ponto, hífen ou _.");
        }
        try {
            var profissional = DadosProfissionaisServico.ler(pedido::getParameter);
            escrita.rodar(c -> dados.gravar(criarConta(acesso, l, nome, senha, tipo, setor), profissional, acesso.usuarioId()));
        } catch (ErroUsuario e) {
            modelo.addAttribute("digitado", PerfilControlador.digitado(pedido));
            return pagina(tela, modelo, null, e.getMessage());
        }
        return pagina(tela, modelo, "Usuário criado.", null);
    }

    private int criarConta(Acesso acesso, String l, String nome, String senha, String tipo, String setor) {
        String por = usuarios.loginDe(acesso.usuarioId());
        return switch (tipo) {
            case "FUNCIONARIO", "COORDENACAO" -> criarDoSetor(por, l, nome, senha, Perfil.valueOf(tipo), setor);
            case "FATURAMENTO" -> usuarios.criar(l, nome, senha, "administrador", "", por).id();
            case "MASTER" -> {
                if (!acesso.administrador()) {
                    throw new ErroUsuario("Este tipo de usuário só o administrador cria.");
                }
                yield usuarios.criar(l, nome, senha, "master", "", por).id();
            }
            default -> throw new ErroUsuario("Tipo de usuário inválido.");
        };
    }

    private int criarDoSetor(String por, String login, String nome, String senha, Perfil perfil, String setor) {
        Setor s = setores.listar().stream().filter(x -> x.ativo() && String.valueOf(x.id()).equals(setor)).findFirst()
                .orElseThrow(() -> new ErroUsuario("Escolha o setor."));
        String noPenna = "ceof".equals(s.slug()) ? "CEOF" : Usuario.SO_ATENDIMENTO;
        Usuario criado = usuarios.criar(login, nome, senha, "digitador", noPenna, por);
        equipe.criarPerfil(Escopo.setor(s.id()), criado.id(), perfil, true);
        return criado.id();
    }

    /** A conta em que se vai mexer; a escondida não existe para os outros, e master não é mexido pelo faturamento. */
    private Conta alvo(Acesso acesso, int id) {
        Conta conta = contas.obter(id, acesso.administrador())
                .orElseThrow(() -> new ErroHttp(404, "Usuário não encontrado."));
        if (!acesso.administrador() && "MASTER".equals(conta.tipo())) {
            throw new ErroHttp(403, "Só o administrador mexe na conta master.");
        }
        return conta;
    }

    @PostMapping("/{id}/ativo")
    public String ativo(@PathVariable("id") int id, @RequestParam("ativo") boolean ativo, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        Conta conta = alvo(tela.acesso(), id);
        if (conta.id() == tela.acesso().usuarioId()) {
            return pagina(tela, modelo, null, "Você não pode desativar a sua própria conta.");
        }
        try {
            usuarios.definirAtivo(conta.login(), ativo, usuarios.loginDe(tela.acesso().usuarioId()));
        } catch (ErroUsuario e) {
            return pagina(tela, modelo, null, e.getMessage());
        }
        return pagina(tela, modelo, ativo ? "Conta reativada." : "Conta desativada.", null);
    }

    @PostMapping("/{id}/senha")
    public String senha(@PathVariable("id") int id, @RequestParam("senha") String senha, HttpServletRequest pedido,
            HttpServletResponse resposta, Model modelo) {
        ContextoWeb.Tela tela = entrar(pedido, resposta, true);
        if (!tela.seguir()) {
            return tela.desvio();
        }
        Conta conta = alvo(tela.acesso(), id);
        try {
            usuarios.redefinirSenha(conta.login(), senha, usuarios.loginDe(tela.acesso().usuarioId()));
        } catch (ErroUsuario e) {
            return pagina(tela, modelo, null, e.getMessage());
        }
        return pagina(tela, modelo, "Senha trocada.", null);
    }
}
