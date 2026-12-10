package br.com.penna.web.dados;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * A trava de escrita e o estoque de números: duas reservas ao mesmo tempo nunca dão o mesmo número, a ordem é a da
 * importação, a transação desfaz tudo se algo falha e a auditoria só recebe acréscimos.
 */
@Testcontainers
class NumerosTest {

    private static final LocalDateTime AGORA = LocalDateTime.of(2026, 12, 9, 10, 0, 0);

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    static PGSimpleDataSource dados;
    static Escrita escrita;

    @BeforeAll
    static void migrar() throws SQLException {
        PGSimpleDataSource admin = banco("postgres");
        try (Connection c = admin.getConnection(); Statement s = c.createStatement()) {
            s.execute("CREATE DATABASE estoque");
        }
        dados = banco("estoque");
        Banco.migrar(dados);
        escrita = new Escrita(dados);
    }

    private static PGSimpleDataSource banco(String nome) {
        PGSimpleDataSource d = new PGSimpleDataSource();
        d.setServerNames(new String[] {POSTGRES.getHost()});
        d.setPortNumbers(new int[] {POSTGRES.getFirstMappedPort()});
        d.setDatabaseName(nome);
        d.setUser(POSTGRES.getUsername());
        d.setPassword(POSTGRES.getPassword());
        return d;
    }

    private static void importar(String competencia, String tipo, int quantos, String prefixo) {
        escrita.rodar(jdbc -> {
            Integer importacao = jdbc.sql("INSERT INTO importacao_numeros (arquivo, competencia, criado_em) "
                    + "VALUES (?, ?, ?) RETURNING id").params("arquivo.txt", competencia, Auditoria.carimbo(AGORA))
                    .query(Integer.class).single();
            for (int i = 0; i < quantos; i++) {
                jdbc.sql("INSERT INTO numero (numero, tipo, competencia, importacao_id, estado, atualizado_em) "
                        + "VALUES (?, ?, ?, ?, 'livre', ?)").params(String.format("%s%06d", prefixo, i), tipo,
                        competencia, importacao, Auditoria.carimbo(AGORA)).update();
            }
        });
    }

    private static Optional<String> reservar(String competencia, String tipo) {
        return escrita.executar(jdbc -> Numeros.reservarProximo(jdbc, competencia, tipo, "SETOR", 5, AGORA));
    }

    private static Optional<String> estado(String numero) {
        return escrita.executar(jdbc -> Numeros.estado(jdbc, numero));
    }

    private static long livres(String competencia, String tipo) {
        return escrita.executar(jdbc -> Numeros.livres(jdbc, competencia, tipo));
    }

    private static boolean enviar(String numero) {
        return escrita.executar(jdbc -> Numeros.marcarEnviado(jdbc, numero, AGORA));
    }

    private static boolean liberar(String numero) {
        return escrita.executar(jdbc -> Numeros.liberar(jdbc, numero, AGORA));
    }

    @Test
    void reservaNaOrdemDaImportacao() {
        importar("202701", "7", 3, "ORD");
        List<String> reservados = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            reservados.add(reservar("202701", "7").orElseThrow());
        }
        assertThat(reservados).containsExactly("ORD000000", "ORD000001", "ORD000002");
        assertThat(reservar("202701", "7")).isEmpty();
        assertThat(estado("ORD000001")).hasValue("reservado");
    }

    @Test
    void duasReservasAoMesmoTempoNuncaDaoOMesmoNumero() throws Exception {
        int numeros = 60;
        int fios = 12;
        importar("202702", "7", numeros, "CON");
        ConcurrentLinkedQueue<String> recebidos = new ConcurrentLinkedQueue<>();
        ExecutorService pool = Executors.newFixedThreadPool(fios);
        CountDownLatch largada = new CountDownLatch(1);
        List<Future<?>> tarefas = new ArrayList<>();
        for (int f = 0; f < fios; f++) {
            tarefas.add(pool.submit(() -> {
                largada.await();
                for (int i = 0; i < numeros / fios; i++) {
                    escrita.executar(jdbc -> Numeros.reservarProximo(jdbc, "202702", "7", "S", null, AGORA))
                            .ifPresent(recebidos::add);
                }
                return null;
            }));
        }
        largada.countDown();
        for (Future<?> t : tarefas) {
            t.get();
        }
        pool.shutdown();
        assertThat(recebidos).hasSize(numeros).doesNotHaveDuplicates();
        assertThat(Set.copyOf(recebidos)).hasSize(numeros);
        assertThat(livres("202702", "7")).isZero();
    }

    @Test
    void aTransacaoDesfazTudoSeAlgoFalha() {
        importar("202703", "7", 2, "ROL");
        assertThatThrownBy(() -> escrita.executar(jdbc -> {
            Numeros.reservarProximo(jdbc, "202703", "7", "S", null, AGORA);
            throw new IllegalStateException("falhou no meio");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(livres("202703", "7")).isEqualTo(2);
    }

    @Test
    void liberarEEnviarSoMexemNoQueEstaReservado() {
        importar("202704", "7", 1, "ENV");
        escrita.rodar(jdbc -> Numeros.reservarProximo(jdbc, "202704", "7", "S", null, AGORA));
        assertThat(enviar("ENV000000")).isTrue();
        assertThat(liberar("ENV000000")).isFalse();
        assertThat(estado("ENV000000")).hasValue("enviado");
        assertThat(estado("NAO_EXISTE")).isEmpty();
    }

    @Test
    void aAuditoriaGuardaOTextoComoOPython() {
        Map<String, Object> depois = new LinkedHashMap<>();
        depois.put("setor", "ÁB\"\\");
        depois.put("ficha", 3);
        depois.put("x", List.of(1, 2.5, true));
        depois.put("a", Map.of("z", 1, "b", ""));
        escrita.rodar(jdbc -> Auditoria.registrar(jdbc, AGORA, "exemplo", "numero_apac", 12, "reservar", null,
                depois));
        Map<String, Object> linha = escrita.executar(jdbc -> Auditoria.historico(jdbc, "numero_apac", 12, 10)).get(0);
        assertThat(linha).containsEntry("acao", "reservar").containsEntry("antes", "").containsEntry("quando",
                "2026-12-09T10:00:00");
        assertThat(linha.get("depois")).isEqualTo(
                "{\"a\": {\"b\": \"\", \"z\": 1}, \"ficha\": 3, \"setor\": \"ÁB\\\"\\\\\", \"x\": [1, 2.5, true]}");
        List<Map<String, Object>> ultimos = escrita.executar(jdbc -> Auditoria.ultimos(jdbc, 5, "numero_apac"));
        assertThat(ultimos).isNotEmpty();
    }
}
