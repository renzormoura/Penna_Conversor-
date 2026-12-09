package br.com.penna.web.web;

import br.com.penna.web.ponte.PonteDaSessao;
import br.com.penna.web.servicos.AcessoRecusado;
import br.com.penna.web.servicos.ErroUsuario;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.util.WebUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * As rotas do Penna Web, com o comportamento de {@code criar_app} em {@code ficha/web/servidor.py}.
 *
 * <ul>
 *   <li>{@code GET /healthz}: 200 {@code {"status":"ok"}} ou 503 {@code {"status":"falha"}};</li>
 *   <li>{@code GET /}: a página e o cookie da sessão;</li>
 *   <li>{@code POST /api/enviar}: recebe um arquivo (campo {@code arquivo}) para a sessão logada;</li>
 *   <li>{@code POST /api/{metodo}}: chama um método da lista branca na ponte da sessão;</li>
 *   <li>{@code GET /api/arquivo/{codigo}/{nome}}: baixa um arquivo gerado nesta sessão.</li>
 * </ul>
 *
 * <p>Toda chamada da API exige o cabeçalho {@code x-penna: 1} (a página manda; um formulário de outro site não
 * consegue), e o cookie da sessão é {@code HttpOnly}, {@code SameSite=Strict} e, salvo {@code PENNA_COOKIE_SEGURO=0},
 * {@code Secure}. Os pedidos já rodam numa thread de trabalho do Tomcat; a ponte faz um pedido por sessão de cada vez.
 */
@RestController
public class ControladorDaFicha {

    /** O nome do cookie da sessão. */
    public static final String COOKIE = "penna_sessao";
    /** O cabeçalho que a página manda em toda chamada (barra formulários de outros sites). */
    public static final String CABECALHO_DA_PAGINA = "x-penna";
    /** O maior corpo JSON aceito em {@code /api/{metodo}}. */
    public static final int LIMITE_CORPO_JSON = 5 * 1024 * 1024;

    static final String PRECISA_ENTRAR = "Entre com o seu login primeiro.";
    static final String NAO_RECEBEU = "Não foi possível receber o arquivo.";

    private static final Logger LOG = LoggerFactory.getLogger("penna.web");
    private static final Set<String> TROCAM_O_CODIGO = Set.of("entrar", "criar_administrador");
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS)
            .build();

    private final Sessoes sessoes;
    private final ListaBranca listaBranca;
    private final Saude saude;
    private final ConfiguracaoWeb configuracao;
    private final String paginaHtml;

    public ControladorDaFicha(Sessoes sessoes, ListaBranca listaBranca, Saude saude, ConfiguracaoWeb configuracao) {
        this.sessoes = sessoes;
        this.listaBranca = listaBranca;
        this.saude = saude;
        this.configuracao = configuracao;
        this.paginaHtml = Pagina.montar();
    }

    // ------------------------------------------------------------------ apoio

    private ResponseCookie cookie(String codigo) {
        return ResponseCookie.from(COOKIE, codigo).httpOnly(true).sameSite("Strict").secure(configuracao.cookieSeguro())
                .path("/").build();         // sem Max-Age: cookie de sessão do navegador
    }

    private static String codigoDoPedido(HttpServletRequest pedido) {
        String codigo = null;
        Cookie[] cookies = pedido.getCookies();
        if (cookies != null) {
            for (Cookie c : cookies) {
                if (COOKIE.equals(c.getName())) {
                    codigo = c.getValue();          // como o Starlette: vale o último cookie com o nome
                }
            }
        }
        return codigo;
    }

    private static void exigirPagina(HttpServletRequest pedido) {
        if (!"1".equals(pedido.getHeader(CABECALHO_DA_PAGINA))) {
            throw new ErroHttp(403, "Chamada recusada.");
        }
    }

    /** A verdade do Python ({@code resultado.get("ok")} num {@code if}). */
    static boolean verdadeiro(Object valor) {
        if (valor == null) {
            return false;
        }
        if (valor instanceof Boolean b) {
            return b;
        }
        if (valor instanceof Number n) {
            return n.doubleValue() != 0;
        }
        if (valor instanceof CharSequence s) {
            return !s.isEmpty();
        }
        if (valor instanceof java.util.Collection<?> c) {
            return !c.isEmpty();
        }
        if (valor instanceof Map<?, ?> m) {
            return !m.isEmpty();
        }
        return true;
    }

    // ------------------------------------------------------------------ rotas

    @GetMapping("/healthz")
    public ResponseEntity<Map<String, String>> saude() {
        boolean ok = false;
        try {
            ok = saude.saudavel();
        } catch (RuntimeException e) { // permitido: IllegalCatch - qualquer falha do banco = não saudável (BLE001 do Python)
            LOG.error("banco indisponível", e);
        }
        return ResponseEntity.status(ok ? 200 : 503).body(Map.of("status", ok ? "ok" : "falha"));
    }

    @GetMapping("/")
    public ResponseEntity<String> inicio(HttpServletRequest pedido) {
        Sessoes.Obtida obtida = sessoes.obter(codigoDoPedido(pedido));
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie(obtida.codigo()).toString())
                .contentType(new MediaType("text", "html", StandardCharsets.UTF_8))
                .body(paginaHtml);
    }

    @PostMapping("/api/enviar")
    public ResponseEntity<Map<String, Object>> enviar(HttpServletRequest pedido) {
        exigirPagina(pedido);
        PonteDaSessao ponte = sessoes.obter(codigoDoPedido(pedido)).sessao().ponte();
        if (!ponte.entrou()) {
            throw new ErroHttp(401, PRECISA_ENTRAR);
        }
        long limite = configuracao.limiteEnvioBytes();
        MultipartFile arquivo;
        try {
            MultipartHttpServletRequest multipart = WebUtils.getNativeRequest(pedido, MultipartHttpServletRequest.class);
            arquivo = multipart == null ? null : multipart.getFile("arquivo");
        } catch (MaxUploadSizeExceededException e) {
            return ResponseEntity.ok(erro("Arquivo grande demais (o limite é " + limite / (1024 * 1024) + " MB)."));
        } catch (MultipartException e) {
            throw new ErroHttp(400, "There was an error parsing the body");
        }
        if (arquivo == null) {
            return ResponseEntity.status(422).body(faltaOArquivo());
        }
        String nome = arquivo.getOriginalFilename();
        Map<String, Object> recebido;
        try (InputStream origem = arquivo.getInputStream()) {
            recebido = ponte.receber(nome == null || nome.isEmpty() ? "arquivo" : nome, origem, limite);
        } catch (ErroUsuario | AcessoRecusado e) {
            return ResponseEntity.ok(erro(e.getMessage()));
        } catch (IOException | RuntimeException e) { // permitido: IllegalCatch - erro previsto vira mensagem; o resto, mensagem genérica
            LOG.warn("envio de arquivo falhou", e);
            return ResponseEntity.ok(erro(NAO_RECEBEU));
        }
        Map<String, Object> resposta = new LinkedHashMap<>();
        resposta.put("ok", true);
        resposta.putAll(recebido);
        return ResponseEntity.ok(resposta);
    }

    /** O 422 do FastAPI quando falta o campo {@code arquivo} (validação do {@code File(...)}). */
    private static Map<String, Object> faltaOArquivo() {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("type", "missing");
        item.put("loc", List.of("body", "arquivo"));
        item.put("msg", "Field required");
        item.put("input", null);
        return Map.of("detail", List.of(item));
    }

    private static Map<String, Object> erro(String texto) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", false);
        m.put("erro", texto);
        return m;
    }

    @PostMapping("/api/{metodo}")
    public ResponseEntity<Map<String, Object>> chamar(@PathVariable("metodo") String metodo, HttpServletRequest pedido)
            throws IOException {
        exigirPagina(pedido);
        if (!listaBranca.metodos().contains(metodo)) {
            throw new ErroHttp(404, "Chamada desconhecida.");
        }
        if (pedido.getContentLengthLong() > LIMITE_CORPO_JSON) {
            throw new ErroHttp(413, "Pedido grande demais.");
        }
        byte[] corpo = pedido.getInputStream().readNBytes(LIMITE_CORPO_JSON + 1);
        if (corpo.length > LIMITE_CORPO_JSON) {
            throw new ErroHttp(413, "Pedido grande demais.");
        }
        List<Object> argumentos = argumentos(corpo);
        Sessoes.Obtida obtida = sessoes.obter(codigoDoPedido(pedido));
        String codigo = obtida.codigo();
        Map<String, Object> resultado = obtida.sessao().ponte().chamar(metodo, argumentos);
        boolean trocouSemSessao = false;
        if (TROCAM_O_CODIGO.contains(metodo) && verdadeiro(resultado.get("ok"))) {
            String novo = sessoes.trocarCodigo(codigo);
            trocouSemSessao = novo.equals(codigo);
            codigo = novo;
        }
        if ("sair".equals(metodo)) {
            sessoes.encerrar(codigo);
            codigo = sessoes.obter(null).codigo();
        }
        if (trocouSemSessao) {
            // duplo clique em "Entrar": a outra chamada já trocou o código; não regrava um código que já morreu
            return ResponseEntity.ok().body(resultado);
        }
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie(codigo).toString()).body(resultado);
    }

    /** {@code corpo.get("args", [])} se o corpo for um objeto JSON; outro JSON = sem argumentos; o resto = 400. */
    static List<Object> argumentos(byte[] corpo) {
        Object lido;
        try {
            lido = JSON.readValue(corpo, Object.class);
        } catch (JacksonException e) {
            throw new ErroHttp(400, "Pedido inválido.");
        }
        if (!(lido instanceof Map<?, ?> objeto)) {
            return new ArrayList<>();
        }
        if (!objeto.containsKey("args")) {
            return new ArrayList<>();
        }
        if (!(objeto.get("args") instanceof List<?> lista)) {
            throw new ErroHttp(400, "Pedido inválido.");
        }
        return new ArrayList<>(lista);
    }

    @GetMapping("/api/arquivo/{codigo}/{nome}")
    public ResponseEntity<Resource> baixar(@PathVariable("codigo") String codigo, @PathVariable("nome") String nome,
            HttpServletRequest pedido) {
        PonteDaSessao ponte = sessoes.obter(codigoDoPedido(pedido)).sessao().ponte();
        if (!ponte.entrou()) {
            throw new ErroHttp(401, PRECISA_ENTRAR);
        }
        Optional<Path> caminho = ponte.arquivoGerado(codigo);
        if (caminho.isEmpty()) {
            throw new ErroHttp(404, "Arquivo não encontrado (ele some quando a sessão termina).");
        }
        Path arquivo = caminho.get();
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposicao(arquivo.getFileName().toString()))
                .body(new FileSystemResource(arquivo));
    }

    /** O {@code Content-Disposition} do {@code FileResponse} do Starlette ({@code urllib.parse.quote} do nome). */
    static String disposicao(String nome) {
        StringBuilder citado = new StringBuilder();
        for (byte b : nome.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            boolean livre = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9'
                    || c == '_' || c == '.' || c == '-' || c == '~' || c == '/';
            if (livre) {
                citado.append((char) c);
            } else {
                citado.append('%').append(String.format("%02X", c));
            }
        }
        String q = citado.toString();
        return q.equals(nome) ? "attachment; filename=\"" + nome + "\"" : "attachment; filename*=utf-8''" + q;
    }
}
