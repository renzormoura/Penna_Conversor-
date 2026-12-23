package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.dados.PerfisRepo.Perfil;
import br.com.penna.web.atendimento.servicos.Acesso;
import br.com.penna.web.web.ErroHttp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Optional;
import java.util.Set;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Faturamento e master só olham o Atendimento: nenhuma gravação passa, em tela nenhuma (nem nas que vierem depois). As
 * exceções são o que é da própria pessoa (entrar, senha, perfil, setor visto) e, para o faturamento, usuários,
 * numeração, BPA, setores e tratamentos.
 */
public final class SoLeitura implements HandlerInterceptor {

    private static final Set<String> DA_PROPRIA_PESSOA =
            Set.of("/atendimento/entrar", "/atendimento/senha", "/atendimento/setor", "/atendimento/perfil");

    private final ContextoWeb contexto;

    public SoLeitura(ContextoWeb contexto) {
        this.contexto = contexto;
    }

    /** O banco não guarda o caractere nulo; só chega por cópia estranha ou por mal-intencionado. */
    private static boolean temNulo(HttpServletRequest pedido) {
        String tipo = pedido.getContentType();
        if (tipo == null || !tipo.startsWith("application/x-www-form-urlencoded")) {
            return false;
        }
        return pedido.getParameterMap().values().stream().flatMap(java.util.Arrays::stream).anyMatch(v -> v.indexOf('\0') >= 0);
    }

    @Override
    public boolean preHandle(HttpServletRequest pedido, HttpServletResponse resposta, Object destino) {
        String metodo = pedido.getMethod();
        String consulta = pedido.getQueryString();
        if (consulta != null && consulta.contains("%00") || temNulo(pedido)) {
            throw new ErroHttp(400, "O texto tem um caractere inválido.");
        }
        String caminho = pedido.getRequestURI().substring(pedido.getContextPath().length());
        if ("GET".equals(metodo) || "HEAD".equals(metodo) || DA_PROPRIA_PESSOA.contains(caminho)) {
            return true;
        }
        Optional<Acesso> acesso = contexto.acessoDe(contexto.sessao(pedido, resposta).sessao().ponte());
        if (acesso.isEmpty() || !acesso.get().somenteLeitura()
                || (acesso.get().perfil() == Perfil.FATURAMENTO && (caminho.startsWith("/atendimento/usuarios")
                        || caminho.startsWith("/atendimento/numeracao") || caminho.startsWith("/atendimento/bpa")
                        || caminho.startsWith("/atendimento/configuracoes")))) {
            return true;
        }
        throw new ErroHttp(403, "O seu usuário só consulta.");
    }
}
