package br.com.penna.web.servicos;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.dados.PostgresDeTeste;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Importação do Excel gigante (os testes de {@code tests_ficha/test_importador.py}); planilha fictícia. */
class ImportadorTest {

    private static final LocalDateTime AGORA = LocalDateTime.of(2026, 12, 9, 10, 0, 0);

    @TempDir
    Path pasta;
    Escrita escrita;
    Pacientes pacientes;
    Importador importador;
    String cpfA;
    String cpfB;
    String cpfC;

    @BeforeEach
    void abrir() {
        escrita = new Escrita(PostgresDeTeste.novoBanco());
        pacientes = new Pacientes(escrita, () -> AGORA);
        importador = new Importador(escrita, pacientes, () -> AGORA);
        cpfA = Amostras.cpfComDigitos("111111112");
        cpfB = Amostras.cpfComDigitos("222222223");
        cpfC = Amostras.cpfComDigitos("333333334");
    }

    private static Map<String, String> linhaEm(String cpf, String nome, String competencia, String... extras) {
        Map<String, String> base = new LinkedHashMap<>();
        base.put("Competencia", competencia);
        base.put("Cpf_Paciente", cpf);
        base.put("Nome_Paciente", nome);
        base.put("Nome_Da_Mae", "MAE DE TESTE");
        base.put("Data_Nascimento", "15031990");
        base.put("Sexo", "F");
        base.put("Raca", "03");
        base.put("Cep", "26700000");
        base.put("Rua", "RUA UM");
        base.put("Logradouro", "081");
        base.put("Numero_Endereco", "10");
        base.put("Bairro", "CENTRO");
        base.put("Codigo_Municipio", "330280");
        base.put("Telefone", "24999990000");
        for (int i = 0; i < extras.length; i += 2) {
            base.put(extras[i], extras[i + 1]);
        }
        return base;
    }

    private static Map<String, String> linha(String cpf, String nome, String... extras) {
        return linhaEm(cpf, nome, "202601", extras);
    }

    @SafeVarargs
    private Path excel(String arquivo, Map<String, String>... linhas) throws IOException {
        Path caminho = pasta.resolve(arquivo);
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream saida = Files.newOutputStream(caminho)) {
            Sheet aba = wb.createSheet("Sheet1");
            List<String> colunas = new ArrayList<>(linhas[0].keySet());
            Row cab = aba.createRow(0);
            for (int c = 0; c < colunas.size(); c++) {
                cab.createCell(c).setCellValue(colunas.get(c));
            }
            for (int i = 0; i < linhas.length; i++) {
                Row r = aba.createRow(i + 1);
                for (int c = 0; c < colunas.size(); c++) {
                    r.createCell(c).setCellValue(linhas[i].getOrDefault(colunas.get(c), ""));
                }
            }
            wb.write(saida);
        }
        return caminho;
    }

    @SafeVarargs
    private Path excel(Map<String, String>... linhas) throws IOException {
        return excel("historico.xlsx", linhas);
    }

    private Map<String, Object> paciente(String cpf) {
        return pacientes.porCpf(cpf).orElseThrow();
    }

    @Test
    void importaPacientesUnicos() throws IOException {
        Importador.Relatorio r = importador.importar(excel(linha(cpfA, "ANA UM"), linha(cpfB, "BIA DOIS")), "importacao",
                null);
        assertThat(new int[] {r.linhas, r.pacientesNovos, r.pacientesAtualizados}).containsExactly(2, 2, 0);
        assertThat(paciente(cpfA)).containsEntry("nome", "ANA UM").containsEntry("nascimento", "19900315")
                .containsEntry("origem", "importacao").containsEntry("cod_logradouro", "081");
    }

    @Test
    void mesmaPessoaVariasVezesValeAMaisRecente() throws IOException {
        Importador.Relatorio r = importador.importar(excel(
                linhaEm(cpfA, "ANA ANTIGA", "202501", "Bairro", "BAIRRO VELHO"),
                linhaEm(cpfA, "ANA RECENTE", "202606", "Bairro", "BAIRRO NOVO"),
                linhaEm(cpfA, "ANA DO MEIO", "202603", "Bairro", "BAIRRO MEIO")), "importacao", null);
        assertThat(new int[] {r.pacientesNovos, r.repetidosUnidos}).containsExactly(1, 2);
        assertThat(paciente(cpfA)).containsEntry("nome", "ANA RECENTE").containsEntry("bairro", "BAIRRO NOVO");
    }

    @Test
    void mesmaCompetenciaValeAUltimaDaPlanilha() throws IOException {
        importador.importar(excel(linha(cpfA, "ANA PRIMEIRA"), linha(cpfA, "ANA ULTIMA")), "importacao", null);
        assertThat(paciente(cpfA)).containsEntry("nome", "ANA ULTIMA");
    }

    @Test
    void semCpfECpfInvalidoSaoPuladosEContados() throws IOException {
        Importador.Relatorio r = importador.importar(excel(linha(cpfA, "ANA UM"), linha("", "SEM CPF"),
                linha("12345678900", "CPF RUIM")), "importacao", null);
        assertThat(new int[] {r.pacientesNovos, r.semCpf, r.cpfInvalido}).containsExactly(1, 1, 1);
        assertThat(r.linhasPuladas).as("números de linha do Excel (cabeçalho = 1)").containsExactly(3, 4);
        assertThat(pacientes.total()).isEqualTo(1);
    }

    @Test
    void cpfQueOExcelComeuOZeroERecuperado() throws IOException {
        String cpf = Amostras.cpfComDigitos("012345678");
        importador.importar(excel(linha(cpf.replaceFirst("^0+", ""), "ZERO COMIDO")), "importacao", null);
        assertThat(paciente(cpf)).containsEntry("nome", "ZERO COMIDO");
    }

    @Test
    void dadosSujosSaoLimposEContados() throws IOException {
        String cnsOk = Amostras.cnsProvisorio("70000000000003");
        Importador.Relatorio r = importador.importar(excel(
                linha(cpfA, "CNS RUIM", "Cns_Paciente", "123456789012345", "Cep", "123", "Data_Nascimento", "31/02/1990"),
                linha(cpfB, "CNS BOM", "Cns_Paciente", cnsOk),
                linha(cpfC, "SEM MAE", "Nome_Da_Mae", "")), "importacao", null);
        assertThat(new int[] {r.cnsInvalidoRemovido, r.cepInvalidoRemovido, r.dataInvalida, r.semMae})
                .containsExactly(1, 1, 1, 1);
        assertThat(paciente(cpfA)).containsEntry("cns", "").containsEntry("cep", "").containsEntry("nascimento", "");
        assertThat(paciente(cpfB)).containsEntry("cns", cnsOk);
    }

    @Test
    void importarDeNovoSoAtualiza() throws IOException {
        Path caminho = excel(linha(cpfA, "ANA UM"));
        importador.importar(caminho, "importacao", null);
        Importador.Relatorio r = importador.importar(caminho, "importacao", null);
        assertThat(new int[] {r.pacientesNovos, r.pacientesAtualizados}).containsExactly(0, 1);
        assertThat(pacientes.total()).isEqualTo(1);
    }

    @Test
    void relatorioSoTemNumerosEAAuditoriaNaoGuardaNomeNemCpf() throws IOException {
        importador.importar(excel(linha(cpfA, "ANA SIGILOSA")), "importacao", null);
        Map<String, Object> relatorio = importador.importar(excel(linha(cpfA, "ANA SIGILOSA")), "importacao", null)
                .comoMapa();
        String texto = relatorio + " " + escrita.jdbc().sql("SELECT * FROM auditoria").query().listOfRows();
        assertThat(texto).doesNotContain("SIGILOSA").doesNotContain(cpfA);
        assertThat(Auditoria.ultimos(escrita.jdbc(), 1, "importacao").get(0)).containsEntry("acao", "importar");
        assertThat(relatorio).containsEntry("total_puladas", 0).containsEntry("pacientes_atualizados", 1);
    }

    @Test
    void aceitaNomesDeColunaAlternativos() throws IOException {
        Map<String, String> alternativa = new LinkedHashMap<>();
        alternativa.put("CPF", cpfA);
        alternativa.put("Nome", "ANA ALTERNATIVA");
        alternativa.put("Mae", "MAE");
        alternativa.put("Nascimento", "1990-03-15");
        alternativa.put("Sexo", "F");
        importador.importar(excel("outro.xlsx", alternativa), "importacao", null);
        assertThat(paciente(cpfA)).containsEntry("nome", "ANA ALTERNATIVA").containsEntry("mae", "MAE")
                .containsEntry("nascimento", "19900315");
    }

    @Test
    @SuppressWarnings("unchecked")
    void volumeDeMuitasLinhasEmTempoRazoavel() throws IOException {
        int n = 2000;
        Map<String, String>[] linhas = new Map[n];
        for (int i = 0; i < n; i++) {
            linhas[i] = linha(Amostras.cpfComDigitos(String.format("%09d", 100000000 + i)), "PESSOA FICTICIA " + i);
        }
        long inicio = System.nanoTime();
        Importador.Relatorio r = importador.importar(excel(linhas), "importacao", null);
        assertThat(r.pacientesNovos).isEqualTo(n);
        assertThat((System.nanoTime() - inicio) / 1_000_000_000L).isLessThan(120);
        long t0 = System.nanoTime();
        assertThat(pacientes.buscar("pessoa ficticia 1999", Pacientes.LIMITE_PADRAO)).hasSize(1);
        assertThat((System.nanoTime() - t0) / 1_000_000_000L).as("a busca por nome precisa ser instantânea")
                .isLessThan(1);
    }
}
