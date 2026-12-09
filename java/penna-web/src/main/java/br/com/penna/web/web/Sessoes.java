package br.com.penna.web.web;

import br.com.penna.web.ponte.FabricaDePontes;
import br.com.penna.web.ponte.PonteDaSessao;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * As sessões do Penna Web, na memória do processo (a classe {@code Sessoes} de {@code ficha/web/servidor.py}).
 *
 * <ul>
 *   <li>o código da sessão é o {@code secrets.token_urlsafe(32)} do Python (32 bytes aleatórios em base64 de URL);</li>
 *   <li>a sessão cai depois de {@code PENNA_SESSAO_MINUTOS} sem uso (o relógio é monotônico e injetável);</li>
 *   <li>depois do login a sessão ganha um código novo ({@link #trocarCodigo}): um código visto antes não serve;</li>
 *   <li>cada sessão tem a sua pasta temporária, {@code pasta_temp/codigo[:16]}, apagada quando ela termina.</li>
 * </ul>
 *
 * <p>Por ficar na memória, o servidor roda em <b>um</b> processo (como o {@code uvicorn} sem {@code --workers}).
 */
public final class Sessoes {

    private static final SecureRandom ALEATORIO = new SecureRandom();
    private static final int BYTES_DO_CODIGO = 32;
    private static final int TAMANHO_DA_PASTA = 16;

    /** Uma sessão: a ponte, o último uso (nanossegundos do relógio) e o código atual. */
    public static final class Sessao {

        private final PonteDaSessao ponte;
        private long ultimoUso;
        private String codigo;

        Sessao(PonteDaSessao ponte, long ultimoUso, String codigo) {
            this.ponte = ponte;
            this.ultimoUso = ultimoUso;
            this.codigo = codigo;
        }

        public PonteDaSessao ponte() {
            return ponte;
        }
    }

    /** O resultado de {@link #obter}: o código (novo, se a sessão foi criada agora) e a sessão. */
    public record Obtida(String codigo, Sessao sessao) {
    }

    private final long inatividadeNanos;
    private final Path pastaTemp;
    private final FabricaDePontes fabrica;
    private final LongSupplier relogio;
    private final Map<String, List<Double>> errosDeLogin = new ConcurrentHashMap<>();
    private final Object trava = new Object();
    private Map<String, Sessao> porCodigo = new HashMap<>();

    /**
     * @param relogio nanossegundos monotônicos ({@code System::nanoTime}; os testes passam um relógio de mentira)
     */
    public Sessoes(Duration inatividade, Path pastaTemp, FabricaDePontes fabrica, LongSupplier relogio) {
        this.inatividadeNanos = inatividade.toNanos();
        this.pastaTemp = pastaTemp;
        this.fabrica = fabrica;
        this.relogio = relogio;
    }

    /** O {@code secrets.token_urlsafe(32)} do Python. */
    static String codigoNovo() {
        byte[] bytes = new byte[BYTES_DO_CODIGO];
        ALEATORIO.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private Sessao nova() {
        String codigo = codigoNovo();
        PonteDaSessao ponte = fabrica.nova(pastaTemp.resolve(codigo.substring(0, TAMANHO_DA_PASTA)), errosDeLogin);
        Sessao sessao = new Sessao(ponte, relogio.getAsLong(), codigo);
        porCodigo.put(codigo, sessao);
        return sessao;
    }

    private void expirar() {
        long agora = relogio.getAsLong();
        for (Iterator<Sessao> it = porCodigo.values().iterator(); it.hasNext();) {
            Sessao s = it.next();
            if (agora - s.ultimoUso > inatividadeNanos) {
                it.remove();
                s.ponte.encerrar();
            }
        }
    }

    /** {@code (codigo, sessão)}; sem sessão válida para o código (ou sem código), cria uma nova com código novo. */
    public Obtida obter(String codigo) {
        synchronized (trava) {
            expirar();
            Sessao sessao = porCodigo.get(codigo == null ? "" : codigo);
            String atual = codigo;
            if (sessao == null) {
                sessao = nova();
                atual = sessao.codigo;
            }
            sessao.ultimoUso = relogio.getAsLong();
            return new Obtida(atual, sessao);
        }
    }

    /**
     * Depois do login, a sessão ganha um código novo (um código visto antes do login não serve para nada).
     *
     * @return o código novo; se a sessão já não existe (expirou no meio do pedido), devolve o mesmo código
     */
    public String trocarCodigo(String codigo) {
        synchronized (trava) {
            Sessao sessao = porCodigo.remove(codigo);
            if (sessao == null) {
                return codigo;
            }
            String novo = codigoNovo();
            sessao.codigo = novo;
            porCodigo.put(novo, sessao);
            return novo;
        }
    }

    /** Derruba a sessão e apaga os arquivos dela ({@code sair}). */
    public void encerrar(String codigo) {
        Sessao sessao;
        synchronized (trava) {
            sessao = porCodigo.remove(codigo);
        }
        if (sessao != null) {
            sessao.ponte.encerrar();
        }
    }

    /** Derruba todas (desligamento do servidor). */
    public void encerrarTodas() {
        List<Sessao> sessoes;
        synchronized (trava) {
            sessoes = new ArrayList<>(porCodigo.values());
            porCodigo = new HashMap<>();
        }
        for (Sessao s : sessoes) {
            s.ponte.encerrar();
        }
    }

    /** Quantas sessões vivas (para os testes e o diagnóstico). */
    public int quantas() {
        synchronized (trava) {
            return porCodigo.size();
        }
    }
}
