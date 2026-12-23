package br.com.penna.paridade;

import static br.com.penna.paridade.FichasParidadeTest.ler;
import static org.assertj.core.api.Assertions.assertThat;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.layout.PlanilhaExcel;
import br.com.penna.nucleo.referencia.Tabelas;
import br.com.penna.nucleo.remessa.Estabelecimento;
import br.com.penna.nucleo.remessa.Referencias;
import br.com.penna.nucleo.servicos.Ambiente;
import br.com.penna.nucleo.servicos.Arquivos;
import br.com.penna.nucleo.servicos.Mensagens;
import br.com.penna.nucleo.servicos.PlanilhaValidada;
import br.com.penna.nucleo.servicos.PlanoExportacao;
import br.com.penna.nucleo.servicos.ResultadoExportacao;
import br.com.penna.nucleo.servicos.Servicos;
import br.com.penna.nucleo.validacao.Contexto;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;

/**
 * Paridade dos casos de uso ({@code penna.services}) com os vetores de {@code paridade/vetores_servicos.py} e com o
 * corpus de ponta a ponta: a leitura da planilha pelo pandas, os textos do fim da exportação, os arquivos e a
 * exportação de cada planilha do corpus, byte a byte.
 */
class ServicosParidadeTest {

    private final Path esperado = Esperado.localizar().pasta();
    private final Path pasta = esperado.resolve("vetores").resolve("servicos");
    private final Path raiz = esperado.getParent().getParent();
    private final Path bases = raiz.resolve("dados").resolve("bases_sia");

    @TempDir
    Path temp;

    /** O {@code ambiente_fixo} do gerador: config fictício, estabelecimento fixo, sem remessas e sem SIGTAP. */
    private Ambiente ambiente(Path remessas) {
        Configuracao config = Configuracao.ler(raiz.resolve("penna_config.example.json"));
        Tabelas tabelas = Tabelas.naPasta(bases);
        Contexto.Fontes fontes = new Contexto.Fontes(tabelas, null, bases, raiz.resolve("nao-existe-instalacao-antiga"),
                () -> {
                    throw new AssertionError("o histórico de remessas não devia ser lido");
                });
        Contexto.Bases soHistorico = new Contexto.Bases(null, null, null, null, null, null, null, null, Set.of());
        Estabelecimento est = new Estabelecimento("ESTABELECIMENTO EXEMPLO", "EXEMPLO", "12345678000195",
                "SECRETARIA MUNICIPAL DE SAUDE EXEMPLO", "M", "1234567");
        return new Ambiente(config, est, Referencias.ler(tabelas),
                sigtap -> new Contexto.Opcoes(soHistorico, fontes, config, true, false), () -> Set.of(),
                () -> {
                    throw new AssertionError("sem lista de números não há controle");
                }, remessas, () -> LocalDateTime.of(2026, 7, 1, 10, 0, 0), () -> {
                    throw new AssertionError("sem fichas no plano");
                });
    }

    @TestFactory
    Stream<DynamicTest> carregarPlanilhaIgualAoPandas() {
        List<DynamicTest> testes = new ArrayList<>();
        for (JsonNode c : ler(pasta.resolve("carregar.json"))) {
            String nome = c.get("nome").asString();
            testes.add(DynamicTest.dynamicTest(nome, () -> confereCarregar(pasta.resolve("planilhas")
                    .resolve(c.get("arquivo").asString()), c.get("resultado"))));
        }
        return testes.stream();
    }

    private static void confereCarregar(Path arquivo, JsonNode esperado) {
        PlanilhaExcel.Carregada lida;
        try {
            lida = PlanilhaExcel.carregar(arquivo);
        } catch (java.io.IOException | RuntimeException e) {  // permitido: IllegalCatch - a quebra do Python também é referência
            assertThat(ProntuariosParidadeTest.erro(e)).isEqualTo(esperado.asString());
            return;
        }
        assertThat(esperado.isString()).as("o Python quebrou com %s", esperado).isFalse();
        List<String> colunas = new ArrayList<>();
        esperado.get("colunas").forEach(n -> colunas.add(n.asString()));
        assertThat(lida.colunas()).isEqualTo(colunas);
        List<Integer> excel = new ArrayList<>();
        esperado.get("excel").forEach(n -> excel.add(n.asInt()));
        assertThat(lida.linhasExcel()).isEqualTo(excel);
        assertThat(lida.linhas()).hasSize(esperado.get("linhas").size());
        for (int i = 0; i < lida.linhas().size(); i++) {
            List<String> valores = new ArrayList<>();
            for (String coluna : lida.colunas()) {
                valores.add(lida.linhas().get(i).get(coluna));
            }
            List<String> previsto = new ArrayList<>();
            esperado.get("linhas").get(i).forEach(n -> previsto.add(n.asString()));
            assertThat(valores).as("linha %d", i).isEqualTo(previsto);
        }
    }

    // ------------------------------------------------------------------ de ponta a ponta: o corpus

    @TestFactory
    Stream<DynamicTest> corpusExportaOsMesmosArquivos() throws IOException {
        List<DynamicTest> testes = new ArrayList<>();
        try (Stream<Path> planilhas = Files.list(esperado.getParent().resolve("corpus"))) {
            for (Path planilha : planilhas.filter(p -> p.toString().endsWith(".xlsx")).sorted().toList()) {
                String caso = planilha.getFileName().toString().replace(".xlsx", "");
                testes.add(DynamicTest.dynamicTest(caso, () -> confereCaso(caso, planilha)));
            }
        }
        return testes.stream();
    }

    private void confereCaso(String caso, Path origem) throws IOException {
        Path dir = Files.createDirectories(temp.resolve(caso));
        Path excel = Files.copy(origem, dir.resolve(origem.getFileName()));
        Ambiente ambiente = ambiente(dir.resolve("remessas"));
        List<String> etapas = new ArrayList<>();
        PlanilhaValidada v = Servicos.validarArquivo(excel, "", (t, d) -> etapas.add(t), null, ambiente);
        assertThat(etapas).containsExactly("Lendo a planilha…", "Conferindo a consistência…");
        Path ref = esperado.resolve(caso);
        JsonNode resultado = ler(ref.resolve("resultado.json"));
        assertThat(v.ocorrencias().relatorio()).isEqualTo(Files.readString(ref.resolve("validacao.txt"),
                StandardCharsets.UTF_8));
        assertThat(v.planilha()).hasSize(resultado.get("linhas").asInt());
        assertThat(v.competencia()).isEqualTo(resultado.get("competencia").asString());
        assertThat(v.ocorrencias().temErros()).isEqualTo(resultado.get("reprovada").asBoolean());
        if (v.ocorrencias().temErros() || v.planilha().isEmpty()) {
            return;
        }
        ResultadoExportacao r = Servicos.exportar(v.planilha(), excel, new PlanoExportacao(true, false),
                v.competencia(), resultado.get("nome_txt").asString().substring(resultado.get("nome_txt").asString().lastIndexOf('.')), (t, d) -> { },
                ambiente);
        assertThat(r.txt().getFileName().toString()).isEqualTo(resultado.get("nome_txt").asString());
        assertThat(r.avisoRemessa()).isEmpty();
        assertThat(Files.readAllBytes(r.txt())).isEqualTo(Files.readAllBytes(ref.resolve("saida.txt")));
        assertThat(Files.readAllBytes(r.comprovante())).isEqualTo(Files.readAllBytes(ref.resolve("comprovante.txt")));
        assertThat(Files.readAllBytes(r.demonstrativo()))
                .isEqualTo(Files.readAllBytes(ref.resolve("demonstrativo.txt")));
    }

    // ------------------------------------------------------------------ mensagens e arquivos

    private static final boolean WINDOWS = java.io.File.separatorChar == '\\';

    private static Path caminho(JsonNode no) {
        // os caminhos gravados são do Windows (C:\\x\\...); no Linux a barra invertida faria parte do nome
        return no.isNull() ? null : Path.of(WINDOWS ? no.asString() : no.asString().replace('\\', '/'));
    }

    private static String comCaminhos(JsonNode texto) {
        return WINDOWS ? texto.asString() : texto.asString().replace('\\', '/');
    }

    private static ResultadoExportacao resultado(JsonNode r) {
        return new ResultadoExportacao(caminho(r.get("txt")), caminho(r.get("comprovante")),
                caminho(r.get("demonstrativo")), r.get("aviso_remessa").asString(), caminho(r.get("fichas")),
                r.get("total_fichas").asInt());
    }

    @TestFactory
    Stream<DynamicTest> mensagensIguaisAoPython() {
        JsonNode m = ler(pasta.resolve("mensagens.json"));
        List<DynamicTest> testes = new ArrayList<>();
        int i = 0;
        for (JsonNode c : m.get("rotulos")) {
            testes.add(DynamicTest.dynamicTest("rotulo " + i++, () -> assertThat(
                    Mensagens.rotuloDoQueSaiu(resultado(c.get(0)))).isEqualTo(c.get(1).asString())));
        }
        i = 0;
        for (JsonNode c : m.get("status")) {
            testes.add(DynamicTest.dynamicTest("status " + i++, () -> assertThat(Mensagens.statusExportacao(
                    resultado(c.get(0)), c.get(1).asInt(), c.get(2).asString(), c.get(3).asString(),
                    c.get(4).asString())).isEqualTo(c.get(5).asString())));
        }
        i = 0;
        for (JsonNode c : m.get("dialogo")) {
            testes.add(DynamicTest.dynamicTest("dialogo " + i++, () -> assertThat(Mensagens.mensagemExportacao(
                    resultado(c.get(0)), c.get(1).asInt(), c.get(2).asString(), c.get(3).asString(),
                    caminho(c.get(4)), c.get(5).asString(), "{n_avs} aviso(s) encontrados."))
                    .isEqualTo(comCaminhos(c.get(6)))));
        }
        return testes.stream();
    }

    @TestFactory
    Stream<DynamicTest> arquivosIguaisAoPython() throws IOException {
        JsonNode a = ler(pasta.resolve("arquivos.json"));
        List<DynamicTest> testes = new ArrayList<>();
        for (JsonNode c : a.get("tamanhos")) {
            testes.add(DynamicTest.dynamicTest("tamanho " + c.get(0), () -> assertThat(
                    Arquivos.formatarTamanhoBytes(c.get(0).asLong())).isEqualTo(c.get(1).asString())));
        }
        Path existentes = Files.createDirectories(temp.resolve("existentes"));
        for (JsonNode c : a.get("eh_planilha")) {
            String nome = c.get(0).asString();
            if (!nome.equals("nao_existe.xlsx")) {
                Files.write(existentes.resolve(nome), new byte[] {'x'});
            }
            testes.add(DynamicTest.dynamicTest("planilha " + nome, () -> assertThat(
                    Arquivos.ehPlanilhaExcel(existentes.resolve(nome))).isEqualTo(c.get(1).asBoolean())));
        }
        for (JsonNode c : a.get("regras_desativadas")) {
            List<String> regras = null;
            if (!c.get(0).isNull()) {
                regras = new ArrayList<>();
                for (JsonNode r : c.get(0)) {
                    regras.add(r.asString());
                }
            }
            List<String> r = regras;
            testes.add(DynamicTest.dynamicTest("regras " + c.get(0), () -> assertThat(
                    Servicos.textoRegrasDesativadas(r)).isEqualTo(c.get(1).asString())));
        }
        return testes.stream();
    }
}
