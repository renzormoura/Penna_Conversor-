package br.com.penna.paridade.aovivo;

import java.io.IOException;
import java.io.PrintStream;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * F6: compara o Penna Web em Python com o Penna Web em Java, pelas mesmas chamadas HTTP que a página faz, sobre cópias
 * do mesmo banco. Só chamadas de leitura. A saída traz <b>apenas contagens e nomes de método</b> (M-11): nunca o
 * conteúdo de uma resposta.
 *
 * <p>Uso: {@code java ... ComparadorAoVivo URL_PYTHON URL_JAVA LOGIN [LOGIN...]}. A senha de cada login é digitada
 * no terminal (sem eco), usada só para entrar nos dois servidores e descartada; nunca vai para argumento, arquivo,
 * variável de ambiente ou saída. Exit 0 = zero diferenças; 1 = há diferença; 2 = uso ou entrada incorretos.
 */
public final class ComparadorAoVivo {

    /** Métodos de leitura sem argumento (a lista é a da tela). */
    static final List<String> SEM_ARGUMENTO = List.of("estado", "configuracao", "setores", "lotes", "usuarios",
            "painel", "resumo_master", "numeros_resumo", "auditoria", "conversor_estado", "profissionais",
            "procedimentos", "listar_fichas");
    /** Métodos de leitura que pedem o código de uma ficha. */
    static final List<String> POR_FICHA = List.of("obter_ficha", "historico_ficha");
    /** Quantas fichas por login entram na comparação detalhada. */
    static final int FICHAS_POR_LOGIN = 20;

    private static final Pattern ID = Pattern.compile("\"id\"\\s*:\\s*(\\d+)");

    /** O resultado de uma chamada nos dois lados, sem guardar o conteúdo. */
    record Par(String metodo, boolean igual, int bytesPython, int bytesJava) {
    }

    /** Um cliente de um dos servidores: guarda o cookie da sessão. */
    static final class Lado {
        private final URI base;
        private final HttpClient http = HttpClient.newBuilder().cookieHandler(new CookieManager())
                .connectTimeout(Duration.ofSeconds(10)).build();

        Lado(String url) {
            this.base = URI.create(url.endsWith("/") ? url : url + "/");
        }

        void abrir() throws IOException, InterruptedException {
            enviar(HttpRequest.newBuilder(base).GET().build());     // recebe o cookie da sessão
        }

        String chamar(String metodo, String argsJson) throws IOException, InterruptedException {
            HttpRequest pedido = HttpRequest.newBuilder(base.resolve("api/" + metodo))
                    .timeout(Duration.ofSeconds(120))
                    .header("x-penna", "1").header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"args\":" + argsJson + "}", StandardCharsets.UTF_8))
                    .build();
            return enviar(pedido);
        }

        private String enviar(HttpRequest pedido) throws IOException, InterruptedException {
            HttpResponse<byte[]> r = http.send(pedido, HttpResponse.BodyHandlers.ofByteArray());
            return r.statusCode() + " " + new String(r.body(), StandardCharsets.UTF_8);
        }
    }

    private ComparadorAoVivo() {
    }

    /** Aspas de JSON para um texto (só o necessário para a senha e o login). */
    static String json(String texto) {
        StringBuilder s = new StringBuilder("\"");
        for (char c : texto.toCharArray()) {
            switch (c) {
                case '"' -> s.append("\\\"");
                case '\\' -> s.append("\\\\");
                case '\n' -> s.append("\\n");
                case '\r' -> s.append("\\r");
                case '\t' -> s.append("\\t");
                default -> {
                    if (c < 0x20) {
                        s.append(String.format("\\u%04x", (int) c));
                    } else {
                        s.append(c);
                    }
                }
            }
        }
        return s.append('"').toString();
    }

    /** Os códigos das primeiras fichas de uma resposta de {@code listar_fichas}. */
    static List<String> idsDasFichas(String resposta, int limite) {
        List<String> ids = new ArrayList<>();
        Matcher m = ID.matcher(resposta);
        while (m.find() && ids.size() < limite) {
            if (!ids.contains(m.group(1))) {
                ids.add(m.group(1));
            }
        }
        return ids;
    }

    static boolean entrou(String resposta) {
        return resposta.startsWith("200 ") && resposta.replace(" ", "").contains("\"ok\":true");
    }

    /**
     * Entra nos dois lados e compara as leituras. Devolve um par por chamada; {@code null} se o login falhou em
     * algum lado (a contagem de diferenças não pode esconder isso).
     */
    static List<Par> compararLogin(Lado python, Lado java, String login, char[] senha)
            throws IOException, InterruptedException {
        String args = "[" + json(login) + "," + json(new String(senha)) + "]";
        python.abrir();
        java.abrir();
        if (!entrou(python.chamar("entrar", args)) || !entrou(java.chamar("entrar", args))) {
            return null;
        }
        List<Par> pares = new ArrayList<>();
        String listaPython = "";
        for (String metodo : SEM_ARGUMENTO) {
            String a = python.chamar(metodo, "[]");
            String b = java.chamar(metodo, "[]");
            pares.add(par(metodo, a, b));
            if ("listar_fichas".equals(metodo)) {
                listaPython = a;
            }
        }
        for (String id : idsDasFichas(listaPython, FICHAS_POR_LOGIN)) {
            for (String metodo : POR_FICHA) {
                pares.add(par(metodo, python.chamar(metodo, "[" + id + "]"), java.chamar(metodo, "[" + id + "]")));
            }
        }
        python.chamar("sair", "[]");
        java.chamar("sair", "[]");
        return pares;
    }

    private static Par par(String metodo, String python, String java) {
        return new Par(metodo, python.equals(java), python.length(), java.length());
    }

    /** Escreve o resumo: por método, quantas chamadas e quantas diferentes; nada do conteúdo. */
    static int resumir(String login, List<Par> pares, PrintStream saida) {
        Map<String, int[]> porMetodo = new LinkedHashMap<>();
        int diferentes = 0;
        for (Par p : pares) {
            int[] c = porMetodo.computeIfAbsent(p.metodo(), k -> new int[2]);
            c[0]++;
            if (!p.igual()) {
                c[1]++;
                diferentes++;
            }
        }
        saida.println("login " + login + ": " + pares.size() + " chamadas, " + diferentes + " diferentes");
        porMetodo.forEach((metodo, c) -> {
            if (c[1] > 0) {
                saida.println("  DIFERENTE " + metodo + ": " + c[1] + " de " + c[0]);
            }
        });
        return diferentes;
    }

    public static void main(String[] argumentos) throws IOException, InterruptedException {
        if (argumentos.length < 3 || System.console() == null) {
            System.err.println("uso: ComparadorAoVivo URL_PYTHON URL_JAVA LOGIN [LOGIN...]  (num terminal; "
                    + "as senhas são digitadas, nunca passadas como argumento)");
            System.exit(2);
        }
        int total = 0;
        for (int i = 2; i < argumentos.length; i++) {
            char[] senha = System.console().readPassword("Senha de %s (não aparece e não é guardada): ",
                    argumentos[i]);
            if (senha == null) {
                System.exit(2);
            }
            List<Par> pares;
            try {
                pares = compararLogin(new Lado(argumentos[0]), new Lado(argumentos[1]), argumentos[i], senha);
            } finally {
                java.util.Arrays.fill(senha, '\0');
            }
            if (pares == null) {
                System.out.println("login " + argumentos[i] + ": NÃO ENTROU em um dos lados (senha errada ou trava)");
                total++;
            } else {
                total += resumir(argumentos[i], pares, System.out);
            }
        }
        System.out.println(total == 0 ? "ZERO DIFERENÇAS" : total + " DIFERENÇA(S)");
        System.exit(total == 0 ? 0 : 1);
    }
}
