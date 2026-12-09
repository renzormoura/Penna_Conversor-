package br.com.penna.web.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/** As sessões na memória ({@code Sessoes} de {@code ficha/web/servidor.py}), com relógio de mentira. */
class SessoesTest {

    private final List<PonteFalsa> pontes = new CopyOnWriteArrayList<>();
    private final AtomicLong relogio = new AtomicLong();
    private final Path temp = Path.of("temp-de-teste");
    private final Sessoes sessoes = new Sessoes(Duration.ofMinutes(120), temp, PonteFalsa.fabrica(pontes), relogio::get);

    @Test
    void codigoComoOTokenUrlsafeDoPython() {
        Set<String> vistos = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String c = Sessoes.codigoNovo();
            assertThat(c).matches("[A-Za-z0-9_-]{43}");
            vistos.add(c);
        }
        assertThat(vistos).hasSize(200);
    }

    @Test
    void semCodigoOuComCodigoDesconhecidoCriaSessaoNova() {
        Sessoes.Obtida a = sessoes.obter(null);
        Sessoes.Obtida b = sessoes.obter("inventado");
        assertThat(a.codigo()).isNotEqualTo(b.codigo()).isNotEqualTo("inventado");
        assertThat(sessoes.obter(a.codigo()).sessao()).isSameAs(a.sessao());
        assertThat(sessoes.quantas()).isEqualTo(2);
        assertThat(pontes.get(0).pasta).isEqualTo(temp.resolve(a.codigo().substring(0, 16)));
    }

    @Test
    void expiraSoDepoisDoTempoSemUsoEOUsoRenova() {
        Sessoes.Obtida a = sessoes.obter(null);
        relogio.addAndGet(Duration.ofMinutes(100).toNanos());
        assertThat(sessoes.obter(a.codigo()).sessao()).as("uso renova").isSameAs(a.sessao());
        relogio.addAndGet(Duration.ofMinutes(100).toNanos());
        assertThat(sessoes.obter(a.codigo()).sessao()).isSameAs(a.sessao());
        relogio.addAndGet(Duration.ofMinutes(120).toNanos() + 1);
        Sessoes.Obtida depois = sessoes.obter(a.codigo());
        assertThat(depois.sessao()).isNotSameAs(a.sessao());
        assertThat(depois.codigo()).isNotEqualTo(a.codigo());
        assertThat(pontes.get(0).encerrada).isTrue();
        assertThat(sessoes.quantas()).isEqualTo(1);
    }

    @Test
    void trocarCodigoInvalidaOAntigo() {
        Sessoes.Obtida a = sessoes.obter(null);
        String novo = sessoes.trocarCodigo(a.codigo());
        assertThat(novo).isNotEqualTo(a.codigo());
        assertThat(sessoes.obter(novo).sessao()).isSameAs(a.sessao());
        assertThat(sessoes.obter(a.codigo()).sessao()).isNotSameAs(a.sessao());
        assertThat(pontes.get(0).encerrada).as("trocar não encerra").isFalse();
    }

    @Test
    void encerrarEEncerrarTodas() {
        Sessoes.Obtida a = sessoes.obter(null);
        sessoes.obter(null);
        sessoes.encerrar(a.codigo());
        sessoes.encerrar("inexistente");
        assertThat(pontes.get(0).encerrada).isTrue();
        assertThat(sessoes.quantas()).isEqualTo(1);
        sessoes.encerrarTodas();
        assertThat(pontes.get(1).encerrada).isTrue();
        assertThat(sessoes.quantas()).isZero();
    }
}
