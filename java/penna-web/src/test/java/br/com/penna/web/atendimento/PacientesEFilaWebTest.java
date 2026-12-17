package br.com.penna.web.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.penna.web.atendimento.dados.Escopo;
import br.com.penna.web.atendimento.dados.ListasRepo;
import br.com.penna.web.atendimento.dados.ListasRepo.Lista;
import br.com.penna.web.atendimento.dados.TiposTratamentoRepo;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Pacientes e fila por HTTP real: cadastro, busca, isolamento entre setores, encaminhamento e ações (dados inventados). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PacientesEFilaWebTest {

    private static final String SENHA = "senha-segura-1";
    private static final String CPF_A = "52998224725";
    private static final String CPF_B = "11144477735";
    private static final String CPF_C = "39053344705";

    @TempDir
    static Path temp;

    @Value("${local.server.port}")
    private int porta;

    @Autowired
    private Usuarios usuarios;

    @Autowired
    private Escrita escrita;

    @Autowired
    private ListasRepo listas;

    @Autowired
    private TiposTratamentoRepo tipos;

    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NEVER).build();

    private int tipoFisio;
    private int diagnosticoFisio;
    private int motivoFisio;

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

    private final class Navegador {
        private final Map<String, String> cookies = new HashMap<>();

        HttpResponse<String> get(String caminho) throws Exception {
            return enviar(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta + caminho)).GET());
        }

        HttpResponse<String> post(String caminho, String... pares) throws Exception {
            StringBuilder corpo = new StringBuilder();
            for (int i = 0; i < pares.length; i += 2) {
                corpo.append(corpo.length() == 0 ? "" : "&").append(URLEncoder.encode(pares[i], StandardCharsets.UTF_8))
                        .append('=').append(URLEncoder.encode(pares[i + 1], StandardCharsets.UTF_8));
            }
            return enviar(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta + caminho))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .header("Origin", "http://127.0.0.1:" + porta).POST(HttpRequest.BodyPublishers.ofString(corpo.toString())));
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
    }

    private int setor(String slug) {
        return escrita.jdbc().sql("SELECT id FROM atendimento.setor WHERE slug = :s").param("s", slug).query(Integer.class)
                .single();
    }

    private Navegador entrarComo(String login, String perfil, String setor) throws Exception {
        usuarios.criar(login, "Pessoa " + login, SENHA, "digitador", "apac", "sistema");
        int id = escrita.jdbc().sql("SELECT id FROM usuario WHERE login = :l").param("l", login).query(Integer.class).single();
        escrita.jdbc().sql("INSERT INTO atendimento.perfil_usuario (usuario_id, perfil, setor_id) VALUES (:u, :p, :s)")
                .param("u", id).param("p", perfil).param("s", setor(setor)).update();
        Navegador n = new Navegador();
        assertThat(n.post("/atendimento/entrar", "login", login, "senha", SENHA).statusCode()).isEqualTo(302);
        return n;
    }

    @BeforeEach
    void listasDoSetor() {
        Escopo fisio = Escopo.setor(setor("fisioterapia"));
        if (tipos.listar(fisio, false).isEmpty()) {
            tipos.criar(fisio, "Ortopedia", "#0e8c7f", 1);
            tipos.criar(fisio, "Respiratória", "#2563eb", 2);
            listas.criar(fisio, Lista.DIAGNOSTICO, "Lombalgia");
            listas.criar(fisio, Lista.MOTIVO_SAIDA, "Concluiu o tratamento");
        }
        tipoFisio = tipos.listar(fisio, false).get(0).id();
        diagnosticoFisio = listas.listar(fisio, Lista.DIAGNOSTICO, false).get(0).id();
        motivoFisio = listas.listar(fisio, Lista.MOTIVO_SAIDA, false).get(0).id();
    }

    private static String idDoRedirecionamento(HttpResponse<?> r) {
        Matcher m = Pattern.compile("/atendimento/pacientes/(\\d+)").matcher(r.headers().firstValue("Location").orElse(""));
        assertThat(m.find()).as("Location: " + r.headers().firstValue("Location")).isTrue();
        return m.group(1);
    }

    private HttpResponse<String> cadastrar(Navegador n, String nome, String cpf) throws Exception {
        return n.post("/atendimento/pacientes/novo", "nome", nome, "data_nascimento", "1960-05-01", "sexo", "F", "telefone",
                "22999990000", "cpf", cpf, "bairro", "Centro");
    }

    // ------------------------------------------------------------------ testes

    @Test
    void cadastraPacienteValidaDocumentoEBloqueiaRepetido() throws Exception {
        Navegador n = entrarComo("func1", "FUNCIONARIO", "fisioterapia");

        HttpResponse<String> incompleto = n.post("/atendimento/pacientes/novo", "nome", "Ana Sem Dados");
        assertThat(incompleto.statusCode()).isEqualTo(200);
        assertThat(incompleto.body()).contains("Informe a data de nascimento.").contains("Informe o CPF ou o Cartão SUS.");

        HttpResponse<String> invalido = cadastrar(n, "Ana Cpf Errado", "11111111111");
        assertThat(invalido.body()).contains("CPF inválido.");

        HttpResponse<String> certo = cadastrar(n, "Maria da Silva Teste", CPF_A);
        assertThat(certo.statusCode()).isEqualTo(302);
        String id = idDoRedirecionamento(certo);
        HttpResponse<String> ficha = n.get("/atendimento/pacientes/" + id + "?aviso=cadastrado");
        assertThat(ficha.statusCode()).isEqualTo(200);
        assertThat(ficha.body()).contains("Maria da Silva Teste").contains("529.982.247-25").contains("Paciente cadastrado")
                .contains("Centro");

        HttpResponse<String> repetido = cadastrar(n, "Outra Maria", CPF_A);
        assertThat(repetido.statusCode()).isEqualTo(200);
        assertThat(repetido.body()).contains("Já existe um paciente com este documento: Maria da Silva Teste");
    }

    @Test
    void listaEBuscaMostramSoOSetorDaPessoaEMascaramOCpf() throws Exception {
        Navegador fisio = entrarComo("func2", "FUNCIONARIO", "fisioterapia");
        Navegador ci = entrarComo("func3", "FUNCIONARIO", "ci");
        String idFisio = idDoRedirecionamento(cadastrar(fisio, "Joana Isolada Fisio", CPF_B));
        String idCi = idDoRedirecionamento(cadastrar(ci, "Pedro Isolado Ci", CPF_C));

        String listaFisio = fisio.get("/atendimento/pacientes").body();
        assertThat(listaFisio).contains("Joana Isolada Fisio").doesNotContain("Pedro Isolado Ci").contains("***.444.777-**")
                .doesNotContain(CPF_B);
        assertThat(fisio.get("/atendimento/pacientes?q=isolada").body()).contains("Joana Isolada Fisio");
        assertThat(fisio.get("/atendimento/pacientes?q=" + CPF_C).body()).doesNotContain("Pedro");

        assertThat(fisio.get("/atendimento/pacientes/" + idCi).statusCode()).isEqualTo(404);
        assertThat(fisio.get("/atendimento/pacientes/" + idCi + "/editar").statusCode()).isEqualTo(404);
        assertThat(fisio.post("/atendimento/pacientes/" + idCi + "/editar", "nome", "Invasor").statusCode()).isEqualTo(404);
        assertThat(ci.get("/atendimento/pacientes/" + idFisio).statusCode()).isEqualTo(404);
        assertThat(ci.get("/atendimento/pacientes/" + idCi).body()).contains("Pedro Isolado Ci");
    }

    @Test
    void editaERegistraNaLinhaDoTempo() throws Exception {
        Navegador n = entrarComo("func4", "FUNCIONARIO", "fisioterapia");
        String id = idDoRedirecionamento(cadastrar(n, "Carlos Editavel", "12345678909"));
        HttpResponse<String> edicao = n.post("/atendimento/pacientes/" + id + "/editar", "nome", "Carlos Editado",
                "data_nascimento", "1960-05-01", "sexo", "F", "telefone", "22988887777", "cpf", "12345678909");
        assertThat(edicao.statusCode()).isEqualTo(302);
        String ficha = n.get("/atendimento/pacientes/" + id).body();
        assertThat(ficha).contains("Carlos Editado").contains("22988887777").contains("Dados atualizados: nome, telefone");
    }

    @Test
    void soACoordenacaoArquiva() throws Exception {
        Navegador func = entrarComo("func5", "FUNCIONARIO", "fisioterapia");
        Navegador coord = entrarComo("coord5", "COORDENACAO", "fisioterapia");
        String id = idDoRedirecionamento(cadastrar(func, "Paciente Para Arquivar", "52998224725".equals(CPF_A) ? "98765432100" : CPF_A));
        assertThat(func.post("/atendimento/pacientes/" + id + "/arquivar").statusCode()).isEqualTo(403);
        assertThat(func.get("/atendimento/pacientes/" + id).body()).doesNotContain("Arquivar este paciente");
        assertThat(coord.get("/atendimento/pacientes/" + id).body()).contains("Arquivar");
        assertThat(coord.post("/atendimento/pacientes/" + id + "/arquivar").statusCode()).isEqualTo(302);
        assertThat(coord.get("/atendimento/pacientes").body()).doesNotContain("Paciente Para Arquivar");
    }

    @Test
    void encaminhamentoColocaNaFilaEAsAcoesMudamASituacao() throws Exception {
        Navegador n = entrarComo("func6", "FUNCIONARIO", "fisioterapia");

        // sem tratamento nem diagnóstico: erros
        HttpResponse<String> vazio = n.post("/atendimento/encaminhamentos/novo", "p_nome", "Rita Fila", "prioridade", "NORMAL",
                "data_entrega", "2026-12-01");
        assertThat(vazio.statusCode()).isEqualTo(200);
        assertThat(vazio.body()).contains("Escolha pelo menos um tratamento.").contains("Escolha o diagnóstico");

        // cadastra o paciente na hora e registra
        HttpResponse<String> ok = n.post("/atendimento/encaminhamentos/novo", "p_nome", "Rita da Fila Teste",
                "p_data_nascimento", "1970-01-02", "p_sexo", "F", "p_telefone", "22977776666", "p_cpf", "93541134780",
                "tratamentos", String.valueOf(tipoFisio), "prioridade", "NORMAL", "data_entrega", "2026-12-01",
                "diagnostico", String.valueOf(diagnosticoFisio));
        assertThat(ok.statusCode()).isEqualTo(302);
        String id = idDoRedirecionamento(ok);

        // um urgente que chegou depois passa na frente
        HttpResponse<String> urgente = n.post("/atendimento/encaminhamentos/novo", "p_nome", "Zeca Urgente Teste",
                "p_data_nascimento", "1950-01-02", "p_sexo", "M", "p_telefone", "22966665555", "p_cpf", "86288366757",
                "tratamentos", String.valueOf(tipoFisio), "prioridade", "URGENTE", "data_entrega", "2026-12-10",
                "diagnostico", String.valueOf(diagnosticoFisio));
        assertThat(urgente.statusCode()).isEqualTo(302);

        String fila = n.get("/atendimento/fila?tipo=" + tipoFisio).body();
        assertThat(fila).contains("Rita da Fila Teste").contains("Zeca Urgente Teste");
        assertThat(fila.indexOf("Zeca Urgente Teste")).isLessThan(fila.indexOf("Rita da Fila Teste"));

        String ficha = n.get("/atendimento/pacientes/" + id).body();
        assertThat(ficha).contains("Lombalgia").contains("Aguardando").contains("Entrou na fila de Ortopedia")
                .contains("Encaminhamento recebido");
        Matcher m = Pattern.compile("/atendimento/tratamentos/(\\d+)/acoes").matcher(ficha);
        assertThat(m.find()).isTrue();
        String tratamento = m.group(1);

        HttpResponse<String> janela = n.get("/atendimento/tratamentos/" + tratamento + "/acoes");
        assertThat(janela.statusCode()).isEqualTo(200);
        assertThat(janela.body()).contains("Mudar a situação").contains("Tentei contato");

        // prioridade, contato e atendimento
        assertThat(n.post("/atendimento/tratamentos/" + tratamento + "/prioridade", "prioridade", "URGENTE").statusCode())
                .isEqualTo(302);
        assertThat(n.post("/atendimento/tratamentos/" + tratamento + "/contato", "observacao", "caixa postal").statusCode())
                .isEqualTo(302);
        assertThat(n.post("/atendimento/tratamentos/" + tratamento + "/situacao", "situacao", "ATENDIDO", "data",
                "2026-12-15").statusCode()).isEqualTo(302);
        String depois = n.get("/atendimento/pacientes/" + id).body();
        assertThat(depois).contains("Prioridade alterada de Normal para Urgente").contains("Tentativa de contato sem sucesso")
                .contains("caixa postal").contains("Atendido — Ortopedia");
        assertThat(n.get("/atendimento/fila?tipo=" + tipoFisio).body()).doesNotContain("Rita da Fila Teste")
                .contains("Zeca Urgente Teste");

        // alta com motivo; e volta para a fila recomeça a espera
        n.post("/atendimento/tratamentos/" + tratamento + "/situacao", "situacao", "ALTA", "data", "2026-12-16", "motivo",
                String.valueOf(motivoFisio));
        assertThat(n.get("/atendimento/pacientes/" + id).body()).contains("Alta de Ortopedia — Concluiu o tratamento");
        n.post("/atendimento/tratamentos/" + tratamento + "/situacao", "situacao", "AGUARDANDO", "data", "2026-12-17");
        assertThat(n.get("/atendimento/pacientes/" + id).body()).contains("Recolocado na fila de Ortopedia");
        assertThat(n.get("/atendimento/fila?tipo=" + tipoFisio).body()).contains("Rita da Fila Teste");
    }

    @Test
    void tratamentoEFilaDeOutroSetorNaoSaoAlcancados() throws Exception {
        Navegador fisio = entrarComo("func7", "FUNCIONARIO", "fisioterapia");
        Navegador ci = entrarComo("func8", "FUNCIONARIO", "ci");
        String id = idDoRedirecionamento(fisio.post("/atendimento/encaminhamentos/novo", "p_nome", "Lia Isolada Fila",
                "p_data_nascimento", "1980-03-04", "p_sexo", "F", "p_telefone", "22955554444", "p_cpf", "71428793860",
                "tratamentos", String.valueOf(tipoFisio), "prioridade", "NORMAL", "data_entrega", "2026-12-02",
                "diagnostico", String.valueOf(diagnosticoFisio)));
        Matcher m = Pattern.compile("/atendimento/tratamentos/(\\d+)/acoes").matcher(fisio.get("/atendimento/pacientes/" + id).body());
        assertThat(m.find()).isTrue();
        String tratamento = m.group(1);

        assertThat(ci.get("/atendimento/tratamentos/" + tratamento + "/acoes").statusCode()).isEqualTo(404);
        assertThat(ci.post("/atendimento/tratamentos/" + tratamento + "/situacao", "situacao", "ALTA").statusCode())
                .isEqualTo(404);
        assertThat(ci.get("/atendimento/fila?tipo=" + tipoFisio).body()).doesNotContain("Lia Isolada Fila");
        // o CI não pode pedir tratamento do setor Fisioterapia para um paciente dele
        String idCi = idDoRedirecionamento(cadastrar(ci, "Beto do Ci", "45317828791"));
        HttpResponse<String> cruzado = ci.post("/atendimento/encaminhamentos/novo", "paciente", idCi, "tratamentos",
                String.valueOf(tipoFisio), "prioridade", "NORMAL", "data_entrega", "2026-12-02", "diagnostico",
                String.valueOf(diagnosticoFisio));
        assertThat(cruzado.statusCode()).isEqualTo(404);
    }

    @Test
    void administradorSemSetorEscolhidoNaoCadastra() throws Exception {
        usuarios.criar("adm9", "Administrador Nove", SENHA, "administrador", "", "sistema");
        Navegador n = new Navegador();
        n.post("/atendimento/entrar", "login", "adm9", "senha", SENHA);
        HttpResponse<String> r = cadastrar(n, "Paciente Sem Setor", CPF_A);
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.body()).contains("Escolha um setor");
        n.post("/atendimento/setor", "setor", String.valueOf(setor("ci")));
        assertThat(cadastrar(n, "Paciente Do Ci Pelo Admin", "04683310000").statusCode()).isIn(200, 302);
    }

    @Test
    void semLoginAsTelasNovasPedemEntrada() throws Exception {
        Navegador n = new Navegador();
        for (String caminho : new String[] {"/atendimento/pacientes", "/atendimento/fila", "/atendimento/encaminhamentos/novo",
            "/atendimento/pacientes/1"}) {
            HttpResponse<String> r = n.get(caminho);
            assertThat(r.statusCode()).as(caminho).isEqualTo(302);
            assertThat(r.headers().firstValue("Location").orElse("")).endsWith("/atendimento/entrar");
        }
    }
}
