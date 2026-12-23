package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.dados.NaoEncontrado;
import br.com.penna.web.web.ErroHttp;
import br.com.penna.web.web.PaginaDeErro;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

/**
 * Os erros de todas as telas do Atendimento viram mensagem em português. "Não encontrado" é sempre 404 (para quem pergunta,
 * de outro setor é o mesmo que não existir).
 */
@ControllerAdvice(basePackageClasses = TratadorDoAtendimento.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TratadorDoAtendimento {

    private static final Logger LOG = LoggerFactory.getLogger("penna.web");

    @ExceptionHandler(NaoEncontrado.class)
    public ResponseEntity<?> naoEncontrado(NaoEncontrado e, HttpServletRequest pedido) {
        return PaginaDeErro.responder(pedido, 404, e.getMessage());
    }

    @ExceptionHandler(ErroHttp.class)
    public ResponseEntity<?> erroHttp(ErroHttp e, HttpServletRequest pedido) {
        return PaginaDeErro.responder(pedido, e.status(), e.getMessage());
    }

    /** Letra no lugar de número, campo que faltou, formulário sem arquivo. */
    @ExceptionHandler({MethodArgumentTypeMismatchException.class, ServletRequestBindingException.class,
        MissingServletRequestPartException.class})
    public ResponseEntity<?> pedidoErrado(HttpServletRequest pedido) {
        return PaginaDeErro.responder(pedido, 400, "Faltou uma informação ou ela veio errada. Volte e tente de novo.");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<?> arquivoGrande(HttpServletRequest pedido) {
        return PaginaDeErro.responder(pedido, 413, "O arquivo é grande demais.");
    }

    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<?> envioErrado(HttpServletRequest pedido) {
        return PaginaDeErro.responder(pedido, 400, "O arquivo não chegou inteiro. Escolha o arquivo e envie de novo.");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<?> falha(Exception e, HttpServletRequest pedido) {
        LOG.error("falha inesperada no Atendimento", e);
        return PaginaDeErro.responder(pedido, 500, "O sistema teve um problema. Tente de novo; se continuar, avise quem cuida do Penna.");
    }
}
