package br.com.penna.web.atendimento.servicos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Cada campo na posição do layout oficial do DATASUS (dados inventados). */
class ArquivoBpaTest {

    private static final ArquivoBpa.Cabecalho CABECALHO = new ArquivoBpa.Cabecalho("202703", "Secretaria Inventada", "SMSINV",
            "11222333000181", "Órgão Destino Ção", "M");

    private static ArquivoBpa.Linha linha(int folha, int seq, String procedimento, int quantidade, String numero) {
        return new ArquivoBpa.Linha("1234567", "202702", "700000000000005", "223605", LocalDate.of(2027, 2, 10), folha, seq,
                procedimento, "", "52998224725", "F", "330001", "M545", 57, quantidade,
                "João d'Ávila Conceição de Nome Muito Comprido Mesmo", LocalDate.of(1970, 1, 2), "03", "", "010", "126", "005",
                "26700000", "081", "Rua das Flôres", "Casa 2", numero, "Centro", "22977776666", "N", "N", "01", "", "", "", "");
    }

    /** O campo da posição {@code de} à {@code ate}, contando de 1 como no layout. */
    private static String campo(String linha, int de, int ate) {
        return linha.substring(de - 1, ate);
    }

    @Test
    void cabecalhoELinhaNasPosicoesDoLayout() {
        String arquivo = new String(ArquivoBpa.gerar(CABECALHO, List.of(), List.of(linha(1, 1, "0302050027", 1, "12"))), StandardCharsets.US_ASCII);
        assertThat(arquivo).endsWith("\r\n");
        String[] l = arquivo.split("\r\n");
        assertThat(l).hasSize(2);

        String c = l[0];
        assertThat(c).hasSize(130);
        assertThat(campo(c, 1, 7)).isEqualTo("01#BPA#");
        assertThat(campo(c, 8, 13)).isEqualTo("202703");
        assertThat(campo(c, 14, 19)).isEqualTo("000001");
        assertThat(campo(c, 20, 25)).isEqualTo("000001");
        assertThat(campo(c, 26, 29)).isEqualTo("1347");   // o exemplo do manual
        assertThat(campo(c, 30, 59)).isEqualTo("SECRETARIA INVENTADA          ");
        assertThat(campo(c, 60, 65)).isEqualTo("SMSINV");
        assertThat(campo(c, 66, 79)).isEqualTo("11222333000181");
        assertThat(campo(c, 80, 119).strip()).isEqualTo("ORGAO DESTINO CAO");
        assertThat(campo(c, 120, 120)).isEqualTo("M");

        String p = l[1];
        assertThat(p).hasSize(351);
        assertThat(campo(p, 1, 2)).isEqualTo("03");
        assertThat(campo(p, 3, 9)).isEqualTo("1234567");
        assertThat(campo(p, 10, 15)).isEqualTo("202702");
        assertThat(campo(p, 16, 30)).isEqualTo("700000000000005");
        assertThat(campo(p, 31, 36)).isEqualTo("223605");
        assertThat(campo(p, 37, 44)).isEqualTo("20270210");
        assertThat(campo(p, 45, 47)).isEqualTo("001");
        assertThat(campo(p, 48, 49)).isEqualTo("01");
        assertThat(campo(p, 50, 59)).isEqualTo("0302050027");
        assertThat(campo(p, 60, 74)).isBlank();
        assertThat(campo(p, 75, 75)).isEqualTo("F");
        assertThat(campo(p, 76, 81)).isEqualTo("330001");
        assertThat(campo(p, 82, 85)).isEqualTo("M545");
        assertThat(campo(p, 86, 88)).isEqualTo("057");
        assertThat(campo(p, 89, 94)).isEqualTo("000001");
        assertThat(campo(p, 95, 96)).isEqualTo("01");
        assertThat(campo(p, 97, 109)).isBlank();
        assertThat(campo(p, 110, 112)).isEqualTo("BPA");
        assertThat(campo(p, 113, 142)).isEqualTo("JOAO D'AVILA CONCEICAO DE NOME");
        assertThat(campo(p, 143, 150)).isEqualTo("19700102");
        assertThat(campo(p, 151, 152)).isEqualTo("03");
        assertThat(campo(p, 153, 156)).isBlank();
        assertThat(campo(p, 157, 159)).isEqualTo("010");
        assertThat(campo(p, 160, 162)).isEqualTo("126");
        assertThat(campo(p, 163, 165)).isEqualTo("005");
        assertThat(campo(p, 166, 191)).isBlank();
        assertThat(campo(p, 192, 199)).isEqualTo("26700000");
        assertThat(campo(p, 200, 202)).isEqualTo("081");
        assertThat(campo(p, 203, 232).strip()).isEqualTo("RUA DAS FLORES");
        assertThat(campo(p, 233, 242)).isEqualTo("CASA 2    ");
        assertThat(campo(p, 243, 247)).isEqualTo("12   ");
        assertThat(campo(p, 248, 277).strip()).isEqualTo("CENTRO");
        assertThat(campo(p, 278, 288)).isEqualTo("22977776666");
        assertThat(campo(p, 289, 338)).isBlank();
        assertThat(campo(p, 339, 349)).isEqualTo("52998224725");
        assertThat(campo(p, 350, 351)).isEqualTo("NN");
    }

    @Test
    void controleSomaProcedimentoEQuantidadeDeTodasAsLinhas() {
        List<ArquivoBpa.Linha> l = List.of(linha(1, 1, "0302050027", 1, "1"), linha(2, 1, "0302060014", 3, "1"));
        assertThat(ArquivoBpa.controle(List.of(), l)).isEqualTo((int) ((302050027L + 1 + 302060014L + 3) % 1111) + 1111);
        assertThat(new String(ArquivoBpa.gerar(CABECALHO, List.of(), l), StandardCharsets.US_ASCII).substring(13, 25)).isEqualTo("000002000002");
    }

    @Test
    void valorNumericoGrandeDemaisEErroENaoCorte() {
        assertThatThrownBy(() -> ArquivoBpa.linha(linha(1000, 1, "0302050027", 1, "1"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ArquivoBpa.gerar(CABECALHO, List.of(), List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void consolidadoNoLayoutEOLeitorDevolveOMesmo() {
        List<ArquivoBpa.Consolidada> c = List.of(new ArquivoBpa.Consolidada("1234567", "202702", "223605", 1, 1, "0301010030", 7, 250));
        byte[] arquivo = ArquivoBpa.gerar(CABECALHO, c, List.of(linha(2, 1, "0302050027", 3, "12")));
        String[] l = new String(arquivo, StandardCharsets.US_ASCII).split("\r\n");
        assertThat(l[1]).isEqualTo("02" + "1234567" + "202702" + "223605" + "001" + "01" + "0301010030" + "007" + "000250" + "BPA").hasSize(48);

        LeitorBpa.Lido lido = LeitorBpa.ler(arquivo);
        assertThat(lido.avisos()).isEmpty();
        assertThat(lido.folhas()).isEqualTo(2);
        assertThat(lido.linhas().get(0).campos()).containsEntry("idade", "7").containsEntry("quantidade", "250");
        assertThat(lido.linhas().get(1).campos()).containsEntry("dia", "2027-02-10").containsEntry("cpf", "52998224725")
                .containsEntry("cns", "").containsEntry("cid", "M545").containsEntry("quantidade", "3").containsEntry("bairro", "CENTRO");
        // arquivo mexido depois de gerado, e layout antigo (linha mais curta)
        String mexido = new String(arquivo, StandardCharsets.US_ASCII).replace("007000250", "007000251");
        assertThat(LeitorBpa.ler(mexido.getBytes(StandardCharsets.US_ASCII)).avisos()).anyMatch(a -> a.contains("controle"));
        String antigo = l[0] + "\r\n" + l[1] + "\r\n" + l[2].substring(0, 199) + "\r\n";
        assertThat(LeitorBpa.ler(antigo.getBytes(StandardCharsets.US_ASCII)).linhas().get(1).campos()).containsEntry("cpf", "")
                .containsEntry("cep", "26700000");
        assertThatThrownBy(() -> LeitorBpa.ler("nada".getBytes(StandardCharsets.US_ASCII))).hasMessageContaining("não é uma remessa");
    }

    @Test
    void separaRuaENumero() {
        assertThat(Producao.ruaENumero("Rua das Flores, 12")).containsExactly("Rua das Flores", "12");
        assertThat(Producao.ruaENumero("Rua das Flores nº 12 casa 2")).containsExactly("Rua das Flores", "12");
        assertThat(Producao.ruaENumero("Rua 7 de Setembro, 100A")).containsExactly("Rua 7 de Setembro", "100A");
        assertThat(Producao.ruaENumero("Rua 7 de Setembro")).containsExactly("Rua 7 de Setembro", "SN");
        assertThat(Producao.ruaENumero("Sítio Boa Vista, s/n")).containsExactly("Sítio Boa Vista", "SN");
    }
}
