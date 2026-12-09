package br.com.penna.nucleo.servicos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.fichas.Constantes;
import br.com.penna.nucleo.fichas.Fichas;
import br.com.penna.nucleo.fichas.Modelo;
import br.com.penna.nucleo.fichas.TextoFicha;
import br.com.penna.nucleo.referencia.Tabelas;
import br.com.penna.nucleo.remessa.Estabelecimento;
import br.com.penna.nucleo.remessa.Referencias;
import br.com.penna.nucleo.validacao.Contexto;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Os testes do Python dos casos de uso ({@code tests/test_servicos.py}, o fluxo de
 * {@code tests/test_exportacao_opcoes.py} sem a tela e o {@code resolver_sigtap} de
 * {@code tests/test_sigtap_automatico.py}), portados.
 */
class ServicosTest {

    private static final LocalDateTime AGORA = LocalDateTime.of(2026, 7, 1, 10, 0, 0);

    @TempDir
    Path tmp;

    private static Path raiz() {
        for (Path p = Path.of("").toAbsolutePath(); p != null; p = p.getParent()) {
            if (Files.isRegularFile(p.resolve("dados").resolve(Constantes.NOME_TEMPLATE))) {
                return p;
            }
        }
        throw new IllegalStateException("raiz do projeto não encontrada");
    }

    private Ambiente ambiente(Path remessas, Supplier<Set<String>> cache, AtomicReference<String> sigtapUsado,
            Supplier<Fichas.Contexto> fichas) {
        Path raiz = raiz();
        Configuracao config = Configuracao.ler(raiz.resolve("penna_config.example.json"));
        Tabelas tabelas = Tabelas.naPasta(raiz.resolve("dados").resolve("bases_sia"));
        Contexto.Fontes fontes = new Contexto.Fontes(tabelas, null, raiz.resolve("dados").resolve("bases_sia"),
                raiz.resolve("nao-existe"), Set::of);
        Estabelecimento est = new Estabelecimento("ESTABELECIMENTO EXEMPLO", "EXEMPLO", "12345678000195",
                "SECRETARIA MUNICIPAL DE SAUDE EXEMPLO", "M", "1234567");
        return new Ambiente(config, est, Referencias.ler(tabelas), sigtap -> {
            if (sigtapUsado != null) {
                sigtapUsado.set(sigtap);
            }
            return new Contexto.Opcoes(Contexto.Bases.NENHUMA, fontes, config, false, false);
        }, cache, () -> {
            throw new AssertionError("sem lista de números não há controle");
        }, remessas, () -> AGORA, fichas);
    }

    private Ambiente ambiente() {
        return ambiente(tmp.resolve("remessas"), Set::of, null, () -> {
            throw new AssertionError("sem fichas no plano");
        });
    }

    /** A linha que passa no gate do Python ({@code linha_valida}: OCI oftalmológica, competência 202606). */
    private static Map<String, String> linhaValida(String competencia) {
        Map<String, String> l = new LinkedHashMap<>();
        String[] pares = {"Competencia", competencia, "Numero_Apac", "3326705551111", "Cnes_Executante", "1234567",
            "Cnes_Solicitante", "1234567", "Inicio_Validade", "20260601", "Fim_Validade", "20260630", "Tipo_Apac",
            "003", "Nome_Paciente", "PACIENTE TESTE EXPORTACAO", "Nome_Da_Mae", "MAE DO TESTE", "Cpf_Paciente",
            "12345678909", "Cns_Paciente", "712345678901234", "Data_Nascimento", "19550615", "Sexo", "F", "Raca", "01",
            "Cep", "01001000", "Logradouro", "081", "Rua", "RUA DAS FLORES", "Numero_Endereco", "10", "Bairro",
            "CENTRO", "Nome_Municipio", "MUNICIPIO EXEMPLO", "Codigo_Municipio", "3550308", "Cod_Procedimento",
            "0905010035", "Cbo", "225265", "Quantidade", "1", "Cid_Princ", "H40", "Nome_Profissional", "MEDICO TESTE",
            "Data_Alta_Obito", "20260602", "Motivo_Saida", "11", "Carater_Atend", "01", "Sec1_Cod_Procedimento",
            "021106023", "Sec1_Cbo", "225265", "Sec1_Quantidade", "1"};
        for (int i = 0; i < pares.length; i += 2) {
            l.put(pares[i], pares[i + 1]);
        }
        return l;
    }

    private Path excel(String nome, String competencia) throws IOException {
        Path caminho = tmp.resolve(nome);
        Map<String, String> linha = linhaValida(competencia);
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(caminho)) {
            Sheet aba = wb.createSheet("Planilha");
            Row cab = aba.createRow(0);
            Row dados = aba.createRow(1);
            int c = 0;
            for (Map.Entry<String, String> e : linha.entrySet()) {
                cab.createCell(c).setCellValue(e.getKey());
                dados.createCell(c++).setCellValue(e.getValue());
            }
            wb.write(out);
        }
        return caminho;
    }

    private static List<Map<String, Object>> linhas(String competencia) {
        return List.of(new LinkedHashMap<>(linhaValida(competencia)));
    }

    // ------------------------------------------------------------------ resolver_sigtap

    @Test
    void sigtapManualMandaSobreOCache() {
        assertThat(Servicos.resolverSigtap("202601", "202604", ambiente())).isEqualTo("202601");
    }

    @Test
    void sigtapAutomaticoUsaOMesDaPlanilhaSoSeOZipEstaEmCache() {
        Ambiente com = ambiente(tmp, () -> Set.of("202604"), null, null);
        Ambiente sem = ambiente(tmp, () -> Set.of("202603"), null, null);
        assertThat(Servicos.resolverSigtap("", "202604", com)).isEqualTo("202604");
        assertThat(Servicos.resolverSigtap("", "202604", sem)).isEmpty();
        assertThat(Servicos.resolverSigtap("", "", com)).isEmpty();
    }

    @Test
    void sigtapAutomaticoSegueSemCacheQuandoAPastaNaoAbre() {
        Ambiente quebrado = ambiente(tmp, () -> {
            throw new UncheckedIOException(new IOException("pasta inacessível"));
        }, null, null);
        assertThat(Servicos.resolverSigtap("", "202604", quebrado)).isEmpty();
    }

    // ------------------------------------------------------------------ validar_arquivo

    @Test
    void validarArquivoLeAPlanilhaEAvisaCadaEtapa() throws IOException {
        AtomicReference<String> sigtap = new AtomicReference<>("não chamou");
        Ambiente a = ambiente(tmp.resolve("r"), () -> Set.of("202605"), sigtap, null);
        List<String> etapas = new ArrayList<>();
        PlanilhaValidada v = Servicos.validarArquivo(excel("p.xlsx", "202605"), "", (t, d) -> etapas.add(t + "|" + d),
                null, a);
        assertThat(etapas).containsExactly("Lendo a planilha…|p.xlsx",
                "Conferindo a consistência…|aplicando as regras APAC-MAG — pode levar alguns segundos");
        assertThat(v.competencia()).isEqualTo("202605");
        assertThat(v.competenciaPlanilha()).isEqualTo("202605");
        assertThat(v.planilha()).hasSize(1);
        assertThat(v.linhasExcel()).containsExactly(2);
        assertThat(v.distribuicao()).isNull();
        assertThat(sigtap.get()).as("o ZIP do mês da planilha está em cache").isEqualTo("202605");
    }

    @Test
    void aEscolhaDoUsuarioMandaSobreAPlanilha() throws IOException {
        AtomicReference<String> sigtap = new AtomicReference<>("não chamou");
        Ambiente a = ambiente(tmp.resolve("r"), Set::of, sigtap, null);
        PlanilhaValidada v = Servicos.validarArquivo(excel("p.xlsx", "202605"), "202606", (t, d) -> { }, null, a);
        assertThat(v.competencia()).isEqualTo("202606");
        assertThat(v.competenciaPlanilha()).isEqualTo("202605");
        assertThat(v.planilha().get(0)).containsEntry("Competencia", "202606");
        assertThat(sigtap.get()).isEqualTo("202606");
    }

    @Test
    void semSigtapEmCacheAsBasesLocaisValem() throws IOException {
        AtomicReference<String> sigtap = new AtomicReference<>("não chamou");
        Servicos.validarArquivo(excel("p.xlsx", "202605"), "", (t, d) -> { }, null,
                ambiente(tmp.resolve("r"), Set::of, sigtap, null));
        assertThat(sigtap.get()).isNull();
    }

    @Test
    void planilhaQueNaoExisteQuebraComoOPython() {
        assertThatThrownBy(() -> Servicos.validarArquivo(tmp.resolve("nao_existe.xlsx"), "", (t, d) -> { }, null,
                ambiente())).isInstanceOf(java.nio.file.NoSuchFileException.class);
    }

    // ------------------------------------------------------------------ texto_regras_desativadas

    @Test
    void avisoDeRegrasDesativadasResumeNaPrimeiraLinha() {
        assertThat(Servicos.textoRegrasDesativadas(null)).isEmpty();
        assertThat(Servicos.textoRegrasDesativadas(List.of())).isEmpty();
        assertThat(Servicos.textoRegrasDesativadas(List.of("CEP inexistente (S_CEP)")))
                .isEqualTo("1 regra desativada nesta validação (base ausente).\n• CEP inexistente (S_CEP)");
        assertThat(Servicos.textoRegrasDesativadas(List.of("A", "B")))
                .isEqualTo("2 regras desativadas nesta validação (base ausente).\n• A\n• B");
    }

    // ------------------------------------------------------------------ converter_excel_para_txt

    @Test
    void conversaoSemPlanilhaNemArquivoFalhaComMensagemDoPrograma() {
        assertThatThrownBy(() -> Servicos.converterExcelParaTxt(tmp.resolve("sumiu.xlsx"), null, null, ambiente()))
                .isInstanceOf(FileNotFoundException.class)
                .hasMessage("Arquivo não encontrado: " + tmp.resolve("sumiu.xlsx"));
    }

    @Test
    void conversaoDePlanilhaVaziaFalha() {
        assertThatThrownBy(() -> Servicos.converterExcelParaTxt(tmp.resolve("p.xlsx"), null, List.of(), ambiente()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A planilha está vazia. Nenhuma linha foi exportada.");
    }

    @Test
    void semDestinoOTxtVaiParaFormatadoComOMesNaExtensao() throws IOException {
        Path excel = excel("minha_planilha.xlsx", "202606");
        Path txt = Servicos.converterExcelParaTxt(excel, null, null, ambiente());
        assertThat(txt).isEqualTo(tmp.resolve("Formatado").resolve("minha_planilha_formatado.JUN"));
        assertThat(txt).exists();
    }

    @Test
    void oNomeEscolhidoGanhaAExtensaoDoMes() throws IOException {
        Path txt = Servicos.converterExcelParaTxt(excel("p.xlsx", "202606"), tmp.resolve("saida").resolve("meu.txt"),
                null, ambiente());
        assertThat(txt).isEqualTo(tmp.resolve("saida").resolve("meu.JUN"));
        assertThat(txt).exists();
    }

    // ------------------------------------------------------------------ exportar (as opções)

    private static final PlanoExportacao NADA = new PlanoExportacao(false, false);

    @Test
    void oPlanoSoTemAlgoAExportarComUmaOpcaoMarcada() {
        assertThat(NADA.algoAExportar()).isFalse();
        assertThat(new PlanoExportacao(true, false).algoAExportar()).isTrue();
        assertThat(new PlanoExportacao(false, true).algoAExportar()).isTrue();
    }

    @Test
    void soTxtGeraOTxtComARemessaENenhumPdf() throws IOException {
        List<String> etapas = new ArrayList<>();
        ResultadoExportacao r = Servicos.exportar(linhas("202606"), tmp.resolve("planilha_teste.xlsx"),
                new PlanoExportacao(true, false, tmp.resolve("saida.txt"), null), "202606", ".JUN",
                (t, d) -> etapas.add(t + "|" + d), ambiente());
        assertThat(r.txt()).isEqualTo(tmp.resolve("saida.JUN"));
        assertThat(r.txt()).exists();
        assertThat(r.comprovante()).exists();
        assertThat(r.demonstrativo()).exists();
        assertThat(r.avisoRemessa()).isEmpty();
        assertThat(r.fichas()).isNull();
        assertThat(etapas).containsExactly("Gerando o TXT fiscal…|extensão .JUN — competência 2026/06",
                "Registrando a remessa…|comprovante, demonstrativo e histórico");
    }

    @Test
    void semExtensaoOProgressoDizTxt() throws IOException {
        List<String> etapas = new ArrayList<>();
        Servicos.exportar(linhas("202606"), tmp.resolve("p.xlsx"),
                new PlanoExportacao(true, false, tmp.resolve("saida.txt"), null), "", "", (t, d) -> etapas.add(d),
                ambiente());
        assertThat(etapas.get(0)).isEqualTo("extensão .txt — competência /");
    }

    @Test
    void oTextoDosAvisosEscapaChavesComoOFormatDoPython() {
        ResultadoExportacao r = new ResultadoExportacao();
        assertThat(Mensagens.mensagemExportacao(r, 3, "202606", ".JUN", null, "", "{{x}} {n_avs}"))
                .endsWith("\n\n{x} 3");
        assertThatThrownBy(() -> Mensagens.mensagemExportacao(r, 3, "202606", ".JUN", null, "", "{outro}"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aFalhaDaRemessaViraAvisoENaoBloqueiaOTxt() throws IOException {
        Path ocupado = Files.writeString(tmp.resolve("remessas"), "arquivo no lugar da pasta");
        ResultadoExportacao r = Servicos.exportar(linhas("202606"), tmp.resolve("p.xlsx"),
                new PlanoExportacao(true, false, tmp.resolve("saida.txt"), null), "202606", ".JUN", (t, d) -> { },
                ambiente(ocupado, Set::of, null, null));
        assertThat(r.txt()).exists();
        assertThat(r.comprovante()).isNull();
        assertThat(r.demonstrativo()).isNull();
        assertThat(r.avisoRemessa()).isNotEmpty();
    }

    @Test
    void soFichasGeraUmPdfEmNenhumTxt() throws IOException {
        Path raiz = raiz();
        Modelo modelo = Modelo.ler(raiz.resolve("dados").resolve(Constantes.NOME_TEMPLATE), null);
        Map<String, String> descricoes = TextoFicha.descricoes(
                Tabelas.naPasta(raiz.resolve("dados").resolve("bases_sia")).carregar("S_PA").orElseThrow());
        Ambiente a = ambiente(tmp.resolve("r"), Set::of, null,
                () -> new Fichas.Contexto(modelo, "ESTABELECIMENTO DE TESTE", descricoes));
        List<String> etapas = new ArrayList<>();
        ResultadoExportacao r = Servicos.exportar(linhas("202606"), tmp.resolve("planilha_teste.xlsx"),
                new PlanoExportacao(false, true, null, tmp.resolve("fichas")), "202606", ".JUN",
                (t, d) -> etapas.add(t), a);
        assertThat(r.txt()).isNull();
        assertThat(r.comprovante()).isNull();
        assertThat(r.totalFichas()).isEqualTo(1);
        assertThat(r.fichas().getFileName().toString()).startsWith("Fichas_planilha_teste");
        assertThat(Files.readAllBytes(r.fichas())).startsWith('%', 'P', 'D', 'F', '-');
        assertThat(Files.size(r.fichas())).isGreaterThan(5_000);
        assertThat(etapas).first().isEqualTo("Gerando as fichas em PDF…");
        assertThat(tmp.resolve("Formatado")).doesNotExist();
    }

    @Test
    void nenhumaOpcaoNaoGeraNada() throws IOException {
        ResultadoExportacao r = Servicos.exportar(linhas("202606"), tmp.resolve("p.xlsx"), NADA, "202606", ".JUN",
                (t, d) -> { }, ambiente());
        assertThat(r).isEqualTo(new ResultadoExportacao());
        assertThat(Mensagens.rotuloDoQueSaiu(r)).isEqualTo("nenhum arquivo");
    }

    // ------------------------------------------------------------------ messages / files (test_servicos.py)

    @Test
    void tamanhoLegivel() {
        assertThat(Arquivos.formatarTamanhoBytes(512)).isEqualTo("512 B");
        assertThat(Arquivos.formatarTamanhoBytes(2048)).isEqualTo("2.0 KB");
        assertThat(Arquivos.formatarTamanhoBytes(3L * 1024 * 1024)).isEqualTo("3.0 MB");
    }

    @Test
    void planilhaExcelExigeExtensaoEExistencia() throws IOException {
        assertThat(Arquivos.ehPlanilhaExcel(tmp.resolve("nao_existe.xlsx"))).isFalse();
        assertThat(Arquivos.ehPlanilhaExcel(excel("p.xlsx", "202606"))).isTrue();
        assertThat(Arquivos.ehPlanilhaExcel(Files.writeString(tmp.resolve("p.txt"), "x"))).isFalse();
    }

    @Test
    void statusComESemAvisosEComRegrasDesativadas() {
        ResultadoExportacao res = new ResultadoExportacao(Path.of("saida", "APCEO26P.JUN"), null, null, "", null, 0);
        assertThat(Mensagens.statusExportacao(res, 0, "202606", ".JUN", ""))
                .isEqualTo("Exportação gerada — competência 2026/06: APCEO26P.JUN");
        assertThat(Mensagens.statusExportacao(res, 2, "202606", ".JUN", ""))
                .isEqualTo("Exportação com 2 aviso(s) — competência 2026/06: APCEO26P.JUN");
        String aviso = Servicos.textoRegrasDesativadas(List.of("CEP inexistente (S_CEP)"));
        assertThat(Mensagens.statusExportacao(res, 0, "202606", ".JUN", aviso))
                .endsWith("— 1 regra desativada nesta validação (base ausente).");
    }

    @Test
    void dialogoFinalCompletoEComSoFichas() {
        ResultadoExportacao res = new ResultadoExportacao(Path.of("saida", "APCEO26P.JUN"), Path.of("c.PRN"),
                Path.of("d.TXT"), "disco cheio", Path.of("a.pdf"), 1);
        String texto = Mensagens.mensagemExportacao(res, 3, "202606", ".JUN", Path.of("saida", "meu.txt"), "",
                "{n_avs} aviso(s) de teste.");
        assertThat(texto).contains("TXT gerado:", "extensão .JUN fixada", "Nome ajustado: meu.txt → APCEO26P.JUN",
                "Comprovante:", "Demonstrativo:", "histórico de remessa não registrado (disco cheio)",
                "Fichas (PDF): 1 ficha(s) em um único arquivo", "3 aviso(s) de teste.");
        String soFichas = Mensagens.mensagemExportacao(new ResultadoExportacao(null, null, null, "",
                Path.of("a.pdf"), 1), 0, "202606", ".JUN", null, "", "{n_avs} aviso(s) de teste.");
        assertThat(soFichas).doesNotContain("TXT gerado").contains("Fichas (PDF)");
    }
}
