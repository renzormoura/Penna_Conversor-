package br.com.penna.paridade;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** O Java enxerga as saídas de referência geradas pelo Python na F0. */
class EsperadoTest {

    private final Esperado esperado = Esperado.localizar();

    @Test
    void achaOsNoveCasosDoCorpus() {
        assertThat(esperado.casos()).hasSize(9).startsWith("01_referencia").endsWith("09_codigos");
    }

    @Test
    void txtDeReferenciaComecaPeloCabecalhoDoLayout() {
        String txt = new String(esperado.bytes("01_referencia", "saida.txt"), java.nio.charset.Charset.forName("windows-1252"));
        assertThat(txt).startsWith("01#APAC202606");
        assertThat(txt).endsWith("\r\n");
    }
}
