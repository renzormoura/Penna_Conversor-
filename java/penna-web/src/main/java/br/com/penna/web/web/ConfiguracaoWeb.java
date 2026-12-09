package br.com.penna.web.web;

import br.com.penna.nucleo.core.ComoPython;
import jakarta.servlet.MultipartConfigElement;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;

/**
 * A configuração do servidor, lida das variáveis de ambiente com os MESMOS nomes do Python ({@code Configuracao} e
 * {@code provedor_do_ambiente} de {@code ficha/web/servidor.py}).
 *
 * <ul>
 *   <li>{@code PENNA_DATABASE_URL}: {@code postgresql://usuario:senha@host:5432/banco} (obrigatória para subir);</li>
 *   <li>{@code PENNA_COOKIE_SEGURO}: tudo menos {@code 0} marca o cookie como "só HTTPS" (padrão {@code 1});</li>
 *   <li>{@code PENNA_SESSAO_MINUTOS}: tempo sem uso até a sessão cair (padrão 120);</li>
 *   <li>{@code PENNA_LIMITE_ENVIO_MB}: tamanho máximo de cada arquivo enviado (padrão 50);</li>
 *   <li>{@code PENNA_PERMITIR_PRIMEIRO_ACESSO}: só {@code 1} liga a tela de criar o primeiro administrador;</li>
 *   <li>{@code PENNA_TEMP}: pasta dos arquivos das sessões (padrão: temporária do sistema + {@code penna_web}).</li>
 * </ul>
 *
 * <p>Como no Python, cada valor passa por {@code strip()} e um número inválido impede a partida.
 *
 * @param banco vazio quando {@code PENNA_DATABASE_URL} não foi definida (a partida recusa: {@link #exigirBanco()})
 */
public record ConfiguracaoWeb(boolean cookieSeguro, int sessaoMinutos, int limiteEnvioMb,
        boolean permitirPrimeiroAcesso, Path pastaTemp, Optional<UrlDoBanco> banco) {

    /** A mensagem do {@code SystemExit} do Python quando falta o banco. */
    public static final String SEM_BANCO = "Defina PENNA_DATABASE_URL (postgresql://...) para o banco do Penna Web.";

    /** Folga do multipart sobre o limite real: o limite exato é conferido pela ponte, com a mensagem do Python. */
    static final long FOLGA_DO_ENVIO = 1024L * 1024L;

    private static final long MEGA = 1024L * 1024L;

    /** Os padrões do Python ({@code Configuracao()} sem argumentos), sem banco. */
    public static ConfiguracaoWeb padrao() {
        return doAmbiente(nome -> null);
    }

    /** {@code Configuracao.do_ambiente()} mais a URL do banco. {@code ambiente} devolve {@code null} se não houver. */
    public static ConfiguracaoWeb doAmbiente(Function<String, String> ambiente) {
        String url = valor(ambiente, "PENNA_DATABASE_URL", "");
        return new ConfiguracaoWeb(
                !"0".equals(valor(ambiente, "PENNA_COOKIE_SEGURO", "1")),
                inteiro(ambiente, "PENNA_SESSAO_MINUTOS", "120"),
                inteiro(ambiente, "PENNA_LIMITE_ENVIO_MB", "50"),
                "1".equals(valor(ambiente, "PENNA_PERMITIR_PRIMEIRO_ACESSO", "0")),
                Path.of(valor(ambiente, "PENNA_TEMP", Path.of(System.getProperty("java.io.tmpdir"), "penna_web")
                        .toString())),
                url.isEmpty() ? Optional.empty() : Optional.of(UrlDoBanco.de(url)));
    }

    /** Lê do ambiente do processo (variável de ambiente; na falta, propriedade {@code -D} de mesmo nome). */
    public static Function<String, String> ambienteDoProcesso() {
        return nome -> {
            String v = System.getenv(nome);
            return v != null ? v : System.getProperty(nome);
        };
    }

    /** A URL do banco, ou a mesma recusa do Python ({@code SystemExit}) quando ela falta. */
    public UrlDoBanco exigirBanco() {
        return banco.orElseThrow(() -> new IllegalStateException(SEM_BANCO));
    }

    /** O limite de cada envio em bytes (o {@code limite} que o Python passa a {@code ponte.receber}). */
    public long limiteEnvioBytes() {
        return limiteEnvioMb * MEGA;
    }

    /**
     * O multipart do servidor: o limite real mais uma folga, para que o arquivo um pouco acima do limite ainda chegue à
     * ponte e receba a mensagem dela. Acima da folga o Tomcat corta e a camada HTTP devolve a mesma mensagem.
     */
    public MultipartConfigElement multipart() {
        long arquivo = limiteEnvioBytes() + FOLGA_DO_ENVIO;
        return new MultipartConfigElement("", arquivo, arquivo + FOLGA_DO_ENVIO, 0);
    }

    private static String valor(Function<String, String> ambiente, String nome, String padrao) {
        String v = ambiente.apply(nome);
        return ComoPython.strip(v == null ? padrao : v);
    }

    private static int inteiro(Function<String, String> ambiente, String nome, String padrao) {
        String v = valor(ambiente, nome, padrao);
        try {
            return Integer.parseInt(v.replace("_", ""));
        } catch (NumberFormatException e) {
            throw new IllegalStateException(nome + " precisa ser um número inteiro (veio \"" + v + "\").", e);
        }
    }

    /**
     * O banco em forma de JDBC. {@code postgresql://usuario:senha@host:porta/banco?opcoes} vira
     * {@code jdbc:postgresql://host:porta/banco?opcoes} mais usuário e senha (com o {@code %xx} decodificado, como o
     * libpq faz). O {@code toString} nunca mostra a senha.
     */
    public record UrlDoBanco(String jdbc, String usuario, String senha) {

        /** Converte a URL do Python. */
        public static UrlDoBanco de(String url) {
            URI uri;
            try {
                uri = new URI(url);
            } catch (java.net.URISyntaxException e) {
                throw new IllegalStateException("PENNA_DATABASE_URL inválida (esperado postgresql://usuario:senha@host:5432/banco).");
            }
            String esquema = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!esquema.equals("postgresql") && !esquema.equals("postgres") || uri.getRawAuthority() == null) {
                throw new IllegalStateException("PENNA_DATABASE_URL inválida (esperado postgresql://usuario:senha@host:5432/banco).");
            }
            String autoridade = uri.getRawAuthority();
            String usuario = null;
            String senha = null;
            int arroba = autoridade.lastIndexOf('@');
            if (arroba >= 0) {
                String info = autoridade.substring(0, arroba);
                autoridade = autoridade.substring(arroba + 1);
                int doisPontos = info.indexOf(':');
                usuario = decodificar(doisPontos >= 0 ? info.substring(0, doisPontos) : info);
                senha = doisPontos >= 0 ? decodificar(info.substring(doisPontos + 1)) : null;
            }
            StringBuilder jdbc = new StringBuilder("jdbc:postgresql://").append(autoridade);
            jdbc.append(uri.getRawPath() == null ? "/" : uri.getRawPath());
            if (uri.getRawQuery() != null) {
                jdbc.append('?').append(uri.getRawQuery());
            }
            return new UrlDoBanco(jdbc.toString(), usuario, senha);
        }

        private static String decodificar(String s) {
            return URLDecoder.decode(s.replace("+", "%2B"), StandardCharsets.UTF_8);
        }

        @Override
        public String toString() {
            return "UrlDoBanco[" + jdbc + ", usuario=" + usuario + "]";
        }
    }
}
