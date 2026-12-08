package br.com.penna.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/** A aplicação sobe (todas as peças do Spring se encaixam) e o /healthz responde como o do Python. */
@SpringBootTest
class PennaWebAplicacaoTest {

    @Autowired
    private SaudeControlador saude;

    @Test
    void healthzRespondeOk() {
        var resposta = saude.saude();
        assertThat(resposta.getStatusCode().value()).isEqualTo(200);
        assertThat(resposta.getBody()).containsEntry("status", "ok");
    }
}
