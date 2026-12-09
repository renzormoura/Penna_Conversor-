package br.com.penna.web.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

/**
 * A camada HTTP com uma ponte de mentira (sem banco): o que {@code tests_ficha/test_web.py} cobre de sessão, acesso,
 * envio e download, mais os casos de borda de {@code ficha/web/servidor.py}.
 */
class ControladorDaFichaTest {

    static final Set<String> METODOS = Set.of("entrar", "criar_administrador", "estado", "sair", "gerar", "explodir",
            "usuarios");
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final long MINUTO = Duration.ofMinutes(1).toNanos();

    @TempDir
    Path temp;

    private final List<PonteFalsa> pontes = new CopyOnWriteArrayList<>();
    private final AtomicLong relogio = new AtomicLong(1_000_000_000L);
    private final AtomicReference<Object> saude = new AtomicReference<>(Boolean.TRUE);
    private ConfiguracaoWeb cfg;
    private Sessoes sessoes;
    private MockMvc mvc;

    @BeforeEach
    void montar() {
        cfg = new ConfiguracaoWeb(false, 120, 1, false, temp.resolve("temp"), Optional.empty());
        mvc = montarMvc(cfg);
    }

    private MockMvc montarMvc(ConfiguracaoWeb c) {
        sessoes = new Sessoes(Duration.ofMinutes(c.sessaoMinutos()), c.pastaTemp(), PonteFalsa.fabrica(pontes),
                relogio::get);
        Saude s = () -> {
            Object v = saude.get();
            if (v instanceof RuntimeException e) {
                throw e;
            }
            return (Boolean) v;
        };
        return MockMvcBuilders.standaloneSetup(new ControladorDaFicha(sessoes, () -> METODOS, s, c))
                .setControllerAdvice(new TratadorDeErros())
                .addFilters(new CabecalhosDeSeguranca())
                .build();
    }

    // ------------------------------------------------------------------ apoio

    private MockHttpServletResponse executar(RequestBuilder pedido) throws Exception {
        return mvc.perform(pedido).andReturn().getResponse();
    }

    private MockHttpServletResponse chamar(String metodo, String codigo, Object... args) throws Exception {
        String corpo = JSON.writeValueAsString(Map.of("args", Arrays.asList(args)));
        MockHttpServletRequestBuilder p = post("/api/" + metodo).header("x-penna", "1").contentType("application/json")
                .content(corpo);
        if (codigo != null) {
            p.cookie(new Cookie(ControladorDaFicha.COOKIE, codigo));
        }
        return executar(p);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> json(MockHttpServletResponse r) throws Exception {
        return JSON.readValue(r.getContentAsString(StandardCharsets.UTF_8), Map.class);
    }

    private static String codigo(MockHttpServletResponse r) {
        String cabecalho = r.getHeader("Set-Cookie");
        assertThat(cabecalho).as("Set-Cookie").startsWith(ControladorDaFicha.COOKIE + "=");
        return cabecalho.substring(ControladorDaFicha.COOKIE.length() + 1, cabecalho.indexOf(';'));
    }

    private String entrar(String codigo) throws Exception {
        MockHttpServletResponse r = chamar("entrar", codigo, "adm", PonteFalsa.SENHA);
        assertThat(json(r)).containsEntry("ok", true);
        return codigo(r);
    }

    private String novaSessao() throws Exception {
        return codigo(executar(get("/")));
    }

    private static void temCabecalhos(MockHttpServletResponse r) {
        assertThat(r.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(r.getHeader("X-Frame-Options")).isEqualTo("DENY");
        assertThat(r.getHeader("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(r.getHeader("Cache-Control")).isEqualTo("no-store");
    }

    private static void detalhe(MockHttpServletResponse r, int status, String texto) throws Exception {
        assertThat(r.getStatus()).isEqualTo(status);
        assertThat(json(r)).isEqualTo(Map.of("detail", texto));
        temCabecalhos(r);
    }

    // ------------------------------------------------------------------ saúde e página

    @Test
    void healthzOkEFalha() throws Exception {
        MockHttpServletResponse ok = executar(get("/healthz"));
        assertThat(ok.getStatus()).isEqualTo(200);
        assertThat(json(ok)).isEqualTo(Map.of("status", "ok"));
        temCabecalhos(ok);
        saude.set(Boolean.FALSE);
        MockHttpServletResponse falha = executar(get("/healthz"));
        assertThat(falha.getStatus()).isEqualTo(503);
        assertThat(json(falha)).isEqualTo(Map.of("status", "falha"));
        saude.set(new IllegalStateException("banco caiu"));
        assertThat(executar(get("/healthz")).getStatus()).isEqualTo(503);
        assertThat(sessoes.quantas()).as("o healthz não cria sessão").isZero();
    }

    @Test
    void paginaComCookieECabecalhos() throws Exception {
        MockHttpServletResponse r = executar(get("/"));
        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(r.getContentType()).isEqualTo("text/html;charset=UTF-8");
        assertThat(r.getContentAsString(StandardCharsets.UTF_8)).isEqualTo(Pagina.montar()).contains("Penna Ficha");
        temCabecalhos(r);
        String cookie = r.getHeader("Set-Cookie");
        assertThat(cookie).contains("HttpOnly", "SameSite=Strict", "Path=/").doesNotContain("Secure", "Max-Age",
                "Expires");
        assertThat(codigo(r)).matches("[A-Za-z0-9_-]{43}");
    }

    @Test
    void cookieESeguroPorPadrao() throws Exception {
        mvc = montarMvc(ConfiguracaoWeb.padrao());
        assertThat(executar(get("/")).getHeader("Set-Cookie")).contains("Secure", "HttpOnly", "SameSite=Strict");
    }

    @Test
    void mesmaSessaoComOMesmoCookie() throws Exception {
        String codigo = novaSessao();
        MockHttpServletResponse r = executar(get("/").cookie(new Cookie(ControladorDaFicha.COOKIE, codigo)));
        assertThat(codigo(r)).isEqualTo(codigo);
        assertThat(sessoes.quantas()).isEqualTo(1);
    }

    @Test
    void pastaTemporariaDaSessaoEPrefixoDoCodigoEErrosDeLoginCompartilhados() throws Exception {
        String a = novaSessao();
        novaSessao();
        assertThat(pontes).hasSize(2);
        assertThat(pontes.get(0).pasta).isEqualTo(cfg.pastaTemp().resolve(a.substring(0, 16)));
        assertThat(pontes.get(0).errosDeLogin).isSameAs(pontes.get(1).errosDeLogin);
    }

    // ------------------------------------------------------------------ o que a internet não pode fazer

    @Test
    void chamadaSemOCabecalhoDaPaginaERecusada() throws Exception {
        detalhe(executar(post("/api/estado").contentType("application/json").content("{\"args\":[]}")), 403,
                "Chamada recusada.");
        detalhe(executar(post("/api/estado").header("x-penna", "0").content("{}")), 403, "Chamada recusada.");
        detalhe(executar(multipart("/api/enviar").file(new MockMultipartFile("arquivo", "a.txt", null, new byte[] {1}))),
                403, "Chamada recusada.");
        assertThat(sessoes.quantas()).isZero();
    }

    @Test
    void soMetodosDaListaBranca() throws Exception {
        for (String nome : List.of("_db", "_escolher", "chamar", "encerrar", "receber", "arquivo_gerado", "entrou",
                "inexistente")) {
            detalhe(chamar(nome, null), 404, "Chamada desconhecida.");
        }
        assertThat(sessoes.quantas()).as("nem chega a criar sessão").isZero();
    }

    @Test
    void corpoGrandeDemais() throws Exception {
        byte[] grande = new byte[ControladorDaFicha.LIMITE_CORPO_JSON + 1];
        Arrays.fill(grande, (byte) ' ');
        detalhe(executar(post("/api/estado").header("x-penna", "1").content(grande)), 413, "Pedido grande demais.");
        assertThat(pontes).isEmpty();
    }

    @Test
    void pedidoInvalido() throws Exception {
        for (String corpo : List.of("isto não é json", "", "{\"args\": \"x\"}", "{\"args\": {}}", "{} x", "{\"args\": 1}",
                "{\"args\": null}")) {
            detalhe(executar(post("/api/estado").header("x-penna", "1").content(corpo.getBytes(StandardCharsets.UTF_8))),
                    400, "Pedido inválido.");
        }
    }

    @Test
    void corpoQueNaoEObjetoValeComoSemArgumentos() throws Exception {
        for (String corpo : List.of("[1, 2]", "null", "7", "{\"outro\": 1}")) {
            MockHttpServletResponse r = executar(post("/api/estado").header("x-penna", "1").content(corpo));
            assertThat(r.getStatus()).as(corpo).isEqualTo(200);
            assertThat(json(r)).containsEntry("args", List.of());
        }
    }

    @Test
    void argumentosChegamComOsTiposDoJson() throws Exception {
        MockHttpServletResponse r = executar(post("/api/estado").header("x-penna", "1")
                .content("{\"args\": [1, \"á\", true, null, {\"k\": 2}, [3], 1.5]}".getBytes(StandardCharsets.UTF_8)));
        assertThat(json(r).get("args")).isEqualTo(Arrays.asList(1, "á", true, null, Map.of("k", 2), List.of(3), 1.5));
    }

    @Test
    void falhaInesperadaNaoVazaDetalhe() throws Exception {
        MockHttpServletResponse r = chamar("explodir", null);
        assertThat(r.getStatus()).isEqualTo(500);
        assertThat(r.getContentAsString()).isEqualTo("Internal Server Error");
        temCabecalhos(r);
    }

    // ------------------------------------------------------------------ login, fixação, sair, expiração

    @Test
    void loginErradoNaoTrocaOCodigoECertoTroca() throws Exception {
        String antes = novaSessao();
        MockHttpServletResponse errado = chamar("entrar", antes, "adm", "errada");
        assertThat(json(errado)).containsEntry("ok", false);
        assertThat(codigo(errado)).isEqualTo(antes);
        String depois = entrar(antes);
        assertThat(depois).isNotEqualTo(antes).matches("[A-Za-z0-9_-]{43}");
        assertThat(json(chamar("estado", depois))).containsEntry("usuario", "adm");
    }

    @Test
    void codigoVistoAntesDoLoginNaoServeDepois() throws Exception {
        String antes = novaSessao();
        String depois = entrar(antes);
        MockHttpServletResponse comOAntigo = chamar("estado", antes);
        assertThat(json(comOAntigo).get("usuario")).as("fixação de sessão").isNull();
        assertThat(codigo(comOAntigo)).isNotIn(antes, depois);
        assertThat(json(chamar("estado", depois))).containsEntry("usuario", "adm");
    }

    @Test
    void criarAdministradorTambemTrocaOCodigo() throws Exception {
        String antes = novaSessao();
        MockHttpServletResponse r = chamar("criar_administrador", antes, "novo", PonteFalsa.SENHA, PonteFalsa.SENHA);
        assertThat(json(r)).containsEntry("ok", true);
        assertThat(codigo(r)).isNotEqualTo(antes);
    }

    @Test
    void sessaoDeCadaNavegador() throws Exception {
        String adm = entrar(novaSessao());
        String outra = novaSessao();
        assertThat(json(chamar("estado", outra)).get("usuario")).as("outro navegador não herda o login").isNull();
        assertThat(json(chamar("estado", adm))).containsEntry("usuario", "adm");
    }

    @Test
    void sairDerrubaASessaoEDaUmCodigoNovo() throws Exception {
        String logado = entrar(novaSessao());
        PonteFalsa ponte = pontes.get(0);
        MockHttpServletResponse r = chamar("sair", logado);
        assertThat(json(r)).containsEntry("ok", true);
        String novo = codigo(r);
        assertThat(novo).isNotEqualTo(logado);
        assertThat(ponte.encerrada).as("arquivos da sessão apagados").isTrue();
        assertThat(json(chamar("estado", logado)).get("usuario")).isNull();
        assertThat(json(chamar("estado", novo)).get("usuario")).isNull();
    }

    @Test
    void sessaoSemUsoExpira() throws Exception {
        String logado = entrar(novaSessao());
        relogio.addAndGet(119 * MINUTO);
        assertThat(json(chamar("estado", logado))).containsEntry("usuario", "adm");
        relogio.addAndGet(120 * MINUTO + Duration.ofSeconds(5).toNanos());
        MockHttpServletResponse r = chamar("estado", logado);
        assertThat(json(r).get("usuario")).isNull();
        assertThat(codigo(r)).isNotEqualTo(logado);
        assertThat(pontes.get(0).encerrada).isTrue();
    }

    // ------------------------------------------------------------------ envio e download

    private MockHttpServletResponse enviar(String codigo, String nome, byte[] conteudo) throws Exception {
        var p = multipart("/api/enviar").file(new MockMultipartFile("arquivo", nome, null, conteudo)).header("x-penna", "1");
        if (codigo != null) {
            p.cookie(new Cookie(ControladorDaFicha.COOKIE, codigo));
        }
        return executar(p);
    }

    @Test
    void envioExigeLogin() throws Exception {
        detalhe(enviar(null, "a.txt", new byte[] {'x'}), 401, "Entre com o seu login primeiro.");
        detalhe(enviar(novaSessao(), "a.txt", new byte[] {'x'}), 401, "Entre com o seu login primeiro.");
    }

    @Test
    void envioComLoginPassaOLimiteParaAPonte() throws Exception {
        String logado = entrar(novaSessao());
        MockHttpServletResponse r = enviar(logado, "a.txt", "conteudo".getBytes(StandardCharsets.UTF_8));
        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(json(r)).containsEntry("ok", true).containsEntry("nome", "a.txt").containsKey("codigo");
        assertThat(r.getHeader("Set-Cookie")).as("o envio não mexe no cookie").isNull();
        assertThat(pontes.get(0).ultimoLimite).isEqualTo(1024L * 1024L);
        temCabecalhos(r);
    }

    @Test
    void envioSemNomeViraArquivo() throws Exception {
        String logado = entrar(novaSessao());
        assertThat(json(enviar(logado, "", new byte[] {'x'}))).containsEntry("nome", "arquivo");
    }

    @Test
    void envioGrandeDemaisERecusadoComAMensagemDaPonte() throws Exception {
        String logado = entrar(novaSessao());
        MockHttpServletResponse r = enviar(logado, "grande.txt", new byte[1024 * 1024 + 10]);
        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(json(r)).containsEntry("ok", false);
        assertThat((String) json(r).get("erro")).contains("grande demais");
    }

    @Test
    void soAMensagemDoErroDeUsuarioPassa() throws Exception {
        String logado = entrar(novaSessao());
        assertThat(json(enviar(logado, "recusa.txt", new byte[] {1})))
                .isEqualTo(Map.of("ok", false, "erro", "Arquivo recusado pela ponte."));
        assertThat(json(enviar(logado, "explode.txt", new byte[] {1})))
                .isEqualTo(Map.of("ok", false, "erro", "Não foi possível receber o arquivo."));
    }

    @Test
    void envioSemOCampoArquivo() throws Exception {
        String logado = entrar(novaSessao());
        MockHttpServletResponse r = executar(multipart("/api/enviar")
                .file(new MockMultipartFile("outro", "a.txt", null, new byte[] {1}))
                .header("x-penna", "1").cookie(new Cookie(ControladorDaFicha.COOKIE, logado)));
        assertThat(r.getStatus()).isEqualTo(422);
        assertThat(r.getContentAsString()).contains("\"missing\"", "\"arquivo\"", "Field required");
    }

    @Test
    void downloadSoNaSessaoQueGerouESoLogado() throws Exception {
        String logado = entrar(novaSessao());
        String url = (String) json(chamar("gerar", logado)).get("url");
        MockHttpServletResponse baixado = executar(get(url).cookie(new Cookie(ControladorDaFicha.COOKIE, logado)));
        assertThat(baixado.getStatus()).isEqualTo(200);
        assertThat(baixado.getContentType()).isEqualTo("application/octet-stream");
        assertThat(baixado.getHeader("Content-Disposition")).isEqualTo("attachment; filename*=utf-8''relat%C3%B3rio.xlsx");
        assertThat(baixado.getContentAsString(StandardCharsets.UTF_8)).isEqualTo("conteudo gerado");
        temCabecalhos(baixado);

        detalhe(executar(get(url)), 401, "Entre com o seu login primeiro.");
        String outra = entrar(novaSessao());
        detalhe(executar(get(url).cookie(new Cookie(ControladorDaFicha.COOKIE, outra))), 404,
                "Arquivo não encontrado (ele some quando a sessão termina).");
        detalhe(executar(get("/api/arquivo/naoexiste/x.txt").cookie(new Cookie(ControladorDaFicha.COOKIE, logado))),
                404, "Arquivo não encontrado (ele some quando a sessão termina).");
    }

    @Test
    void downloadComNomeSimplesUsaFilenameEntreAspas() throws Exception {
        String logado = entrar(novaSessao());
        String url = (String) json(chamar("gerar", logado, "LOTE_202606.txt")).get("url");
        assertThat(executar(get(url).cookie(new Cookie(ControladorDaFicha.COOKIE, logado)))
                .getHeader("Content-Disposition")).isEqualTo("attachment; filename=\"LOTE_202606.txt\"");
    }

    // ------------------------------------------------------------------ peças

    @Test
    void verdadeDoPython() {
        assertThat(ControladorDaFicha.verdadeiro(true)).isTrue();
        assertThat(ControladorDaFicha.verdadeiro(1)).isTrue();
        assertThat(ControladorDaFicha.verdadeiro("x")).isTrue();
        assertThat(ControladorDaFicha.verdadeiro(null)).isFalse();
        assertThat(ControladorDaFicha.verdadeiro(false)).isFalse();
        assertThat(ControladorDaFicha.verdadeiro(0)).isFalse();
        assertThat(ControladorDaFicha.verdadeiro("")).isFalse();
        assertThat(ControladorDaFicha.verdadeiro(List.of())).isFalse();
    }

    @Test
    void disposicaoComoOStarlette() {
        assertThat(ControladorDaFicha.disposicao("a b.txt")).isEqualTo("attachment; filename*=utf-8''a%20b.txt");
        assertThat(ControladorDaFicha.disposicao("a-b_c.~1.pdf")).isEqualTo("attachment; filename=\"a-b_c.~1.pdf\"");
    }
}
