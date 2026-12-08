package br.com.penna.nucleo.referencia;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.penna.nucleo.referencia.sigtap.BaixadorSigtap;
import br.com.penna.nucleo.referencia.sigtap.CacheSigtap;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Os testes do Python para as bases de referência, portados: {@code tests/test_bases_sia.py},
 * {@code tests/test_bases_zbf_diretas.py}, {@code tests/test_sigtap_zip.py} e a parte de busca de
 * {@code tests/test_caches_validacao.py}. A comparação caso a caso com o Python fica em {@code penna-paridade}
 * ({@code ReferenciaParidadeTest}).
 */
class ReferenciaTest {

    private static final String COMP = "202606";

    @TempDir
    Path pasta;

    // ------------------------------------------------------------------ montagem de DBF e ZIP fictícios

    /** Um DBF III em memória: {@code campos} = nome e tamanho, na ordem; valores em cp850. */
    static byte[] dbf(List<Map.Entry<String, Integer>> campos, List<Map<String, String>> registros) {
        int hlen = 32 + 32 * campos.size() + 1;
        int rlen = 1 + campos.stream().mapToInt(Map.Entry::getValue).sum();
        ByteBuffer cab = ByteBuffer.allocate(hlen).order(ByteOrder.LITTLE_ENDIAN);
        cab.put((byte) 3).put(new byte[] {0x1d, 7, 9}).putInt(registros.size()).putShort((short) hlen)
                .putShort((short) rlen).put(new byte[20]);
        for (Map.Entry<String, Integer> c : campos) {
            byte[] nome = new byte[11];
            byte[] ascii = c.getKey().getBytes(StandardCharsets.US_ASCII);
            System.arraycopy(ascii, 0, nome, 0, Math.min(11, ascii.length));
            cab.put(nome).put((byte) 'C').put(new byte[4]).put((byte) (int) c.getValue()).put(new byte[15]);
        }
        cab.put((byte) 0x0D);
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        saida.writeBytes(cab.array());
        for (Map<String, String> r : registros) {
            saida.write(' ');
            for (Map.Entry<String, Integer> c : campos) {
                String v = r.getOrDefault(c.getKey(), "");
                v = v.length() > c.getValue() ? v.substring(0, c.getValue()) : v;
                saida.writeBytes(String.format("%-" + c.getValue() + "s", v).getBytes(Charset.forName("IBM850")));
            }
        }
        saida.write(0x1A);
        return saida.toByteArray();
    }

    static void zip(Path destino, Map<String, byte[]> arquivos) throws IOException {
        Files.createDirectories(destino.getParent());
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(destino))) {
            for (Map.Entry<String, byte[]> a : arquivos.entrySet()) {
                z.putNextEntry(new ZipEntry(a.getKey()));
                z.write(a.getValue());
                z.closeEntry();
            }
        }
    }

    private static byte[] umCampo(String nome, int tamanho, String valor) {
        return dbf(List.of(Map.entry(nome, tamanho)), List.of(Map.of(nome, valor)));
    }

    // ------------------------------------------------------------------ leitor

    @Test
    void leDbfSintetico() {
        byte[] d = dbf(List.of(Map.entry("PA_ID", 9), Map.entry("PA_DC", 10)),
                List.of(Map.of("PA_ID", "090501003", "PA_DC", "OCI AVAL")));
        List<Map<String, String>> r = Dbf.ler(d).orElseThrow();
        assertThat(r).hasSize(1);
        assertThat(r.getFirst()).containsEntry("PA_ID", "090501003").containsEntry("PA_DC", "OCI AVAL");
    }

    @Test
    void bytesInvalidosNaoSaoDbf() {
        assertThat(Dbf.ler("nao e um dbf".getBytes(StandardCharsets.US_ASCII))).isEmpty();
        assertThat(Dbf.ler(new byte[0])).isEmpty();
    }

    @Test
    void leZbfSintetico() throws IOException {
        Path z = pasta.resolve("S_TESTE.ZBF");
        zip(z, Map.of("S_TESTE.DBF", umCampo("CEP", 8, "01001000")));
        assertThat(Dbf.lerZbf(z).orElseThrow().getFirst()).containsEntry("CEP", "01001000");
    }

    // ------------------------------------------------------------------ busca e cache

    @Test
    void carregaDaPastaEUsaOCache() throws IOException {
        Files.write(pasta.resolve("S_TESTE.DBF"), umCampo("COD", 4, "A001"));
        Tabelas tabelas = Tabelas.naPasta(pasta);
        List<Map<String, String>> r = tabelas.carregar("S_TESTE").orElseThrow();
        assertThat(r.getFirst()).containsEntry("COD", "A001");
        assertThat(tabelas.carregar("S_TESTE").orElseThrow()).isSameAs(r); // segunda vez vem do cache
    }

    @Test
    void cacheReleQuandoOArquivoMuda() throws IOException {
        Path arquivo = pasta.resolve("S_TESTE.DBF");
        Files.write(arquivo, umCampo("COD", 4, "A001"));
        Tabelas tabelas = Tabelas.naPasta(pasta);
        tabelas.carregar("S_TESTE").orElseThrow();
        Files.write(arquivo, umCampo("COD", 4, "B002"));
        Files.setLastModifiedTime(arquivo, FileTime.fromMillis(Files.getLastModifiedTime(arquivo).toMillis() + 5000));
        assertThat(tabelas.carregar("S_TESTE").orElseThrow().getFirst()).containsEntry("COD", "B002");
    }

    @Test
    void tabelaAusente() {
        assertThat(Tabelas.naPasta(pasta).carregar("S_INEXISTENTE")).isEmpty();
    }

    @Test
    void dbfAvulsoVenceOBackup() throws IOException {
        zip(pasta.resolve("BACKUP/202601/S_TESTE.ZBF"), Map.of("S_TESTE.DBF", umCampo("COD", 10, "DOBACKUP")));
        assertThat(Tabelas.naPasta(pasta).carregar("S_TESTE").orElseThrow().getFirst())
                .containsEntry("COD", "DOBACKUP");
        Files.write(pasta.resolve("S_TESTE.DBF"), umCampo("COD", 10, "AVULSO"));
        assertThat(Tabelas.naPasta(pasta).carregar("S_TESTE").orElseThrow().getFirst())
                .containsEntry("COD", "AVULSO");
    }

    @Test
    void ordemDosCandidatos() throws IOException {
        zip(pasta.resolve("BACKUP/202601/S_CID.ZBF"), Map.of("S_CID.DBF", umCampo("X", 1, "1")));
        zip(pasta.resolve("BACKUP/202603/S_CID.ZBF"), Map.of("S_CID.DBF", umCampo("X", 1, "3")));
        List<String> nomes = new ArrayList<>();
        for (Path p : Tabelas.naPasta(pasta).candidatos("s_cid")) {
            nomes.add(pasta.relativize(p).toString().replace('\\', '/'));
        }
        assertThat(nomes.subList(0, 4)).containsExactly("S_CID.DBF", "S_CID.dbf", "S_CID.ZBF", "S_CID.zbf");
        assertThat(nomes.get(4)).isEqualTo("BACKUP/202603/S_CID.ZBF"); // o mês mais recente primeiro
    }

    // ------------------------------------------------------------------ vigência e CNES

    private static final List<Map<String, String>> PAHA = List.of(
            Map.of("PAHA_CMP", "202512", "PAHA_PA", "010101001", "PAHA_HA", "1701"),
            Map.of("PAHA_CMP", "202605", "PAHA_PA", "010101001", "PAHA_HA", "3801"),
            Map.of("PAHA_CMP", "202605", "PAHA_PA", "090501003", "PAHA_HA", "3802"));

    @Test
    void vigentePegaAMaiorCompetenciaQueNaoEFutura() {
        assertThat(Vigencia.porCompetencia(PAHA, "PAHA_CMP", "202606")).extracting(r -> r.get("PAHA_CMP"))
                .containsOnly("202605");
        assertThat(Vigencia.porCompetencia(PAHA, "PAHA_CMP", "202601")).extracting(r -> r.get("PAHA_CMP"))
                .containsOnly("202512");
    }

    @Test
    void faixa() {
        List<Map<String, String>> r = List.of(Map.of("CMP_INI", "200801", "CMP_FIM", "999999", "CD_COD", "H40"));
        assertThat(Vigencia.porFaixa(r, "CMP_INI", "CMP_FIM", "202606")).hasSize(1);
        assertThat(Vigencia.porFaixa(r, "CMP_INI", "CMP_FIM", "200601")).isEmpty();
    }

    @Test
    void habilitacoesDoCnes() throws IOException {
        List<Map.Entry<String, Integer>> campos = List.of(Map.entry("UPSHA_UPS", 7), Map.entry("UPSHA_HA", 4),
                Map.entry("UPSHA_INI", 6), Map.entry("UPSHA_FIM", 6));
        Files.write(pasta.resolve("XUPSHA.DBF"), dbf(campos, List.of(
                Map.of("UPSHA_UPS", "1234567", "UPSHA_HA", "3801", "UPSHA_INI", "202409", "UPSHA_FIM", "999999"),
                Map.of("UPSHA_UPS", "1234567", "UPSHA_HA", "0501", "UPSHA_INI", "202601", "UPSHA_FIM", "202603"))));
        Path vazia = pasta.resolve("vazia");
        assertThat(HabilitacoesCnes.carregar("1234567", COMP, pasta, vazia, vazia).orElseThrow())
                .containsExactly("3801"); // a 0501 venceu em 202603
        assertThat(HabilitacoesCnes.carregar("1234567", COMP, null, vazia, vazia)).isEmpty();
    }

    // ------------------------------------------------------------------ bases do projeto

    private static Path basesDoProjeto() {
        for (Path p = Path.of("").toAbsolutePath(); p != null; p = p.getParent()) {
            if (Files.isDirectory(p.resolve("dados/bases_sia"))) {
                return p.resolve("dados/bases_sia");
            }
        }
        throw new IllegalStateException("dados/bases_sia não encontrada");
    }

    @Test
    void basesVersionadasCarregamSemAInstalacaoAntiga() {
        Tabelas tabelas = Tabelas.naPasta(basesDoProjeto());
        Map<String, Integer> esperado = Map.of("S_CID", 14270, "S_PAPA", 4084, "S_PAHA", 65417, "S_PAREGR", 19888,
                "S_PA", 3220, "S_DEPARA", 5576);
        esperado.forEach((tabela, total) -> assertThat(tabelas.carregar(tabela).orElseThrow()).as(tabela)
                .hasSize(total));
    }

    @Test
    void xupshaDoProjeto() {
        Path bases = basesDoProjeto();
        String cnes = Dbf.lerArquivo(bases.resolve("XUPSHA.DBF")).orElseThrow().getFirst().get("UPSHA_UPS");
        assertThat(HabilitacoesCnes.carregar(cnes, COMP, null, bases, pasta.resolve("sem_apac")).orElseThrow())
                .contains("3801");
    }

    // ------------------------------------------------------------------ SIGTAP

    private static String txt(Object... pares) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < pares.length; i += 2) {
            String v = String.valueOf(pares[i]);
            int largura = (Integer) pares[i + 1];
            sb.append(String.format("%-" + largura + "s", v), 0, largura);
        }
        return sb.toString();
    }

    private static String procedimento(String codigo, String nome, String sexo, String qt, String min, String max) {
        return txt(codigo, 10, nome, 250, "2", 1, sexo, 1, qt, 4, "0", 4, "0", 4, min, 4, max, 4, "0", 12, "0", 12,
                "0", 12, "01", 2, "", 6, "0", 4, COMP, 6);
    }

    private static String cid(String cid, String sexo) {
        return txt(cid, 4, cid + " descricao", 100, "N", 1, sexo, 1, "N", 1, "0", 4);
    }

    /** O ZIP de {@code tests/test_sigtap_zip.py}. */
    static void zipSigtap(Path destino) throws IOException {
        Map<String, byte[]> arquivos = new LinkedHashMap<>();
        arquivos.put("tb_procedimento.txt", linhas(
                procedimento("0905010035", "OCI AVALIACAO INICIAL", "I", "0001", "0108", "1560"),
                procedimento("0301010072", "CONSULTA", "F", "0002", "0000", "9999")));
        arquivos.put("tb_cid.txt", linhas(cid("H400", "I"), cid("H401", "I"), cid("N400", "M"), cid("O800", "F")));
        arquivos.put("rl_procedimento_compativel.txt", linhas(
                txt("0905010035", 10, "01", 2, "0211060011", 10, "01", 2, "2", 1, "0001", 4, COMP, 6)));
        arquivos.put("rl_procedimento_habilitacao.txt", linhas(txt("0905010035", 10, "1706", 4, "0000", 4, COMP, 6)));
        arquivos.put("rl_procedimento_regra_cond.txt", linhas(txt("0905010035", 10, "0001", 4)));
        arquivos.put("tb_cid_layout.txt", ("Coluna,Tamanho,Inicio,Fim,Tipo\r\nCO_CID,4,1,4,VARCHAR2\r\n"
                + "TP_SEXO,1,106,106,VARCHAR2\r\n").getBytes(StandardCharsets.US_ASCII));
        byte[] preenchimento = new byte[120_000]; // aleatório para não comprimir: passa do mínimo de um ZIP válido
        new java.util.Random(1).nextBytes(preenchimento);
        arquivos.put("filler.bin", preenchimento);
        zip(destino, arquivos);
    }

    private static byte[] linhas(String... linhas) {
        return (String.join("\r\n", linhas) + "\r\n").getBytes(Charset.forName("windows-1252"));
    }

    private Map<String, List<Map<String, String>>> sigtap() throws IOException {
        zipSigtap(pasta.resolve("TabelaUnificada_" + COMP + ".zip"));
        return new CacheSigtap(pasta, null).carregar(COMP).orElseThrow();
    }

    private static Map<String, Map<String, String>> porChave(List<Map<String, String>> r, String chave) {
        Map<String, Map<String, String>> m = new LinkedHashMap<>();
        r.forEach(x -> m.put(x.get(chave), x));
        return m;
    }

    @Test
    void sPaComCodigoDe9DigitosEOMesmoEsquemaDoDbf() throws IOException {
        Map<String, String> oci = porChave(sigtap().get("S_PA"), "PA_ID").get("090501003");
        assertThat(oci).containsEntry("PA_DV", "5")
                .containsKeys("PA_IDADEMN", "PA_IDADEMX", "PA_QTDMAX", "PA_SECOBRI", "PA_SEXO", "PA_DC")
                .doesNotContainKeys("PA_IDMIN", "PA_IDMAX", "PA_QTMAX");
    }

    @Test
    void sPaComIdadeEmAnosESexoComoNoDbf() throws IOException {
        Map<String, Map<String, String>> pa = porChave(sigtap().get("S_PA"), "PA_ID");
        Map<String, String> oci = pa.get("090501003");
        Map<String, String> consulta = pa.get("030101007");
        assertThat(List.of(oci.get("PA_IDADEMN"), oci.get("PA_IDADEMX"))).containsExactly("9", "130");
        assertThat(List.of(consulta.get("PA_IDADEMN"), consulta.get("PA_IDADEMX"))).containsExactly("0", "999");
        assertThat(List.of(oci.get("PA_SEXO"), consulta.get("PA_SEXO"))).containsExactly("A", "F");
        assertThat(oci).containsEntry("PA_QTDMAX", "0001");
    }

    @Test
    void tabelasRelacionaisCom9Digitos() throws IOException {
        Map<String, List<Map<String, String>>> d = sigtap();
        assertThat(d.get("S_PAPA").getFirst()).containsEntry("PAPA_PRINC", "090501003")
                .containsEntry("PAPA_SECUN", "021106001");
        assertThat(d.get("S_PAHA").getFirst()).containsEntry("PAHA_PA", "090501003").containsEntry("PAHA_HA", "1706");
        assertThat(d.get("S_PAREGR").getFirst()).containsEntry("REG_PA", "090501003");
    }

    @Test
    void sCidComRestricaoDeSexoECategoriaDe3() throws IOException {
        Map<String, Map<String, String>> c = porChave(sigtap().get("S_CID"), "CD_COD");
        assertThat(List.of(c.get("H400").get("RESTRSEXO"), c.get("N400").get("RESTRSEXO"),
                c.get("O800").get("RESTRSEXO"))).containsExactly("5", "1", "2");
        assertThat(c.get("H40")).containsEntry("RESTRSEXO", "5"); // categoria de 3 criada
    }

    @Test
    void tabelasUsamOSigtapQuandoNaoHaArquivoLocal() throws IOException {
        Path cache = pasta.resolve("cache");
        zipSigtap(cache.resolve("TabelaUnificada_" + COMP + ".zip"));
        Tabelas tabelas = new Tabelas(List.of(pasta.resolve("vazia")), new CacheSigtap(cache, null));
        assertThat(tabelas.carregar("S_CID")).isEmpty(); // sem competência do SIGTAP, não usa
        assertThat(tabelas.carregar("S_CID", COMP).orElseThrow()).isNotEmpty();
        assertThat(tabelas.carregar("S_DEPARA", COMP)).isEmpty(); // não é tabela do SIGTAP
    }

    // ------------------------------------------------------------------ download (o FTP de verdade fica no penna-web)

    /** Um FTP de mentira, com a listagem e o conteúdo escolhidos pelo teste. */
    private static final class FtpFalso implements BaixadorSigtap {
        final List<String> listagem;
        final byte[] conteudo;
        final AtomicInteger downloads = new AtomicInteger();

        FtpFalso(List<String> listagem, byte[] conteudo) {
            this.listagem = listagem;
            this.conteudo = conteudo;
        }

        @Override
        public List<String> listar() {
            return listagem;
        }

        @Override
        public byte[] baixar(String nome, Progresso progresso) throws IOException {
            downloads.incrementAndGet();
            if (conteudo == null) {
                throw new IOException("conexão caiu");
            }
            if (progresso != null) {
                progresso.atualizar(conteudo.length, conteudo.length);
            }
            return conteudo;
        }
    }

    @Test
    void reconheceOsNomesDoFtp() {
        List<String> linhas = List.of(
                "-rw-r--r-- 1 ftp ftp 2000000 Jun 01 10:00 TabelaUnificada_202606_v2606011200.zip",
                "-rw-r--r-- 1 ftp ftp 2000000 May 01 10:00 tabelaunificada_202605_v1.ZIP",
                "-rw-r--r-- 1 ftp ftp 10 May 01 10:00 LEIAME.txt", "", "   ",
                "-rw-r--r-- 1 ftp ftp 2000000 Jun 02 10:00 TabelaUnificada_202606_v2606021200.zip");
        List<String> nomes = BaixadorSigtap.nomesDaListagem(linhas);
        assertThat(nomes).hasSize(4);
        assertThat(BaixadorSigtap.competencias(nomes)).containsExactly("202606", "202605");
        assertThat(BaixadorSigtap.nomeDaCompetencia(nomes, "202606"))
                .contains("TabelaUnificada_202606_v2606011200.zip");
        assertThat(BaixadorSigtap.nomeDaCompetencia(nomes, "202601")).isEmpty();
    }

    @Test
    void baixaUmaVezEGuardaEmDisco() throws IOException {
        Path zip = pasta.resolve("origem.zip");
        zipSigtap(zip);
        FtpFalso ftp = new FtpFalso(List.of("TabelaUnificada_202606_v1.zip"), Files.readAllBytes(zip));
        Path cache = pasta.resolve("cache");
        CacheSigtap sigtap = new CacheSigtap(cache, ftp);
        List<long[]> progresso = new ArrayList<>();
        Optional<Path> baixado = sigtap.baixar(COMP, (r, t) -> progresso.add(new long[] {r, t}));
        assertThat(baixado).contains(cache.resolve("TabelaUnificada_202606.zip"));
        assertThat(progresso).isNotEmpty();
        assertThat(sigtap.carregar(COMP)).isPresent();
        assertThat(new CacheSigtap(cache, ftp).carregar(COMP)).isPresent();
        assertThat(ftp.downloads.get()).isEqualTo(1); // a segunda vez usou o disco
        assertThat(sigtap.competenciasEmCache()).containsExactly(COMP);
        try (var itens = Files.list(cache)) {
            assertThat(itens.map(p -> p.getFileName().toString())).containsExactly("TabelaUnificada_202606.zip");
        }
    }

    @Test
    void downloadQueFalhaOuVemPequenoNaoViraCache() throws IOException {
        Path cache = pasta.resolve("cache");
        CacheSigtap caiu = new CacheSigtap(cache, new FtpFalso(List.of("TabelaUnificada_202606_v1.zip"), null));
        assertThat(caiu.carregar(COMP)).isEmpty();
        assertThat(cache.resolve("TabelaUnificada_202606.zip")).doesNotExist();

        CacheSigtap pequeno = new CacheSigtap(cache, new FtpFalso(List.of("TabelaUnificada_202606_v1.zip"),
                new byte[10]));
        assertThat(pequeno.carregar(COMP)).isEmpty();

        CacheSigtap semArquivo = new CacheSigtap(pasta.resolve("outro"), new FtpFalso(List.of(), new byte[10]));
        assertThat(semArquivo.baixar(COMP, null)).isEmpty();
    }
}
