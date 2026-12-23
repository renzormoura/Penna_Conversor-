package br.com.penna.web.atendimento.web;

import br.com.penna.web.ponte.PonteDaSessao;
import br.com.penna.web.servicos.Usuarios;
import br.com.penna.web.atendimento.dados.PerfisRepo.Perfil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Um login só: quem abre o endereço do sistema sem ter entrado vai para a tela de login. Depois, o faturamento fica no
 * Penna (a raiz) e os demais caem no Início do Atendimento; {@code /?penna} é o botão que leva ao Penna.
 *
 * <p>Continuam no Penna: a instalação sem nenhum usuário (só ali se cria o primeiro administrador). Quem é de um setor
 * sem fichas APAC nunca fica no Penna.
 */
public final class AbrirNoInicio implements HandlerInterceptor {

    private final ContextoWeb contexto;
    private final Usuarios usuarios;

    public AbrirNoInicio(ContextoWeb contexto, Usuarios usuarios) {
        this.contexto = contexto;
        this.usuarios = usuarios;
    }

    @Override
    public boolean preHandle(HttpServletRequest pedido, HttpServletResponse resposta, Object destino)
            throws IOException {
        if (!"GET".equals(pedido.getMethod()) || !usuarios.existeAlgum()) {
            return true;
        }
        PonteDaSessao ponte = contexto.sessao(pedido, resposta).sessao().ponte();
        boolean semPenna = ponte.usuarioLogado().map(u -> u.semPenna()).orElse(false);
        boolean faturamento = contexto.acessoDe(ponte).map(a -> a.perfil() == Perfil.FATURAMENTO).orElse(false);
        if (!semPenna && (pedido.getParameter("penna") != null || faturamento)) {
            return true;
        }
        resposta.sendRedirect("/atendimento");
        return false;
    }
}
