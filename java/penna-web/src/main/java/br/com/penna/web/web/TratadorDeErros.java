package br.com.penna.web.web;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Os erros saem com o mesmo corpo do FastAPI ({@code ficha/web/servidor.py}): {@code {"detail": "..."}}. Rota
 * inexistente = 404 {@code "Not Found"}, método HTTP errado = 405 {@code "Method Not Allowed"} e qualquer outra falha
 * = 500 {@code Internal Server Error} em texto (como o Starlette), sem detalhe para quem chamou.
 */
@RestControllerAdvice
public class TratadorDeErros {

    private static final Logger LOG = LoggerFactory.getLogger("penna.web");

    static ResponseEntity<Map<String, Object>> detalhe(int status, String texto) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(Map.of("detail", texto));
    }

    @ExceptionHandler(ErroHttp.class)
    public ResponseEntity<Map<String, Object>> erroHttp(ErroHttp erro) {
        return detalhe(erro.status(), erro.getMessage());
    }

    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class})
    public ResponseEntity<?> naoEncontrado(HttpServletRequest pedido) {
        if (PaginaDeErro.doAtendimento(pedido)) {
            return PaginaDeErro.responder(pedido, 404, "Esta página não existe.");
        }
        return detalhe(404, "Not Found");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<?> metodoErrado(HttpRequestMethodNotSupportedException erro, HttpServletRequest pedido) {
        if (PaginaDeErro.doAtendimento(pedido)) {
            return PaginaDeErro.responder(pedido, 405, "Este endereço não abre direto. Volte e use o botão da tela.");
        }
        ResponseEntity<Map<String, Object>> resposta = detalhe(405, "Method Not Allowed");
        if (erro.getSupportedHttpMethods() == null || erro.getSupportedHttpMethods().isEmpty()) {
            return resposta;
        }
        HttpHeaders cabecalhos = new HttpHeaders();
        cabecalhos.setAllow(erro.getSupportedHttpMethods());
        return ResponseEntity.status(405).headers(cabecalhos).contentType(MediaType.APPLICATION_JSON)
                .body(resposta.getBody());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<String> falha(Exception erro) {
        LOG.error("falha inesperada", erro);
        return ResponseEntity.status(500).contentType(MediaType.TEXT_PLAIN).body("Internal Server Error");
    }
}
