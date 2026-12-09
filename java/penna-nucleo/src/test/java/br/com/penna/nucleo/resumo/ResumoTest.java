package br.com.penna.nucleo.resumo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Os testes do Python do resumo ({@code tests/test_resumo.py} e o {@code TestAnalise} de
 * {@code tests/test_dashboard.py}), portados. Os da versão do pacote e do envio ficam para os serviços.
 */
class ResumoTest {

    static final String CMPT = "202606";
    static final OffsetDateTime AGORA = OffsetDateTime.of(2026, 7, 3, 12, 0, 0, 0, ZoneOffset.UTC);

    static Map<String, Object> linha(Object... campos) {
        Map<String, Object> m = new LinkedHashMap<>(Map.of("Cod_Procedimento", "0905010035", "Quantidade", "1",
                "Data_Nascimento", "19900315", "Sexo", "F", "IBGE", "3303401"));
        for (int i = 0; i < campos.length; i += 2) {
            m.put((String) campos[i], campos[i + 1]);
        }
        return m;
    }

    static List<Map<String, Object>> vezes(int n, Map<String, Object> l) {
        List<Map<String, Object>> r = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            r.add(l);
        }
        return r;
    }

    static Resumo agregar(List<Map<String, Object>> linhas) {
        return agregar(linhas, 5);
    }

    static Resumo agregar(List<Map<String, Object>> linhas, int minimo) {
        return Agregacao.agregar(linhas, CMPT, Agregacao.APP, "", minimo, AGORA);
    }

    static BigInteger n(long v) {
        return BigInteger.valueOf(v);
    }

    // ------------------------------------------------------------------ faixa etária

    @Test
    void limitesDasFaixas() {
        Map<String, String> casos = Map.ofEntries(Map.entry("20260601", "0-4"), Map.entry("20220101", "0-4"),
                Map.entry("20210601", "5-14"), Map.entry("20120101", "5-14"), Map.entry("20110601", "15-19"),
                Map.entry("20070101", "15-19"), Map.entry("20060601", "20-39"), Map.entry("19870101", "20-39"),
                Map.entry("19860601", "40-59"), Map.entry("19670101", "40-59"), Map.entry("19660601", "60+"),
                Map.entry("19300101", "60+"));
        casos.forEach((nascimento, esperado) ->
                assertThat(Agregacao.faixaEtaria(nascimento, CMPT)).as(nascimento).isEqualTo(esperado));
    }

    @Test
    void aniversarioAindaNaoOcorridoNaCompetencia() {
        assertThat(Agregacao.faixaEtaria("20060715", CMPT)).isEqualTo("15-19");
        assertThat(Agregacao.faixaEtaria("20060601", CMPT)).isEqualTo("20-39");
    }

    @Test
    void formatosDeDataEDadosRuins() {
        assertThat(Agregacao.faixaEtaria("15/03/1990", CMPT)).isEqualTo("20-39");
        for (String ruim : new String[] {"", null, "abc", "20990101", "18000101"}) {
            assertThat(Agregacao.faixaEtaria(ruim, CMPT)).as(String.valueOf(ruim)).isEqualTo("ND");
        }
        assertThat(Agregacao.faixaEtaria("19900315", "")).isEqualTo("ND");
    }

    // ------------------------------------------------------------------ agregação

    @Test
    void celulaGrandeFicaDetalhada() {
        Resumo r = agregar(vezes(6, linha("Quantidade", "2")));
        assertThat(r.linhas()).containsExactly(new Resumo.Celula("0905010035", "20-39", "F", "330340", 6, n(12)));
        assertThat(List.of(r.apacs(), r.qtde())).containsExactly(6, n(12));
        assertThat(r.cmpt()).isEqualTo(CMPT);
    }

    @Test
    void celulaPequenaPerdeFaixaESexoMasMantemOMunicipio() {
        List<Map<String, Object>> linhas = new ArrayList<>(vezes(3, linha()));
        linhas.addAll(vezes(3, linha("Data_Nascimento", "19500101", "Sexo", "M")));
        Resumo r = agregar(linhas);
        assertThat(r.linhas()).hasSize(1);
        Resumo.Celula c = r.linhas().get(0);
        assertThat(List.of(c.faixa(), c.sexo(), c.municipio())).containsExactly("*", "*", "330340");
        assertThat(c.apacs()).isEqualTo(6);
    }

    @Test
    void aindaPequenaPerdeTambemOMunicipio() {
        Resumo r = agregar(List.of(linha("IBGE", "3303401"), linha("IBGE", "3304557"), linha("IBGE", "3300100")));
        assertThat(r.linhas()).containsExactly(new Resumo.Celula("0905010035", "*", "*", "*", 3, n(3)));
    }

    @Test
    void nenhumaCelulaDetalhadaAbaixoDoMinimo() {
        List<Map<String, Object>> linhas = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            linhas.add(linha("Data_Nascimento", (1940 + i) + "0101", "Sexo", i % 2 == 1 ? "M" : "F",
                    "IBGE", String.format("33%04d1", i % 7)));
        }
        Resumo r = agregar(linhas);
        for (Resumo.Celula c : r.linhas()) {
            if (!c.faixa().equals("*")) {
                assertThat(c.apacs()).isGreaterThanOrEqualTo(Agregacao.MINIMO_POR_CELULA);
            }
        }
        assertThat(r.linhas().stream().mapToInt(Resumo.Celula::apacs).sum()).isEqualTo(40);
    }

    @Test
    void minimoConfiguravel() {
        assertThat(agregar(vezes(2, linha()), 2).linhas().get(0).faixa()).isEqualTo("20-39");
    }

    @Test
    void secundariosSomamECodigoRepetidoContaUmaApac() {
        Resumo r = agregar(vezes(5, linha("Sec1_Cod_Procedimento", "0211060100", "Sec1_Quantidade", "3",
                "Sec2_Cod_Procedimento", "0905010035", "Sec2_Quantidade", "4")));
        Map<String, Resumo.Celula> porProc = new LinkedHashMap<>();
        r.linhas().forEach(c -> porProc.put(c.proc(), c));
        assertThat(porProc.get("0905010035").apacs()).isEqualTo(5);
        assertThat(porProc.get("0905010035").qtde()).isEqualTo(n(5 * (1 + 4)));
        assertThat(porProc.get("0211060100").qtde()).isEqualTo(n(15));
        assertThat(r.apacs()).isEqualTo(5);
    }

    @Test
    void linhasSemProcedimentoEValoresFaltando() {
        Resumo r = agregar(List.of(Map.of("Nome_Paciente", "X"),
                linha("Quantidade", "", "Sexo", "", "IBGE", "", "Data_Nascimento", "")));
        assertThat(r.apacs()).isEqualTo(1);
        Resumo.Celula c = r.linhas().get(0);
        assertThat(List.of(c.faixa(), c.sexo(), c.municipio(), c.qtde().toString()))
                .containsExactly("*", "*", "*", "0");
    }

    @Test
    void codigoDeProcedimentoCurtoECompletadoEInvalidoEIgnorado() {
        List<Map<String, Object>> linhas = new ArrayList<>(vezes(5, linha("Cod_Procedimento", "905010035")));
        linhas.addAll(vezes(5, linha("Cod_Procedimento", "12")));
        assertThat(agregar(linhas).linhas().stream().map(Resumo.Celula::proc))
                .containsExactly("0000000012", "0905010035");
        assertThat(agregar(vezes(5, linha("Cod_Procedimento", "12345678901"))).linhas()).isEmpty();
    }

    @Test
    void saidaDeterministicaEDataInjetavel() {
        List<Map<String, Object>> a = new ArrayList<>();
        List<Map<String, Object>> b = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            a.add(linha());
            a.add(linha("Sexo", "M"));
            b.add(linha("Sexo", "M"));
            b.add(linha());
        }
        assertThat(agregar(a)).isEqualTo(agregar(b));
        assertThat(agregar(a).geradoEm()).isEqualTo("2026-07-03T12:00:00+00:00");
    }

    // ------------------------------------------------------------------ sem dados pessoais

    static final Map<String, String> SENTINELAS = Map.ofEntries(Map.entry("Cpf_Paciente", "99988877766"),
            Map.entry("Cns_Paciente", "700000000000001"), Map.entry("Nome_Paciente", "FULANO SENTINELA DA SILVA"),
            Map.entry("Nome_Da_Mae", "MARIA SENTINELA"), Map.entry("Nome_Do_Responsavel", "RESPONSAVEL SENTINELA"),
            Map.entry("Rua", "RUA SENTINELA"), Map.entry("Bairro", "BAIRRO SENTINELA"),
            Map.entry("Telefone", "21987654321"), Map.entry("Email", "sentinela@exemplo.test"),
            Map.entry("Numero_Apac", "3399999999999"), Map.entry("Cep", "25800999"), Map.entry("Cid_Princ", "Z999"),
            Map.entry("No_Prontuario", "PRONT777"), Map.entry("Medico_Nome", "DR SENTINELA"),
            Map.entry("Medico_Cpf", "11122233344"), Map.entry("Complemento", "APTO SENTINELA"),
            Map.entry("Data_Nascimento", "19680422"));

    static Map<String, Object> comSentinelas() {
        Map<String, Object> l = linha();
        l.putAll(SENTINELAS);
        return l;
    }

    @Test
    void nenhumValorPessoalChegaAoResumo() {
        String texto = new String(agregar(vezes(7, comSentinelas())).paraBytes(), StandardCharsets.UTF_8);
        SENTINELAS.forEach((coluna, valor) -> assertThat(texto).as(coluna).doesNotContain(valor));
        assertThat(texto).doesNotContain("19680422").doesNotContain("1968");
    }

    @Test
    void camposDoResumoSaoSoOsDoContrato() {
        Map<String, Object> m = agregar(vezes(6, comSentinelas())).comoMapa();
        assertThat(m.keySet()).containsExactly("esquema", "cmpt", "gerado_em", "app", "responsavel", "totais", "linhas");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> linhas = (List<Map<String, Object>>) m.get("linhas");
        assertThat(linhas.get(0).keySet()).containsExactly("proc", "faixa", "sexo", "municipio", "apacs", "qtde");
    }

    @Test
    void responsavelESoTextoCurto() {
        Resumo r = Agregacao.agregar(List.of(linha()), CMPT, Agregacao.APP, "x".repeat(500), 5, AGORA);
        assertThat(r.responsavel()).hasSize(60);
    }

    // ------------------------------------------------------------------ análise (test_dashboard.TestAnalise)

    static Map<String, Object> l(String proc, String faixa, String sexo, String municipio, int apacs, int qtde) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("proc", proc);
        m.put("faixa", faixa);
        m.put("sexo", sexo);
        m.put("municipio", municipio);
        m.put("apacs", BigInteger.valueOf(apacs));
        m.put("qtde", BigInteger.valueOf(qtde));
        return m;
    }

    static List<Object> contagens(List<Analise.Contagem> c) {
        return c.stream().map(x -> (Object) (x.rotulo() + "=" + x.apacs())).toList();
    }

    @Test
    void procedimentosDoMaisVolumosoParaOMenor() {
        List<Map<String, Object>> linhas = List.of(l("B", "20-39", "F", "330340", 5, 5),
                l("A", "20-39", "F", "330340", 3, 9), l("B", "60+", "F", "330340", 5, 5),
                l("C", "20-39", "F", "330340", 1, 10));
        assertThat(Analise.porProcedimento(linhas)).containsExactly(new Analise.Procedimento("B", n(10), n(10)),
                new Analise.Procedimento("C", n(1), n(10)), new Analise.Procedimento("A", n(3), n(9)));
    }

    @Test
    void faixasNaOrdemNaturalComNaoDetalhadoNoFim() {
        List<Map<String, Object>> linhas = List.of(l("P", "60+", "F", "1", 2, 0), l("P", "*", "F", "1", 3, 0),
                l("P", "0-4", "F", "1", 1, 0), l("P", "ND", "F", "1", 4, 0), l("P", "20-39", "F", "1", 5, 0));
        assertThat(contagens(Analise.porFaixa(linhas)))
                .containsExactly("0-4=1", "20-39=5", "60+=2", Analise.NAO_DETALHADO + "=7");
    }

    @Test
    void sexoComRotulosESemZeros() {
        List<Map<String, Object>> linhas = List.of(l("P", "x", "F", "1", 4, 0), l("P", "x", "M", "1", 0, 0),
                l("P", "x", "*", "1", 2, 0), l("P", "x", "F", "1", 1, 0));
        assertThat(contagens(Analise.porSexo(linhas))).containsExactly("Feminino=5", Analise.NAO_DETALHADO + "=2");
    }

    @Test
    void municipiosMaioresOutrosENaoDetalhado() {
        List<Map<String, Object>> linhas = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            linhas.add(l("P", "x", "F", "33000" + i, 10 - i, 0));
        }
        linhas.add(l("P", "x", "F", "*", 3, 0));
        assertThat(contagens(Analise.porMunicipio(linhas, 2)))
                .containsExactly("330000=10", "330001=9", "Outros=21", Analise.NAO_DETALHADO + "=3");
        assertThat(Analise.porMunicipio(List.of())).isEmpty();
    }

    @Test
    void variacao() {
        assertThat(Analise.variacaoPercentual(n(110), n(100))).isEqualTo(10.0);
        assertThat(Analise.variacaoPercentual(n(50), n(100))).isEqualTo(-50.0);
        assertThat(Analise.variacaoPercentual(n(5), n(0))).isNull();
        assertThat(Analise.variacaoPercentual(5.0, 0.0)).isNull();
    }

    @Test
    void totaisDeclaradosOuSomados() {
        assertThat(Analise.totaisDoResumo(Map.of("totais", Map.of("apacs", n(7), "qtde", n(9)), "linhas", List.of())))
                .isEqualTo(new Analise.Totais(n(7), n(9)));
        assertThat(Analise.totaisDoResumo(Map.of("linhas", List.of(l("P", "x", "F", "1", 6, 4),
                l("P", "x", "F", "1", 6, 6))))).isEqualTo(new Analise.Totais(n(0), n(10)));
        assertThat(Analise.totaisDoResumo(Map.of("totais", Map.of("apacs", "x"))))
                .isEqualTo(new Analise.Totais(n(0), n(0)));
    }

    // ------------------------------------------------------------------ além do Python

    @Test
    void quantidadeComMaisDe4300DigitosQuebraComoNoPython() {
        assertThatThrownBy(() -> agregar(List.of(linha("Quantidade", "7".repeat(4301)))))
                .isInstanceOf(NumberFormatException.class);
        assertThat(agregar(List.of(linha("Quantidade", "7".repeat(4300)))).qtde().toString()).hasSize(4300);
    }

    @Test
    void divisaoEntreInteirosGrandesArredondaUmaVezSo() {
        // float(a) / float(b) daria 556.9151074968786: dois arredondamentos antes da divisão
        BigInteger a = new BigInteger("573580470046475393325");
        BigInteger b = new BigInteger("1029924421739071401");
        assertThat(Analise.divisaoVerdadeira(a, b)).isEqualTo(556.9151074968785);
        assertThat(a.doubleValue() / b.doubleValue()).isEqualTo(556.9151074968786);
        assertThat(Analise.divisaoVerdadeira(BigInteger.ZERO, n(-5))).isEqualTo(-0.0);
    }

    @Test
    void variacaoEntreInteirosGrandesUsaADiferencaExata() {
        // em double, (float(a) - float(b)) / float(b) * 100 daria 0.8918395685501935
        assertThat(Analise.variacaoPercentual(new BigInteger("48252312616847713127"),
                new BigInteger("47825783356901769213"))).isEqualTo(0.8918395685501954);
    }

    @Test
    void fusoComSegundosSaiComoNoPython() {
        OffsetDateTime t = OffsetDateTime.of(2026, 7, 3, 12, 0, 0, 999_999_999, ZoneOffset.ofTotalSeconds(-10815));
        assertThat(Agregacao.isoformat(t)).isEqualTo("2026-07-03T12:00:00-03:00:15");
    }
}
