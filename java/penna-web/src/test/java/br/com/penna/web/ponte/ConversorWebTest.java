package br.com.penna.web.ponte;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.penna.nucleo.numeracao.Controle;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/**
 * O Conversor (Excel para TXT) dentro do Penna Web ({@code tests_ficha/test_web_conversor.py}): o mesmo caminho do
 * Conversor instalado, pela ponte. Só dados inventados.
 */
class ConversorWebTest extends BasePonte {

    private static final Charset CP1252 = Charset.forName("windows-1252");

    /** A linha que passa no portão do Conversor ({@code linha_valida}: OCI oftalmológica, competência 202606). */
    private static Map<String, String> linhaValida() {
        Map<String, String> l = new LinkedHashMap<>();
        String[] pares = {"Competencia", COMPETENCIA, "Numero_Apac", numero("7", 900, COMPETENCIA), "Cnes_Executante",
            "1234567", "Cnes_Solicitante", "1234567", "Inicio_Validade", "20260601", "Fim_Validade", "20260630",
            "Tipo_Apac", "003", "Nome_Paciente", "PACIENTE TESTE CONVERSOR", "Nome_Da_Mae", "MAE DO TESTE",
            "Cpf_Paciente", cpf("400000001"), "Cns_Paciente", "", "Data_Nascimento", "19550615", "Sexo", "F",
            "Raca", "01", "Cep", "01001000", "Logradouro", "081", "Rua", "RUA DAS FLORES", "Numero_Endereco", "10",
            "Bairro", "CENTRO", "Nome_Municipio", "MUNICIPIO EXEMPLO", "Codigo_Municipio", "3550308",
            "Cod_Procedimento", "0905010035", "Cbo", "225265", "Quantidade", "1", "Cid_Princ", "H40",
            "Nome_Profissional", "MEDICO TESTE", "Data_Alta_Obito", "20260602", "Motivo_Saida", "11",
            "Carater_Atend", "01", "Sec1_Cod_Procedimento", "021106023", "Sec1_Cbo", "225265", "Sec1_Quantidade",
            "1"};
        for (int i = 0; i < pares.length; i += 2) {
            l.put(pares[i], pares[i + 1]);
        }
        return l;
    }

    private Path excel(String nome, List<Map<String, String>> linhas) throws IOException {
        Path caminho = temp.resolve(nome);
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(caminho)) {
            Sheet aba = wb.createSheet("Planilha");
            List<String> colunas = new ArrayList<>(linhas.get(0).keySet());
            Row cab = aba.createRow(0);
            for (int c = 0; c < colunas.size(); c++) {
                cab.createCell(c).setCellValue(colunas.get(c));
            }
            for (int i = 0; i < linhas.size(); i++) {
                Row dados = aba.createRow(i + 1);
                for (int c = 0; c < colunas.size(); c++) {
                    dados.createCell(c).setCellValue(linhas.get(i).getOrDefault(colunas.get(c), ""));
                }
            }
            wb.write(out);
        }
        return caminho;
    }

    private static Map<String, String> com(Map<String, String> base, String... mudancas) {
        Map<String, String> m = new LinkedHashMap<>(base);
        for (int i = 0; i < mudancas.length; i += 2) {
            m.put(mudancas[i], mudancas[i + 1]);
        }
        return m;
    }

    private Map<String, Object> carregar(PonteWeb p, Path caminho) throws IOException {
        String codigo = enviar(p, caminho.getFileName().toString(), Files.readAllBytes(caminho));
        return chamar(p, "conversor_planilha", codigo);
    }

    private static Path baixado(PonteWeb p, Object url) {
        assertThat((String) url).startsWith(PonteWeb.PREFIXO_DOWNLOAD);
        return p.arquivoGerado(((String) url).split("/")[3]).orElseThrow();
    }

    private String lista(PonteWeb p, int quantos) throws IOException {
        List<String> numeros = new ArrayList<>();
        for (int s = 1; s <= quantos; s++) {
            numeros.add(numero("7", s, COMPETENCIA));
        }
        return enviar(p, "APAC OCI - 202606.txt", textoDaSecretaria("APAC OCI", COMPETENCIA, numeros));
    }

    // ---------------------------------------------------------------- quem usa

    @Test
    void soAnalistaEAdministradorUsam() {
        Map<String, Object> r = chamar(entrar("ana"), "conversor_estado");
        assertThat(r).containsEntry("ok", false);
        assertThat((String) r.get("erro")).contains("analista ou do administrador");
        assertThat(chamar(entrar("adm"), "conversor_estado")).containsEntry("ok", true).containsEntry("arquivo", "");
        assertThat(chamar(entrar("ceci"), "conversor_estado")).containsEntry("ok", true);
    }

    @Test
    void semEntrarNaoHaConversor() {
        assertThat(chamar(novaPonte("anonima", false), "conversor_estado")).containsEntry("ok", false);
    }

    @Test
    void umAnalistaNaoEnxergaAPlanilhaDoOutro() throws IOException {
        PonteWeb adm = entrar("adm");
        carregar(adm, excel("planilha.xlsx", List.of(linhaValida())));
        assertThat(chamar(entrar("ceci"), "conversor_estado")).containsEntry("arquivo", "");
        assertThat(chamar(adm, "conversor_estado")).containsEntry("arquivo", "planilha.xlsx");
    }

    // ---------------------------------------------------------------- planilha e geração

    @Test
    void planilhaBoaConfereEGeraTxtParaBaixar() throws IOException {
        PonteWeb adm = entrar("adm");
        Map<String, Object> r = carregar(adm, excel("planilha.xlsx", List.of(linhaValida())));
        assertThat(r).containsEntry("ok", true).containsEntry("prontuario", false);
        Map<String, Object> conferencia = pegar(r, "conferencia");
        assertThat(conferencia).as(String.valueOf(conferencia.get("ocorrencias"))).containsEntry("erros", 0)
                .containsEntry("extensao", ".JUN").containsEntry("linhas", 1).containsEntry("competencia",
                        COMPETENCIA);
        assertThat(this.<Map<String, Object>>pegar(r, "configuracao")).containsEntry("ok", true);
        Map<String, Object> gerado = chamar(adm, "conversor_gerar", true, false);
        assertThat(gerado).containsEntry("ok", true).containsEntry("reprovada", false).containsEntry("fichas", "")
                .containsEntry("total_fichas", 0);
        Path txt = baixado(adm, gerado.get("txt"));
        assertThat(txt.getFileName().toString()).endsWith(".JUN");
        assertThat(Files.readString(txt, CP1252)).startsWith("01#APAC202606");
        assertThat(gerado.toString()).doesNotContain(temp.toString());
        assertThat(chamar(adm, "conversor_conferir")).containsEntry("ok", true).containsKey("conferencia");
        assertThat(chamar(adm, "conversor_limpar")).containsEntry("arquivo", "").doesNotContainKey("conferencia");
    }

    @Test
    void planilhaComErroNaoGeraNadaEMostraORelatorio() throws IOException {
        PonteWeb adm = entrar("adm");
        Map<String, Object> r = carregar(adm, excel("ruim.xlsx", List.of(com(linhaValida(), "Data_Nascimento",
                "31021990", "Raca", "99"))));
        assertThat((Integer) this.<Map<String, Object>>pegar(r, "conferencia").get("erros")).isPositive();
        Map<String, Object> gerado = chamar(adm, "conversor_gerar", true, true);
        assertThat(gerado).containsEntry("ok", true).containsEntry("reprovada", true).doesNotContainKey("txt");
        List<Map<String, Object>> ocorrencias = pegar(this.<Map<String, Object>>pegar(gerado, "conferencia"),
                "ocorrencias");
        assertThat(ocorrencias).anyMatch(o -> Boolean.TRUE.equals(o.get("bloqueia")));
    }

    @Test
    void nadaMarcadoERecusado() throws IOException {
        PonteWeb adm = entrar("adm");
        carregar(adm, excel("planilha.xlsx", List.of(linhaValida())));
        Map<String, Object> r = chamar(adm, "conversor_gerar", false, false);
        assertThat(r).containsEntry("ok", false);
        assertThat((String) r.get("erro")).contains("Marque");
    }

    @Test
    void arquivoQueNaoEExcelECodigoInventadoSaoRecusados() throws IOException {
        PonteWeb adm = entrar("adm");
        Map<String, Object> r = chamar(adm, "conversor_planilha", enviar(adm, "coisa.txt", "abc"));
        assertThat(r).containsEntry("ok", false);
        assertThat((String) r.get("erro")).contains("Excel");
        r = chamar(adm, "conversor_planilha", "../../etc/passwd");
        assertThat(r).containsEntry("ok", false);
        assertThat((String) r.get("erro")).contains("não foi encontrado");
    }

    @Test
    void gerarSemPlanilha() {
        assertThat(chamar(entrar("adm"), "conversor_gerar", true, false)).containsEntry("ok", false)
                .containsEntry("erro", "Envie a planilha Excel primeiro.");
    }

    // ---------------------------------------------------------------- numeração

    @Test
    void distribuiOsNumerosGeraEMarcaComoUsados() throws IOException {
        PonteWeb adm = entrar("adm");
        Map<String, Object> r = carregar(adm, excel("planilha.xlsx", List.of(com(linhaValida(), "Numero_Apac", ""))));
        assertThat(this.<Map<String, Object>>pegar(r, "numeracao")).containsEntry("total", 0);
        r = chamar(adm, "conversor_numeros_adicionar", List.of(lista(adm, 5)));
        assertThat(r).containsEntry("ok", true);
        Map<String, Object> numeracao = pegar(r, "numeracao");
        assertThat(numeracao).containsEntry("total", 5).containsEntry("novos", 1).containsEntry("pode_baixar", true)
                .containsEntry("arquivos", List.of("APAC OCI - 202606.txt"));
        assertThat(this.<Map<String, Object>>pegar(r, "conferencia")).containsEntry("erros", 0);
        Map<String, Object> gerado = chamar(adm, "conversor_gerar", true, false);
        assertThat(gerado).containsEntry("ok", true).containsEntry("reprovada", false)
                .containsEntry("aviso_controle", "");
        assertThat(Files.readString(baixado(adm, gerado.get("txt")), CP1252)).contains(numero("7", 1, COMPETENCIA));
        Controle controle = Controle.ler(temp.resolve("controle").resolve(Controle.ARQUIVO));
        assertThat(controle.usados()).containsKey(numero("7", 1, COMPETENCIA));
    }

    @Test
    void baixarExcelNumeradoSobrasEUsados() throws IOException {
        PonteWeb adm = entrar("adm");
        carregar(adm, excel("planilha.xlsx", List.of(com(linhaValida(), "Numero_Apac", ""))));
        chamar(adm, "conversor_numeros_adicionar", List.of(lista(adm, 3)));
        Map<String, Object> excel = chamar(adm, "conversor_numeros_baixar", "excel");
        assertThat(excel).containsEntry("ok", true).containsEntry("arquivo", "planilha_numerado.xlsx");
        try (InputStream in = Files.newInputStream(baixado(adm, excel.get("url")));
                Workbook livro = new XSSFWorkbook(in)) {
            Sheet folha = livro.getSheetAt(0);
            int coluna = 0;
            for (int c = 0; c < folha.getRow(0).getLastCellNum(); c++) {
                if (folha.getRow(0).getCell(c).getStringCellValue().equals("Numero_Apac")) {
                    coluna = c;
                }
            }
            assertThat(new DataFormatter().formatCellValue(folha.getRow(1).getCell(coluna)))
                    .isEqualTo(numero("7", 1, COMPETENCIA));
            assertThat(folha.getRow(1).getCell(coluna).getCellStyle().getDataFormatString()).isEqualTo("@");
        }
        Map<String, Object> sobras = chamar(adm, "conversor_numeros_baixar", "sobras");
        assertThat(Files.readAllLines(baixado(adm, sobras.get("url")))).containsExactly(numero("7", 2, COMPETENCIA),
                numero("7", 3, COMPETENCIA));
        assertThat(chamar(adm, "conversor_numeros_baixar", "outra")).containsEntry("erro", "Escolha inválida.");
    }

    @Test
    void removerALista() throws IOException {
        PonteWeb adm = entrar("adm");
        carregar(adm, excel("planilha.xlsx", List.of(com(linhaValida(), "Numero_Apac", ""))));
        chamar(adm, "conversor_numeros_adicionar", List.of(lista(adm, 5)));
        Map<String, Object> r = chamar(adm, "conversor_numeros_remover");
        assertThat(this.<Map<String, Object>>pegar(r, "numeracao")).containsEntry("total", 0);
        assertThat(chamar(adm, "conversor_numeros_baixar", "sobras")).containsEntry("erro",
                "Não há números para baixar.");
    }

    @Test
    void faltamNumerosApareceNoRelatorio() throws IOException {
        PonteWeb adm = entrar("adm");
        carregar(adm, excel("planilha.xlsx", List.of(com(linhaValida(), "Numero_Apac", ""), com(linhaValida(),
                "Numero_Apac", "", "Cpf_Paciente", cpf("400000002")))));
        Map<String, Object> r = chamar(adm, "conversor_numeros_adicionar", List.of(lista(adm, 1)));
        assertThat(this.<List<?>>pegar(this.<Map<String, Object>>pegar(r, "numeracao"), "faltam")).isNotEmpty();
    }

    // ---------------------------------------------------------------- prontuário

    private Path prontuario() throws IOException {
        Path caminho = temp.resolve("prontuario.xlsx");
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(caminho)) {
            Sheet aba = wb.createSheet("LISTAGEM");
            String[] cab = {"CNS", "NOME DO PACIENTE", "NOME DA MAE", "DIA", "MES", "ANO", "SEXO"};
            Row r0 = aba.createRow(0);
            for (int c = 0; c < cab.length; c++) {
                r0.createCell(c).setCellValue(cab[c]);
            }
            for (int i = 1; i <= 3; i++) {
                Row r = aba.createRow(i);
                String[] v = {"70000000000000" + i, "PACIENTE INVENTADO " + i, "MAE INVENTADA", "1", "2", "1990", "F"};
                for (int c = 0; c < v.length; c++) {
                    r.createCell(c).setCellValue(v[c]);
                }
            }
            wb.write(out);
        }
        return caminho;
    }

    @Test
    void excelDeProntuarioGeraOPdf() throws IOException {
        PonteWeb adm = entrar("adm");
        Map<String, Object> r = carregar(adm, prontuario());
        assertThat(r).containsEntry("ok", true).containsEntry("prontuario", true).doesNotContainKey("conferencia");
        assertThat(this.<Map<String, Object>>pegar(r, "prontuarios")).containsEntry("pacientes", 3)
                .containsEntry("limite", 200);
        Map<String, Object> gerado = chamar(adm, "conversor_prontuarios", false);
        assertThat(gerado).containsEntry("ok", true).containsEntry("quantidade", 3).containsEntry("confirmar", false)
                .doesNotContainKey("arquivo");
        Path pdf = baixado(adm, gerado.get("url"));
        assertThat(new String(Files.readAllBytes(pdf), 0, 5, CP1252)).isEqualTo("%PDF-");
        assertThat(pdf.getFileName().toString()).isEqualTo("Prontuarios_prontuario_20260620.pdf");
    }

    @Test
    void prontuarioNaoGeraTxtNemAceitaNumeracao() throws IOException {
        PonteWeb adm = entrar("adm");
        carregar(adm, prontuario());
        assertThat(chamar(adm, "conversor_gerar", true, false)).containsEntry("ok", false);
        assertThat(chamar(adm, "conversor_numeros_adicionar", List.of(lista(adm, 1)))).containsEntry("ok", false);
        assertThat(chamar(entrar("ceci"), "conversor_prontuarios")).containsEntry("erro",
                "Envie uma planilha de prontuário (com a aba LISTAGEM) primeiro.");
    }

    // ---------------------------------------------------------------- SIGTAP

    @Test
    void competenciaManualInvalidaEDownloadQueFalha() throws IOException {
        PonteWeb adm = entrar("adm");
        carregar(adm, excel("planilha.xlsx", List.of(linhaValida())));
        assertThat(chamar(adm, "conversor_sigtap", "junho")).containsEntry("erro", "Competência inválida.");
        Map<String, Object> r = chamar(adm, "conversor_sigtap_baixar", "202606");
        assertThat(r).containsEntry("ok", false);
        assertThat((String) r.get("erro")).contains("DATASUS").contains("2026/06");
        baixarSigtap = c -> Optional.of(temp.resolve("TabelaUnificada_" + c + ".zip"));
        assertThat(chamar(adm, "conversor_sigtap_baixar", "202606")).containsEntry("ok", true);
        Map<String, Object> escolhida = chamar(adm, "conversor_sigtap", "202605");
        assertThat(this.<Map<String, Object>>pegar(escolhida, "sigtap")).containsEntry("escolha", "202605");
    }

    @Test
    void estadoDizQueABaseDoMesFaltaQuandoNaoEstaEmCache() throws IOException {
        sigtapEmCache = Set.of("202505");
        PonteWeb adm = entrar("adm");
        Map<String, Object> r = carregar(adm, excel("planilha.xlsx", List.of(linhaValida())));
        assertThat(this.<Map<String, Object>>pegar(r, "sigtap")).containsEntry("faltando", COMPETENCIA)
                .containsEntry("em_cache", List.of("202505"));
    }
}
