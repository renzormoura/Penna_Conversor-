package br.com.penna.web.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.penna.web.dados.Escrita;
import br.com.penna.web.dados.PostgresDeTeste;
import br.com.penna.web.servicos.Usuarios;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** As telas do Atendimento por HTTP real: entrada, perfis e o que cada um enxerga (usuários e senhas inventados). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AtendimentoWebTest {

    private static final String SENHA = "senha-segura-1";

    @TempDir
    static Path temp;

    @Value("${local.server.port}")
    private int porta;

    @Autowired
    private Usuarios usuarios;

    @Autowired
    private Escrita escrita;

    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NEVER).build();

    @DynamicPropertySource
    static void propriedades(DynamicPropertyRegistry registro) {
        PGSimpleDataSource d = PostgresDeTeste.novoBanco();
        String url = "postgresql://" + URLEncoder.encode(d.getUser(), StandardCharsets.UTF_8) + ":"
                + URLEncoder.encode(d.getPassword(), StandardCharsets.UTF_8) + "@" + d.getServerNames()[0] + ":"
                + d.getPortNumbers()[0] + "/" + d.getDatabaseName();
        registro.add("PENNA_DATABASE_URL", () -> url);
        registro.add("PENNA_COOKIE_SEGURO", () -> "0");
        registro.add("PENNA_TEMP", () -> temp.resolve("sessoes").toString());
        registro.add("PENNA_APP_DIR", () -> raiz().toString());
        registro.add("PENNA_CONFIG_DIR", () -> temp.resolve("config").toString());
        registro.add("PENNA_DADOS", () -> temp.resolve("dados").toString());
        registro.add("PENNA_APAC_DIR", () -> temp.resolve("sem-apac").toString());
    }

    private static Path raiz() {
        Path r = Path.of("").toAbsolutePath();
        while (!Files.isDirectory(r.resolve("paridade"))) {
            r = r.getParent();
        }
        return r;
    }

    // ------------------------------------------------------------------ apoio

    /** Um navegador de mentira: guarda os cookies. */
    private final class Navegador {
        private final Map<String, String> cookies = new HashMap<>();
        boolean daPaginaComOrigemNula;

        HttpResponse<String> get(String caminho) throws Exception {
            return enviar(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta + caminho)).GET());
        }

        HttpResponse<String> post(String caminho, String corpo, boolean daPagina) throws Exception {
            HttpRequest.Builder p = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta + caminho))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(corpo));
            if (daPagina) {
                p.header("Origin", "http://127.0.0.1:" + porta);
            }
            if (daPaginaComOrigemNula) {
                p.header("Origin", "null").header("Sec-Fetch-Site", "same-origin");   // o que o navegador manda com no-referrer
            }
            return enviar(p);
        }

        private HttpResponse<String> enviar(HttpRequest.Builder p) throws Exception {
            if (!cookies.isEmpty()) {
                StringBuilder c = new StringBuilder();
                cookies.forEach((k, v) -> c.append(c.length() == 0 ? "" : "; ").append(k).append('=').append(v));
                p.header("Cookie", c.toString());
            }
            HttpResponse<String> r = http.send(p.build(), HttpResponse.BodyHandlers.ofString());
            for (String linha : r.headers().allValues("Set-Cookie")) {
                String par = linha.substring(0, linha.indexOf(';') < 0 ? linha.length() : linha.indexOf(';'));
                cookies.put(par.substring(0, par.indexOf('=')), par.substring(par.indexOf('=') + 1));
            }
            return r;
        }

        HttpResponse<String> entrar(String login, String senha) throws Exception {
            return post("/atendimento/entrar", "login=" + login + "&senha=" + senha, true);
        }
    }

    private static String local(HttpResponse<?> r) {
        return r.headers().firstValue("Location").orElse("");
    }

    private int setor(String slug) {
        return escrita.jdbc().sql("SELECT id FROM atendimento.setor WHERE slug = :s").param("s", slug).query(Integer.class)
                .single();
    }

    /** Cria um usuário do Penna (digitador) já com perfil de atendimento no setor. */
    private void criarComPerfil(String login, String perfil, String setor) {
        usuarios.criar(login, "Pessoa " + login, SENHA, "digitador", "apac", "sistema");
        int id = escrita.jdbc().sql("SELECT id FROM usuario WHERE login = :l").param("l", login).query(Integer.class).single();
        escrita.jdbc().sql("INSERT INTO atendimento.perfil_usuario (usuario_id, perfil, setor_id) VALUES (:u, :p, :s)")
                .param("u", id).param("p", perfil).param("s", setor(setor)).update();
    }

    // ------------------------------------------------------------------ testes

    @Test
    void semLoginVaiParaATelaDeEntrada() throws Exception {
        Navegador n = new Navegador();
        HttpResponse<String> r = n.get("/atendimento");
        assertThat(r.statusCode()).isEqualTo(302);
        assertThat(local(r)).endsWith("/atendimento/entrar");

        HttpResponse<String> entrada = n.get("/atendimento/entrar");
        assertThat(entrada.statusCode()).isEqualTo(200);
        assertThat(entrada.body()).contains("Secretaria de Saúde de Mendes").contains("name=\"senha\"");
    }

    @Test
    void entrarExigeAOrigemDaPaginaESenhaCerta() throws Exception {
        usuarios.criar("adm1", "Administrador", SENHA, "administrador", "", "sistema");
        Navegador n = new Navegador();
        assertThat(n.post("/atendimento/entrar", "login=adm1&senha=" + SENHA, false).statusCode()).isEqualTo(403);
        HttpResponse<String> errada = n.entrar("adm1", "senha-errada-9");
        assertThat(errada.statusCode()).isEqualTo(200);
        assertThat(errada.body()).contains("Login ou senha incorretos.");
        HttpResponse<String> certa = n.entrar("adm1", SENHA);
        assertThat(certa.statusCode()).isEqualTo(302);
        // o faturamento trabalha no Penna
        assertThat(local(certa)).endsWith("/?penna");
    }

    @Test
    void formularioDoNavegadorComOrigemNulaEntraSeForDoMesmoSite() throws Exception {
        usuarios.criar("adm3", "Administrador Tres", SENHA, "administrador", "", "sistema");
        Navegador n = new Navegador();
        n.daPaginaComOrigemNula = true;
        HttpResponse<String> r = n.post("/atendimento/entrar", "login=adm3&senha=" + SENHA, false);
        assertThat(r.statusCode()).isEqualTo(302);
        // de outro site o navegador diz cross-site: recusado
        HttpResponse<String> fora = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta
                + "/atendimento/entrar")).header("Content-Type", "application/x-www-form-urlencoded")
                .header("Origin", "null").header("Sec-Fetch-Site", "cross-site")
                .POST(HttpRequest.BodyPublishers.ofString("login=adm3&senha=" + SENHA)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(fora.statusCode()).isEqualTo(403);
    }

    @Test
    void administradorDoPennaEscolheOSetorEVeAMarcaMudar() throws Exception {
        usuarios.criar("adm2", "Administrador Dois", SENHA, "administrador", "", "sistema");
        Navegador n = new Navegador();
        n.entrar("adm2", SENHA);

        HttpResponse<String> todos = n.get("/atendimento");
        assertThat(todos.statusCode()).isEqualTo(200);
        assertThat(todos.body()).contains("Todos os setores").contains("seletor-setor").contains(">Penna<");

        assertThat(n.post("/atendimento/setor", "setor=" + setor("ci"), true).statusCode()).isEqualTo(302);
        HttpResponse<String> ci = n.get("/atendimento");
        assertThat(ci.body()).contains("Penna CI").contains("seletor-setor");

        n.post("/atendimento/setor", "setor=999999", true);
        assertThat(n.get("/atendimento").body()).contains("Você está vendo");
        assertThat(n.post("/atendimento/setor", "setor=" + setor("ci"), false).statusCode()).isEqualTo(403);
    }

    @Test
    void coordenacaoFicaNoProprioSetorMesmoPedindoOutro() throws Exception {
        criarComPerfil("coord1", "COORDENACAO", "fisioterapia");
        Navegador n = new Navegador();
        n.entrar("coord1", SENHA);

        HttpResponse<String> inicio = n.get("/atendimento");
        assertThat(inicio.statusCode()).isEqualTo(200);
        assertThat(inicio.body()).contains("Penna Fisioterapia").contains("fv-setor-etiqueta")
                .doesNotContain("seletor-setor");

        n.post("/atendimento/setor", "setor=" + setor("ci"), true);
        assertThat(n.get("/atendimento").body()).contains("Penna Fisioterapia").doesNotContain("Penna CI");
    }

    @Test
    void quemSoDigitaNoPennaEntraComoFuncionarioDoCeof() throws Exception {
        usuarios.criar("digitador9", "Digitador", SENHA, "digitador", "ceof", "sistema");
        Navegador n = new Navegador();
        assertThat(local(n.entrar("digitador9", SENHA))).endsWith("/atendimento");
        assertThat(n.get("/atendimento").body()).contains("CEOF").contains("Voltar ao Penna")
                .doesNotContain("/atendimento/auditoria").doesNotContain("/atendimento/usuarios");
        assertThat(n.get("/atendimento/usuarios").statusCode()).isEqualTo(403);
    }

    private Navegador logado(String login) throws Exception {
        Navegador n = new Navegador();
        assertThat(n.entrar(login, SENHA).statusCode()).isEqualTo(302);
        return n;
    }

    private int novaConta(Navegador n, String tipo, String login, String setor) throws Exception {
        return n.post("/atendimento/usuarios/novo", "tipo=" + tipo + "&setor=" + setor + "&login=" + login + "&nome=Nome+"
                + login + "&senha=" + SENHA, true).statusCode();
    }

    private int idDe(String login) {
        return escrita.jdbc().sql("SELECT id FROM usuario WHERE login = :l").param("l", login).query(Integer.class)
                .single();
    }

    @Test
    void faturamentoCadastraEMasterSoOlha() throws Exception {
        usuarios.criar("fat1", "Fatura Um", SENHA, "administrador", "", "sistema");
        usuarios.criar("mestre1", "Mestre Um", SENHA, "master", "", "sistema");
        Navegador fat = logado("fat1");
        String ci = String.valueOf(setor("ci"));
        assertThat(novaConta(fat, "COORDENACAO", "novacoord", ci)).isEqualTo(200);
        assertThat(novaConta(fat, "FUNCIONARIO", "novofunc", ci)).isEqualTo(200);
        assertThat(novaConta(fat, "FATURAMENTO", "novofat", "")).isEqualTo(200);
        assertThat(novaConta(fat, "MASTER", "novomestre", "")).isEqualTo(200);
        assertThat(fat.get("/atendimento/usuarios").body()).contains("Nome novacoord").contains("Nome novofunc")
                .contains("Nome novofat").doesNotContain("Nome novomestre");
        // o faturamento não mexe no master nem agenda nada
        assertThat(fat.post("/atendimento/usuarios/" + idDe("mestre1") + "/ativo", "ativo=false", true).statusCode())
                .isEqualTo(403);
        assertThat(fat.post("/atendimento/encaminhamentos", "x=1", true).statusCode()).isEqualTo(403);

        Navegador master = logado("mestre1");
        assertThat(master.get("/atendimento/auditoria").statusCode()).isEqualTo(200);
        assertThat(master.get("/atendimento/usuarios").statusCode()).isEqualTo(200);
        assertThat(novaConta(master, "FUNCIONARIO", "naopode", ci)).isEqualTo(403);
        assertThat(master.post("/atendimento/encaminhamentos", "x=1", true).statusCode()).isEqualTo(403);
    }

    @Test
    void oAdministradorEscondidoNaoApareceParaNinguem() throws Exception {
        usuarios.criar("fat2", "Fatura Dois", SENHA, "administrador", "", "sistema");
        usuarios.criarOculto("sombra", "Pessoa Sombra", SENHA);
        Navegador sombra = logado("sombra");
        // o que ele faz pelas telas também não aparece para os outros
        assertThat(novaConta(sombra, "FATURAMENTO", "feito", "")).isEqualTo(200);
        assertThat(sombra.get("/atendimento/usuarios").body()).contains("Pessoa Sombra");
        assertThat(sombra.get("/atendimento/auditoria?origem=penna").body()).contains("Pessoa Sombra");
        Navegador fat = logado("fat2");
        for (String caminho : new String[] {"/atendimento/usuarios", "/atendimento/auditoria",
            "/atendimento/auditoria?origem=penna"}) {
            assertThat(fat.get(caminho).body()).contains("Fatura Dois").doesNotContain("Sombra")
                    .doesNotContain("sombra");
        }
        int id = idDe("sombra");
        assertThat(fat.post("/atendimento/usuarios/" + id + "/ativo", "ativo=false", true).statusCode()).isEqualTo(404);
        assertThat(fat.post("/atendimento/usuarios/" + id + "/senha", "senha=outra-senha-9", true).statusCode())
                .isEqualTo(404);
        assertThat(usuarios.listar()).extracting(u -> u.get("login")).doesNotContain("sombra");
    }

    @Test
    void ascoresDoVisualSaoServidas() throws Exception {
        Navegador n = new Navegador();
        HttpResponse<String> css = n.get("/atendimento/estatico/atendimento.css");
        assertThat(css.statusCode()).isEqualTo(200);
        assertThat(css.body()).contains("--fv-primaria");
    }
}
