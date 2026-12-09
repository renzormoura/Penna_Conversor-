package br.com.penna.web.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Os cabeçalhos de segurança em TODA resposta, inclusive as de erro (o {@code middleware("http")} de
 * {@code ficha/web/servidor.py}): {@code X-Content-Type-Options: nosniff}, {@code X-Frame-Options: DENY},
 * {@code Referrer-Policy: no-referrer} e {@code Cache-Control: no-store}.
 *
 * <p>São gravados antes de o pedido seguir (assim valem mesmo quando a resposta é escrita e fechada por um erro) e o
 * filtro roda também no despacho de erro do servlet.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CabecalhosDeSeguranca extends OncePerRequestFilter {

    /** Aplica os quatro cabeçalhos. */
    static void aplicar(HttpServletResponse resposta) {
        resposta.setHeader("X-Content-Type-Options", "nosniff");
        resposta.setHeader("X-Frame-Options", "DENY");
        resposta.setHeader("Referrer-Policy", "no-referrer");
        resposta.setHeader("Cache-Control", "no-store");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest pedido, HttpServletResponse resposta, FilterChain cadeia)
            throws ServletException, IOException {
        aplicar(resposta);
        cadeia.doFilter(pedido, resposta);
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }
}
