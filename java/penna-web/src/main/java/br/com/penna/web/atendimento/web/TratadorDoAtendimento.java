package br.com.penna.web.atendimento.web;

import br.com.penna.web.atendimento.dados.NaoEncontrado;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

/** "Não encontrado" nas telas do Atendimento: 404 (para quem pergunta, de outro setor é o mesmo que não existir). */
@ControllerAdvice(assignableTypes = {PacientesControlador.class, FilaControlador.class, AgendaControlador.class, RelatoriosControlador.class, ConfiguracoesControlador.class, ContaControlador.class, AnexosControlador.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TratadorDoAtendimento {

    @ExceptionHandler(NaoEncontrado.class)
    public ResponseEntity<String> naoEncontrado(NaoEncontrado e) {
        String texto = e.getMessage().replace("&", "&amp;").replace("<", "&lt;");
        return ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(MediaType.TEXT_HTML)
                .body("<!doctype html><meta charset=\"utf-8\"><title>Não encontrado</title><p>" + texto
                        + "</p><p><a href=\"/atendimento\">Voltar ao início</a></p>");
    }
}
