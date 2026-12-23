package br.com.penna.web.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.util.HtmlUtils;

/**
 * Os erros das telas do Atendimento: uma página simples com o que houve e o caminho de volta. Quem chama por script (htmx,
 * calendário) recebe o texto em {@code {"detail": "..."}} e mostra o aviso na própria tela.
 */
public final class PaginaDeErro {

    private PaginaDeErro() {
    }

    public static boolean doAtendimento(HttpServletRequest pedido) {
        String caminho = pedido.getRequestURI().substring(pedido.getContextPath().length());
        return caminho.equals("/atendimento") || caminho.startsWith("/atendimento/");
    }

    private static boolean querPagina(HttpServletRequest pedido) {
        String aceita = pedido.getHeader(HttpHeaders.ACCEPT);
        return aceita != null && aceita.contains("text/html") && !"true".equals(pedido.getHeader("HX-Request"));
    }

    private static String titulo(int status) {
        return switch (status) {
            case 401 -> "Entre de novo";
            case 403 -> "Sem permissão";
            case 404 -> "Não encontrado";
            case 400, 405 -> "Não deu para abrir";
            default -> "Algo deu errado";
        };
    }

    public static ResponseEntity<?> responder(HttpServletRequest pedido, int status, String texto) {
        if (!querPagina(pedido)) {
            return TratadorDeErros.detalhe(status, texto);
        }
        return ResponseEntity.status(status).contentType(new MediaType("text", "html", java.nio.charset.StandardCharsets.UTF_8))
                .body("""
                        <!doctype html>
                        <html lang="pt-br">
                        <head>
                          <meta charset="utf-8">
                          <meta name="viewport" content="width=device-width, initial-scale=1">
                          <title>%1$s · Penna</title>
                          <link href="https://cdn.jsdelivr.net/npm/bootstrap@5.3.3/dist/css/bootstrap.min.css" rel="stylesheet">
                          <link href="/atendimento/estatico/atendimento.css" rel="stylesheet">
                        </head>
                        <body>
                        <main class="container py-5" style="max-width: 520px;">
                          <div class="card shadow-sm card-body text-center">
                            <h1 class="h4">%1$s</h1>
                            <p class="text-muted">%2$s</p>
                            <a class="btn btn-primary" href="/atendimento">Voltar ao início</a>
                          </div>
                        </main>
                        </body>
                        </html>
                        """.formatted(titulo(status), HtmlUtils.htmlEscape(texto, "UTF-8")));
    }
}
