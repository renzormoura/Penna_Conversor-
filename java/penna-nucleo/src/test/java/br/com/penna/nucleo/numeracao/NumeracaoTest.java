package br.com.penna.nucleo.numeracao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Numeração das APAC: lista, tipo, distribuição e controle dos usados ({@code test_numeracao_apac.py}). */
class NumeracaoTest {

    private static final String OCI = "0901010014";
    private static final String COMUM = "0304020036";
    private static final String IMAGEM = "0205010032";
    private static final LocalDateTime AGORA = LocalDateTime.of(2026, 7, 1, 10, 20, 30);

    @TempDir
    Path temp;

    /** Número inventado com o dígito verificador certo. */
    static String numero(String quinto, int sequencia, String ano, String uf) {
        String base = uf + ano + quinto + String.format("%07d", sequencia);
        return base + new BigInteger(base).mod(BigInteger.valueOf(11)).mod(BigInteger.TEN);
    }

    static String numero(String quinto, int sequencia) {
        return numero(quinto, sequencia, "26", "35");
    }

    private static List<Map<String, Object>> planilha(List<String> numeros, String... procedimentos) {
        List<Map<String, Object>> linhas = new ArrayList<>();
        for (int i = 0; i < procedimentos.length; i++) {
            Map<String, Object> l = new LinkedHashMap<>();
            l.put("Numero_Apac", i < numeros.size() ? numeros.get(i) : "");
            l.put("Cod_Procedimento", procedimentos[i]);
            l.put("Cpf_Paciente", String.format("%011d", i + 1));
            l.put("Cns_Paciente", "");
            l.put("Inicio_Validade", "20260601");
            linhas.add(l);
        }
        return linhas;
    }

    private static List<Map<String, Object>> planilha(String... procedimentos) {
        return planilha(List.of(), procedimentos);
    }

    private Controle controleVazio() {
        return Controle.ler(temp.resolve("usados_" + System.nanoTime() + ".json"));
    }

    private static List<Object> numeros(Distribuicao d) {
        return d.linhas().stream().map(l -> l.get("Numero_Apac")).toList();
    }

    private static ListaNumeros lista(String... numeros) {
        return ListaNumeros.lerTexto(String.join("\n", numeros));
    }

    static String secretaria(String titulo, String mes, List<String> numeros) {
        StringBuilder sb = new StringBuilder("\"Distribuição de " + titulo + " (Competência: " + mes + " - Quantidade: "
                + numeros.size() + ")\"\nMunicípio: Cidade Inventada(0000000)\"\n\n");
        List<String> linhas = new ArrayList<>();
        for (int i = 0; i < numeros.size(); i += 4) {
            List<String> grupo = numeros.subList(i, Math.min(i + 4, numeros.size()));
            String g = String.join(" | ", grupo.stream().map(n -> n.substring(0, 12) + "-" + n.charAt(12)).toList());
            linhas.add(grupo.size() == 4 ? "\"" + g + "\"" : "\"" + g + " | ");
        }
        return sb.append(String.join("\n", linhas)).append("\n").toString();
    }

    // ------------------------------------------------------------------ lista

    @Test
    void leUmNumeroPorLinhaEIgnoraOResto() {
        ListaNumeros l = lista(numero("2", 1), "", "# comentário", "12345", "Cabeçalho qualquer", numero("7", 1),
                numero("2", 1));
        assertThat(l.tamanho()).isEqualTo(2);
        assertThat(l.invalidas()).isEqualTo(1);
        assertThat(l.repetidos()).isEqualTo(1);
        assertThat(l.contagem()).isEqualTo(Map.of("comum", 1, "oci", 1));
    }

    @Test
    void digitoVerificadorErradoEIgnorado() {
        String certo = numero("7", 3);
        String errado = certo.substring(0, 12) + (char) ('0' + (certo.charAt(12) - '0' + 1) % 10);
        ListaNumeros l = lista(certo, errado);
        assertThat(l.numeros()).containsExactly(certo);
        assertThat(l.dvErrado()).isEqualTo(1);
        assertThat(ListaNumeros.dvConfere(certo)).isTrue();
        assertThatThrownBy(() -> ListaNumeros.dvConfere("3326200000²10")).isInstanceOf(NumberFormatException.class);
    }

    @Test
    void avisaDeAnoEEstadoMisturados() {
        ListaNumeros l = lista(numero("2", 1), numero("2", 2, "27", "35"), numero("2", 3, "26", "31"));
        assertThat(l.avisos()).anyMatch(a -> a.contains("anos diferentes")).anyMatch(a -> a.contains("mais de um estado"));
    }

    @Test
    void tipoPeloQuintoDigito() {
        Map<String, String> casos = Map.of("2", "comum", "6", "cirurgia", "7", "oci", "9", "creditos", "8", "extra",
                "0", "parcela", "1", "aih", "5", "aih_cirurgia", "3", "desconhecido");
        casos.forEach((quinto, tipo) -> assertThat(Tipos.daNumeracao(numero(quinto, 5))).as(quinto).isEqualTo(tipo));
        assertThat(Tipos.daNumeracao("123")).isEqualTo("desconhecido");
    }

    // ------------------------------------------------------------------ formato da Secretaria

    @Test
    void leCabecalhoNumerosComHifenEUltimaLinhaIncompleta() {
        List<String> nums = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            nums.add(numero("7", i));
        }
        ListaNumeros l = ListaNumeros.lerTexto(secretaria("APAC OCI", "02/2026", nums), "oci.txt", false);
        assertThat(l.numeros()).isEqualTo(nums);
        ArquivoNumeros info = l.arquivos().get(0);
        assertThat(info).isEqualTo(new ArquivoNumeros("oci.txt", "APAC OCI", "202602", BigInteger.TEN, 10, false));
        assertThat(l.avisos()).isEmpty();
    }

    @Test
    void quantidadeDiferenteETipoTrocadoAvisam() {
        List<String> nums = List.of(numero("2", 1), numero("2", 2), numero("2", 3), numero("2", 4));
        String texto = secretaria("APAC OCI", "02/2026", nums).replace("Quantidade: 4", "Quantidade: 9");
        String avisos = String.join(" ", ListaNumeros.lerTexto(texto).avisos());
        assertThat(avisos).contains("cabeçalho diz 9", "não são de APAC OCI");
    }

    @Test
    void arquivoJaUtilizadoPeloNomeNaoEDistribuido() throws IOException {
        Path usado = temp.resolve("APAC OCI - 02 - 2026 - JA UTILIZADA.txt");
        Path livre = temp.resolve("APAC Comum - 02 - 2026.txt");
        Files.writeString(usado, secretaria("APAC OCI", "02/2026", List.of(numero("7", 1), numero("7", 2))));
        Files.writeString(livre, secretaria("APAC Comum", "02/2026", List.of(numero("2", 1), numero("2", 2))));
        ListaNumeros l = ListaNumeros.lerArquivo(usado).juntar(ListaNumeros.lerArquivo(livre));
        assertThat(l.tamanho()).isEqualTo(4);
        assertThat(l.jaUtilizados()).containsExactlyInAnyOrder(numero("7", 1), numero("7", 2));
        assertThat(l.contagem()).isEqualTo(Map.of("comum", 2));
        Distribuicao d = Distribuicao.distribuir(planilha(OCI, COMUM), l, controleVazio(), "");
        assertThat(d.faltaram()).isEqualTo(Map.of("oci", List.of(2)));  // os OCI estão todos usados
        assertThat(numeros(d)).containsExactly("", numero("2", 1));
        assertThat(d.sobras()).containsExactly(numero("2", 2));
        assertThat(d.usados()).containsExactlyInAnyOrder(numero("7", 1), numero("7", 2), numero("2", 1));
    }

    @Test
    void arquivoEmCp1252ELatin1() throws IOException {
        Path cp = temp.resolve("lista.txt");
        Files.write(cp, ("Distribuição de APAC Comum (Competência: 02/2026 - Quantidade: 1)\n" + numero("2", 1))
                .getBytes("windows-1252"));
        ListaNumeros l = ListaNumeros.lerArquivo(cp);
        assertThat(l.arquivos().get(0).titulo()).isEqualTo("APAC Comum");
        assertThat(l.numeros()).containsExactly(numero("2", 1));
        Path bom = temp.resolve("bom.txt");
        Files.write(bom, ("﻿" + numero("2", 1)).getBytes(StandardCharsets.UTF_8));
        assertThat(ListaNumeros.lerArquivo(bom).numeros()).containsExactly(numero("2", 1));
    }

    @Test
    void avisaQuandoOsNumerosSaoDeOutroMesQueAPlanilha() {
        ListaNumeros l = ListaNumeros.lerTexto(secretaria("APAC OCI", "02/2026", List.of(numero("7", 1))));
        Distribuicao d = Distribuicao.distribuir(planilha(OCI), l, controleVazio(), "202606");
        assertThat(d.avisos()).anyMatch(a -> a.contains("02/2026") && a.contains("06/2026"));
        assertThat(numeros(d)).containsExactly(numero("7", 1));  // só avisa, continua distribuindo
        assertThat(Distribuicao.distribuir(planilha(OCI), l, controleVazio(), "202602").avisos())
                .noneMatch(a -> a.contains("planilha é de"));
        assertThat(Distribuicao.distribuir(planilha(OCI), l, controleVazio(), "").avisos())
                .noneMatch(a -> a.contains("planilha é de"));
    }

    @Test
    void aihDeOutroMesNaoGeraAviso() {
        ListaNumeros l = ListaNumeros.lerTexto(secretaria("AIH Eletiva", "04/2026", List.of(numero("5", 1))));
        assertThat(Distribuicao.distribuir(planilha(OCI), l, controleVazio(), "202606").avisos())
                .noneMatch(a -> a.contains("planilha é de"));
    }

    @Test
    void variosArquivosSeJuntamSemRepetir() {
        ListaNumeros a = ListaNumeros.lerTexto(secretaria("APAC Comum", "02/2026",
                List.of(numero("2", 1), numero("2", 2))));
        ListaNumeros b = ListaNumeros.lerTexto(secretaria("APAC Comum", "03/2026",
                List.of(numero("2", 2), numero("2", 3))));
        ListaNumeros junta = a.juntar(b);
        assertThat(junta.numeros()).containsExactly(numero("2", 1), numero("2", 2), numero("2", 3));
        assertThat(junta.repetidos()).isEqualTo(1);
        assertThat(junta.avisos()).anyMatch(x -> x.contains("competências diferentes"));
    }

    // ------------------------------------------------------------------ tipo do procedimento

    @Test
    void ociComumEOsQueDependemDoFaturamento() {
        assertThat(Tipos.doProcedimento(OCI)).isEqualTo("oci");
        assertThat(Tipos.doProcedimento(COMUM)).isEqualTo("comum");
        assertThat(Tipos.doProcedimento("03.04.02.003-6")).isEqualTo("comum");
        assertThat(Tipos.doProcedimento(IMAGEM)).isNull();  // 7 ou 9: não escolhe sozinho
        assertThat(Tipos.doProcedimento("")).isNull();
        assertThat(Tipos.doProcedimento("123")).isNull();
        assertThat(Tipos.doProcedimento(null)).isNull();
        assertThat(Tipos.doProcedimento(Double.NaN)).isNull();
    }

    // ------------------------------------------------------------------ distribuição

    @Test
    void primeiroOTipoDepoisAOrdemDasLinhas() {
        ListaNumeros l = lista(numero("7", 1), numero("2", 1), numero("7", 2), numero("2", 2));
        Distribuicao d = Distribuicao.distribuir(planilha(COMUM, OCI, OCI, COMUM), l, controleVazio(), "");
        assertThat(numeros(d)).containsExactly(numero("2", 1), numero("7", 1), numero("7", 2), numero("2", 2));
        assertThat(d.completa()).isTrue();
        assertThat(d.novos().keySet()).containsExactly(2, 3, 4, 5);  // linhas do Excel (cabeçalho é a linha 1)
        assertThat(d.sobras()).isEmpty();
        assertThat(d.frase()).isEqualTo("4 número(s) distribuído(s) (2 APAC comum (2), 2 OCI (7)).");
    }

    @Test
    void oOriginalNaoMuda() {
        List<Map<String, Object>> original = planilha(OCI);
        Distribuicao.distribuir(original, lista(numero("7", 1)), controleVazio(), "");
        assertThat(original.get(0).get("Numero_Apac")).isEqualTo("");
    }

    @Test
    void numeroDigitadoEMantidoENaoEDadoAOutraLinha() {
        String digitado = numero("7", 1);
        Distribuicao d = Distribuicao.distribuir(planilha(List.of(digitado), OCI, OCI), lista(digitado, numero("7", 2)),
                controleVazio(), "");
        assertThat(numeros(d)).containsExactly(digitado, numero("7", 2));
        assertThat(d.digitados()).containsExactly(2);
    }

    @Test
    void numeroDigitadoForaDaListaSoAvisa() {
        Distribuicao d = Distribuicao.distribuir(planilha(List.of(numero("7", 9)), OCI), lista(numero("7", 1)),
                controleVazio(), "");
        assertThat(d.avisos()).anyMatch(a -> a.contains("não estão na lista"));
        assertThat(numeros(d)).containsExactly(numero("7", 9));
    }

    @Test
    void procedimentoSemTipoDefinidoFicaSemNumero() {
        Distribuicao d = Distribuicao.distribuir(planilha(IMAGEM, OCI), lista(numero("7", 1), numero("9", 1)),
                controleVazio(), "");
        assertThat(numeros(d)).containsExactly("", numero("7", 1));
        assertThat(d.semTipo()).containsExactly(2);
        assertThat(d.completa()).isFalse();
        assertThat(d.sobras()).containsExactly(numero("9", 1));  // série 9 nunca é entregue sozinha
    }

    @Test
    void faltouNumeroDoTipo() {
        Distribuicao d = Distribuicao.distribuir(planilha(OCI, OCI, OCI), lista(numero("7", 1)), controleVazio(), "");
        assertThat(d.faltaram()).isEqualTo(Map.of("oci", List.of(3, 4)));
        assertThat(numeros(d)).containsExactly(numero("7", 1), "", "");
        assertThat(d.completa()).isFalse();
    }

    @Test
    void numerosUsadosAntesNaoVoltamEAMesmaLinhaReaproveita() throws IOException {
        Controle controle = controleVazio();
        ListaNumeros l = lista(numero("7", 1), numero("7", 2), numero("7", 3));
        Distribuicao primeira = Distribuicao.distribuir(planilha(OCI, OCI), l, controle, "");
        assertThat(numeros(primeira)).containsExactly(numero("7", 1), numero("7", 2));
        assertThat(controle.usados()).isEmpty();  // conferir não gasta número
        controle.registrar(primeira.chaves(), AGORA);
        Distribuicao deNovo = Distribuicao.distribuir(planilha(OCI, OCI), l, controle, "");
        assertThat(numeros(deNovo)).containsExactly(numero("7", 1), numero("7", 2));
        assertThat(deNovo.reaproveitados()).containsExactly(2, 3);
        Distribuicao outra = Distribuicao.distribuir(planilha(OCI, OCI, OCI), l, controle, "");
        assertThat(numeros(outra)).containsExactly(numero("7", 1), numero("7", 2), numero("7", 3));
    }

    @Test
    void outraApacNaoHerdaNumeroUsado() throws IOException {
        Controle controle = controleVazio();
        ListaNumeros l = lista(numero("7", 1), numero("7", 2));
        controle.registrar(Distribuicao.distribuir(planilha(OCI), l, controle, "").chaves(), AGORA);
        List<Map<String, Object>> diferente = planilha(OCI);
        diferente.get(0).put("Cpf_Paciente", "99999999999");
        assertThat(numeros(Distribuicao.distribuir(diferente, l, controle, ""))).containsExactly(numero("7", 2));
    }

    @Test
    void sobrasEUsados() {
        Distribuicao d = Distribuicao.distribuir(planilha(OCI), lista(numero("7", 1), numero("7", 2), numero("2", 1)),
                controleVazio(), "");
        assertThat(d.usados()).containsExactly(numero("7", 1));
        assertThat(d.sobras()).containsExactly(numero("7", 2), numero("2", 1));
    }

    @Test
    void linhasDoExcelInformadas() {
        Distribuicao d = Distribuicao.distribuir(planilha(OCI, OCI), List.of(7, 3), lista(numero("7", 1)),
                controleVazio(), "");
        assertThat(d.novos()).containsExactly(Map.entry(7, numero("7", 1)));
        assertThat(d.faltaram()).isEqualTo(Map.of("oci", List.of(3)));
    }

    // ------------------------------------------------------------------ controle e arquivos

    @Test
    void controleGravaELeOArquivo() throws IOException {
        Path caminho = temp.resolve("pasta").resolve("c.json");
        Controle.ler(caminho).registrar(Map.of(numero("7", 1), "abc"), AGORA);
        assertThat(Controle.ler(caminho).numeroDaChave("abc")).isEqualTo(numero("7", 1));
        String conteudo = Files.readString(caminho);
        assertThat(conteudo).doesNotContain("Cpf").isEqualTo(String.join(System.lineSeparator(), "{", "\"usados\": {",
                "\"" + numero("7", 1) + "\": {", "\"chave\": \"abc\",", "\"quando\": \"2026-07-01T10:20:30\"", "}", "}",
                "}"));
        try (var arquivos = Files.list(caminho.getParent())) {
            assertThat(arquivos).hasSize(1);  // o temporário foi trocado pelo arquivo
        }
    }

    @Test
    void controleRuimFicaVazioEItemQueNaoEObjetoQuebra() throws IOException {
        Path caminho = temp.resolve("c.json");
        Files.writeString(caminho, "{\"usados\": ");
        assertThat(Controle.ler(caminho).usados()).isEmpty();
        Files.writeString(caminho, "{\"usados\": {\"1\": 5}}");
        assertThatThrownBy(() -> Controle.ler(caminho)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void listaGravadaNoMesmoFormatoQueOProgramaLe() throws IOException {
        Path destino = temp.resolve("sobras.txt");
        assertThat(Arquivos.salvarLista(List.of(numero("7", 1), numero("7", 2)), destino)).isEqualTo(2);
        assertThat(ListaNumeros.lerTexto(Files.readString(destino)).numeros())
                .containsExactly(numero("7", 1), numero("7", 2));
    }

    @Test
    void semAcentoERaiz() {
        assertThat(ListaNumeros.semAcento("Já Utilizádo")).isEqualTo("ja utilizado");
        assertThat(ListaNumeros.raiz("x.utilizada")).isEqualTo("x");
        assertThat(ListaNumeros.raiz("sem_ponto")).isEqualTo("sem_ponto");
    }
}
