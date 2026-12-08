package br.com.penna.web;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code GET /healthz}: a mesma resposta do Python ({@code {"status": "ok"}} com 200, ou {@code "falha"} com 503).
 * É o que o healthcheck do Docker e o deploy automático consultam.
 *
 * <p>Na F1 ainda não há banco, então responde sempre ok. Na F3 passa a conferir o PostgreSQL, como o
 * {@code provedor.saudavel()} do Python.
 */
@RestController
public class SaudeControlador {

    @GetMapping("/healthz")
    public ResponseEntity<Map<String, String>> saude() {
        return ResponseEntity.ok(Map.of("status", "ok"));
    }
}
