package br.com.penna.web.servicos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * O catálogo de pacotes e os CIDs do SIGTAP ({@code test_catalogo.py}, {@code test_cids.py}). O SIGTAP real não está
 * no repositório: os testes montam um SIGTAP pequeno e inventado, com o mesmo formato.
 */
class CatalogoCidsTest {

    @TempDir
    Path pasta;

    Catalogo catalogo;

    private static Map<String, String> pa(String id9, String dv, String nome, String princ, String secun) {
        Map<String, String> r = new LinkedHashMap<>();
        r.put("PA_ID", id9);
        r.put("PA_DV", dv);
        r.put("PA_DC", nome);
        r.put("PA_PRINC", princ);
        r.put("PA_SECUN", secun);
        r.put("PA_SECOBRI", "S");
        r.put("PA_EXIGCBO", "N");
        r.put("PA_QTDMAX", "1");
        r.put("PA_SEXO", "");
        r.put("PA_IDADEMN", "");
        r.put("PA_IDADEMX", "0x");
        return r;
    }

    @BeforeEach
    void montar() {
        Map<String, Map<String, String>> bruto = new LinkedHashMap<>();
        bruto.put("090501003", pa("090501003", "5", "OCI AVALIACAO INICIAL EM OFTALMOLOGIA", "S", "N"));
        bruto.put("090501004", pa("090501004", "3", "OCI ESTRABISMO", "S", "N"));
        bruto.put("020106001", pa("020106001", "7", "TOMOGRAFIA ESTRABISMO", "S", "S"));
        bruto.put("030101007", pa("030101007", "2", "CONSULTA MEDICA ESPECIALIZADA", "N", "S"));
        bruto.put("021106002", pa("021106002", "0", "BIOMICROSCOPIA DE FUNDO DE OLHO", "N", "S"));
        bruto.put("000000000", pa("", "", "SEM CODIGO", "S", "S"));
        Map<String, Map<String, String>> pares = new LinkedHashMap<>();
        Map<String, String> secundarios = new LinkedHashMap<>();
        secundarios.put("030101007", "3");
        secundarios.put("021106002", "abc");
        secundarios.put("999999999", "1");
        pares.put("090501003", secundarios);
        catalogo = Catalogo.deRegistros(bruto, pares, "202606");
    }

    @Test
    void achaAsOcisEOrdenaPeloNome() {
        assertThat(catalogo.ocis()).extracting(Catalogo.Procedimento::nome)
                .containsExactly("OCI AVALIACAO INICIAL EM OFTALMOLOGIA", "OCI ESTRABISMO");
        assertThat(catalogo.tamanho()).isEqualTo(5);
    }

    @Test
    void registroSemCodigoNaoEntra() {
        assertThat(catalogo.nomes()).doesNotContainValue("SEM CODIGO").containsEntry("0905010035",
                "OCI AVALIACAO INICIAL EM OFTALMOLOGIA");
    }

    @Test
    void pacoteDaOci() {
        Map<String, Object> pacote = catalogo.pacote("0905010035");
        @SuppressWarnings("unchecked")
        Map<String, Object> principal = (Map<String, Object>) pacote.get("principal");
        assertThat(principal.get("nome").toString()).contains("OFTALMOLOGIA");
        assertThat(principal).containsEntry("quantidade", 1).containsEntry("oci", true);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> secundarios = (List<Map<String, Object>>) pacote.get("secundarios");
        assertThat(secundarios).extracting(s -> s.get("codigo")).containsExactly("0211060020", "0301010072");
        assertThat(secundarios).allSatisfy(s -> assertThat(s).containsEntry("marcado", true)
                .containsEntry("quantidade", 1));
        assertThat(secundarios.get(0)).containsEntry("qtd_max", 9999);
        assertThat(secundarios.get(1)).containsEntry("qtd_max", 3);
    }

    @Test
    void buscaPorNomePorCodigoESemODigito() {
        assertThat(catalogo.buscar("estrabismo", true, 30)).extracting(Catalogo.Procedimento::nome)
                .containsExactly("OCI ESTRABISMO", "TOMOGRAFIA ESTRABISMO");
        assertThat(catalogo.buscar("oftalmologia inicial", true, 30)).hasSize(1);
        assertThat(catalogo.buscar("0905010035", true, 30).get(0).codigo()).isEqualTo("0905010035");
        assertThat(catalogo.obter("090501003").orElseThrow().codigo()).isEqualTo("0905010035");
        assertThat(catalogo.buscar("", true, 1)).hasSize(1);
        assertThat(catalogo.buscar("consulta", true, 30)).isEmpty();
        assertThat(catalogo.buscar("consulta", false, 30)).hasSize(1);
        assertThat(catalogo.buscar("09.05-01", true, 30)).hasSize(2);
    }

    @Test
    void procedimentoInexistente() {
        assertThatThrownBy(() -> catalogo.pacote("0000000000")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("202606");
        assertThat(catalogo.obter("")).isEmpty();
    }

    @Test
    void numerosInvalidosViramPadrao() {
        Catalogo.Procedimento p = catalogo.obter("0905010035").orElseThrow();
        assertThat(p.qtdMax()).isEqualTo(1);
        assertThat(p.idadeMin()).isEqualTo(999);
        assertThat(p.idadeMax()).isEqualTo(999);
        assertThat(p.sexo()).isEqualTo("A");
    }

    // ---- CIDs ----

    private static String largura(String texto, int n) {
        return String.format("%-" + n + "s", texto);
    }

    private void zip(String competencia, String relacao, String tabela) throws IOException {
        try (OutputStream saida = Files.newOutputStream(pasta.resolve("TabelaUnificada_" + competencia + ".zip"));
                ZipOutputStream zip = new ZipOutputStream(saida)) {
            zip.putNextEntry(new ZipEntry("rl_procedimento_cid.txt"));
            zip.write(relacao.getBytes(Charset.forName("windows-1252")));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("tb_cid.txt"));
            zip.write(tabela.getBytes(Charset.forName("windows-1252")));
            zip.closeEntry();
        }
    }

    @Test
    void cidsDoProcedimentoOrdenadosComNome() throws IOException {
        zip("202606", "0905010035H40 S\r\n0905010035A01 N\r\n0301010072Z00 S\r\n",
                "A01 " + largura("Febre tifoide", 100) + "\r\nH40 " + largura("Glaucoma ç", 100) + "\r\n");
        Cids cids = new Cids(pasta, () -> List.of("202606"));
        assertThat(cids.doProcedimento("09.05.01.003-5", "202606")).extracting(Cids.Cid::codigo,
                Cids.Cid::nome, Cids.Cid::principal).containsExactly(
                        org.assertj.core.groups.Tuple.tuple("A01", "Febre tifoide", false),
                        org.assertj.core.groups.Tuple.tuple("H40", "Glaucoma ç", true));
        assertThat(cids.doProcedimento("0000000000", "202606")).isEmpty();
    }

    @Test
    void escolheOZipMaisNovoQueNaoPassaDaCompetencia() throws IOException {
        zip("202601", "0905010035A01 S\n", "A01 " + largura("Antigo", 100) + "\n");
        zip("202609", "0905010035B01 S\n", "B01 " + largura("Futuro", 100) + "\n");
        Cids cids = new Cids(pasta, () -> List.of("202609", "202601"));
        assertThat(cids.doProcedimento("0905010035", "202606")).extracting(Cids.Cid::codigo).containsExactly("A01");
        assertThat(cids.doProcedimento("0905010035", "202612")).extracting(Cids.Cid::codigo).containsExactly("B01");
        assertThat(cids.doProcedimento("0905010035", "202501")).extracting(Cids.Cid::codigo).containsExactly("A01");
        assertThat(cids.doProcedimento("0905010035", "")).extracting(Cids.Cid::codigo).containsExactly("B01");
    }

    @Test
    void semTabelaNaoQuebra() throws IOException {
        assertThat(new Cids(pasta, List::of).doProcedimento("0905010035", "202606")).isEmpty();
        assertThat(new Cids(pasta, () -> {
            throw new UncheckedIOException(new IOException("pasta não abre"));
        }).doProcedimento("0905010035", "202606")).isEmpty();
        assertThat(new Cids(pasta, () -> List.of("202606")).doProcedimento("0905010035", "202606")).isEmpty();
        Files.writeString(pasta.resolve("TabelaUnificada_202606.zip"), "isto não é um zip");
        assertThat(new Cids(pasta, () -> List.of("202606")).doProcedimento("0905010035", "202606")).isEmpty();
    }
}
