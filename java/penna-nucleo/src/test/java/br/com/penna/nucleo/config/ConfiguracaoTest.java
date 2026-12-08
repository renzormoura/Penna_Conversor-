package br.com.penna.nucleo.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Os testes do Python para o config, portados: {@code tests/test_config_seguro.py} e {@code tests/test_versao_mes.py}
 * (sem a parte que grava a versão, que era da tela Tk). A comparação caso a caso com o Python fica em
 * {@code penna-paridade} ({@code ConfigParidadeTest}).
 */
class ConfiguracaoTest {

    @TempDir
    Path pasta;

    private Configuracao com(String json) throws IOException {
        Path arquivo = pasta.resolve(Configuracao.ARQUIVO);
        Files.writeString(arquivo, json, StandardCharsets.UTF_8);
        return Configuracao.ler(arquivo);
    }

    private static Path exemplo() {
        for (Path p = Path.of("").toAbsolutePath(); p != null; p = p.getParent()) {
            if (Files.isRegularFile(p.resolve("penna_config.example.json"))) {
                return p.resolve("penna_config.example.json");
            }
        }
        throw new IllegalStateException("penna_config.example.json não encontrado");
    }

    // ------------------------------------------------------------------ fábrica sem identidade real

    @Test
    void fabricaUsaValoresQueNaoIdentificamNinguem() {
        Configuracao cfg = Configuracao.deFabrica();
        assertThat(cfg.padrao("Cnes_Executante")).isEqualTo("0000000");
        assertThat(cfg.padrao("Cnes_Solicitante")).isEqualTo("0000000");
        assertThat(cfg.cabecalho()).containsEntry("orgao_responsavel", "NAO CONFIGURADO")
                .containsEntry("destino", "NAO CONFIGURADO").containsEntry("cgc", "00000000000000");
        assertThatThrownBy(cfg::verificar).isInstanceOf(ConfigInvalidaException.class);
    }

    // ------------------------------------------------------------------ portão do TXT

    @Test
    void arquivoAusenteBloqueia() {
        Configuracao cfg = Configuracao.ler(pasta.resolve("nao_existe.json"));
        assertThat(cfg.problemas()).anyMatch(p -> p.contains("não encontrado"));
        assertThatThrownBy(cfg::verificar).isInstanceOf(ConfigInvalidaException.class);
    }

    @Test
    void arquivoCorrompidoBloqueia() throws IOException {
        Configuracao cfg = com("{json quebrado");
        assertThat(cfg.problemas()).anyMatch(p -> p.contains("não pôde ser lido"));
        assertThatThrownBy(cfg::verificar).isInstanceOf(ConfigInvalidaException.class);
    }

    @Test
    void valoresDeFabricaBloqueiam() throws IOException {
        Configuracao cfg = com("{\"header\": {\"orgao_responsavel\": \"OK\"}}");
        assertThatThrownBy(cfg::verificar).isInstanceOfSatisfying(ConfigInvalidaException.class,
                e -> assertThat(e.problemas()).anyMatch(p -> p.contains("Cnes_Executante")));
    }

    @Test
    void exemploVersionadoPassa() {
        assertThat(Configuracao.ler(exemplo()).problemas()).isEmpty();
    }

    // ------------------------------------------------------------------ mescla com a fábrica

    @Test
    void configParcialCompletaChaveAChave() throws IOException {
        Configuracao cfg = com("{\"header\": {\"orgao_responsavel\": \"MEU ORGAO\"},"
                + " \"defaults\": {\"Cnes_Executante\": \"7654321\"}}");
        assertThat(cfg.cabecalho()).containsEntry("orgao_responsavel", "MEU ORGAO").containsEntry("destino_indicador", "M");
        assertThat(cfg.padrao("Cnes_Executante")).isEqualTo("7654321");
        assertThat(cfg.padrao("Tipo_Apac")).isEqualTo("003");
        assertThat(cfg.versao("202606")).isEqualTo("Versao 04.01");
    }

    @Test
    void versaoPorMesDeFabricaContinuaValendo() throws IOException {
        Configuracao cfg = com("{\"header\": {\"versao_por_mes\": {\"202607\": \"Versao 05.00\"}}}");
        assertThat(cfg.versao("202601")).isEqualTo("Versao 03.19");
        assertThat(cfg.versao("202607")).isEqualTo("Versao 05.00");
    }

    @Test
    void secaoComTipoErradoCaiNaFabrica() throws IOException {
        Configuracao cfg = com("{\"header\": \"lixo\", \"defaults\": []}");
        assertThat(cfg.cabecalho()).containsKey("destino_indicador");
        assertThat(cfg.padroes()).containsKey("Cnes_Executante");
    }

    // ------------------------------------------------------------------ versão do cabeçalho

    @Test
    void versaoPadraoQuandoNaoHaEntradas() throws IOException {
        Configuracao cfg = com("{}");
        assertThat(cfg.versao("202606")).isEqualTo("Versao 04.01");
        assertThat(cfg.versao("")).isEqualTo("Versao 04.01");
        assertThat(cfg.versao("000000")).isEqualTo("Versao 04.01");
    }

    @Test
    void escolhaDoUsuarioSobrepoeHistoricoEPadrao() throws IOException {
        Configuracao cfg = com("{\"header\": {\"versao_por_mes\": {\"202603\": \"Versao 03.21\"},"
                + " \"versao_escolhas\": {\"202606\": \"Versao 05.00\"}}}");
        assertThat(cfg.versao("202606")).isEqualTo("Versao 05.00");
        assertThat(cfg.versao("202603")).isEqualTo("Versao 03.21");
        assertThat(cfg.versao("202607")).isEqualTo("Versao 04.01");
        assertThat(cfg.versao("01/06/2026")).isEqualTo("Versao 05.00");
        assertThat(cfg.versao("20260601")).isEqualTo("Versao 05.00");
    }

    @Test
    void normalizarVersao() {
        assertThat(Configuracao.normalizarVersao("04.01")).isEqualTo("Versao 04.01");
        assertThat(Configuracao.normalizarVersao("Versao 03.21")).isEqualTo("Versao 03.21");
        assertThat(Configuracao.normalizarVersao("  versao 03.19 ")).isEqualTo("Versao 03.19");
        assertThat(Configuracao.normalizarVersao("")).isEmpty();
        assertThat(Configuracao.normalizarVersao(null)).isEmpty();
    }

    @Test
    void exemploTrazOHistoricoConferido() {
        Configuracao cfg = Configuracao.ler(exemplo());
        assertThat(cfg.versao("202512")).isEqualTo("Versao 03.18");
        assertThat(cfg.versao("202601")).isEqualTo("Versao 03.19");
        assertThat(cfg.versao("202603")).isEqualTo("Versao 03.21");
        assertThat(cfg.versao("202606")).isEqualTo("Versao 04.01");
        assertThat(cfg.cabecalho()).containsKey("versao_escolhas");
    }
}
