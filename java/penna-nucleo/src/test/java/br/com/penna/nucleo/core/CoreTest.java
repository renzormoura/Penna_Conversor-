package br.com.penna.nucleo.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Os testes do Python para o core, portados: {@code tests/test_datas_txt.py}, {@code tests/test_competencia_mes.py},
 * {@code tests/test_identificacao_apac.py} e {@code tests/test_caches_validacao.py} (a parte do core). A comparação
 * entrada por entrada com o Python fica em {@code penna-paridade} ({@code CoreParidadeTest}).
 */
class CoreTest {

    // ------------------------------------------------------------------ datas

    @ParameterizedTest
    @ValueSource(strings = {"20260615", "15/06/2026", "15062026", "2026-06-15", "2026-06-15 00:00:00",
        "2026-06-15T10:30:00"})
    void dataEmTodosOsFormatos(String entrada) {
        assertThat(Datas.normalizarData(entrada)).isEqualTo("20260615");
    }

    @ParameterizedTest
    @ValueSource(strings = {"31/02/2026", "20261340", "abc", "99999999", ""})
    void dataInvalidaViraVazio(String entrada) {
        assertThat(Datas.normalizarData(entrada)).isEmpty();
        assertThat(Datas.dataParaTxt(entrada)).isEqualTo(Datas.DATA_VAZIA);
    }

    @Test
    void dataJaConvertidaPeloLeitor() {
        assertThat(Datas.normalizarData(LocalDate.of(2026, 6, 15))).isEqualTo("20260615");
        assertThat(Datas.normalizarData(LocalDateTime.of(2026, 6, 15, 10, 30))).isEqualTo("20260615");
        assertThat(Datas.normalizarData(null)).isEmpty();
    }

    @Test
    void nascimentoDaPlanilhaEmDdMmAaaa() {
        assertThat(Datas.nascimentoParaTxt("24011958")).isEqualTo("19580124");
        // dia e mês fora da faixa: os dígitos ficam para o validador acusar
        assertThat(Datas.nascimentoParaTxt("99999999")).isEqualTo("99999999");
        assertThat(Datas.nascimentoParaTxt("1958-01-24")).isEqualTo("19580124");
    }

    // ------------------------------------------------------------------ competência

    @Test
    void competenciaNosFormatosReais() {
        Map<Object, String> casos = Map.of(
                "202606", "202606",
                "20260601", "202606",
                "30062026", "202606",
                "01/06/2026", "202606",
                "06/2026", "202606",
                "2026-06", "202606",
                "2026-06-01 00:00:00", "202606",
                LocalDateTime.of(2026, 6, 1, 0, 0), "202606");
        casos.forEach((valor, esperado) -> assertThat(Competencia.normalizar(valor)).as("%s", valor).isEqualTo(esperado));
    }

    @Test
    void competenciaSemMesIdentificavelViraVazio() {
        for (Object valor : new Object[] {"", "abc", "123", "000000", "132026", null}) {
            assertThat(Competencia.normalizar(valor)).as("%s", valor).isEmpty();
        }
    }

    @Test
    void competenciaDaColunaEmQualquerFormato() {
        assertThat(Competencia.doFormulario(Map.of("Competencia", "202606"))).isEqualTo("202606");
        assertThat(Competencia.doFormulario(Map.of("Competencia", "01/06/2026"))).isEqualTo("202606");
        assertThat(Competencia.doFormulario(Map.of("Competencia", "06/2026"))).isEqualTo("202606");
    }

    @Test
    void semColunaUsaAsDatasDoFormulario() {
        assertThat(Competencia.doFormulario(linha("Fim_Validade", "30/06/2026", "Inicio_Validade", "01/05/2026")))
                .isEqualTo("202606");
        assertThat(Competencia.doFormulario(linha("Data_Autorizacao", "09/06/2026", "Fim_Validade", "20260630")))
                .isEqualTo("202606");
        assertThat(Competencia.doFormulario(linha("Competencia", "000000", "Data_Solicitacao", "20260601")))
                .isEqualTo("202606");
        assertThat(Competencia.doFormulario(Map.of())).isEmpty();
    }

    // ------------------------------------------------------------------ CPF e CNS

    @Test
    void cpf() {
        assertThat(Identificadores.cpfValido("111.444.777-35")).isTrue();
        assertThat(Identificadores.cpfValido(cpfComDigitos("123456789"))).isTrue();
        assertThat(Identificadores.cpfValido("11144477736")).isFalse();
        assertThat(Identificadores.cpfValido("11111111111")).isFalse();
        assertThat(Identificadores.cpfValido("123")).isFalse();
        assertThat(Identificadores.cpfValido("")).isFalse();
    }

    @Test
    void cpfQueOExcelPerdeuOZero() {
        String comZero = cpfComDigitos("012345678");
        assertThat(comZero).startsWith("0");
        assertThat(Identificadores.cpfValido(comZero.replaceFirst("^0+", ""))).isTrue();
        assertThat(Identificadores.formatarCpf("1234567890")).isEqualTo("012.345.678-90");
    }

    @Test
    void cnsProvisorioEDefinitivo() {
        assertThat(Identificadores.cnsValido(cnsProvisorio("70012345678901"))).isTrue();
        assertThat(Identificadores.cnsValido(cnsProvisorio("89876543210987"))).isTrue();
        for (String pis : new String[] {"12345678901", "22222222221", "10000000021", "28001050004"}) {
            assertThat(Identificadores.cnsValido(cnsDefinitivo(pis))).as(pis).isTrue();
        }
    }

    @Test
    void cnsErrado() {
        String valido = cnsProvisorio("70012345678901");
        int ultimo = valido.charAt(14) - '0';
        assertThat(Identificadores.cnsValido(valido.substring(0, 14) + (ultimo + 1) % 10)).isFalse();
        assertThat(Identificadores.cnsValido("300123456789010")).isFalse();
        assertThat(Identificadores.cnsValido("123")).isFalse();
        assertThat(Identificadores.cnsValido("")).isFalse();
    }

    // ------------------------------------------------------------------ linhas da planilha

    @Test
    void colunaComNomeEscritoDiferente() {
        Map<String, String> row = linha("Nome_Paciente", "MARIA", "Competencia", "202606");
        assertThat(Linhas.valor(row, "nome_paciente")).isEqualTo("MARIA");
        assertThat(Linhas.valor(row, "NOME-PACIENTE")).isEqualTo("MARIA");
        assertThat(Linhas.valor(row, "Competencia ", "x")).isEqualTo("202606");
        assertThat(Linhas.valor(row, "Inexistente")).isEmpty();
        assertThat(Linhas.valorOuPadrao(row, "Inexistente", "0")).isEqualTo("0");
    }

    @Test
    void celulaNanOuNoneContaComoVazia() {
        Map<String, String> row = linha("Nome", "nan", "nome", "ANA");
        assertThat(Linhas.valor(row, "Nome")).isEqualTo("ANA");
    }

    // ------------------------------------------------------------------ texto

    @Test
    void numeroVemComoOPythonEscreve() {
        // o str() do Python: é o que a planilha lida como número daria
        assertThat(Texto.texto(12345.0)).isEqualTo("12345.0");
        assertThat(Texto.texto(1e16)).isEqualTo("1e+16");
        assertThat(Texto.texto(0.00001)).isEqualTo("1e-05");
        assertThat(Texto.texto(0.0001)).isEqualTo("0.0001");
        assertThat(Texto.texto(Double.NaN)).isEmpty();
        assertThat(Texto.texto(-2.5)).isEqualTo("-2.5");
        assertThat(Texto.texto(123456789012345.6)).isEqualTo("123456789012345.6");
        assertThat(Texto.texto(LocalDateTime.of(2026, 6, 15, 0, 0))).isEqualTo("2026-06-15 00:00:00");
        assertThat(Texto.texto(true)).isEqualTo("True");
    }

    // ------------------------------------------------------------------ auxiliares (iguais aos do teste Python)

    private static Map<String, String> linha(String... pares) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < pares.length; i += 2) {
            m.put(pares[i], pares[i + 1]);
        }
        return m;
    }

    private static String cpfComDigitos(String nove) {
        String d = nove;
        for (int tamanho = 9; tamanho <= 10; tamanho++) {
            int soma = 0;
            for (int i = 0; i < tamanho; i++) {
                soma += (d.charAt(i) - '0') * (tamanho + 1 - i);
            }
            d += soma * 10 % 11 % 10;
        }
        return d;
    }

    private static String cnsProvisorio(String catorze) {
        for (int ultimo = 0; ultimo < 10; ultimo++) {
            String candidato = catorze + ultimo;
            int soma = 0;
            for (int i = 0; i < 15; i++) {
                soma += (candidato.charAt(i) - '0') * (15 - i);
            }
            if (soma % 11 == 0) {
                return candidato;
            }
        }
        throw new AssertionError("sempre existe um dígito que fecha o módulo 11");
    }

    private static String cnsDefinitivo(String pis) {
        int soma = 0;
        for (int i = 0; i < 11; i++) {
            soma += (pis.charAt(i) - '0') * (15 - i);
        }
        int resto = soma % 11;
        int dv = resto == 0 ? 0 : 11 - resto;
        if (dv == 10) {
            resto = (soma + 2) % 11;
            return pis + "001" + (11 - resto);
        }
        return pis + "000" + dv;
    }
}
