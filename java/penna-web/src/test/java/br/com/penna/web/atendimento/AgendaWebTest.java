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

    /** O BPA lê a tabela do SUS de uma pasta temporária: a do projeto é a de verdade, que o Conversor usa. */
    @org.springframework.boot.test.context.TestConfiguration
    static class TabelaDeTeste {
        /** Os testes de faturamento usam março de 2027: para eles, hoje é agosto. */
        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        java.util.function.Supplier<LocalDate> hojeDeTeste() {
            return () -> LocalDate.of(2027, 8, 1);
        }

        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        br.com.penna.web.atendimento.servicos.TabelasSigtap tabelasDeTeste() {
            Path pasta = temp.resolve("sigtap");
            return new br.com.penna.web.atendimento.servicos.TabelasSigtap(pasta,
                    () -> Files.exists(pasta) ? java.util.List.of("202703") : java.util.List.of());
        }
    }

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

        /** Vários arquivos num campo só. */
        HttpResponse<String> enviarArquivos(String caminho, String campo, Map<String, byte[]> arquivos) throws Exception {
            String limite = "----teste" + System.nanoTime();
            java.io.ByteArrayOutputStream corpo = new java.io.ByteArrayOutputStream();
            for (var a : arquivos.entrySet()) {
                corpo.write(("--" + limite + "\r\nContent-Disposition: form-data; name=\"" + campo + "\"; filename=\"" + a.getKey()
                        + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                corpo.write(a.getValue());
                corpo.write("\r\n".getBytes(StandardCharsets.UTF_8));
            }
            corpo.write(("--" + limite + "--\r\n").getBytes(StandardCharsets.UTF_8));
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
    void inicioMostraODiaEOQuadroDeCadaFuncionario() throws Exception {
        Navegador n = entrarComo("ini1", "FUNCIONARIO", "fisioterapia");
        String[] p = pacienteNaFila(n, "Marta Do Inicio Cinco");
        String hoje = java.time.LocalDate.now().toString();
        assertThat(n.post("/atendimento/agenda/novo", "tratamento", p[1], "data", hoje, "hora", "23:55", "tipo", "AVALIACAO",
                "profissional", String.valueOf(usuarioId("ini1"))).statusCode()).isEqualTo(204);

        HttpResponse<String> r = n.get("/atendimento?data=" + hoje);
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.body()).contains("PR\u00d3XIMO ATENDIMENTO", "Atendimentos da semana", "Chamar da fila",
                "Agenda por funcion\u00e1rio", "Pessoa ini1", "Marta Do Inicio Cinco", "modal-acoes");
        assertThat(n.get("/atendimento?data=xx&mes=2027-02").statusCode()).isEqualTo(200);
    }

    @Test
    void oEnderecoDoSistemaAbreNoInicio() throws Exception {
        Navegador n = entrarComo("ini2", "COORDENACAO", "ci");
        HttpResponse<String> raiz = n.get("/");
        assertThat(raiz.statusCode()).isEqualTo(302);
        assertThat(raiz.headers().firstValue("Location").orElse("")).endsWith("/atendimento");
        assertThat(n.get("/?penna").statusCode()).isEqualTo(200);
        assertThat(new Navegador().get("/").statusCode()).isEqualTo(302);
    }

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
    void noCeofOAtendidoReservaONumeroEOEnvioVaiAoFaturamento() throws Exception {
        Navegador coord = entrarComo("ce1", "COORDENACAO", "ceof");
        Escopo ceof = Escopo.setor(setor("ceof"));
        tipoFisio = tipos.criar(ceof, "Oncologia", "#0e8c7f", 1);
        listas.criar(ceof, Lista.DIAGNOSTICO, "Diagnostico inventado");
        diagnosticoFisio = listas.listar(ceof, Lista.DIAGNOSTICO, false).get(0).id();
        assertThat(coord.post("/atendimento/configuracoes/tratamentos/" + tipoFisio + "/apac", "apac", "oci").body())
                .contains("atualizado");
        String[] p = pacienteNaFila(coord, "Lia Apac Inventada");
        coord.post("/atendimento/agenda/novo", "tratamento", p[1], "data", EM_TRES_DIAS, "hora", "07:00", "tipo", "SESSAO");
        String id = String.valueOf(escrita.jdbc().sql("SELECT id FROM atendimento.atendimento WHERE tratamento_id = :t")
                .param("t", Integer.parseInt(p[1])).query(Integer.class).single());
        escrita.jdbc().sql("UPDATE atendimento.atendimento SET inicio = TIMESTAMP '2027-03-10 07:00' WHERE id = " + id)
                .update();
        String numero = "3327000000015";
        escrita.jdbc().sql("INSERT INTO numero (numero, tipo, competencia, estado, setor, atualizado_em) "
                + "VALUES (:n, 'oci', '202703', 'livre', '', 'x')").param("n", numero).update();
        java.util.function.Supplier<String> estado = () -> escrita.jdbc()
                .sql("SELECT estado FROM numero WHERE numero = :n").param("n", numero).query(String.class).single();

        coord.post("/atendimento/agenda/" + id + "/atendido");
        assertThat(estado.get()).isEqualTo("reservado");
        coord.post("/atendimento/agenda/" + id + "/resultado", "resultado", "AGENDADO");
        assertThat(estado.get()).isEqualTo("livre");
        coord.post("/atendimento/agenda/" + id + "/atendido");

        usuarios.criar("cefat", "Faturamento Ceof", SENHA, "administrador", "", "sistema");
        Navegador fat = new Navegador();
        assertThat(fat.post("/atendimento/entrar", "login", "cefat", "senha", SENHA).statusCode()).isEqualTo(302);
        assertThat(fat.get("/atendimento/recebidos?mes=2027-03").body()).doesNotContain("Lia Apac");
        assertThat(fat.post("/atendimento/recebidos/enviar?mes=2027-03").statusCode()).isEqualTo(403);
        assertThat(coord.post("/atendimento/recebidos/enviar?mes=2027-03").headers().firstValue("Location").orElse(""))
                .contains("enviados=1").contains("semNumero=0");
        assertThat(fat.get("/atendimento/recebidos?mes=2027-03").body()).contains("Lia Apac").contains(numero);
        // depois de enviado, o "Atendido" não volta
        coord.post("/atendimento/agenda/" + id + "/resultado", "resultado", "AGENDADO");
        assertThat(estado.get()).isEqualTo("reservado");
        assertThat(escrita.jdbc().sql("SELECT resultado FROM atendimento.atendimento WHERE id = " + id)
                .query(String.class).single()).isEqualTo("ATENDIDO");
    }

    @Test
    void oFaturamentoEntregaNumeracaoAoSetorEQuemNaoEFaturamentoNaoEntrega() throws Exception {
        Navegador coord = entrarComo("nm1", "COORDENACAO", "ceof");
        usuarios.criar("nmfat", "Faturamento Num", SENHA, "administrador", "", "sistema");
        Navegador fat = new Navegador();
        assertThat(fat.post("/atendimento/entrar", "login", "nmfat", "senha", SENHA).statusCode()).isEqualTo(302);
        assertThat(fat.get("/atendimento/numeracao").body()).contains("Numeração APAC").contains("Entregar ao setor");
        assertThat(coord.get("/atendimento/numeracao").statusCode()).isEqualTo(403);
        assertThat(coord.post("/atendimento/numeracao", "setor", String.valueOf(setor("ceof")), "mes", "2027-09",
                "numeros", "3327700000010").statusCode()).isEqualTo(403);

        String ok = fat.post("/atendimento/numeracao", "setor", String.valueOf(setor("ceof")), "mes", "2027-09",
                "numeros", "3327700000010\n3327700000010\n").body();
        assertThat(ok).contains("1 número(s) entregue(s) a CEOF");
        assertThat(fat.post("/atendimento/numeracao", "setor", String.valueOf(setor("ceof")), "mes", "2027-09",
                "numeros", "3327700000010\nabc").body()).contains("Nada foi gravado").contains("linha 2");
        assertThat(escrita.jdbc().sql("SELECT setor FROM atendimento.numero_destino").query(String.class).list())
                .containsExactly("CEOF");
    }

    @Test
    void aRotaDoCentroIntegradoEditaExportaEImprimeEFicaNoSetor() throws Exception {
        Navegador ci = entrarComo("rt1", "COORDENACAO", "ci");
        Navegador func = entrarComo("rt2", "FUNCIONARIO", "ci");
        Navegador fisio = entrarComo("rt3", "COORDENACAO", "fisioterapia");
        usuarios.criar("rtfat", "Faturamento Rota", SENHA, "administrador", "", "sistema");
        Navegador fat = new Navegador();
        fat.post("/atendimento/entrar", "login", "rtfat", "senha", SENHA);

        assertThat(ci.get("/atendimento/rota").body()).contains("Rota dos carros").contains("Segunda-feira")
                .contains("Nenhuma parada neste dia.");
        assertThat(ci.get("/atendimento").body()).contains("href=\"/atendimento/rota\"");
        assertThat(fisio.get("/atendimento").body()).doesNotContain("href=\"/atendimento/rota\"");
        assertThat(fisio.get("/atendimento/rota").statusCode()).isEqualTo(403);

        assertThat(ci.post("/atendimento/rota", "dia", "1", "saida", "08:00", "veiculo", "VAN", "passageiros",
                "Paciente Inventado Um\nResp. Responsavel Inventado", "horario", "08:30", "local", "Bairro Inventado",
                "acao", "BUSCAR_LEVAR").statusCode()).isEqualTo(302);
        assertThat(func.post("/atendimento/rota", "dia", "3", "saida", "14:00", "veiculo", "MICRO", "passageiros",
                "Outro Paciente Inventado", "acao", "LEVAR", "observacao", "15 em 15 dias").statusCode()).isEqualTo(302);
        assertThat(ci.post("/atendimento/rota", "dia", "9", "passageiros", "X", "acao", "LEVAR").body())
                .contains("Escolha o dia da semana");
        assertThat(ci.post("/atendimento/rota", "dia", "1", "passageiros", "  ", "acao", "LEVAR").body())
                .contains("Escreva o nome");

        String pagina = ci.get("/atendimento/rota").body();
        assertThat(pagina).contains("Paciente Inventado Um").contains("Bairro Inventado").contains(">08:00<")
                .contains("Outro Paciente Inventado").contains("15 em 15 dias");
        assertThat(ci.get("/atendimento/rota/imprimir?dia=3").body()).contains("Outro Paciente Inventado")
                .doesNotContain("Paciente Inventado Um");
        String csv = ci.get("/atendimento/rota/csv").body();
        assertThat(csv).contains("Segunda-feira").contains("Paciente Inventado Um; Resp. Responsavel Inventado")
                .contains("Buscar e levar");
        assertThat(ci.bytes("/atendimento/rota/pdf").body()).startsWith("%PDF".getBytes());

        int id = escrita.jdbc().sql("SELECT id FROM atendimento.rota_parada WHERE dia_semana = 1").query(Integer.class)
                .single();
        assertThat(ci.post("/atendimento/rota/" + id, "dia", "2", "passageiros", "Paciente Editado", "acao", "BUSCAR")
                .statusCode()).isEqualTo(302);
        assertThat(ci.post("/atendimento/rota/" + id + "/suspensa", "suspensa", "true").statusCode()).isEqualTo(302);
        assertThat(ci.get("/atendimento/rota").body()).contains("Paciente Editado").contains("Suspensa");

        // outro setor não mexe; faturamento só olha
        assertThat(fisio.post("/atendimento/rota/" + id + "/excluir").statusCode()).isEqualTo(403);
        assertThat(fat.get("/atendimento/rota").statusCode()).isEqualTo(403);   // sem escolher o setor
        fat.post("/atendimento/setor", "setor", String.valueOf(setor("ci")));
        assertThat(fat.get("/atendimento/rota").body()).contains("Paciente Editado").doesNotContain("Nova parada");
        assertThat(fat.post("/atendimento/rota/" + id + "/excluir").statusCode()).isEqualTo(403);

        assertThat(ci.post("/atendimento/rota/" + id + "/excluir").statusCode()).isEqualTo(302);
        assertThat(ci.get("/atendimento/rota").body()).doesNotContain("Paciente Editado");
    }

    /** Uma tabela do SUS mínima (inventada no recorte, com o formato do DATASUS) na pasta temporária do teste. */
    private void tabelaDoSus(String competencia) throws Exception {
        Path pasta = temp.resolve("sigtap");
        Files.createDirectories(pasta);
        String proc = String.format("%-260s", "0302050027ATENDIMENTO DE TESTE") + "2I0001" + "0000" + "0000" + "00001571"
                + "0".repeat(36) + "06" + "      " + "9999" + competencia;
        String consolidado = String.format("%-260s", "0301010030CONSULTA DE TESTE") + "1I9999" + "0000" + "0000" + "00001571"
                + "0".repeat(36) + "01" + "      " + "9999" + competencia;
        Map<String, String> tabelas = Map.of("tb_procedimento.txt", proc + "\r\n" + consolidado, "rl_procedimento_registro.txt",
                "030205002702" + competencia + "\r\n030101003001" + competencia,
                "rl_procedimento_cid.txt", "0302050027M545S" + competencia, "rl_procedimento_ocupacao.txt",
                "0302050027223605" + competencia + "\r\n0301010030223505" + competencia,
                "rl_procedimento_servico.txt", "0302050027126005" + competencia, "rl_procedimento_detalhe.txt",
                "0302050027009" + competencia + "\r\n0301010030012" + competencia, "rl_procedimento_regra_cond.txt", "",
                "tb_ocupacao.txt", "223605FISIOTERAPEUTA GERAL", "tb_cid.txt", "M545DOR LOMBAR BAIXA");
        try (var zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(pasta.resolve("TabelaUnificada_" + competencia + ".zip")))) {
            for (var t : tabelas.entrySet()) {
                zip.putNextEntry(new java.util.zip.ZipEntry(t.getKey()));
                zip.write((t.getValue() + "\r\n").getBytes(StandardCharsets.ISO_8859_1));
                zip.closeEntry();
            }
        }
    }

    /** Um DBF de texto (dados inventados). */
    private static byte[] dbf(String[] colunas, String[]... linhas) {
        int largura = 40;
        int cabecalho = 32 + 32 * colunas.length + 1;
        int registro = 1 + largura * colunas.length;
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(cabecalho + registro * linhas.length + 1)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 3).put(new byte[3]).putInt(linhas.length).putShort((short) cabecalho).putShort((short) registro).put(new byte[20]);
        for (String c : colunas) {
            b.put(java.util.Arrays.copyOf(c.getBytes(StandardCharsets.US_ASCII), 11)).put((byte) 'C').put(new byte[4])
                    .put((byte) largura).put(new byte[15]);
        }
        b.put((byte) 13);
        for (String[] l : linhas) {
            b.put((byte) ' ');
            for (String v : l) {
                b.put(String.format("%-" + largura + "s", v).getBytes(StandardCharsets.US_ASCII));
            }
        }
        b.put((byte) 26);
        return b.array();
    }

    private static final String[] PACIENTE_DO_BPA = {"nome", "Ficticia Digitada", "nascimento", "1970-01-02", "sexo", "F", "raca", "03",
            "nacionalidade", "010", "cep", "26700-000", "municipio_ibge", "3300019", "cod_logradouro", "081", "endereco",
            "Rua Inventada", "bairro", "Centro"};

    private static String[] individual(String cpf, String dia, String... mais) {
        java.util.List<String> l = new java.util.ArrayList<>(java.util.List.of("instrumento", "I", "cnes", "7654321", "prof_cns",
                CNS_INVENTADO, "prof_nome", "Profissional Inventado", "cbo", "223605", "dia", dia, "procedimento", "03.02.05.002-7",
                "quantidade", "1", "cid", "m54.5", "servico", "126", "classificacao", "5", "carater", "1", "cpf", cpf));
        l.addAll(java.util.List.of(PACIENTE_DO_BPA));
        l.addAll(java.util.List.of(mais));
        return l.toArray(String[]::new);
    }

    private static int numero(HttpResponse<String> r, String parametro) {
        Matcher m = Pattern.compile(parametro + "=(\\d+)").matcher(r.headers().firstValue("Location").orElse(""));
        assertThat(m.find()).as(parametro + " em " + r.headers().map() + r.statusCode()).isTrue();
        return Integer.parseInt(m.group(1));
    }

    @Test
    void bpaDigitadoImportadoRecusadoComRelatorioECnes() throws Exception {
        tabelaDoSus("202703");
        Navegador fat = entrarNoPenna("bd1", "administrador");
        Navegador coord = entrarComo("bd2", "COORDENACAO", "ci");
        Navegador func = entrarComo("bd3", "FUNCIONARIO", "ci");
        HttpResponse<String> semSetor = fat.get("/atendimento/bpa/digitacao");
        assertThat(semSetor.statusCode()).isEqualTo(200);
        assertThat(semSetor.body()).contains("Escolha no alto da tela um setor que usa BPA").doesNotContain("Individualizado (BPA-I)");
        assertThat(fat.get("/atendimento/bpa/digitacao/nova").statusCode()).isEqualTo(400);
        fat.post("/atendimento/setor", "setor", String.valueOf(setor("ci")));
        fat.post("/atendimento/bpa/codigos", "cnes", "7654321", "orgao", "Secretaria Inventada", "sigla", "SMS", "cnpj",
                "11.222.333/0001-81", "destino", "Destino", "indicador", "M", "municipio_ibge", "3300019");
        for (String tela : new String[] {"/digitacao", "/digitacao/nova", "/importar", "/relatorio", "/consultas"}) {
            assertThat(func.get("/atendimento/bpa" + tela).statusCode()).as(tela).isEqualTo(403);
            assertThat(coord.get("/atendimento/bpa" + tela).statusCode()).as(tela).isEqualTo(tela.matches("/relatorio|/consultas") ? 200 : 403);
        }
        assertThat(coord.post("/atendimento/bpa/digitacao", individual(cpfNovo(), "2027-03-10")).statusCode()).isEqualTo(403);
        assertThat(coord.post("/atendimento/bpa/completar", "cpf", "1").statusCode()).isEqualTo(403);
        assertThat(func.get("/atendimento/bpa/buscar?tabela=profissional&q=a").statusCode()).isEqualTo(404);
        assertThat(new Navegador().get("/atendimento/bpa/buscar?tabela=cid&q=m54").statusCode()).isEqualTo(401);

        // digitar: guarda mesmo com erro, e a linha seguinte continua com a unidade e o profissional
        String cpf = cpfNovo();
        int a = numero(fat.post("/atendimento/bpa/digitacao", individual(cpf, "2027-03-10")), "de");
        assertThat(fat.get("/atendimento/bpa/digitacao/nova?de=" + a).body()).contains("Tudo certo", "Profissional Inventado",
                CNS_INVENTADO).doesNotContain(cpf);
        assertThat(fat.get("/atendimento/bpa/digitacao/nova?repetir=1&de=" + a).body()).contains(cpf);
        int b = numero(fat.post("/atendimento/bpa/digitacao", individual("", "2027-03-11", "autorizacao", "123")), "de");
        assertThat(fat.get("/atendimento/bpa/digitacao/" + b).body()).contains("Paciente sem CPF nem Cartão SUS");
        assertThat(fat.post("/atendimento/bpa/digitacao", individual("123456789012", "2027-03-10")).body()).contains("CPF: são até 11");
        assertThat(fat.post("/atendimento/bpa/completar", "cpf", cpf).body()).contains("Ficticia Digitada", "3300019");
        assertThat(fat.post("/atendimento/bpa/completar", "prof_cns", CNS_INVENTADO).body()).contains("Profissional Inventado");
        assertThat(coord.get("/atendimento/bpa?mes=2027-03").body()).contains("Ficticia Digitada");

        // consolidado: soma as iguais; exige a idade porque a tabela manda
        String[] c = {"instrumento", "C", "cnes", "7654321", "competencia", "2027-03", "cbo", "223505", "procedimento", "0301010030",
                "idade", "40", "quantidade", "30"};
        fat.post("/atendimento/bpa/digitacao", c);
        fat.post("/atendimento/bpa/digitacao", c);
        c[11] = "";
        fat.post("/atendimento/bpa/digitacao", c);
        assertThat(fat.get("/atendimento/bpa/digitacao?mes=2027-03&tipo=C&erros=1").body()).contains("O procedimento exige a idade")
                .doesNotContain("Ficticia Digitada");

        // um arquivo só com a atenção básica, outro só com o resto
        int pab = numero(fat.post("/atendimento/bpa/gerar", "mes", "2027-03", "apresentacao", "2027-03", "parte", "PAB"), "gerada");
        assertThat(new String(fat.bytes("/atendimento/bpa/remessas/" + pab + "/arquivo").body(), StandardCharsets.US_ASCII))
                .contains("0276543212027032235050010103010100300400000" + "60BPA").doesNotContain("0302050027");
        int mac = numero(fat.post("/atendimento/bpa/gerar", "mes", "2027-03", "apresentacao", "2027-03", "parte", "MAC"), "gerada");
        byte[] arquivo = fat.bytes("/atendimento/bpa/remessas/" + mac + "/arquivo").body();
        assertThat(new String(arquivo, StandardCharsets.US_ASCII)).contains("2236052027031000201" + "0302050027");   // folha segue a do outro
        assertThat(fat.get("/atendimento/bpa/remessas/" + mac + "/termo").body()).contains("Campo de controle", "Secretaria Inventada");
        assertThat(fat.post("/atendimento/bpa/digitacao", individual(cpf, "2027-03-12", "id", String.valueOf(a))).body())
                .contains("já está em um arquivo");
        fat.post("/atendimento/bpa/digitacao/excluir", "mes", "2027-03", "ids", String.valueOf(a));
        assertThat(fat.get("/atendimento/bpa/digitacao/" + a).statusCode()).isEqualTo(200);   // presa: não sai

        // o mesmo procedimento não vai nos dois tipos no mesmo mês
        int d = numero(fat.post("/atendimento/bpa/digitacao", "instrumento", "C", "cnes", "7654321", "competencia", "2027-03", "cbo",
                "223605", "procedimento", "0302050027", "quantidade", "1"), "de");
        assertThat(fat.get("/atendimento/bpa/digitacao?mes=2027-03&tipo=C").body()).contains("não pode ir nos dois");
        fat.post("/atendimento/bpa/digitacao/excluir", "mes", "2027-03", "ids", String.valueOf(d));
        assertThat(fat.get("/atendimento/bpa/digitacao/" + d).statusCode()).isEqualTo(404);

        // o SIA recusou: volta com o motivo e só vai de novo depois de "já corrigi"
        String recusar = "/atendimento/bpa/remessas/" + mac + "/recusar";
        assertThat(fat.post(recusar, "folha", "2", "sequencia", "1", "motivo", " ").body()).contains("Escreva o motivo");
        assertThat(fat.post(recusar, "folha", "2", "sequencia", "1", "motivo", "Profissional sem vinculo").statusCode()).isEqualTo(302);
        assertThat(fat.post(recusar, "folha", "2", "sequencia", "1", "motivo", "De novo").body()).contains("já estava recusada");
        assertThat(fat.get("/atendimento/bpa?mes=2027-03").body()).contains("Recusado pelo SIA: Profissional sem vinculo", "Já corrigi",
                "1 recusada(s)");
        fat.post("/atendimento/bpa/corrigido", "mes", "2027-03", "lancamento", String.valueOf(a));
        assertThat(fat.get("/atendimento/bpa?mes=2027-03").body()).doesNotContain("Recusado pelo SIA");

        // importar: o que já existe fica de fora, a não ser que se peça; o que não é remessa é recusado
        assertThat(fat.enviarArquivo("/atendimento/bpa/importar", "nada.txt", "oi".getBytes()).body()).contains("não é uma remessa");
        assertThat(fat.enviarArquivo("/atendimento/bpa/importar", "PAMAC.MAR", arquivo).body()).contains("ficaram de fora");
        assertThat(escrita.jdbc().sql("SELECT count(*) FROM atendimento.bpa_lancamento WHERE origem <> ''").query(Integer.class).single()).isZero();
        fat.post("/atendimento/bpa/digitacao/excluir", "mes", "2027-03", "ids", String.valueOf(a));
        assertThat(fat.enviarArquivo("/atendimento/bpa/importar", "PAMAC.MAR", arquivo).body()).contains("<span>1</span> de <span>1</span>");
        assertThat(fat.get("/atendimento/bpa/digitacao?mes=2027-03&q=pamac").body()).contains("FICTICIA DIGITADA", "Pronto");

        // CNES: arquivo errado não mexe; certo passa a avisar de quem não está na unidade
        String[] u = {"UNIDADE_ID", "CNES", "NOME_FANTA"};
        Map<String, byte[]> base = new HashMap<>(Map.of("LFCES004.DBF", dbf(u, new String[] {"U1", "7654321", "UNIDADE INVENTADA"}),
                "LFCES018.DBF", dbf(new String[] {"PROF_ID", "COD_CNS", "NOME_PROF"}, new String[] {"P1", CNS_INVENTADO, "NOME DO CNES"}),
                "LFCES021.DBF", dbf(new String[] {"UNIDADE_ID", "PROF_ID", "COD_CBO"}, new String[] {"U1", "P1", "223505"})));
        assertThat(fat.enviarArquivos("/atendimento/bpa/importar/cnes", "arquivos", base).body()).contains("Falta o arquivo LFCES032");
        base.put("LFCES032.DBF", dbf(new String[] {"UNIDADE_ID", "CODSERVICO", "COD_CLASS"}, new String[] {"U1", "126", "005"}));
        assertThat(fat.enviarArquivos("/atendimento/bpa/importar/cnes", "arquivos", base).body()).contains("Base importada");
        assertThat(fat.get("/atendimento/bpa?mes=2027-03").body()).contains("o profissional não está nesta unidade com este CBO", "Pronto");
        assertThat(fat.post("/atendimento/bpa/completar", "prof_cns", CNS_INVENTADO, "cnes", "7654321").body()).contains("NOME DO CNES");
        assertThat(fat.get("/atendimento/bpa/buscar?tabela=unidade&q=inventada").body()).contains("7654321");

        // relatório, planilha e consultas
        assertThat(fat.get("/atendimento/bpa/relatorio?mes=2027-03&valores=1").body()).contains("FICTICIA DIGITADA", "CONSULTA DE TESTE",
                "O procedimento exige a idade", "Total");
        assertThat(fat.get("/atendimento/bpa/relatorio?mes=2027-03&filtro=ERROS").body()).doesNotContain("FICTICIA DIGITADA");
        assertThat(fat.get("/atendimento/bpa/relatorio/csv?mes=2027-03&tipo=C").body()).contains("Consolidado").doesNotContain("FICTICIA");
        assertThat(fat.get("/atendimento/bpa/consultas?mes=2027-03&codigo=0302050027").body()).contains("ATENDIMENTO DE TESTE",
                "FISIOTERAPEUTA GERAL");
        for (String tabela : new String[] {"cbo", "cid", "classificacao", "municipio", "nacionalidade", "etnia", "logradouro", "carater",
                "raca", "complexidade", "financiamento", "unidade", "profissional", "equipe"}) {
            assertThat(fat.get("/atendimento/bpa/consultas?mes=2027-03&tabela=" + tabela).statusCode()).as(tabela).isEqualTo(200);
        }
        assertThat(func.get("/atendimento/bpa/buscar?tabela=cid&mes=2027-03&q=lombar").body()).contains("M545");
        assertThat(func.get("/atendimento/bpa/buscar?tabela=municipio&q=S%C3%A3o%20Paulo").body()).contains("São Paulo/SP");
        assertThat(func.get("/atendimento/bpa/buscar?tabela=cep&q=01001000").body()).contains("São Paulo");
        escrita.jdbc().sql("DELETE FROM atendimento.cnes_unidade").update();
    }

    @Test
    void bpaConfereGeraPrendeEDesfaz() throws Exception {
        tabelaDoSus("202703");
        Navegador coord = entrarComo("bp1", "COORDENACAO", "fisioterapia");
        Navegador func = entrarComo("bp2", "FUNCIONARIO", "fisioterapia");
        Navegador fat = entrarNoPenna("bp3", "administrador");
        String fisio = String.valueOf(setor("fisioterapia"));
        assertThat(fat.post("/atendimento/setor", "setor", fisio).statusCode()).isEqualTo(302);

        // o cadastro do Penna completa o do setor (só pelo documento)
        String cpf = cpfNovo();
        escrita.jdbc().sql("INSERT INTO public.paciente (cpf, cns, nome, nome_norm, mae, mae_norm, nascimento, sexo, raca, cep, "
                + "logradouro, cod_logradouro, numero, bairro, municipio_ibge, nacionalidade, criado_em, atualizado_em) VALUES (:c, '', "
                + "'Ficticia Do Banco', 'FICTICIA DO BANCO', 'Mae Inventada', 'MAE INVENTADA', '19700102', 'F', '03', '26700000', "
                + "'Rua Inventada', '081', '45', 'Centro', '3300019', '10', '2026-01-01', '2026-01-01')").param("c", cpf).update();
        assertThat(coord.get("/atendimento/encaminhamentos/novo?novo=1&q=" + cpf).body())
                .contains("Ficticia Do Banco", "Rua Inventada, 45", "26700000", "Completei com o cadastro");
        assertThat(coord.post("/atendimento/pacientes/do-banco", "cpf", cpf).body()).contains("Mae Inventada");
        assertThat(coord.post("/atendimento/pacientes/do-banco", "cpf", "123").body()).isEqualTo("{}");

        String[] p = pacienteNaFila(coord, "Ficticia Do Bpa");
        escrita.jdbc().sql("UPDATE atendimento.paciente SET cpf = :c WHERE id = :id").param("c", cpf)
                .param("id", Integer.parseInt(p[0])).update();
        for (String hora : new String[] {"08:00", "09:00"}) {
            escrita.jdbc().sql("INSERT INTO atendimento.atendimento (tratamento_id, inicio, resultado) VALUES (:t, :i::timestamp, 'ATENDIDO')")
                    .param("t", Integer.parseInt(p[1])).param("i", "2027-03-10 " + hora).update();
        }

        // quem entra em cada tela
        assertThat(func.get("/atendimento/bpa?mes=2027-03").statusCode()).isEqualTo(403);
        assertThat(coord.get("/atendimento/bpa/codigos").statusCode()).isEqualTo(403);
        assertThat(coord.post("/atendimento/bpa/gerar", "mes", "2027-03").statusCode()).isEqualTo(403);
        assertThat(coord.get("/atendimento/bpa?mes=2027-03").body()).contains("Ficticia Do Bpa", "Sem profissional na agenda",
                "Tratamento sem procedimento do SUS", "Falta o CNES do setor").doesNotContain("Gerar arquivo");

        // códigos: um errado não grava nada e devolve o digitado
        String t = "t" + tipoFisio + "_";
        assertThat(fat.post("/atendimento/bpa/codigos", "cnes", "1234567", t + "procedimento", "12").body())
                .contains("são 10 números", "1234567");
        assertThat(escrita.jdbc().sql("SELECT cnes FROM atendimento.setor WHERE slug = 'fisioterapia'").query(String.class).single()).isEmpty();
        assertThat(fat.post("/atendimento/bpa/codigos", "cnes", "1234567", "orgao", "Secretaria Inventada", "sigla", "SMS", "cnpj",
                "11.222.333/0001-81", "destino", "Destino", "indicador", "M", "municipio_ibge", "3300019", t + "procedimento",
                "03.02.05.002-7", t + "servico", "126", t + "classificacao", "005", t + "cid", "M54.5").statusCode()).isEqualTo(302);
        assertThat(coord.get("/atendimento/pacientes/novo").body()).contains("3300019");

        coord.post("/atendimento/perfil", "cns", CNS_INVENTADO, "cbo", "223605");
        escrita.jdbc().sql("UPDATE atendimento.atendimento SET profissional_id = :u WHERE tratamento_id = :t")
                .param("u", usuarioId("bp1")).param("t", Integer.parseInt(p[1])).update();
        // a tabela de teste deixa 1 por paciente no mês: o segundo fica pendente
        assertThat(fat.get("/atendimento/bpa?mes=2027-03").body()).contains("Pronto", "Passa do limite de 1", "Gerar arquivo");
        assertThat(fat.post("/atendimento/bpa/gerar", "mes", "2027-03", "apresentacao", "2027-07").body()).contains("até 3 meses");

        HttpResponse<String> gerou = fat.post("/atendimento/bpa/gerar", "mes", "2027-03", "apresentacao", "2027-04");
        assertThat(gerou.statusCode()).isEqualTo(302);
        String id = gerou.headers().firstValue("Location").orElseThrow().replaceAll(".*gerada=", "");
        HttpResponse<byte[]> r = fat.bytes("/atendimento/bpa/remessas/" + id + "/arquivo");
        String[] linhas = new String(r.body(), StandardCharsets.US_ASCII).split("\r\n");
        assertThat(linhas).hasSize(2);
        assertThat(linhas[0]).hasSize(130).startsWith("01#BPA#202704000001000001");
        assertThat(linhas[1]).hasSize(351).startsWith("031234567202703" + CNS_INVENTADO + "2236052027031000101" + "0302050027")
                .contains("RUA INVENTADA", cpf, "M545057000001");
        assertThat(coord.bytes("/atendimento/bpa/remessas/" + id + "/arquivo").statusCode()).isEqualTo(403);

        // preso à remessa: não se desfaz o "Atendido", nem fatura de novo
        int preso = escrita.jdbc().sql("SELECT id FROM atendimento.atendimento WHERE bpa_remessa_id = :r").param("r", Integer.parseInt(id))
                .query(Integer.class).single();
        coord.post("/atendimento/agenda/" + preso + "/resultado", "resultado", "AGENDADO", "depois", "CONTINUA");
        assertThat(escrita.jdbc().sql("SELECT resultado FROM atendimento.atendimento WHERE id = :i").param("i", preso)
                .query(String.class).single()).isEqualTo("ATENDIDO");
        assertThat(fat.get("/atendimento/bpa?mes=2027-03").body()).contains("Passa do limite de 1").doesNotContain("Gerar arquivo com");

        assertThat(fat.post("/atendimento/bpa/remessas/" + id + "/desfazer", "mes", "2027-03").statusCode()).isEqualTo(302);
        assertThat(fat.bytes("/atendimento/bpa/remessas/" + id + "/arquivo").statusCode()).isEqualTo(404);
        assertThat(fat.get("/atendimento/bpa?mes=2027-03").body()).contains("desfeito", "Gerar arquivo com");
        // sem a tabela do mês, confere com a mais nova e avisa
        assertThat(fat.get("/atendimento/bpa?mes=2027-05").body()).contains("tabela do SUS de 03/2027");

        escrita.jdbc().sql("DELETE FROM atendimento.atendimento WHERE tratamento_id = :t").param("t", Integer.parseInt(p[1])).update();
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
        assertThat(lista).contains("sem Cartão SUS ou CBO cadastrado");
        coord.post("/atendimento/perfil", "cns", CNS_INVENTADO, "cbo", "223605");
        escrita.jdbc().sql("UPDATE atendimento.atendimento SET profissional_id = :p WHERE tratamento_id = :t")
                .param("p", usuarioId("rc1")).param("t", Integer.parseInt(novo[1])).update();
        String csv = coord.get("/atendimento/recebidos/csv?mes=2027-02").body();
        assertThat(csv).contains("Olga Recebida Nova").contains("Fisioterapia").doesNotContain("Pedro");
        assertThat(csv).contains("\"" + CNS_INVENTADO + "\";\"223605\"");
        // outro setor e funcionário comum não veem
        assertThat(ci.get("/atendimento/recebidos?mes=2027-02").body()).doesNotContain("Olga Recebida Nova");
        // o funcionário tem a aba, mas só com o que ele mesmo atendeu
        escrita.jdbc().sql("UPDATE atendimento.atendimento SET profissional_id = NULL").update();
        assertThat(func.get("/atendimento/recebidos?mes=2027-02").body()).doesNotContain("Olga Recebida Nova");
        assertThat(func.get("/atendimento/recebidos/csv?mes=2027-02").body()).doesNotContain("Olga");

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
    void faturamentoCriaSetorTratamentosECodigos() throws Exception {
        Navegador fat = entrarNoPenna("st1", "administrador");
        Navegador master = entrarNoPenna("st2", "master");
        Navegador coord = entrarComo("st3", "COORDENACAO", "ci");
        String setores = "/atendimento/configuracoes/setores";
        for (Navegador n : java.util.List.of(master, coord)) {
            assertThat(n.get(setores).statusCode()).isEqualTo(403);
            assertThat(n.post(setores + "/novo", "nome", "Invadido").statusCode()).isEqualTo(403);
        }
        assertThat(master.get("/atendimento/configuracoes").statusCode()).isEqualTo(403);
        assertThat(master.post("/atendimento/configuracoes/tratamentos/novo", "nome", "X", "cor", "#112233").statusCode()).isEqualTo(403);

        // setor: valida, cria com as listas de outro e já abre os tratamentos dele
        assertThat(fat.get("/atendimento").body()).contains("href=\"/atendimento/configuracoes\"");
        assertThat(fat.get("/atendimento/configuracoes").body()).contains("Escolha um setor", setores);
        assertThat(fat.post(setores + "/novo", "nome", "fisioterapia").body()).contains("Já existe um setor com esse nome");
        assertThat(fat.post(setores + "/novo", "nome", "Odontologia", "cnes", "12").body()).contains("são 7 números", "Odontologia");
        assertThat(fat.post(setores + "/novo", "nome", "Saúde Inventada", "cnes", "7654321", "copiar",
                String.valueOf(setor("fisioterapia"))).headers().firstValue("Location")).contains("/atendimento/configuracoes?aba=listas");
        int novo = setor("saude-inventada");
        assertThat(fat.get("/atendimento/configuracoes").body()).contains("Lombalgia", "Concluiu o tratamento", "Procedimento do SUS",
                "Nenhum tratamento ainda").doesNotContain("Pessoas do setor");
        assertThat(fat.get("/atendimento/configuracoes?aba=equipe").body()).doesNotContain("Pessoas do setor");

        // tratamento com os códigos: um código errado não grava nada
        String t = "/atendimento/configuracoes/tratamentos/";
        assertThat(fat.post(t + "novo", "nome", "Tratamento Fat", "cor", "#112233", "procedimento", "12").body())
                .contains("são 10 números", "value=\"Tratamento Fat\"");
        assertThat(fat.post(t + "novo", "nome", "Tratamento Fat", "cor", "#112233", "procedimento", "03.02.05.002-7", "servico", "126",
                "classificacao", "005", "cid", "m54.5").body()).contains("Tratamento adicionado", "0302050027", "M545");
        int id = escrita.jdbc().sql("SELECT id FROM atendimento.tipo_tratamento WHERE nome = 'Tratamento Fat'").query(Integer.class).single();
        assertThat(fat.post(t + id + "/editar", "nome", "Tratamento Novo", "cor", "#112233", "ordem", "3", "procedimento", "0309050057",
                "servico", "", "classificacao", "", "cid", "").body()).contains("Tratamento atualizado", "0309050057");
        assertThat(fat.get("/atendimento/bpa/codigos").body()).contains("Tratamento Novo", "0309050057", "7654321");
        assertThat(fat.post("/atendimento/configuracoes/equipe/novo", "login", "invadida", "nome", "X", "senha", SENHA).statusCode())
                .isEqualTo(403);

        // a coordenação edita sem ver nem apagar os códigos
        usuarios.criar("st4", "Pessoa st4", SENHA, "digitador", "apac", "sistema");
        escrita.jdbc().sql("INSERT INTO atendimento.perfil_usuario (usuario_id, perfil, setor_id) VALUES (:u, 'COORDENACAO', :s)")
                .param("u", usuarioId("st4")).param("s", novo).update();
        Navegador daqui = new Navegador();
        daqui.post("/atendimento/entrar", "login", "st4", "senha", SENHA);
        assertThat(daqui.get("/atendimento/configuracoes").body()).contains("Tratamento Novo").doesNotContain("0309050057");
        daqui.post(t + id + "/editar", "nome", "Tratamento Coord", "cor", "#112233", "ordem", "1", "procedimento", "1111111111");
        assertThat(escrita.jdbc().sql("SELECT bpa_procedimento FROM atendimento.tipo_tratamento WHERE id = :i AND nome = 'Tratamento Coord'")
                .param("i", id).query(String.class).single()).isEqualTo("0309050057");

        // renomear não troca o identificador; desativar só sem ninguém entrando por ele; o CEOF nunca
        assertThat(fat.post(setores + "/" + novo + "/editar", "nome", "Saúde Renomeada", "cnes", "").body()).contains("Setor atualizado");
        assertThat(setor("saude-inventada")).isEqualTo(novo);
        assertThat(fat.post(setores + "/" + novo + "/ativo", "ativo", "false").body()).contains("1 pessoa(s) ainda entram");
        assertThat(fat.post(setores + "/" + setor("ceof") + "/ativo", "ativo", "false").body()).contains("não pode ser desativado");
        usuarios.definirAtivo("st4", false, "sistema");
        assertThat(fat.post(setores + "/" + novo + "/ativo", "ativo", "false").body()).contains("Setor desativado");
        assertThat(fat.post(setores + "/" + novo + "/abrir").statusCode()).isEqualTo(404);
        assertThat(fat.post(setores + "/99999/editar", "nome", "Nada").statusCode()).isEqualTo(404);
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
        assertThat(coord.get("/atendimento").body()).contains("/atendimento/configuracoes?aba=equipe");
        assertThat(func.get("/atendimento").body()).doesNotContain("aba=equipe");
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

    private static final String CNS_INVENTADO = "700000000000005";
    private static final String CPF_INVENTADO = "52998224725";

    private Navegador entrarNoPenna(String login, String perfil) throws Exception {
        usuarios.criar(login, "Pessoa " + login, SENHA, perfil, "", "sistema");
        Navegador n = new Navegador();
        assertThat(n.post("/atendimento/entrar", "login", login, "senha", SENHA).statusCode()).isEqualTo(302);
        return n;
    }

    private String gravado(String login, String campo) {
        return escrita.jdbc().sql("SELECT " + campo + " FROM atendimento.dados_profissionais WHERE usuario_id = :u")
                .param("u", usuarioId(login)).query(String.class).optional().orElse(null);
    }

    @Test
    void dadosProfissionaisEntramNoCadastroEErroNaoPerdeODigitado() throws Exception {
        Navegador coord = entrarComo("dp1", "COORDENACAO", "fisioterapia");
        String[] base = {"login", "dpnova", "nome", "Fulana Digitada", "senha", "senha-provisoria-1", "cbo", "2236-05"};
        String[] ruim = java.util.Arrays.copyOf(base, 10);
        ruim[8] = "cns";
        ruim[9] = "700000000000006";
        assertThat(coord.post("/atendimento/configuracoes/equipe/novo", ruim).body()).contains("CNS) do profissional inválido")
                .contains("value=\"Fulana Digitada\"").contains("value=\"2236-05\"").doesNotContain("senha-provisoria-1");
        assertThat(usuarios.obter("dpnova")).isEmpty();
        ruim[9] = "700 0000 0000 0005";
        assertThat(coord.post("/atendimento/configuracoes/equipe/novo", ruim).body()).contains("Conta criada.").contains("dados completos");
        assertThat(gravado("dpnova", "cns")).isEqualTo(CNS_INVENTADO);
        assertThat(gravado("dpnova", "cbo")).isEqualTo("223605");

        // o faturamento cria com e sem os dados: o que falta aparece como pendente
        Navegador fat = entrarNoPenna("dpfat", "administrador");
        String ci = String.valueOf(setor("ci"));
        assertThat(fat.post("/atendimento/usuarios/novo", "tipo", "FUNCIONARIO", "setor", ci, "login", "dpci", "nome", "Psi", "senha",
                "senha-provisoria-1", "cbo", "12").body()).contains("O CBO tem 6 posições");
        assertThat(usuarios.obter("dpci")).isEmpty();
        assertThat(fat.post("/atendimento/usuarios/novo", "tipo", "FUNCIONARIO", "setor", ci, "login", "dpci", "nome", "Psi", "senha",
                "senha-provisoria-1").body()).contains("Usuário criado.").contains("Falta CNS ou CBO");
        assertThat(gravado("dpci", "cns")).isNull();
        String url = "/atendimento/usuarios/" + usuarioId("dpci") + "/profissional";
        assertThat(fat.post(url, "cns", CNS_INVENTADO, "cbo", "251510", "conselho", "crp", "registro", "05/1", "registroUf", "rj")
                .statusCode()).isEqualTo(302);
        assertThat(fat.get(url).body()).contains(CNS_INVENTADO).contains("251510").contains("CRP");
    }

    @Test
    void cadaUmEditaOProprioPerfilESoQuemPodeEditaODosOutros() throws Exception {
        Navegador func = entrarComo("pf1", "FUNCIONARIO", "fisioterapia");
        Navegador coord = entrarComo("pf2", "COORDENACAO", "fisioterapia");
        Navegador outra = entrarComo("pf3", "COORDENACAO", "ci");
        assertThat(func.get("/atendimento").body()).contains("/atendimento/perfil");
        assertThat(func.get("/atendimento/perfil").body()).contains("Meu perfil").contains("Pessoa pf1");
        assertThat(func.post("/atendimento/perfil", "cns", CNS_INVENTADO, "cpf", "529.982.247-25", "cbo", "223605").statusCode())
                .isEqualTo(302);
        assertThat(gravado("pf1", "cpf")).isEqualTo(CPF_INVENTADO);
        assertThat(func.post("/atendimento/perfil", "cns", CNS_INVENTADO, "cpf", "11111111111").body()).contains("CPF do profissional inválido");
        assertThat(gravado("pf1", "cbo")).isEqualTo("223605");

        // a auditoria diz o que mudou, sem o documento
        String fato = escrita.jdbc().sql("SELECT depois FROM auditoria WHERE acao = 'dados_profissionais' AND usuario = 'pf1'")
                .query(String.class).single();
        assertThat(fato).isEqualTo("cns, cpf, cbo");

        String daEquipe = "/atendimento/configuracoes/equipe/" + usuarioId("pf1") + "/profissional";
        String doUsuario = "/atendimento/usuarios/" + usuarioId("pf1") + "/profissional";
        assertThat(coord.get(daEquipe).body()).contains(CNS_INVENTADO);
        assertThat(coord.post(daEquipe, "cns", CNS_INVENTADO, "cbo", "223635").statusCode()).isEqualTo(302);
        assertThat(gravado("pf1", "cbo")).isEqualTo("223635");
        assertThat(outra.get(daEquipe).statusCode()).isEqualTo(404);
        assertThat(outra.post(daEquipe, "cbo", "251510").statusCode()).isEqualTo(404);
        assertThat(func.get(daEquipe).statusCode()).isEqualTo(403);
        assertThat(func.get(doUsuario).statusCode()).isEqualTo(403);
        assertThat(coord.get(doUsuario).statusCode()).isEqualTo(403);

        // o master só olha: mexe no próprio perfil e em mais nada
        Navegador master = entrarNoPenna("pfmaster", "master");
        assertThat(master.get(doUsuario).statusCode()).isEqualTo(403);
        assertThat(master.post(doUsuario, "cbo", "251510").statusCode()).isEqualTo(403);
        assertThat(master.post("/atendimento/perfil", "cbo", "251510").statusCode()).isEqualTo(302);
        assertThat(gravado("pf1", "cbo")).isEqualTo("223635");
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
        assertThat(coord.get("/atendimento/auditoria").statusCode()).isEqualTo(403);
        assertThat(ci.get("/atendimento/auditoria").statusCode()).isEqualTo(403);
        usuarios.criar("aufat", "Faturamento Auditor", SENHA, "administrador", "", "sistema");
        Navegador fat = new Navegador();
        assertThat(fat.post("/atendimento/entrar", "login", "aufat", "senha", SENHA).statusCode()).isEqualTo(302);
        String pagina = fat.get("/atendimento/auditoria").body();
        assertThat(pagina).contains("Vera Auditada Cinco").contains("Pessoa au2");
        assertThat(fat.get("/atendimento/auditoria?usuario=" + usuarioId("au1")).body()).doesNotContain("Vera Auditada Cinco");
        assertThat(fat.get("/atendimento/auditoria?usuario=" + usuarioId("au2") + "&q=vera&tipo=ENCAMINHAMENTO&de=2020-01-01").body())
                .contains("Vera Auditada Cinco");
        // filtro por setor e a parte do Penna (entradas, contas)
        fat.post("/atendimento/setor", "setor", String.valueOf(setor("ci")));
        assertThat(fat.get("/atendimento/auditoria").body()).doesNotContain("Vera Auditada Cinco");
        fat.post("/atendimento/setor", "setor", "todos");
        assertThat(fat.get("/atendimento/auditoria?origem=penna&usuario=" + usuarioId("au2")).body())
                .contains("Pessoa au2").contains("entrar");
        // filtro mal escrito não derruba a tela
        assertThat(fat.get("/atendimento/auditoria?usuario=abc&de=ontem&pagina=999").statusCode()).isEqualTo(200);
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

    // ------------------------------------------------------------------ correções da revisão de 23/12/2026

    private HttpResponse<String> comoPagina(Navegador n, String caminho) throws Exception {
        return n.enviar(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + porta + caminho)).header("Accept", "text/html").GET());
    }

    @Test
    void contaDesativadaOuSenhaTrocadaDerrubaQuemEstaDentro() throws Exception {
        Navegador n = entrarComo("cai1", "FUNCIONARIO", "fisioterapia");
        assertThat(n.get("/atendimento/pacientes").statusCode()).isEqualTo(200);
        usuarios.definirAtivo("cai1", false, "sistema");
        assertThat(n.get("/atendimento/pacientes").headers().firstValue("Location").orElse("")).endsWith("/atendimento/entrar");
        assertThat(n.post("/atendimento/pacientes/novo", "nome", "Nao Grava").headers().firstValue("Location").orElse(""))
                .endsWith("/atendimento/entrar");
        usuarios.definirAtivo("cai1", true, "sistema");
        assertThat(n.get("/atendimento/pacientes").statusCode()).as("reativar não devolve a sessão antiga").isEqualTo(302);

        Navegador a = entrarComo("cai2", "FUNCIONARIO", "fisioterapia");
        Navegador b = new Navegador();
        b.post("/atendimento/entrar", "login", "cai2", "senha", SENHA);
        // trocar a própria senha: esta sessão continua e a do outro computador cai
        assertThat(a.post("/atendimento/senha", "atual", SENHA, "nova", "outra-senha-inventada", "repetir", "outra-senha-inventada")
                .statusCode()).isEqualTo(302);
        assertThat(a.get("/atendimento/pacientes").statusCode()).isEqualTo(200);
        assertThat(b.get("/atendimento/pacientes").statusCode()).isEqualTo(302);
        // a senha redefinida por outra pessoa derruba todas
        usuarios.redefinirSenha("cai2", "terceira-senha-inventada", "sistema");
        assertThat(a.get("/atendimento/pacientes").statusCode()).isEqualTo(302);
    }

    @Test
    void naoMarcaAtendidoNoFuturoNemDuasVezesNoMesmoHorario() throws Exception {
        Navegador n = entrarComo("dup1", "FUNCIONARIO", "fisioterapia");
        String[] p = pacienteNaFila(n, "Otavia Repetida Inventada");
        String futuro = "2027-10-04";    // para os testes, hoje é 01/08/2027
        assertThat(n.post("/atendimento/agenda/novo", "tratamento", p[1], "data", futuro, "hora", "09:00", "tipo", "SESSAO")
                .statusCode()).isEqualTo(204);
        String id = idDoHorario(n.get("/atendimento/agenda/dia?data=" + futuro).body());
        HttpResponse<String> cedo = n.post("/atendimento/agenda/" + id + "/atendido");
        assertThat(cedo.statusCode()).isEqualTo(400);
        assertThat(cedo.body()).contains("só dá para marcar");
        assertThat(n.post("/atendimento/agenda/" + id + "/resultado", "resultado", "FALTOU").body()).contains("só dá para marcar");
        assertThat(n.post("/atendimento/agenda/" + id + "/resultado", "resultado", "JUSTIFICADA").statusCode())
                .as("avisou antes que não vem").isEqualTo(204);

        String[] novo = {"tratamento", p[1], "data", AMANHA, "hora", "13:10", "tipo", "SESSAO"};
        assertThat(n.post("/atendimento/agenda/novo", novo).statusCode()).isEqualTo(204);
        HttpResponse<String> repetido = n.post("/atendimento/agenda/novo", novo);
        assertThat(repetido.statusCode()).isEqualTo(200);
        assertThat(repetido.body()).contains("já tem um horário em");
        String certo = String.valueOf(escrita.jdbc().sql("SELECT id FROM atendimento.atendimento WHERE tratamento_id = :t AND resultado = 'AGENDADO'")
                .param("t", Integer.parseInt(p[1])).query(Integer.class).single());
        assertThat(n.post("/atendimento/agenda/" + certo + "/atendido").statusCode()).isEqualTo(204);
        assertThat(n.post("/atendimento/agenda/" + certo + "/atendido").statusCode()).isEqualTo(204);
        assertThat(escrita.jdbc().sql("SELECT count(*) FROM atendimento.evento WHERE tratamento_id = :t AND tipo = 'ATENDIDO'")
                .param("t", Integer.parseInt(p[1])).query(Integer.class).single()).as("o segundo clique não repete o histórico").isEqualTo(1);

        for (String ano : new String[] {"1800-01-01", "2199-01-01"}) {
            assertThat(n.post("/atendimento/agenda/novo", "tratamento", p[1], "data", ano, "hora", "09:00", "tipo", "SESSAO").body())
                    .contains("Confira o ano");
        }
    }

    @Test
    void bpaSeguraRepetidoEDataQueAindaNaoChegou() throws Exception {
        Navegador coord = entrarComo("dup2", "COORDENACAO", "fisioterapia");
        String[] p = pacienteNaFila(coord, "Quiteria Repetida Bpa");
        // já gravados assim (por exemplo, vindos de outro sistema)
        for (String quando : new String[] {"2027-06-10 08:00", "2027-06-10 08:00", "2027-11-10 08:00"}) {
            escrita.jdbc().sql("INSERT INTO atendimento.atendimento (tratamento_id, inicio, resultado) VALUES (:t, :i::timestamp, 'ATENDIDO')")
                    .param("t", Integer.parseInt(p[1])).param("i", quando).update();
        }
        assertThat(coord.get("/atendimento/bpa?mes=2027-06").body()).containsOnlyOnce("Repetido: o paciente");
        assertThat(coord.get("/atendimento/bpa?mes=2027-11").body()).contains("ainda não chegou");
        assertThat(comoPagina(coord, "/atendimento/bpa?mes=2027-99").statusCode()).isEqualTo(400);
        assertThat(comoPagina(coord, "/atendimento/bpa?mes=2027-99").body()).contains("Mês inválido", "Voltar ao início");
    }

    @Test
    void erroViraMensagemENaoTelaCrua() throws Exception {
        Navegador n = entrarComo("err1", "FUNCIONARIO", "fisioterapia");
        for (String c : new String[] {"/pacientes/abc", "/agenda?tratamento=abc", "/fila?tipo=abc"}) {
            HttpResponse<String> r = comoPagina(n, "/atendimento" + c);
            assertThat(r.statusCode()).as(c).isEqualTo(400);
            assertThat(r.body()).as(c).contains("Voltar ao início").doesNotContain("Internal Server Error");
        }
        assertThat(comoPagina(n, "/atendimento/nao-existe").body()).contains("Esta página não existe.");
        assertThat(comoPagina(n, "/atendimento/usuarios").body()).contains("Sem permissão", "Voltar ao início");
        assertThat(n.post("/atendimento/agenda/novo", "data", AMANHA).statusCode()).isEqualTo(400);
        assertThat(n.get("/atendimento/pacientes?q=%00").statusCode()).isEqualTo(400);
        assertThat(n.post("/atendimento/pacientes/novo", "nome", "A\0B").statusCode()).isEqualTo(400);
        Navegador ci = entrarComo("err2", "COORDENACAO", "ci");
        assertThat(ci.post("/atendimento/rota/999999/excluir").statusCode()).isIn(404, 405);
    }

    @Test
    void cadastroRecusaDadoImpossivelEQuemSoConsultaNaoVeOsBotoes() throws Exception {
        Navegador n = entrarComo("lim1", "FUNCIONARIO", "fisioterapia");
        String[] base = {"nome", "x".repeat(121), "data_nascimento", "1800-01-01", "sexo", "F", "telefone", "xxxx", "cpf", cpfNovo()};
        assertThat(n.post("/atendimento/pacientes/novo", base).body()).contains("O nome passou de 120 letras", "Confira o ano",
                "O telefone tem pelo menos 8");
        // telefone antigo e curto não trava a correção de outro dado
        String[] p = pacienteNaFila(n, "Rita Telefone Antigo");
        escrita.jdbc().sql("UPDATE atendimento.paciente SET telefone = '123' WHERE id = " + p[0]).update();
        assertThat(n.post("/atendimento/pacientes/" + p[0] + "/editar", "nome", "Rita Telefone Velho", "telefone", "123").statusCode())
                .isEqualTo(302);
        Navegador fat = entrarNoPenna("lim2", "analista");
        fat.post("/atendimento/setor", "setor", String.valueOf(setor("fisioterapia")));
        assertThat(fat.get("/atendimento").body()).contains("fv-leitura", "btn btn-primary fv-escreve");
    }
}
