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
import java.time.LocalDate;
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

/** A agenda por HTTP real: agendar, "Atendido", falta, remarcar e quem vê a agenda de quem (dados inventados). */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AgendaWebTest {

    private static final String SENHA = "senha-segura-1";
    private static final String AMANHA = LocalDate.now().plusDays(1).toString();

    private static final String EM_TRES_DIAS = LocalDate.now().plusDays(3).toString();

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

        HttpResponse<String> enviarArquivo(String caminho, String nome, byte[] conteudo) throws Exception {
            String limite = "----teste" + System.nanoTime();
            java.io.ByteArrayOutputStream corpo = new java.io.ByteArrayOutputStream();
            corpo.write(("--" + limite + "\r\nContent-Disposition: form-data; name=\"arquivo\"; filename=\"" + nome
                    + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            corpo.write(conteudo);
            corpo.write(("\r\n--" + limite + "--\r\n").getBytes(StandardCharsets.UTF_8));
            return enviar(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta + caminho))
                    .header("Content-Type", "multipart/form-data; boundary=" + limite)
                    .header("Origin", "http://127.0.0.1:" + porta).POST(HttpRequest.BodyPublishers.ofByteArray(corpo.toByteArray())));
        }

        HttpResponse<byte[]> bytes(String caminho) throws Exception {
            HttpRequest.Builder p = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta + caminho)).GET();
            if (!cookies.isEmpty()) {
                StringBuilder c = new StringBuilder();
                cookies.forEach((k, v) -> c.append(c.length() == 0 ? "" : "; ").append(k).append('=').append(v));
                p.header("Cookie", c.toString());
            }
            return http.send(p.build(), HttpResponse.BodyHandlers.ofByteArray());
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

    private int usuarioId(String login) {
        return escrita.jdbc().sql("SELECT id FROM usuario WHERE login = :l").param("l", login).query(Integer.class).single();
    }

    private Navegador entrarComo(String login, String perfil, String setor) throws Exception {
        usuarios.criar(login, "Pessoa " + login, SENHA, "digitador", "apac", "sistema");
        escrita.jdbc().sql("INSERT INTO atendimento.perfil_usuario (usuario_id, perfil, setor_id) VALUES (:u, :p, :s)")
                .param("u", usuarioId(login)).param("p", perfil).param("s", setor(setor)).update();
        Navegador n = new Navegador();
        assertThat(n.post("/atendimento/entrar", "login", login, "senha", SENHA).statusCode()).isEqualTo(302);
        return n;
    }

    @BeforeEach
    void listasDoSetor() {
        Escopo fisio = Escopo.setor(setor("fisioterapia"));
        if (tipos.listar(fisio, false).isEmpty()) {
            tipos.criar(fisio, "Ortopedia", "#0e8c7f", 1);
            listas.criar(fisio, Lista.DIAGNOSTICO, "Lombalgia");
            listas.criar(fisio, Lista.MOTIVO_SAIDA, "Concluiu o tratamento");
        }
        tipoFisio = tipos.listar(fisio, false).get(0).id();
        diagnosticoFisio = listas.listar(fisio, Lista.DIAGNOSTICO, false).get(0).id();
        motivoFisio = listas.listar(fisio, Lista.MOTIVO_SAIDA, false).get(0).id();
    }

    private static final java.util.concurrent.atomic.AtomicInteger SEQUENCIA = new java.util.concurrent.atomic.AtomicInteger(
            123456);

    /** Um CPF válido e novo a cada chamada (sem repetir entre os testes, que dividem o banco). */
    private static String cpfNovo() {
        String base = String.format("%09d", SEQUENCIA.incrementAndGet());
        StringBuilder cpf = new StringBuilder(base);
        for (int tamanho = 9; tamanho <= 10; tamanho++) {
            int soma = 0;
            for (int i = 0; i < tamanho; i++) {
                soma += (cpf.charAt(i) - '0') * (tamanho + 1 - i);
            }
            cpf.append(soma * 10 % 11 % 10);
        }
        return cpf.toString();
    }

    /** Registra um encaminhamento (cadastrando o paciente) e devolve {idPaciente, idTratamento}. */
    private String[] pacienteNaFila(Navegador n, String nome) throws Exception {
        HttpResponse<String> r = n.post("/atendimento/encaminhamentos/novo", "p_nome", nome, "p_data_nascimento", "1970-01-02",
                "p_sexo", "F", "p_telefone", "22977776666", "p_cpf", cpfNovo(), "tratamentos",
                String.valueOf(tipoFisio), "prioridade", "NORMAL", "data_entrega", "2026-12-01", "diagnostico",
                String.valueOf(diagnosticoFisio));
        Matcher m = Pattern.compile("/atendimento/pacientes/(\\d+)").matcher(r.headers().firstValue("Location").orElse(""));
        assertThat(m.find()).as("Location").isTrue();
        String paciente = m.group(1);
        Matcher t = Pattern.compile("/atendimento/tratamentos/(\\d+)/acoes").matcher(n.get("/atendimento/pacientes/" + paciente).body());
        assertThat(t.find()).isTrue();
        return new String[] {paciente, t.group(1)};
    }

    private static String idDoHorario(String html) {
        Matcher m = Pattern.compile("/atendimento/agenda/(\\d+)/atendido").matcher(html);
        assertThat(m.find()).as("horário na lista do dia").isTrue();
        return m.group(1);
    }

    // ------------------------------------------------------------------ testes

    @Test
    void agendarMudaParaAgendadoEAtendidoVoltaAFicha() throws Exception {
        Navegador n = entrarComo("ag1", "FUNCIONARIO", "fisioterapia");
        String[] p = pacienteNaFila(n, "Helena da Agenda Um");

        HttpResponse<String> janela = n.get("/atendimento/agenda/novo?tratamento=" + p[1] + "&data=" + AMANHA);
        assertThat(janela.statusCode()).isEqualTo(200);
        assertThat(janela.body()).contains("Agendar").contains(AMANHA);

        HttpResponse<String> semHora = n.post("/atendimento/agenda/novo", "tratamento", p[1], "data", AMANHA, "tipo", "AVALIACAO");
        assertThat(semHora.statusCode()).isEqualTo(200);
        assertThat(semHora.body()).contains("Informe o horário.");

        HttpResponse<String> ok = n.post("/atendimento/agenda/novo", "tratamento", p[1], "data", AMANHA, "hora", "09:30", "tipo",
                "AVALIACAO", "observacao", "primeira vez");
        assertThat(ok.statusCode()).isEqualTo(204);
        assertThat(ok.headers().firstValue("HX-Redirect").orElse("")).contains("/atendimento/agenda?data=" + AMANHA);

        String ficha = n.get("/atendimento/pacientes/" + p[0]).body();
        assertThat(ficha).contains("Agendado").contains("Agendado — Ortopedia — para");
        assertThat(n.get("/atendimento/fila?tipo=" + tipoFisio).body()).doesNotContain("Helena da Agenda Um");

        String dia = n.get("/atendimento/agenda/dia?data=" + AMANHA).body();
        assertThat(dia).contains("Helena da Agenda Um").contains("09:30").contains("Atendido");
        String horario = idDoHorario(dia);

        assertThat(n.post("/atendimento/agenda/" + horario + "/atendido").statusCode()).isEqualTo(204);
        String depois = n.get("/atendimento/pacientes/" + p[0]).body();
        assertThat(depois).contains("Atendido — Ortopedia");
        assertThat(n.get("/atendimento/agenda/dia?data=" + AMANHA).body()).contains("1</span> atendido");
    }

    @Test
    void faltaComSaidaExigeMotivoERegistraNaLinhaDoTempo() throws Exception {
        Navegador n = entrarComo("ag2", "FUNCIONARIO", "fisioterapia");
        String[] p = pacienteNaFila(n, "Iara Faltosa Dois");
        n.post("/atendimento/agenda/novo", "tratamento", p[1], "data", AMANHA, "hora", "10:00", "tipo", "SESSAO");
        String horario = idDoHorario(n.get("/atendimento/agenda/dia?data=" + AMANHA).body());

        HttpResponse<String> semMotivo = n.post("/atendimento/agenda/" + horario + "/resultado", "resultado", "FALTOU", "depois",
                "SAIR");
        assertThat(semMotivo.statusCode()).isEqualTo(200);
        assertThat(semMotivo.body()).contains("Escolha o motivo da saída.");

        HttpResponse<String> ok = n.post("/atendimento/agenda/" + horario + "/resultado", "resultado", "FALTOU", "depois", "SAIR",
                "motivo", String.valueOf(motivoFisio), "observacao", "sem contato");
        assertThat(ok.statusCode()).isEqualTo(204);
        String ficha = n.get("/atendimento/pacientes/" + p[0]).body();
        assertThat(ficha).contains("Faltou — Ortopedia").contains("Saiu da fila de Ortopedia — Concluiu o tratamento")
                .contains("sem contato");
    }

    @Test
    void remarcarMudaOHorarioEOFaltosoGeraNovoAgendamento() throws Exception {
        Navegador n = entrarComo("ag3", "FUNCIONARIO", "fisioterapia");
        String[] p = pacienteNaFila(n, "Julia Remarcada Tres");
        n.post("/atendimento/agenda/novo", "tratamento", p[1], "data", AMANHA, "hora", "08:00", "tipo", "SESSAO");
        String horario = idDoHorario(n.get("/atendimento/agenda/dia?data=" + AMANHA).body());
        String depoisDeAmanha = LocalDate.now().plusDays(2).toString();

        assertThat(n.post("/atendimento/agenda/" + horario + "/remarcar", "data", depoisDeAmanha, "hora", "14:15").statusCode())
                .isEqualTo(204);
        assertThat(n.get("/atendimento/agenda/dia?data=" + AMANHA).body()).doesNotContain("Julia Remarcada Tres");
        assertThat(n.get("/atendimento/agenda/dia?data=" + depoisDeAmanha).body()).contains("Julia Remarcada Tres").contains("14:15");
        assertThat(n.get("/atendimento/pacientes/" + p[0]).body()).contains("Remarcado — Ortopedia");

        // arrastar no calendário (cabeçalho x-penna, formato do FullCalendar)
        HttpResponse<String> arrastar = n.post("/atendimento/agenda/" + horario + "/remarcar", "inicio", AMANHA + "T11:00:00-03:00");
        assertThat(arrastar.statusCode()).isEqualTo(200);
        assertThat(arrastar.body()).contains("true");
        assertThat(n.get("/atendimento/agenda/dia?data=" + AMANHA).body()).contains("11:00");
    }

    @Test
    void calendarioEntregaOsEventosDoSetorEmJson() throws Exception {
        Navegador fisio = entrarComo("ag4", "FUNCIONARIO", "fisioterapia");
        Navegador ci = entrarComo("ag5", "FUNCIONARIO", "ci");
        String[] p = pacienteNaFila(fisio, "Lara Do Calendario Quatro");
        fisio.post("/atendimento/agenda/novo", "tratamento", p[1], "data", AMANHA, "hora", "15:00", "tipo", "SESSAO");

        String json = fisio.get("/atendimento/agenda/eventos?start=" + AMANHA + "T00:00:00-03:00&end="
                + LocalDate.now().plusDays(2) + "T00:00:00-03:00").body();
        assertThat(json).contains("Lara Do Calendario Quatro").contains("#0e8c7f").contains("\"editable\":true");
        assertThat(ci.get("/atendimento/agenda/eventos?start=" + AMANHA + "T00:00:00-03:00&end="
                + LocalDate.now().plusDays(2) + "T00:00:00-03:00").body()).doesNotContain("Lara Do Calendario");
        // o CI nem alcança o horário nem o tratamento da Fisioterapia
        String horario = idDoHorario(fisio.get("/atendimento/agenda/dia?data=" + AMANHA).body());
        assertThat(ci.get("/atendimento/agenda/" + horario).statusCode()).isEqualTo(404);
        assertThat(ci.post("/atendimento/agenda/" + horario + "/atendido").statusCode()).isEqualTo(404);
        assertThat(ci.get("/atendimento/agenda/novo?tratamento=" + p[1]).statusCode()).isEqualTo(404);
    }

    @Test
    void agendaOcultadaPelaCoordenacaoNaoApareceParaOFuncionario() throws Exception {
        Navegador coord = entrarComo("ag6", "COORDENACAO", "fisioterapia");
        Navegador func = entrarComo("ag7", "FUNCIONARIO", "fisioterapia");
        Navegador outra = entrarComo("ag8", "FUNCIONARIO", "fisioterapia");
        String[] p = pacienteNaFila(coord, "Maya Agenda Oculta Seis");
        // o horário é da profissional ag8
        coord.post("/atendimento/agenda/novo", "tratamento", p[1], "data", AMANHA, "hora", "16:00", "tipo", "SESSAO",
                "profissional", String.valueOf(usuarioId("ag8")));
        assertThat(func.get("/atendimento/agenda/dia?data=" + AMANHA).body()).contains("Maya Agenda Oculta Seis");

        // a coordenação oculta a agenda de ag8 para ag7
        escrita.jdbc().sql("INSERT INTO atendimento.agenda_oculta (usuario_id, oculto_id) VALUES (:u, :o)")
                .param("u", usuarioId("ag7")).param("o", usuarioId("ag8")).update();
        String horario = idDoHorario(coord.get("/atendimento/agenda/dia?data=" + AMANHA).body());
        assertThat(func.get("/atendimento/agenda/dia?data=" + AMANHA).body()).doesNotContain("Maya Agenda Oculta Seis");
        assertThat(func.get("/atendimento/agenda/" + horario).statusCode()).isEqualTo(404);
        assertThat(func.post("/atendimento/agenda/" + horario + "/atendido").statusCode()).isEqualTo(404);
        // a própria agenda e a coordenação continuam vendo
        assertThat(outra.get("/atendimento/agenda/dia?data=" + AMANHA).body()).contains("Maya Agenda Oculta Seis");
        assertThat(coord.get("/atendimento/agenda/dia?data=" + AMANHA).body()).contains("Maya Agenda Oculta Seis");
    }

    @Test
    void profissionalDeOutroSetorNaoPodeSerEscolhido() throws Exception {
        Navegador n = entrarComo("ag9", "FUNCIONARIO", "fisioterapia");
        entrarComo("ag10", "FUNCIONARIO", "ci");
        String[] p = pacienteNaFila(n, "Nina Profissional Cruzado");
        HttpResponse<String> r = n.post("/atendimento/agenda/novo", "tratamento", p[1], "data", AMANHA, "hora", "09:00", "tipo",
                "SESSAO", "profissional", String.valueOf(usuarioId("ag10")));
        assertThat(r.statusCode()).isEqualTo(404);
    }

    @Test
    void recebidosListaSoAtendidosDe2027EmDiantePorSetor() throws Exception {
        Navegador coord = entrarComo("rc1", "COORDENACAO", "fisioterapia");
        Navegador func = entrarComo("rc2", "FUNCIONARIO", "fisioterapia");
        Navegador ci = entrarComo("rc3", "COORDENACAO", "ci");
        String[] novo = pacienteNaFila(coord, "Olga Recebida Nova");
        String[] velho = pacienteNaFila(coord, "Pedro Recebido Antigo");
        coord.post("/atendimento/agenda/novo", "tratamento", novo[1], "data", EM_TRES_DIAS, "hora", "08:00", "tipo", "SESSAO");
        coord.post("/atendimento/agenda/novo", "tratamento", velho[1], "data", EM_TRES_DIAS, "hora", "09:00", "tipo", "SESSAO");
        String dia = coord.get("/atendimento/agenda/dia?data=" + EM_TRES_DIAS).body();
        Matcher m = Pattern.compile("/atendimento/agenda/(\\d+)/atendido").matcher(dia);
        java.util.List<String> ids = new java.util.ArrayList<>();
        while (m.find()) {
            ids.add(m.group(1));
        }
        assertThat(ids).hasSizeGreaterThanOrEqualTo(2);
        for (String id : ids) {
            coord.post("/atendimento/agenda/" + id + "/atendido");
        }
        // o primeiro da lista vai para 2027; o outro fica em 2026 (antes do corte)
        escrita.jdbc().sql("UPDATE atendimento.atendimento SET inicio = TIMESTAMP '2027-02-10 08:00' WHERE id = "
                + "(SELECT a.id FROM atendimento.atendimento a JOIN atendimento.tratamento t ON t.id = a.tratamento_id "
                + "WHERE t.id = :t)").param("t", Integer.parseInt(novo[1])).update();

        String lista = coord.get("/atendimento/recebidos?mes=2027-02").body();
        assertThat(lista).contains("Olga Recebida Nova").contains("10/02/2027 08:00").doesNotContain("Pedro Recebido Antigo");
        assertThat(coord.get("/atendimento/recebidos?mes=" + LocalDate.now().toString().substring(0, 7)).body())
                .doesNotContain("Pedro Recebido Antigo").contains("anterior a");
        String csv = coord.get("/atendimento/recebidos/csv?mes=2027-02").body();
        assertThat(csv).contains("Olga Recebida Nova").contains("Fisioterapia").doesNotContain("Pedro");
        // outro setor e funcionário comum não veem
        assertThat(ci.get("/atendimento/recebidos?mes=2027-02").body()).doesNotContain("Olga Recebida Nova");
        assertThat(func.get("/atendimento/recebidos?mes=2027-02").statusCode()).isEqualTo(403);
        assertThat(func.get("/atendimento/recebidos/csv?mes=2027-02").statusCode()).isEqualTo(403);

        // desfazer o "Atendido" tira da lista
        String horario = escrita.jdbc().sql("SELECT a.id FROM atendimento.atendimento a WHERE a.tratamento_id = :t")
                .param("t", Integer.parseInt(novo[1])).query(Integer.class).single().toString();
        assertThat(coord.post("/atendimento/agenda/" + horario + "/resultado", "resultado", "AGENDADO", "depois", "CONTINUA")
                .statusCode()).isEqualTo(204);
        assertThat(coord.get("/atendimento/recebidos?mes=2027-02").body()).doesNotContain("Olga Recebida Nova");
    }

    @Test
    void dashboardMostraOsNumerosSoDoSetorEGravaORetratoDaFila() throws Exception {
        Navegador ci = entrarComo("db1", "COORDENACAO", "ci");
        Navegador fisio = entrarComo("db2", "FUNCIONARIO", "fisioterapia");
        Escopo escopoCi = Escopo.setor(setor("ci"));
        tipos.criar(escopoCi, "Fonoaudiologia Dash", "#2563eb", 1);
        listas.criar(escopoCi, Lista.DIAGNOSTICO, "Atraso de fala");
        int tipoCi = tipos.listar(escopoCi, false).get(0).id();
        int diagnosticoCi = listas.listar(escopoCi, Lista.DIAGNOSTICO, false).get(0).id();
        for (String nome : new String[] {"Rita Dashboard Um", "Saulo Dashboard Dois"}) {
            assertThat(ci.post("/atendimento/encaminhamentos/novo", "p_nome", nome, "p_data_nascimento", "2015-03-04", "p_sexo",
                    "M", "p_telefone", "22955554444", "p_cpf", cpfNovo(), "tratamentos", String.valueOf(tipoCi), "prioridade",
                    "URGENTE", "data_entrega", "2026-12-01", "diagnostico", String.valueOf(diagnosticoCi)).statusCode())
                    .isEqualTo(302);
        }

        HttpResponse<String> pagina = ci.get("/atendimento/dashboard?de=2026-01-01&ate=" + LocalDate.now());
        assertThat(pagina.statusCode()).isEqualTo(200);
        String corpo = pagina.body();
        Matcher json = Pattern.compile("id=\"dados-graficos\" type=\"application/json\">(.*?)</script>", Pattern.DOTALL)
                .matcher(corpo);
        assertThat(json.find()).isTrue();
        String dados = json.group(1);
        assertThat(dados).contains("\"filaTratamento\":{").contains("Fonoaudiologia Dash").contains("\"Urgente\"")
                .contains("Atraso de fala").contains("\"filaTempo\":{");
        assertThat(corpo).contains("Na fila agora").contains("Taxa de faltas");
        // período padrão de 2027: ainda não há nada, mas a tela abre
        assertThat(ci.get("/atendimento/dashboard").statusCode()).isEqualTo(200);
        // outro setor não vê os dados do CI; tratamento de outro setor no filtro é ignorado
        String outro = fisio.get("/atendimento/dashboard?de=2026-01-01&tratamento=" + tipoCi).body();
        assertThat(outro).doesNotContain("Fonoaudiologia Dash").doesNotContain("Atraso de fala");
        // o retrato do dia foi gravado uma vez só, mesmo abrindo a tela de novo
        ci.get("/atendimento/dashboard");
        assertThat(escrita.jdbc().sql("SELECT COUNT(*) FROM atendimento.retrato_fila WHERE data = CURRENT_DATE AND tipo_id = :t")
                .param("t", tipoCi).query(Integer.class).single()).isEqualTo(1);
        assertThat(escrita.jdbc().sql("SELECT quantidade FROM atendimento.retrato_fila WHERE data = CURRENT_DATE AND tipo_id = :t")
                .param("t", tipoCi).query(Integer.class).single()).isEqualTo(2);
        assertThat(new Navegador().get("/atendimento/dashboard").statusCode()).isEqualTo(302);
    }

    private static String textoDoPdf(HttpResponse<byte[]> r) throws Exception {
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.headers().firstValue("Content-Type").orElse("")).startsWith("application/pdf");
        try (org.apache.pdfbox.pdmodel.PDDocument d = org.apache.pdfbox.Loader.loadPDF(r.body())) {
            return new org.apache.pdfbox.text.PDFTextStripper().getText(d);
        }
    }

    @Test
    void relatoriosSaemEmPdfComOsDadosDoSetorEComPermissao() throws Exception {
        Navegador coord = entrarComo("pd1", "COORDENACAO", "fisioterapia");
        Navegador func = entrarComo("pd2", "FUNCIONARIO", "fisioterapia");
        Navegador ci = entrarComo("pd3", "COORDENACAO", "ci");
        String[] p = pacienteNaFila(coord, "Tânia Relatório Çedilha");
        coord.post("/atendimento/agenda/novo", "tratamento", p[1], "data", AMANHA, "hora", "10:15", "tipo", "SESSAO");

        // comprovante: nome, posição na fila, aviso; qualquer perfil do setor imprime
        Matcher enc = Pattern.compile("/atendimento/relatorios/comprovante/(\\d+)").matcher(coord.get("/atendimento/pacientes/" + p[0]).body());
        assertThat(enc.find()).isTrue();
        String comp = textoDoPdf(func.bytes("/atendimento/relatorios/comprovante/" + enc.group(1)));
        assertThat(comp).contains("Comprovante de encaminhamento").contains("Tânia Relatório Çedilha").contains("Página 1 de 1");
        assertThat(ci.bytes("/atendimento/relatorios/comprovante/" + enc.group(1)).statusCode()).isEqualTo(404);

        String ficha = textoDoPdf(func.bytes("/atendimento/relatorios/ficha/" + p[0]));
        assertThat(ficha).contains("Ficha do paciente").contains("Tânia Relatório Çedilha").contains("Histórico");
        String agenda = textoDoPdf(func.bytes("/atendimento/relatorios/agenda?data=" + AMANHA));
        assertThat(agenda).contains("Agenda do dia").contains("10:15").contains("Tânia Relatório Çedilha");
        assertThat(textoDoPdf(ci.bytes("/atendimento/relatorios/agenda?data=" + AMANHA + "&semana=1"))).doesNotContain("Tânia");

        // os da coordenação: ok para ela, 403 para o funcionário, e cada setor só vê o seu
        String hoje = LocalDate.now().toString();
        for (String rel : new String[] {"fila", "pacientes", "faltas?de=2026-01-01&ate=" + hoje, "altas?de=2026-01-01&ate=" + hoje,
            "producao?mes=" + hoje.substring(0, 7), "gerencial?de=2026-01-01&ate=" + hoje}) {
            assertThat(textoDoPdf(coord.bytes("/atendimento/relatorios/" + rel))).as(rel).isNotBlank();
            assertThat(func.bytes("/atendimento/relatorios/" + rel).statusCode()).as(rel).isEqualTo(403);
        }
        assertThat(textoDoPdf(coord.bytes("/atendimento/relatorios/fila"))).contains("Fila de espera").contains("Tânia Relatório Çedilha".length() > 0 ? "Ortopedia" : "");
        assertThat(textoDoPdf(ci.bytes("/atendimento/relatorios/pacientes"))).doesNotContain("Tânia");
        assertThat(textoDoPdf(coord.bytes("/atendimento/relatorios/gerencial?de=2026-01-01&ate=" + hoje))).contains("Indicadores");
        assertThat(new Navegador().bytes("/atendimento/relatorios/fila").statusCode()).isEqualTo(401);
        // a tela dos relatórios abre
        assertThat(coord.get("/atendimento/relatorios").body()).contains("Produção mensal");
        assertThat(func.get("/atendimento/relatorios").body()).contains("Agenda do dia").doesNotContain("Produção mensal");
    }

    @Test
    void configuracoesDaCoordenacaoSoMexemNoProprioSetor() throws Exception {
        Navegador coord = entrarComo("cf1", "COORDENACAO", "fisioterapia");
        Navegador func = entrarComo("cf2", "FUNCIONARIO", "fisioterapia");
        Navegador ci = entrarComo("cf3", "COORDENACAO", "ci");
        assertThat(func.get("/atendimento/configuracoes").statusCode()).isEqualTo(403);
        assertThat(func.post("/atendimento/configuracoes/listas/diagnosticos/novo", "nome", "Qualquer").statusCode()).isEqualTo(403);

        assertThat(coord.post("/atendimento/configuracoes/listas/diagnosticos/novo", "nome", "Cervicalgia Cfg").body())
                .contains("Item adicionado.").contains("Cervicalgia Cfg");
        assertThat(coord.post("/atendimento/configuracoes/listas/diagnosticos/novo", "nome", "Cervicalgia Cfg").body())
                .contains("Já existe um item com esse nome.");
        assertThat(coord.post("/atendimento/configuracoes/listas/diagnosticos/novo", "nome", "  ").body())
                .contains("Informe um nome");
        int id = escrita.jdbc().sql("SELECT id FROM atendimento.diagnostico WHERE nome = 'Cervicalgia Cfg'").query(Integer.class)
                .single();
        assertThat(coord.post("/atendimento/configuracoes/listas/diagnosticos/" + id + "/renomear", "nome", "Cervicalgia Nova").body())
                .contains("Nome atualizado.").contains("Cervicalgia Nova");
        assertThat(coord.post("/atendimento/configuracoes/listas/diagnosticos/" + id + "/ativo", "ativo", "false").body())
                .contains("Item desativado.");
        assertThat(listas.listar(Escopo.setor(setor("fisioterapia")), Lista.DIAGNOSTICO, true))
                .noneMatch(item -> item.id() == id);
        // a coordenação do CI não enxerga nem altera itens da Fisioterapia
        assertThat(ci.get("/atendimento/configuracoes").body()).doesNotContain("Cervicalgia Nova");
        assertThat(ci.post("/atendimento/configuracoes/listas/diagnosticos/" + id + "/renomear", "nome", "Invadido").statusCode())
                .isEqualTo(404);
        assertThat(ci.post("/atendimento/configuracoes/listas/outra/novo", "nome", "x").statusCode()).isEqualTo(404);

        // tratamentos: cor válida, nome repetido, desativar
        assertThat(coord.post("/atendimento/configuracoes/tratamentos/novo", "nome", "Pilates Cfg", "cor", "vermelho").body())
                .contains("Escolha uma cor.");
        assertThat(coord.post("/atendimento/configuracoes/tratamentos/novo", "nome", "Pilates Cfg", "cor", "#aa3355").body())
                .contains("Tratamento adicionado.").contains("Pilates Cfg");
        assertThat(coord.post("/atendimento/configuracoes/tratamentos/novo", "nome", "Pilates Cfg", "cor", "#aa3355").body())
                .contains("Já existe um tratamento com esse nome.");
        int tipo = escrita.jdbc().sql("SELECT id FROM atendimento.tipo_tratamento WHERE nome = 'Pilates Cfg'").query(Integer.class)
                .single();
        assertThat(coord.post("/atendimento/configuracoes/tratamentos/" + tipo + "/editar", "nome", "Pilates Novo", "cor", "#112233",
                "ordem", "9").body()).contains("Tratamento atualizado.");
        assertThat(ci.post("/atendimento/configuracoes/tratamentos/" + tipo + "/ativo", "ativo", "false").statusCode()).isEqualTo(404);
    }

    @Test
    void equipeCriaContaComSenhaProvisoriaQueSoSaiDaTrocaDeSenha() throws Exception {
        Navegador coord = entrarComo("eq1", "COORDENACAO", "fisioterapia");
        Navegador func = entrarComo("eq2", "FUNCIONARIO", "fisioterapia");
        Navegador ci = entrarComo("eq3", "COORDENACAO", "ci");
        assertThat(func.post("/atendimento/configuracoes/equipe/novo", "login", "x1234", "nome", "X", "senha", "senha-provisoria-1")
                .statusCode()).isEqualTo(403);

        String ruim = coord.post("/atendimento/configuracoes/equipe/novo", "login", "Nome Ruim!", "nome", "Fulana", "senha",
                "senha-provisoria-1").body();
        assertThat(ruim).contains("Use de 3 a 40 letras");
        assertThat(coord.post("/atendimento/configuracoes/equipe/novo", "login", "eqnova", "nome", "Fulana", "senha", "curta").body())
                .contains("senha");
        assertThat(coord.post("/atendimento/configuracoes/equipe/novo", "login", "eqnova", "nome", "Fulana da Equipe", "senha",
                "senha-provisoria-1", "perfil", "COORDENACAO").body()).contains("Só o administrador cria uma coordenação.");
        assertThat(coord.post("/atendimento/configuracoes/equipe/novo", "login", "eqnova", "nome", "Fulana da Equipe", "senha",
                "senha-provisoria-1").body()).contains("Conta criada.").contains("Fulana da Equipe").contains("senha provisória");
        assertThat(coord.post("/atendimento/configuracoes/equipe/novo", "login", "eqnova", "nome", "Outra", "senha",
                "senha-provisoria-1").body()).contains("Já existe");
        assertThat(ci.get("/atendimento/configuracoes?aba=equipe").body()).doesNotContain("Fulana da Equipe");

        // a pessoa nova entra, mas é levada para trocar a senha antes de qualquer outra tela
        Navegador nova = new Navegador();
        assertThat(nova.post("/atendimento/entrar", "login", "eqnova", "senha", "senha-provisoria-1").statusCode()).isEqualTo(302);
        HttpResponse<String> porta = nova.get("/atendimento/agenda");
        assertThat(porta.statusCode()).isEqualTo(302);
        assertThat(porta.headers().firstValue("Location").orElse("")).endsWith("/atendimento/senha");
        assertThat(nova.get("/atendimento/senha").body()).contains("Sua senha é provisória");
        assertThat(nova.post("/atendimento/senha", "atual", "senha-provisoria-1", "nova", "outra-senha-boa-2", "repetir", "diferente")
                .body()).contains("diferentes");
        assertThat(nova.post("/atendimento/senha", "atual", "senha-errada-xx", "nova", "outra-senha-boa-2", "repetir",
                "outra-senha-boa-2").body()).contains("<div class=\"alert alert-danger");
        assertThat(nova.post("/atendimento/senha", "atual", "senha-provisoria-1", "nova", "outra-senha-boa-2", "repetir",
                "outra-senha-boa-2").statusCode()).isEqualTo(302);
        assertThat(nova.get("/atendimento/agenda").statusCode()).isEqualTo(200);
        // e funcionário não vê as telas de coordenação
        assertThat(nova.get("/atendimento/configuracoes").statusCode()).isEqualTo(403);

        // redefinir senha volta a exigir a troca; revogar fecha a porta
        int id = usuarioId("eqnova");
        assertThat(coord.post("/atendimento/configuracoes/equipe/" + id + "/senha", "senha", "provisoria-nova-3").body())
                .contains("Senha provisória definida.");
        Navegador de_novo = new Navegador();
        assertThat(de_novo.post("/atendimento/entrar", "login", "eqnova", "senha", "provisoria-nova-3").statusCode()).isEqualTo(302);
        assertThat(de_novo.get("/atendimento/agenda").headers().firstValue("Location").orElse("")).endsWith("/atendimento/senha");
        assertThat(ci.post("/atendimento/configuracoes/equipe/" + id + "/senha", "senha", "provisoria-nova-4").statusCode())
                .isEqualTo(404);
        assertThat(coord.post("/atendimento/configuracoes/equipe/" + id + "/ativo", "ativo", "false").body()).contains("Acesso revogado.");
        assertThat(new Navegador().post("/atendimento/entrar", "login", "eqnova", "senha", "provisoria-nova-3").statusCode())
                .isNotEqualTo(302);
        // ninguém revoga o próprio acesso
        assertThat(coord.post("/atendimento/configuracoes/equipe/" + usuarioId("eq1") + "/ativo", "ativo", "false").body())
                .contains("Você não pode revogar o seu próprio acesso.");
    }

    @Test
    void coordenacaoEscolheQuaisAgendasCadaPessoaEnxerga() throws Exception {
        Navegador coord = entrarComo("ga1", "COORDENACAO", "fisioterapia");
        entrarComo("ga2", "FUNCIONARIO", "fisioterapia");
        entrarComo("ga3", "FUNCIONARIO", "fisioterapia");
        int ga2 = usuarioId("ga2");
        int ga3 = usuarioId("ga3");
        // ga2 passa a ver só a coordenação (ga3 fica oculta)
        assertThat(coord.post("/atendimento/configuracoes/equipe/" + ga2 + "/agendas", "visiveis", String.valueOf(usuarioId("ga1")))
                .body()).contains("Agendas atualizadas.");
        assertThat(escrita.jdbc().sql("SELECT oculto_id FROM atendimento.agenda_oculta WHERE usuario_id = :u").param("u", ga2)
                .query(Integer.class).list()).contains(ga3).doesNotContain(usuarioId("ga1"));
        assertThat(coord.post("/atendimento/configuracoes/equipe/" + ga2 + "/agendas", "visiveis", String.valueOf(ga3)).statusCode())
                .isEqualTo(200);
        assertThat(escrita.jdbc().sql("SELECT oculto_id FROM atendimento.agenda_oculta WHERE usuario_id = :u").param("u", ga2)
                .query(Integer.class).list()).doesNotContain(ga3).contains(usuarioId("ga1"));
    }

    @Test
    void auditoriaMostraQuemFezOQuePorSetorEFiltros() throws Exception {
        Navegador coord = entrarComo("au1", "COORDENACAO", "fisioterapia");
        Navegador func = entrarComo("au2", "FUNCIONARIO", "fisioterapia");
        Navegador ci = entrarComo("au3", "COORDENACAO", "ci");
        pacienteNaFila(func, "Vera Auditada Cinco");
        assertThat(func.get("/atendimento/auditoria").statusCode()).isEqualTo(403);
        String pagina = coord.get("/atendimento/auditoria").body();
        assertThat(pagina).contains("Vera Auditada Cinco").contains("Pessoa au2");
        assertThat(coord.get("/atendimento/auditoria?usuario=" + usuarioId("au1")).body()).doesNotContain("Vera Auditada Cinco");
        assertThat(coord.get("/atendimento/auditoria?usuario=" + usuarioId("au2") + "&q=vera&tipo=ENCAMINHAMENTO&de=2020-01-01").body())
                .contains("Vera Auditada Cinco");
        assertThat(ci.get("/atendimento/auditoria").body()).doesNotContain("Vera Auditada Cinco");
        // filtro mal escrito não derruba a tela
        assertThat(coord.get("/atendimento/auditoria?usuario=abc&de=ontem&pagina=999").statusCode()).isEqualTo(200);
        assertThat(func.get("/atendimento/ajuda").body()).contains("Chegou um paciente").doesNotContain("Para a coordenação");
        assertThat(coord.get("/atendimento/ajuda").body()).contains("Para a coordenação");
    }

    @Test
    void anexoDoEncaminhamentoSoAbreParaOSetorEConfereOTipoPeloConteudo() throws Exception {
        Navegador func = entrarComo("an1", "FUNCIONARIO", "fisioterapia");
        Navegador ci = entrarComo("an2", "FUNCIONARIO", "ci");
        String[] p = pacienteNaFila(func, "Marta do Anexo Seis");
        Matcher m = Pattern.compile("/atendimento/encaminhamentos/(\\d+)/arquivo").matcher(func.get("/atendimento/pacientes/" + p[0]).body());
        assertThat(m.find()).as("formulário de anexo").isTrue();
        String enc = m.group(1);
        String url = "/atendimento/encaminhamentos/" + enc + "/arquivo";
        assertThat(func.get(url).statusCode()).isEqualTo(404);
        byte[] pdf = "%PDF-1.4\n1 0 obj<<>>endobj\n%%EOF".getBytes(StandardCharsets.UTF_8);
        // texto disfarçado de PDF pelo nome é recusado; o tipo vem do conteúdo
        assertThat(func.enviarArquivo(url, "fake.pdf", "isto não é pdf".getBytes(StandardCharsets.UTF_8)).headers()
                .firstValue("Location").orElse("")).endsWith("?erro=anexo-tipo");
        assertThat(func.get(url).statusCode()).isEqualTo(404);
        assertThat(func.enviarArquivo(url, "x.exe", pdf).headers().firstValue("Location").orElse("")).endsWith("?aviso=anexado");
        HttpResponse<byte[]> lido = func.bytes(url);
        assertThat(lido.statusCode()).isEqualTo(200);
        assertThat(lido.headers().firstValue("Content-Type").orElse("")).isEqualTo("application/pdf");
        assertThat(lido.headers().firstValue("X-Content-Type-Options").orElse("")).isEqualTo("nosniff");
        assertThat(lido.body()).isEqualTo(pdf);
        assertThat(func.get("/atendimento/pacientes/" + p[0]).body()).contains("Ver foto/PDF do encaminhamento").contains("Trocar");
        // outro setor não abre nem troca
        assertThat(ci.bytes(url).statusCode()).isEqualTo(404);
        assertThat(ci.enviarArquivo(url, "a.pdf", pdf).statusCode()).isEqualTo(404);
        // trocar por PNG apaga o PDF antigo
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0};
        assertThat(func.enviarArquivo(url, "foto.png", png).headers().firstValue("Location").orElse("")).endsWith("?aviso=anexado");
        assertThat(func.bytes(url).headers().firstValue("Content-Type").orElse("")).isEqualTo("image/png");
        try (var arquivos = java.nio.file.Files.list(temp.resolve("dados").resolve("atendimento").resolve("encaminhamentos"))) {
            assertThat(arquivos.filter(a -> a.toString().endsWith(".pdf")).count()).isZero();
        }
    }

    @Test
    void bairrosSaoDaCidadeEACoordenacaoOsMantem() throws Exception {
        Navegador coord = entrarComo("br1", "COORDENACAO", "fisioterapia");
        Navegador func = entrarComo("br2", "FUNCIONARIO", "fisioterapia");
        assertThat(func.post("/atendimento/configuracoes/bairros/novo", "nome", "Qualquer").statusCode()).isEqualTo(403);
        assertThat(coord.post("/atendimento/configuracoes/bairros/novo", "nome", "Vila Nova Cfg").body())
                .contains("Bairro adicionado.").contains("Vila Nova Cfg");
        assertThat(coord.post("/atendimento/configuracoes/bairros/novo", "nome", "vila nova cfg").body())
                .contains("Já existe um bairro com esse nome.");
        int id = escrita.jdbc().sql("SELECT id FROM atendimento.bairro WHERE nome = 'Vila Nova Cfg'").query(Integer.class).single();
        assertThat(coord.post("/atendimento/configuracoes/bairros/" + id + "/renomear", "nome", "Vila Velha Cfg").body())
                .contains("Nome atualizado.");
        assertThat(coord.post("/atendimento/configuracoes/bairros/" + id + "/ativo", "ativo", "false").body())
                .contains("Bairro desativado.");
        assertThat(coord.post("/atendimento/configuracoes/bairros/99999/ativo", "ativo", "false").statusCode()).isEqualTo(404);
    }

    @Test
    void semLoginAAgendaPedeEntrada() throws Exception {
        Navegador n = new Navegador();
        HttpResponse<String> r = n.get("/atendimento/agenda");
        assertThat(r.statusCode()).isEqualTo(302);
        assertThat(n.get("/atendimento/agenda/eventos").statusCode()).isEqualTo(401);
    }
}
