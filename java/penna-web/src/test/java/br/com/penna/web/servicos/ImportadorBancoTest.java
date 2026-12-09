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
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Importação da aba "BANCO DE DADOS" (os testes de {@code tests_ficha/test_importador_banco.py}); tudo inventado. */
class ImportadorBancoTest {

    private static final LocalDateTime AGORA = LocalDateTime.of(2026, 12, 9, 10, 0, 0);
    private static final List<String> CABECALHO = List.of("CNS", "NOME DO PACIENTE", "NOME DA MÃE", "DIA", "MÊS ", "ANO",
            "SEXO", "COR", "PRONTUÁRIO", "CPF", "LOGRADOURO", "ENDEREÇO", "NUMERO", "BAIRRO", "CIDADE", "CEP",
            "TELEFONE ");
    private static final List<String> CHAVES = List.of("cns", "nome", "mae", "dia", "mes", "ano", "sexo", "cor", "pront",
            "cpf", "cod", "rua", "numero", "bairro", "cidade", "cep", "fone");

    @TempDir
    Path pasta;
    Escrita escrita;
    Pacientes pacientes;
    ImportadorBanco importador;
    String cpfA;
    String cpfB;
    String cnsA;
    String cnsB;
    String cnsC;

    @BeforeEach
    void abrir() {
        escrita = new Escrita(PostgresDeTeste.novoBanco());
        pacientes = new Pacientes(escrita, () -> AGORA);
        importador = new ImportadorBanco(escrita, pacientes, () -> AGORA);
        cpfA = Amostras.cpfComDigitos("111111112");
        cpfB = Amostras.cpfComDigitos("222222223");
        cnsA = Amostras.cnsProvisorio(String.format("7%013d", 1));
        cnsB = Amostras.cnsProvisorio(String.format("7%013d", 2));
        cnsC = Amostras.cnsProvisorio(String.format("7%013d", 3));
    }

    /** Uma linha da aba; {@code mudancas} em pares chave/valor (número do Python vira número no Excel). */
    private static List<Object> linha(Object... mudancas) {
        Map<String, Object> v = new java.util.HashMap<>(Map.ofEntries(Map.entry("cns", ""),
                Map.entry("nome", "PESSOA UM"), Map.entry("mae", "MAE UM"), Map.entry("dia", 15), Map.entry("mes", 3),
                Map.entry("ano", 1990), Map.entry("sexo", "F"), Map.entry("cor", "03"), Map.entry("pront", "100"),
                Map.entry("cpf", ""), Map.entry("cod", "081"), Map.entry("rua", "RUA UM"), Map.entry("numero", "00205"),
                Map.entry("bairro", "CENTRO"), Map.entry("cidade", "MENDES "), Map.entry("cep", "26700000"),
                Map.entry("fone", "24 99999 0000")));
        for (int i = 0; i < mudancas.length; i += 2) {
            v.put((String) mudancas[i], mudancas[i + 1]);
        }
        return CHAVES.stream().map(v::get).toList();
    }

    private static void escrever(Sheet aba, int numero, List<?> valores) {
        Row r = aba.createRow(numero);
        for (int c = 0; c < valores.size(); c++) {
            Object v = valores.get(c);
            if (v instanceof Number n) {
                r.createCell(c).setCellValue(n.doubleValue());
            } else if (v != null) {
                r.createCell(c).setCellValue(v.toString());
            }
        }
    }

    private Path excel(List<List<Object>> linhas, boolean municipios, String nome) throws IOException {
        Path caminho = pasta.resolve(nome);
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream saida = Files.newOutputStream(caminho)) {
            Sheet aba = wb.createSheet("BANCO DE DADOS");
            escrever(aba, 0, CABECALHO);
            for (int i = 0; i < linhas.size(); i++) {
                escrever(aba, i + 1, linhas.get(i));
            }
            if (municipios) {
                Sheet m = wb.createSheet("CEP IBGE CIDADE");
                escrever(m, 0, java.util.Arrays.asList("CEP REFENCIA", "CIDADE REFENCIA", "CEP", "CODIGO", "CIDADE", null,
                        "MUNICIPIO", "Código"));
                escrever(m, 1, java.util.Arrays.asList(null, null, null, null, null, null, "Mendes", "330285"));
                escrever(m, 2, java.util.Arrays.asList(null, null, null, null, null, null, "Bom Jesus", "290000"));
                escrever(m, 3, java.util.Arrays.asList(null, null, null, null, null, null, "Bom Jesus", "330000"));
            }
            wb.write(saida);
        }
        return caminho;
    }

    @SafeVarargs
    private Path excel(List<Object>... linhas) throws IOException {
        return excel(List.of(linhas), true, "cadastro.xlsx");
    }

    private ImportadorBanco.Relatorio importar(Path caminho) throws IOException {
        return importador.importar(caminho, "importacao", null, false);
    }

    private Map<String, Object> porCpf(String cpf) {
        return pacientes.porCpf(cpf).orElseThrow();
    }

    private Map<String, Object> porCns(String cns) {
        return pacientes.porCns(cns).orElseThrow();
    }

    private static String comPontos(String cpf) {
        return cpf.substring(0, 3) + "." + cpf.substring(3, 6) + "." + cpf.substring(6, 9) + "-" + cpf.substring(9);
    }

    @Test
    void reconheceAAba() throws IOException {
        assertThat(ImportadorBanco.ehBancoDeDados(excel(linha()))).isTrue();
        Path outro = pasta.resolve("outro.xlsx");
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream saida = Files.newOutputStream(outro)) {
            escrever(wb.createSheet("Sheet"), 0, List.of("Cpf_Paciente", "Nome_Paciente"));
            wb.write(saida);
        }
        assertThat(ImportadorBanco.ehBancoDeDados(outro)).isFalse();
        Path lixo = Files.writeString(pasta.resolve("lixo.xlsx"), "isto nao e excel");
        assertThat(ImportadorBanco.ehBancoDeDados(lixo)).isFalse();
    }

    @Test
    void convertOsCampos() throws IOException {
        ImportadorBanco.Relatorio r = importar(excel(linha("cns", cnsA, "cpf", comPontos(cpfA))));
        assertThat(new int[] {r.linhas, r.pacientesNovos, r.comCpf}).containsExactly(1, 1, 1);
        assertThat(porCpf(cpfA)).containsEntry("nome", "PESSOA UM").containsEntry("mae", "MAE UM")
                .containsEntry("nascimento", "19900315").containsEntry("sexo", "F").containsEntry("raca", "03")
                .containsEntry("cns", cnsA).containsEntry("cod_logradouro", "081").containsEntry("logradouro", "RUA UM")
                .containsEntry("numero", "205").containsEntry("bairro", "CENTRO").containsEntry("cep", "26700000")
                .containsEntry("telefone", "24999990000").containsEntry("municipio_nome", "MENDES")
                .containsEntry("municipio_ibge", "330285").containsEntry("prontuario", "100")
                .containsEntry("origem", "importacao");
    }

    @Test
    void municipioRepetidoEmEstadosValeODoRio() throws IOException {
        importar(excel(linha("cns", cnsA, "cidade", "Bom Jesus - RJ")));
        assertThat(porCns(cnsA)).containsEntry("municipio_ibge", "330000");
    }

    @Test
    void semCpfEntraPeloCns() throws IOException {
        ImportadorBanco.Relatorio r = importar(excel(linha("cns", cnsA), linha("cns", cnsB, "nome", "PESSOA DOIS")));
        assertThat(new int[] {r.pacientesNovos, r.semCpf, r.comCpf, r.semCpfNemCns}).containsExactly(2, 2, 0, 0);
        assertThat(pacientes.total()).isEqualTo(2);
        assertThat(escrita.jdbc().sql("SELECT cpf FROM paciente WHERE cns = ?").param(cnsA).query().listOfRows().get(0)
                .get("cpf")).isNull();
    }

    @Test
    void variosSemCpfNaoBatemNaRegraDeCpfUnico() throws IOException {
        importar(excel(linha("cns", cnsA), linha("cns", cnsB, "nome", "OUTRA"), linha("cns", cnsC, "nome", "TERCEIRA")));
        assertThat(pacientes.total()).isEqualTo(3);
    }

    @Test
    void cpfInvalidoEntraSemCpf() throws IOException {
        ImportadorBanco.Relatorio r = importar(excel(linha("cns", cnsA, "cpf", "123.456.789-00")));
        assertThat(new int[] {r.cpfInvalido, r.pacientesNovos, r.semCpf}).containsExactly(1, 1, 1);
    }

    @Test
    void textoNoLugarDoCpfNaoDerruba() throws IOException {
        assertThat(importar(excel(linha("cns", cnsA, "cpf", "SEM DOCUMENTO"))).pacientesNovos).isEqualTo(1);
    }

    @Test
    void mesmaPessoaComESemCpfViraUmaSo() throws IOException {
        ImportadorBanco.Relatorio r = importar(excel(
                linha("cns", cnsA, "cpf", "", "bairro", "BAIRRO VELHO", "fone", ""),
                linha("cns", cnsA, "cpf", cpfA, "bairro", "BAIRRO NOVO")));
        assertThat(new int[] {r.pacientesNovos, r.repetidosUnidos}).containsExactly(1, 1);
        assertThat(porCpf(cpfA)).containsEntry("bairro", "BAIRRO NOVO").containsEntry("cns", cnsA);
    }

    @Test
    void linhaDeBaixoValeMasNaoApagaOQueODeCimaTinha() throws IOException {
        importar(excel(linha("cns", cnsA, "cpf", cpfA, "fone", "24 98888 1111", "bairro", "ANTIGO"),
                linha("cns", cnsA, "cpf", cpfA, "fone", "", "bairro", "ATUAL")));
        assertThat(porCpf(cpfA)).containsEntry("telefone", "24988881111").containsEntry("bairro", "ATUAL");
    }

    @Test
    void importarDeNovoNaoDuplicaNemComCpfNemSem() throws IOException {
        Path caminho = excel(linha("cns", cnsA, "cpf", cpfA), linha("cns", cnsB, "nome", "SEM CPF"),
                linha("nome", "SO NOME", "mae", "MAE X", "cns", ""));
        importar(caminho);
        ImportadorBanco.Relatorio r = importar(caminho);
        assertThat(new int[] {r.pacientesNovos, r.pacientesAtualizados}).containsExactly(0, 3);
        assertThat(pacientes.total()).isEqualTo(3);
    }

    @Test
    void quemEstavaSoComCnsGanhaOCpfSemDuplicar() throws IOException {
        importar(excel(linha("cns", cnsA)));
        ImportadorBanco.Relatorio r = importar(excel(List.of(linha("cns", cnsA, "cpf", cpfA)), true, "b.xlsx"));
        assertThat(new int[] {r.pacientesNovos, r.pacientesAtualizados}).containsExactly(0, 1);
        assertThat(pacientes.total()).isEqualTo(1);
        assertThat(porCpf(cpfA)).containsEntry("cns", cnsA);
    }

    @Test
    void naoApagaOQueJaEstavaNoCadastro() throws IOException {
        pacientes.salvar(Amostras.paciente("cpf", cpfA, "nome", "PESSOA UM", "mae", "MAE UM", "email",
                "ana@exemplo.invalid"), "adm");
        importar(excel(linha("cns", cnsA, "cpf", cpfA)));
        assertThat(porCpf(cpfA)).containsEntry("email", "ana@exemplo.invalid");
    }

    @Test
    void semCpfESemCnsJuntaSoSeNomeMaeENascimentoForemIguais() throws IOException {
        ImportadorBanco.Relatorio r = importar(excel(linha("nome", "IGUAL", "mae", "MAE", "cns", ""),
                linha("nome", "IGUAL", "mae", "MAE", "cns", ""), linha("nome", "IGUAL", "mae", "OUTRA MAE", "cns", "")));
        assertThat(new int[] {r.pacientesNovos, r.repetidosUnidos, r.semCpfNemCns}).containsExactly(2, 1, 3);
        assertThat(r.linhasAtencao).containsExactly(2, 3, 4);
    }

    @Test
    void dadosSujos() throws IOException {
        ImportadorBanco.Relatorio r = importar(excel(
                linha("cns", "123456789012345", "cpf", cpfA, "dia", 31, "mes", 2, "cep", "12", "sexo", "x", "cor", "",
                        "mae", ""),
                linha("cns", "\t" + cnsB + "\n", "nome", "COM TAB", "cpf", cpfB, "ano", " 1991 ")));
        assertThat(new int[] {r.cnsInvalidoRemovido, r.dataInvalida, r.cepInvalidoRemovido, r.semMae})
                .containsExactly(1, 1, 1, 1);
        assertThat(porCpf(cpfA)).containsEntry("cns", "").containsEntry("nascimento", "").containsEntry("cep", "")
                .containsEntry("sexo", "").containsEntry("raca", "");
        assertThat(porCpf(cpfB)).containsEntry("cns", cnsB).containsEntry("nascimento", "19910315");
    }

    @Test
    void cepDe7DigitosENumerosDoExcel() throws IOException {
        importar(excel(linha("cns", cnsA, "cep", 2670000, "numero", 0, "cor", 2)));
        assertThat(porCns(cnsA)).containsEntry("cep", "02670000").containsEntry("numero", "S/N")
                .containsEntry("raca", "02");
    }

    @Test
    void previaNaoGravaEBateComAImportacao() throws IOException {
        Path caminho = excel(linha("cns", cnsA, "cpf", cpfA), linha("cns", cnsB, "nome", "SEM CPF"));
        ImportadorBanco.Relatorio previa = importador.importar(caminho, "importacao", null, true);
        assertThat(previa.previa).isTrue();
        assertThat(new int[] {previa.pacientesNovos, previa.pacientesAtualizados}).containsExactly(2, 0);
        assertThat(pacientes.total()).isZero();
        assertThat(contarAuditoria("importar_banco")).isZero();
        ImportadorBanco.Relatorio real = importar(caminho);
        assertThat(real.pacientesNovos).isEqualTo(2);
        assertThat(pacientes.total()).isEqualTo(2);
        ImportadorBanco.Relatorio deNovo = importador.importar(caminho, "importacao", null, true);
        assertThat(new int[] {deNovo.pacientesNovos, deNovo.pacientesAtualizados}).containsExactly(0, 2);
    }

    private long contarAuditoria(String acao) {
        return escrita.jdbc().sql("SELECT COUNT(*) FROM auditoria WHERE acao = ?").param(acao).query(Long.class).single();
    }

    @Test
    void relatorioEAuditoriaSoTemNumeros() throws IOException {
        importar(excel(linha("cns", cnsA, "cpf", cpfA, "nome", "NOME SIGILOSO")));
        String texto = escrita.jdbc().sql("SELECT * FROM auditoria").query().listOfRows().toString();
        assertThat(texto).doesNotContain("SIGILOSO").doesNotContain(cpfA);
        assertThat(Auditoria.ultimos(escrita.jdbc(), 1, "importacao").get(0)).containsEntry("acao", "importar_banco");
    }

    @Test
    void semAAbaDeMunicipiosImportaSemIbge() throws IOException {
        ImportadorBanco.Relatorio r = importar(excel(List.of(linha("cns", cnsA)), false, "sem.xlsx"));
        assertThat(new int[] {r.pacientesNovos, r.semMunicipioIbge}).containsExactly(1, 1);
    }

    @Test
    void volumeDeMuitasLinhas() throws IOException {
        List<List<Object>> linhas = new ArrayList<>();
        int n = 1500;
        for (int i = 1; i <= n; i++) {
            linhas.add(linha("cns", Amostras.cnsProvisorio(String.format("7%013d", i * 10)), "nome", "PESSOA " + i,
                    "cpf", i % 6 != 0 ? Amostras.cpfComDigitos(String.format("%09d", 100000000 + i)) : ""));
        }
        long inicio = System.nanoTime();
        ImportadorBanco.Relatorio r = importar(excel(linhas, true, "volume.xlsx"));
        assertThat(r.pacientesNovos).isEqualTo(n);
        assertThat((System.nanoTime() - inicio) / 1_000_000_000L).isLessThan(120);
    }
}
