package br.com.penna.nucleo.remessa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.layout.Txt;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** O ciclo da remessa: registro, comprovante, demonstrativo e o histórico do aviso 010084 ({@code test_remessa.py}). */
class RemessaTest {

    private static final LocalDateTime AGORA = LocalDateTime.of(2026, 7, 1, 10, 20, 30);
    private static final Estabelecimento EST = new Estabelecimento("ESTABELECIMENTO EXEMPLO", "", "11111111000111",
            "SECRETARIA MUNICIPAL DE SAUDE EXEMPLO", "M", "");

    private final Configuracao config = Configuracao.deFabrica();

    @TempDir
    Path temp;

    private static Map<String, Object> linhaBase(String... substituicoes) {
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("Competencia", "202606");
        l.put("Numero_Apac", "3326700000033");
        l.put("Cnes_Executante", "1234567");
        l.put("Nome_Paciente", "MARIA DE SOUZA");
        l.put("Nome_Da_Mae", "JOSEFA DE SOUZA");
        l.put("Data_Nascimento", "15061955");
        l.put("Cep", "01001000");
        l.put("Raca", "01");
        l.put("Logradouro", "081");
        l.put("Rua", "RUA EXEMPLO");
        l.put("Numero_Endereco", "340");
        l.put("Codigo_Municipio", "3550308");
        l.put("Sexo", "F");
        l.put("Cod_Procedimento", "0905010035");
        l.put("Cbo", "225265");
        l.put("Quantidade", "1");
        l.put("Sec1_Cod_Procedimento", "0211060232");
        l.put("Sec1_Cbo", "225265");
        l.put("Sec1_Quantidade", "1");
        l.put("Cid_Princ", "H40");
        l.put("Inicio_Validade", "20260601");
        l.put("Fim_Validade", "20260630");
        l.put("Data_Alta_Obito", "20260602");
        l.put("Data_Solicitacao", "20260601");
        l.put("Motivo_Saida", "11");
        l.put("Nome_Profissional", "PROFISSIONAL EXEMPLO");
        l.put("Medico_Cns", "712345678901235");
        l.put("Autorizador_Nome", "AUTORIZADOR EXEMPLO");
        l.put("Autorizador_Cns", "712345678901236");
        l.put("Cod_Orgao_Emiss", "M355030001");
        for (int i = 0; i < substituicoes.length; i += 2) {
            l.put(substituicoes[i], substituicoes[i + 1]);
        }
        return l;
    }

    private String cp1252(Path arquivo) throws IOException {
        return new String(Files.readAllBytes(arquivo), Txt.CODIFICACAO);
    }

    // ------------------------------------------------------------------ registro e histórico

    @Test
    void registrarRemessaGeraPacoteCompleto() throws IOException {
        Path txt = temp.resolve("APCEO26P.JUN");
        Files.write(txt, "01#APAC...(conteudo de teste)".getBytes(StandardCharsets.US_ASCII));
        Remessa r = Historico.registrar(txt, List.of(linhaBase()), config, "2", "", temp.resolve("remessas"), AGORA);
        Path pasta = Path.of(r.pasta());
        assertThat(pasta).isEqualTo(temp.resolve("remessas").resolve("202606").resolve("20260701_102030"));
        assertThat(pasta.resolve(Historico.REGISTRO)).exists();
        assertThat(pasta.resolve(txt.getFileName())).exists().hasSameBinaryContentAs(txt);
        assertThat(r.copia()).isEqualTo(pasta.resolve(txt.getFileName()).toString());
        assertThat(r.tipo()).isEqualTo("2");
        assertThat(r.resumo().qtdeApacs()).isEqualTo(1);
        assertThat(r.resumo().competencia()).isEqualTo("202606");
        assertThat(r.datahora()).isEqualTo("2026-07-01T10:20:30");
        assertThat(cp1252(pasta.resolve(Historico.APACS)).split("\\s+")).containsExactly("3326700000033");
    }

    @Test
    void semTxtORegistroContinuaSemCopia() throws IOException {
        Remessa r = Historico.registrar(temp.resolve("nao_existe.JUN"), List.of(linhaBase()), config, "1", "",
                temp.resolve("remessas"), AGORA);
        assertThat(r.copia()).isEmpty();
        assertThat(Path.of(r.pasta()).resolve(Historico.REGISTRO)).exists();
    }

    @Test
    void historicoDetectaApacExportada() throws IOException {
        Path base = temp.resolve("remessas");
        Path txt = Files.write(temp.resolve("arquivo.JUN"), new byte[] {'x'});
        Historico.registrar(txt, List.of(linhaBase(), linhaBase("Numero_Apac", "3326700000044")), config, "1", "",
                base, AGORA);
        Set<String> historico = Historico.apacsExportadas(base);
        assertThat(historico).contains("3326700000033", "3326700000044").doesNotContain("9999999999999");
        // sem pasta, histórico vazio (nunca travar)
        assertThat(Historico.apacsExportadas(temp.resolve("vazia"))).isEmpty();
    }

    @Test
    void historicoLeOsDoisLayoutsDePastaEPulaOIlegivel() throws IOException {
        Files.createDirectories(temp.resolve("202605"));
        Files.writeString(temp.resolve("202605").resolve("apacs.txt"), "3326700000033\n");
        Path atual = Files.createDirectories(temp.resolve("202606").resolve("20260701_101010"));
        Files.writeString(atual.resolve("apacs.txt"), "3326700000044\r\n3326700000033\n");
        Files.createDirectories(temp.resolve("202607").resolve("apacs.txt"));  // pasta com o nome do arquivo
        Path fundo = Files.createDirectories(temp.resolve("a").resolve("b").resolve("c"));
        Files.writeString(fundo.resolve("apacs.txt"), "1111111111111\n");  // fundo demais: não conta
        assertThat(Historico.apacsExportadas(temp)).containsExactlyInAnyOrder("3326700000033", "3326700000044");
    }

    @Test
    void apacForaDoCp1252QuebraComoOPython() throws IOException {
        Path base = temp.resolve("remessas");
        Path txt = Files.write(temp.resolve("X.JUN"), new byte[] {'x'});
        // dígito árabe: é dígito para o Python, mas não existe no cp1252
        assertThatThrownBy(() -> Historico.registrar(txt, List.of(linhaBase("Numero_Apac", "٣٣")), config,
                "1", "", base, AGORA)).isInstanceOf(Txt.ForaDoCp1252Exception.class);
        Path pasta = base.resolve("202606").resolve("20260701_102030");
        assertThat(pasta.resolve(Historico.APACS)).isEmptyFile();
        assertThat(pasta.resolve(Historico.REGISTRO)).doesNotExist();
    }

    @Test
    void remessaJsonEUtf8ComOFimDeLinhaDoSistema() throws IOException {
        Path txt = Files.write(temp.resolve("ação_ÇÃO.JUN"), new byte[] {'x'});
        Remessa r = Historico.registrar(txt, List.of(linhaBase()), config, "1", "", temp.resolve("r"), AGORA);
        String json = Files.readString(Path.of(r.pasta()).resolve(Historico.REGISTRO), StandardCharsets.UTF_8);
        assertThat(json).contains("\"arquivo\": \"ação_ÇÃO.JUN\"").startsWith("{" + System.lineSeparator() + "  ")
                .contains("\"qtde_apacs\": 1,");
    }

    @Test
    void jsonEscapaComoOPython() {
        assertThat(br.com.penna.nucleo.core.JsonPython.texto("a\"b\\c\nd\u0001é ")).isEqualTo("\"a\\\"b\\\\c\\nd\\u0001é \"");
    }

    @Test
    void resumoContaApacsERegistros() {
        Resumo resumo = Resumo.calcular(List.of(linhaBase(), linhaBase("Numero_Apac", "3326700000044")), config);
        assertThat(resumo.qtdeApacs()).isEqualTo(2);
        assertThat(resumo.competencia()).isEqualTo("202606");
        // 2 APACs: 2 blocos 14 + 2 blocos 06 + 4 blocos 13 + cabeçalho
        assertThat(resumo.registros()).isEqualTo(9);
    }

    // ------------------------------------------------------------------ comprovante

    @Test
    void comprovanteNoFormatoRelexp() throws IOException {
        Remessa r = Remessa.paraComprovante(Resumo.calcular(List.of(linhaBase()), config), "APCEO26P.JUN", "1", "");
        Path destino = Comprovante.gravar(r, EST, LocalDate.of(2026, 7, 1), temp.resolve("comprovante.PRN"), null);
        String conteudo = cp1252(destino);
        assertThat(conteudo).contains("COMPROVANTE DE REMESSA APAC-MAG", "ORGAO RESPONSVEL PELA INFORMACAO",
                "NOME   : ESTABELECIMENTO EXEMPLO", "C.G.C. : 11.111.111/0001-11",
                "SECRETARIA DE SAUDE DESTINO DOS A.P.A.C.(s)", "NOME  : SECRETARIA MUNICIPAL DE SAUDE EXEMPLO",
                "ORGAO (M)UNICIPAL OU (E)STADUAL : M", "NOME : APCEO26P.JUN", "REGISTROS GRAVADOS : 00005",
                "PAC(s) : 000001", "IDENT. PROCESSAMENTO : 1-NORMAL", "Carimbo e", "\r\n", " 01/07/2026 ", "06/2026");
    }

    @Test
    void comprovanteSubstituicaoMostraCampo() {
        Remessa r = Remessa.paraComprovante(Resumo.calcular(List.of(linhaBase()), config), "X.JUN", "3", "APCEO26A");
        assertThat(String.join("\r\n", Comprovante.linhas(r, EST, "01/07/2026")))
                .contains("3-SUBSTITUICAO", "REMESSA A SUBSTITUIR: APCEO26A");
        Remessa semNumero = Remessa.paraComprovante(r.resumo(), "X.JUN", "3", "");
        assertThat(Comprovante.linhas(semNumero, EST, "")).anyMatch(l -> l.endsWith("SUBSTITUIR: ______"));
    }

    @Test
    void comprovanteSemDestinoVaiParaAPastaDaRemessa() throws IOException {
        Path txt = Files.write(temp.resolve("APCEO26P.JUN"), new byte[] {'x'});
        Remessa r = Historico.registrar(txt, List.of(linhaBase()), config, "1", "", temp.resolve("r"), AGORA);
        Path destino = Comprovante.gravar(r, EST, LocalDate.of(2026, 7, 1), null, temp.resolve("reserva"));
        assertThat(destino).isEqualTo(Path.of(r.pasta()).resolve("Comprovante_APCEO26P.PRN")).exists();
        Remessa semPasta = Remessa.paraComprovante(r.resumo(), "a.b.JUN", "1", "");
        assertThat(Comprovante.gravar(semPasta, EST, LocalDate.of(2026, 7, 1), null, temp.resolve("reserva")))
                .isEqualTo(temp.resolve("reserva").resolve("Comprovante_a.b.PRN"));
    }

    @Test
    void raizComoOStemDoPython() {
        assertThat(Comprovante.raiz("X.JUN")).isEqualTo("X");
        assertThat(Comprovante.raiz("pasta/a.b.JUN")).isEqualTo("a.b");
        assertThat(Comprovante.raiz(".oculto")).isEqualTo(".oculto");
        assertThat(Comprovante.raiz("sem_extensao")).isEqualTo("sem_extensao");
        assertThat(Comprovante.raiz("ponto.")).isEqualTo("ponto.");
        assertThat(Comprovante.raiz("")).isEmpty();
    }

    // ------------------------------------------------------------------ demonstrativo

    @Test
    void demonstrativoEstiloR0201() throws IOException {
        Path destino = Demonstrativo.gravar(List.of(linhaBase()), EST, Referencias.NENHUMA, temp.resolve("d.TXT"));
        String conteudo = cp1252(destino);
        assertThat(conteudo).contains("DEMONSTRATIVO DE APAC MAGNETICO", "NOME:               MARIA DE SOUZA",
                "DATA DE NASCIMENTO: 15/06/1955", "SEXO: FEMININO", "RACA: 01 BRANCA", "C.I.D. PRINCIPAL         H40",
                "PROCEDIMENTOS REALIZADOS:", "090501003-5", "021106023-2", "MOTIVO DE SAIDA   : 11 / ALTA CURADO",
                "COD.ORGAO EMISS.: M355030001", "\r\n");
        assertThat(conteudo.substring(0, 600)).contains("NUMERO DO APAC: 332670000003-3");
        assertThat(conteudo).endsWith("\r\n");
    }

    @Test
    void demonstrativoMultiplasApacs() {
        String conteudo = new String(Demonstrativo.bytes(List.of(linhaBase(),
                linhaBase("Numero_Apac", "3326700000044", "Nome_Paciente", "PACIENTE EXEMPLO")), EST,
                Referencias.NENHUMA), Txt.CODIFICACAO);
        assertThat(conteudo).contains("PAG.:    1", "PAG.:    2", "PACIENTE EXEMPLO");
    }

    @Test
    void demonstrativoUsaDescricoesERegras() {
        Referencias ref = Referencias.de(
                List.of(Map.of("PA_ID", " 090501003 ", "PA_DC", " OCI AVALIACAO "), Map.of("PA_ID", "090501003",
                        "PA_DC", "SEGUNDA")),
                List.of(Map.of("REG_PA", "090501003", "REG_REGRA", "0011"),
                        Map.of("REG_PA", "090501003", "REG_REGRA", "0009"),
                        Map.of("REG_PA", "090501003", "REG_REGRA", "0009"),
                        Map.of("REG_PA", "090501003", "REG_REGRA", " ")));
        assertThat(ref.descricoes()).containsExactly(Map.entry("090501003", "OCI AVALIACAO"));
        assertThat(ref.regrasDo("090501003")).containsExactly("0009", "0011");
        String secao = Demonstrativo.secao(linhaBase(), 1, EST, ref);
        assertThat(secao).contains(" 090501003-5 OCI AVALIACAO           225265  0000001",
                " ATENCAO : REGRA CONDICIONADA 0009: PROCEDIMENTO PRINCIPAL IMPEDE VALOR NOS SECUNDARIOS\r\n"
                        + " ATENCAO : REGRA CONDICIONADA 0011\r\n");
    }

    @Test
    void responsavelVazioCaiNoPaciente() {
        assertThat(Demonstrativo.secao(linhaBase("Nome_Do_Responsavel", ""), 1, EST, Referencias.NENHUMA))
                .contains("NOME DO RES: MARIA DE SOUZA");
        Map<String, Object> comNan = new HashMap<>(linhaBase());
        comNan.put("Nome_Do_Responsavel", Double.NaN);  // NaN é verdadeiro no Python: nada é impresso
        assertThat(Demonstrativo.secao(comNan, 1, EST, Referencias.NENHUMA)).contains("NOME DO RES: \r\n");
    }

    @Test
    void destinoPadraoDoDemonstrativo() {
        assertThat(Demonstrativo.destinoPadrao(List.of(linhaBase()), config, temp))
                .isEqualTo(temp.resolve("202606").resolve("demonstrativo").resolve("Demonstrativo_3326700000033.TXT"));
        assertThat(Demonstrativo.destinoPadrao(List.of(), config, temp).getFileName().toString())
                .isEqualTo("Demonstrativo_APAC.TXT");
    }

    // ------------------------------------------------------------------ formatação e estabelecimento

    @Test
    void formatacaoDosRelatorios() {
        assertThat(Formatacao.comDv("1234567890", 9)).isEqualTo("123456789-0");
        assertThat(Formatacao.data("15061955")).isEqualTo("15/06/1955");
        assertThat(Formatacao.data("20260630")).isEqualTo("30/06/2026");
        assertThat(Formatacao.data("13132026")).isEqualTo("13132026");
        assertThat(Formatacao.cep("1001000")).isEqualTo("01001-000");
        assertThat(Formatacao.cgc("123")).isEqualTo("00.000.000/0001-23");
        assertThat(Formatacao.cp1252Tolerante("é😀Ł")).containsExactly(0xE9, '?', '?');
        assertThat(Formatacao.ou("", "b")).isEqualTo("b");
        assertThat(Formatacao.ou(0, "b")).isEqualTo("b");
        assertThat(Formatacao.ou(Double.NaN, "b")).isEqualTo(Double.NaN);
    }

    @Test
    void estabelecimentoDaSsComConfigNoQueFaltar() {
        Estabelecimento semSs = Estabelecimento.dados(config, (List<Map<String, String>>) null);
        assertThat(semSs.sigla()).isEmpty();
        assertThat(semSs.cnes()).isEmpty();
        Estabelecimento e = Estabelecimento.dados(config, List.of(Map.of("SS_UFNOME", " straße ", "SS_IN", " e",
                "SS_UPS", "123-4")));
        assertThat(e.nome()).isEqualTo("STRASSE");
        assertThat(e.indicador()).isEqualTo("E");
        assertThat(e.cnes()).isEqualTo("1234");
        assertThat(e.destino()).isEqualTo(semSs.destino());
    }

    @Test
    void indicadorQueNaoETextoQuebraComoOPython(@TempDir Path pasta) throws IOException {
        Path arquivo = Files.writeString(pasta.resolve(Configuracao.ARQUIVO),
                "{\"header\": {\"destino_indicador\": 1}}");
        Configuracao c = Configuracao.ler(arquivo);
        assertThatThrownBy(() -> Estabelecimento.dados(c, List.of())).isInstanceOf(IllegalStateException.class);
    }
}
