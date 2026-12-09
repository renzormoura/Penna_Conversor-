package br.com.penna.nucleo.prontuarios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.nucleo.fichas.Modelo;
import br.com.penna.nucleo.fichas.TelaGravada;
import br.com.penna.nucleo.xlsx.DatasExcel;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Os testes do Python do prontuário ({@code tests/test_prontuarios.py}), portados: reconhecer o Excel da LISTAGEM,
 * usar só as linhas visíveis e gerar duas páginas por paciente. Todos os pacientes aqui são inventados.
 *
 * <p>Fica de fora a tela (Tkinter); dela vem só o limite de 200 pacientes visíveis.
 */
class ProntuariosTest {

    static final String[] CABECALHO = {"CNS", "NOME DO PACIENTE", "NOME DA MÃE", "DIA", "MÊS ", "ANO", "SEXO", "COR",
        "PRONTUÁRIO", "CPF", "LOGRADOURO", "ENDEREÇO", "NUMERO", "BAIRRO", "CIDADE", "CEP", "TELEFONE "};

    @TempDir
    Path tmp;

    static Object[] paciente(int n) {
        return new Object[] {700000000000000L + n, "PACIENTE INVENTADO " + n, "MAE INVENTADA " + n, 7, "02", 1980 + n,
            "F", "03", 1000 + n, 12345678900L + n, "081", "RUA DE TESTE " + n, 10 + n, "CENTRO", "MENDES ", "26700000",
            "24999990000"};
    }

    /** O Excel da LISTAGEM (o filtro do Excel grava {@code hidden="1"} nas linhas que tirou da vista). */
    Path criarExcel(String nome, int quantos, List<Integer> ocultas, boolean comAba) throws IOException {
        Path caminho = tmp.resolve(nome);
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(caminho)) {
            Sheet ws = wb.createSheet(comAba ? "LISTAGEM" : "OUTRA");
            escrever(ws.createRow(0), CABECALHO);
            for (int n = 1; n <= quantos; n++) {
                escrever(ws.createRow(n), paciente(n));
            }
            for (int linha : ocultas) {
                ws.getRow(linha - 1).setZeroHeight(true);
            }
            escrever(wb.createSheet("Planilha1").createRow(0), new Object[] {"DATA", "PACIENTE"});
            wb.write(out);
        }
        return caminho;
    }

    Path criarExcel(String nome) throws IOException {
        return criarExcel(nome, 6, List.of(3, 4, 6), true);
    }

    private static void escrever(Row r, Object[] valores) {
        for (int i = 0; i < valores.length; i++) {
            if (valores[i] instanceof Number num) {
                r.createCell(i).setCellValue(num.doubleValue());
            } else if (valores[i] != null) {
                r.createCell(i).setCellValue(valores[i].toString());
            }
        }
    }

    private static Path modelo() {
        for (Path p = Path.of("").toAbsolutePath(); p != null; p = p.getParent()) {
            Path m = p.resolve("dados").resolve(Prontuarios.NOME_MODELO);
            if (Files.isRegularFile(m)) {
                return m;
            }
        }
        throw new IllegalStateException("dados/" + Prontuarios.NOME_MODELO + " não encontrado");
    }

    // ------------------------------------------------------------------ detecção

    @Test
    void reconheceOExcelDeProntuarioENaoConfundeComODeTxt() throws IOException {
        Path pront = criarExcel("a.xlsx");
        Path outro = criarExcel("b.xlsx", 6, List.of(3, 4, 6), false);
        Path comum = tmp.resolve("c.xlsx");
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(comum)) {
            Sheet s = wb.createSheet("Sheet1");
            escrever(s.createRow(0), new Object[] {"Numero_Apac", "Nome_Paciente"});
            escrever(s.createRow(1), new Object[] {"1", "X"});
            wb.write(out);
        }
        assertThat(Leitura.ehArquivoDeProntuario(pront)).isTrue();
        assertThat(Leitura.ehArquivoDeProntuario(outro)).isFalse();
        assertThat(Leitura.ehArquivoDeProntuario(comum)).isFalse();
        assertThat(Leitura.ehArquivoDeProntuario(tmp.resolve("nao_existe.xlsx"))).isFalse();
        Path texto = tmp.resolve("d.xlsx");
        Files.writeString(texto, "isto não é um Excel", StandardCharsets.UTF_8);
        assertThat(Leitura.ehArquivoDeProntuario(texto)).isFalse();
        assertThat(Leitura.ehArquivoDeProntuario(tmp.resolve("e.xls"))).isFalse();
    }

    @Test
    void abaSemAsColunasDoCadastroNaoConta() throws IOException {
        Path caminho = tmp.resolve("f.xlsx");
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(caminho)) {
            escrever(wb.createSheet("LISTAGEM").createRow(0), new Object[] {"ALGO", "OUTRA COISA"});
            wb.write(out);
        }
        assertThat(Leitura.ehArquivoDeProntuario(caminho)).isFalse();
    }

    // ------------------------------------------------------------------ leitura

    @Test
    void soAsLinhasVisiveisViramProntuario() throws IOException {
        Listagem lista = Leitura.lerListagem(criarExcel("a.xlsx"));
        assertThat(List.of(lista.total(), lista.pacientes().size(), lista.ocultos())).containsExactly(6, 3, 3);
        assertThat(lista.pacientes().stream().map(p -> p.get("NOME DO PACIENTE")).toList())
                .containsExactly("PACIENTE INVENTADO 1", "PACIENTE INVENTADO 4", "PACIENTE INVENTADO 6");
    }

    @Test
    void cabecalhoComAcentoEEspacoSobrandoEValoresNumericos() throws IOException {
        Map<String, String> p = Leitura.lerListagem(criarExcel("a.xlsx", 6, List.of(), true)).pacientes().get(0);
        assertThat(List.of(p.get("NOME DA MAE"), p.get("MES"), p.get("TELEFONE"), p.get("PRONTUARIO")))
                .containsExactly("MAE INVENTADA 1", "02", "24999990000", "1001");
        assertThat(p.get("CNS")).isEqualTo("700000000000001");
    }

    @Test
    void semFiltroTodosFicamVisiveis() throws IOException {
        Listagem lista = Leitura.lerListagem(criarExcel("a.xlsx", 6, List.of(), true));
        assertThat(List.of(lista.total(), lista.pacientes().size(), lista.ocultos())).containsExactly(6, 6, 0);
    }

    @Test
    void linhasVaziasNaoContam() throws IOException {
        Path caminho = criarExcel("a.xlsx", 6, List.of(), true);
        try (XSSFWorkbook wb = new XSSFWorkbook(Files.newInputStream(caminho))) {
            wb.getSheet("LISTAGEM").createRow(7).createCell(0).setBlank();
            try (OutputStream out = Files.newOutputStream(caminho)) {
                wb.write(out);
            }
        }
        assertThat(Leitura.lerListagem(caminho).total()).isEqualTo(6);
    }

    @Test
    void semAAbaOuSemAsColunasAvisaComAMensagemDoPython() throws IOException {
        assertThatThrownBy(() -> Leitura.lerListagem(criarExcel("b.xlsx", 2, List.of(), false)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("O arquivo não tem a aba LISTAGEM.");
    }

    // ------------------------------------------------------------------ conteúdo

    @Test
    void dadosDoPacienteNasCelulasDoModelo() {
        String[] colunas = Leitura.COLUNAS.toArray(String[]::new);
        Object[] valores = paciente(1);
        Map<String, Object> p = new LinkedHashMap<>();
        for (int i = 0; i < colunas.length; i++) {
            p.put(colunas[i], valores[i].toString().strip());
        }
        Map<String, String> c = Conteudo.montarProntuario(p);
        assertThat(c.get("A6")).isEqualTo("700000000000001");
        assertThat(List.of(c.get("E6"), c.get("E9"), c.get("E12"))).containsExactly("07/02/1981", "FEMININO", "PARDO");
        assertThat(c.get("A9")).isEqualTo("123.456.789-01");
        assertThat(List.of(c.get("A12"), c.get("A15"), c.get("E15"), c.get("E18")))
                .containsExactly("PACIENTE INVENTADO 1", "MAE INVENTADA 1", "24999990000", "1001");
        assertThat(c.get("A18")).isEqualTo("RUA RUA DE TESTE 1, 11 - CENTRO - MENDES");
    }

    @Test
    void zerosPerdidosNoExcelVoltamECampoVazioFicaEmBranco() {
        Map<String, String> c = Conteudo.montarProntuario(Map.of("NOME DO PACIENTE", "X", "CPF", "1234567890",
                "CNS", "7000000001", "DIA", "", "MES", "", "ANO", "", "LOGRADOURO", "999"));
        assertThat(c.get("A9")).isEqualTo("012.345.678-90");
        assertThat(c.get("A6")).isEqualTo("000007000000001");
        assertThat(c).doesNotContainKey("E6");
        assertThat(c.get("A18")).isEqualTo("999");
    }

    @Test
    void camposQueOMedicoPreencheNaoRecebemNada() {
        assertThat(Conteudo.montarProntuario(Map.of("NOME DO PACIENTE", "X")).keySet()).containsExactly("A12");
    }

    // ------------------------------------------------------------------ modelo

    @Test
    void modeloNaoTemNenhumDadoDePacienteNemNomeDePessoa() throws IOException {
        StringBuilder sb = new StringBuilder();
        try (ZipFile zf = new ZipFile(modelo().toFile())) {
            for (ZipEntry e : java.util.Collections.list(zf.entries())) {
                sb.append(new String(zf.getInputStream(e).readAllBytes(), StandardCharsets.UTF_8)).append(' ');
            }
        }
        String texto = sb.toString();
        String semEstilo = texto.replaceAll("(?:xmlns|uri|Id|id|width|ht|val)=\"[^\"]*\"|\\d+\\.\\d+", "");
        Matcher m = Pattern.compile("(?<![\\w.])\\d{9,}(?![\\w.])").matcher(semEstilo);
        assertThat(m.find()).as("sobrou número de documento no modelo").isFalse();
        for (String proibido : List.of("LISTAGEM", "VLOOKUP", "DANIELE", "Eyetec", "FATURAMENTO")) {
            assertThat(texto).doesNotContain(proibido);
        }
    }

    @Test
    void asDuasPaginasCabemEmA4() throws IOException {
        Modelo m = Prontuarios.carregarModelo(modelo());
        assertThat(m.paginas()).hasSize(2);
        assertThat(Prontuarios.escala(m)).isGreaterThan(0.9);
    }

    @Test
    void paginaCurtaNaoAmplia() throws IOException {
        Modelo m = Prontuarios.carregarModelo(modelo());
        m.paginas(List.of(new int[] {1, 2}, new int[] {3, 4}));
        assertThat(Prontuarios.escala(m)).isLessThanOrEqualTo(1.0);
    }

    // ------------------------------------------------------------------ PDF

    @Test
    void duasPaginasPorPacienteNaOrdemRecebida() throws IOException {
        Listagem lista = Leitura.lerListagem(criarExcel("a.xlsx"));
        Prontuarios.Resultado r = Prontuarios.exportar(lista.pacientes(), tmp.resolve("sub").resolve("p.pdf"),
                Prontuarios.carregarModelo(modelo()), null);
        assertThat(r.total()).isEqualTo(3);
        assertThat(new String(Files.readAllBytes(r.caminho()), 0, 4, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF");
        List<String> paginas = new ArrayList<>();
        try (PDDocument doc = Loader.loadPDF(r.caminho().toFile())) {
            assertThat(doc.getNumberOfPages()).isEqualTo(6);
            PDFTextStripper s = new PDFTextStripper();
            for (int i = 1; i <= 6; i++) {
                s.setStartPage(i);
                s.setEndPage(i);
                paginas.add(s.getText(doc));
            }
        }
        assertThat(paginas.get(0)).contains("PACIENTE INVENTADO 1", "PRONTUARIO MEDICO", "Mapeamento de Retina");
        assertThat(paginas.get(4)).contains("PACIENTE INVENTADO 6");
        assertThat(paginas.get(1)).contains("ANOTAÇÕES DE ENFERMAGEM");
        for (String escondido : List.of("2", "3", "5")) {
            assertThat(String.join("", paginas)).doesNotContain("PACIENTE INVENTADO " + escondido);
        }
    }

    @Test
    void semPacientesRecusa() {
        assertThatThrownBy(() -> Prontuarios.exportar(List.of(), tmp.resolve("p.pdf"),
                Prontuarios.carregarModelo(modelo()), null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void nomeDoArquivoESeguro() {
        assertThat(Prontuarios.nomeArquivo("C:\\x\\PRONTUARIO: a|b.xlsx", LocalDate.of(2026, 6, 5)))
                .isEqualTo("Prontuarios_PRONTUARIO a b_20260605.pdf");
    }

    @Test
    void progressoAcadaPacienteEIndiceComONome() throws IOException {
        List<String> fases = new ArrayList<>();
        TelaGravada t = new TelaGravada(1, 1);
        Prontuarios.exportar(List.of(Map.of("NOME DO PACIENTE", "UM"), Map.of()), p -> t,
                Prontuarios.carregarModelo(modelo()), (titulo, nome) -> fases.add(titulo + " | " + nome));
        assertThat(fases).containsExactly("Gerando prontuários em PDF… 1/2 | UM",
                "Gerando prontuários em PDF… 2/2 | Paciente 002");
        assertThat(t.chamadas().stream().filter(c -> c.startsWith("indice")).toList())
                .containsExactly("indice\t001 - UM\tprontuario1\t0", "indice\t002 - Paciente 002\tprontuario2\t0");
    }

    // ------------------------------------------------------------------ além do Python

    @Test
    void limiteDaTelaEDuzentosPacientesVisiveis() {
        assertThat(Prontuarios.muitosPacientes(200)).isFalse();
        assertThat(Prontuarios.muitosPacientes(201)).isTrue();
    }

    @Test
    void marcaCombinanteSaiDoCabecalhoMasLetraNao() {
        assertThat(Leitura.combinante(0x0301)).isTrue();
        assertThat(Leitura.combinante(0x0345)).isTrue();
        assertThat(Leitura.combinante('a')).isFalse();
        assertThat(Leitura.combinante(0x034F)).as("U+034F é marca, mas de classe 0").isFalse();
        assertThat(Leitura.chave(" nome   da\tmãe ")).isEqualTo("NOME DA MAE");
    }

    @Test
    void dataDoExcelViraODiaCertoNasDuasEpocas() {
        assertThat(DatasExcel.deExcel(java.math.BigInteger.valueOf(45000), LocalDateTime.of(1899, 12, 30, 0, 0), false,
                true)).isEqualTo(LocalDateTime.of(2023, 3, 15, 0, 0));
        assertThat(DatasExcel.deExcel(0.5, LocalDateTime.of(1899, 12, 30, 0, 0), false, true)).isEqualTo("12:00:00");
        assertThat(DatasExcel.deExcel(-1.5, LocalDateTime.of(1899, 12, 30, 0, 0), true, true))
                .isEqualTo("-2 days, 12:00:00");
        assertThat(DatasExcel.deExcel(1e300, LocalDateTime.of(1904, 1, 1, 0, 0), false, false)).isEqualTo("#VALUE!");
    }
}
