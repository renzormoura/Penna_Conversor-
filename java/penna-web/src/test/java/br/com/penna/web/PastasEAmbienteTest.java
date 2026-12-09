package br.com.penna.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.nucleo.fichas.Constantes;
import br.com.penna.nucleo.remessa.Estabelecimento;
import br.com.penna.nucleo.servicos.Ambiente;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * As pastas e o ambiente do servidor: o que {@code paths.py}, {@code settings._config_path},
 * {@code locations.default_remittances_dir} e {@code establishment.dados_estabelecimento} fazem no Docker do Python.
 * Tudo em pastas temporárias, com dados inventados.
 */
class PastasEAmbienteTest {

    private static final LocalDateTime AGORA = LocalDateTime.of(2026, 6, 20, 10, 0, 0);

    @TempDir
    Path temp;

    private static Pastas pastas(Map<String, String> vars, Path trabalho, Path casa) {
        return Pastas.doAmbiente(vars::get, trabalho, casa);
    }

    @Test
    void padroesDoDocker() throws IOException {
        Path app = temp.resolve("app");
        Files.createDirectories(app.resolve("dados").resolve("bases_sia"));
        Path trabalho = temp.resolve("config");
        Files.createDirectories(trabalho);
        Map<String, String> vars = new HashMap<>();
        vars.put("PENNA_APP_DIR", " " + app + " ");
        vars.put("LOCALAPPDATA", temp.resolve("var").toString());
        Pastas p = pastas(vars, trabalho, temp.resolve("casa"));
        assertThat(p.app()).isEqualTo(app);
        assertThat(p.arquivoConfig()).isEqualTo(trabalho.resolve("penna_config.json"));
        assertThat(p.controle()).isEqualTo(temp.resolve("var").resolve("PennaConversor")
                .resolve("numeracao_usada.json"));
        assertThat(p.sigtapCache()).isEqualTo(app.resolve("dados").resolve("sigtap_cache"));
        assertThat(p.basesSia()).isEqualTo(app.resolve("dados").resolve("bases_sia"));
        assertThat(p.modeloProntuario()).isEqualTo(app.resolve("dados").resolve("modelo_prontuario.xlsx"));
        assertThat(p.remessas()).isEqualTo(app.resolve("dados").resolve("remessas")).isDirectory();
        assertThat(p.instalacaoAntiga()).isEqualTo(Path.of("C:/APAC"));
    }

    @Test
    void variaveisExplicitasEVaziasComoAusentes() throws IOException {
        Path raiz = temp.resolve("projeto");
        Path trabalho = raiz.resolve("java").resolve("penna-web");
        Files.createDirectories(raiz.resolve("dados").resolve("bases_sia"));
        Files.createDirectories(trabalho);
        Map<String, String> vars = new HashMap<>();
        vars.put("PENNA_APP_DIR", "  ");
        vars.put("LOCALAPPDATA", "");
        vars.put("PENNA_APAC_DIR", temp.resolve("apac").toString());
        Pastas p = pastas(vars, trabalho, temp.resolve("casa"));
        assertThat(p.app()).as("acha a pasta acima com dados/bases_sia").isEqualTo(raiz);
        assertThat(p.dadosDoUsuario()).isEqualTo(temp.resolve("casa").resolve("PennaConversor"));
        assertThat(p.instalacaoAntiga()).isEqualTo(temp.resolve("apac"));

        vars.put("PENNA_CONFIG_DIR", temp.resolve("cfg").toString());
        vars.put("PENNA_DADOS", temp.resolve("d").toString());
        p = pastas(vars, trabalho, temp.resolve("casa"));
        assertThat(p.arquivoConfig()).isEqualTo(temp.resolve("cfg").resolve("penna_config.json"));
        assertThat(p.controle()).isEqualTo(temp.resolve("d").resolve("numeracao_usada.json"));

        Path solto = temp.resolve("solto");
        Files.createDirectories(solto);
        assertThat(Pastas.procurarApp(solto)).as("sem dados/bases_sia: a pasta de trabalho").isEqualTo(solto);
    }

    @Test
    void modeloDaFichaComoOAcharTemplate() throws IOException {
        Path app = temp.resolve("app");
        Files.createDirectories(app.resolve("dados"));
        Pastas p = pastas(Map.of("PENNA_APP_DIR", app.toString()), app, temp);
        assertThatThrownBy(p::modeloFicha).hasMessageContaining("dados/" + Constantes.NOME_TEMPLATE);
        assertThat(p.modeloFichaOriginal()).isEmpty();
        Files.writeString(app.resolve("MODELO_FATURAMENTO_OCI_teste.xlsx"), "x");
        assertThat(p.modeloFicha()).isEqualTo(app.resolve("MODELO_FATURAMENTO_OCI_teste.xlsx"));
        assertThat(p.modeloFichaOriginal()).contains(app.resolve("MODELO_FATURAMENTO_OCI_teste.xlsx"));
        Files.writeString(app.resolve("dados").resolve(Constantes.NOME_TEMPLATE), "x");
        assertThat(p.modeloFicha()).isEqualTo(app.resolve("dados").resolve(Constantes.NOME_TEMPLATE));
    }

    @Test
    void semConfigESemSsUsaFabricaEOHeader() throws IOException {
        Path app = temp.resolve("app");
        Files.createDirectories(app.resolve("dados").resolve("bases_sia"));
        Map<String, String> vars = Map.of("PENNA_APP_DIR", app.toString(), "PENNA_DADOS",
                temp.resolve("dados").toString(), "PENNA_APAC_DIR", temp.resolve("sem-apac").toString());
        AmbienteDoServidor a = AmbienteDoServidor.ler(pastas(vars, temp.resolve("trabalho"), temp), null,
                () -> AGORA);
        assertThat(a.config().erroLeitura()).contains("não encontrado");
        Estabelecimento e = a.estabelecimento();
        assertThat(e.sigla()).isEmpty();
        assertThat(e.cnes()).isEmpty();
        assertThat(e.indicador()).isEqualTo("M");
        Ambiente amb = a.ambiente();
        assertThat(amb.pastaRemessas()).isEqualTo(app.resolve("dados").resolve("remessas"));
        assertThat(amb.competenciasSigtapEmCache().get()).isEmpty();
        assertThat(a.baixarSigtap("202606")).as("sem quem baixe, só o cache").isEmpty();
        assertThat(amb.relogio().get()).isEqualTo(AGORA);
        assertThat(amb.opcoesDeValidacao().apply("202606").fontes().sigtapCompetencia()).isEqualTo("202606");
        assertThat(amb.opcoesDeValidacao().apply(null).usarRemessa()).isTrue();
    }

    @Test
    void configDaPastaDeTrabalhoEControleRelidoACadaUso() throws IOException {
        Path app = temp.resolve("app");
        Files.createDirectories(app.resolve("dados").resolve("bases_sia"));
        Path trabalho = temp.resolve("trabalho");
        Files.createDirectories(trabalho);
        Files.writeString(trabalho.resolve("penna_config.json"),
                "{\"header\": {\"orgao_responsavel\": \"clinica inventada\", \"destino_indicador\": \"E\"}}",
                StandardCharsets.UTF_8);
        Path dados = temp.resolve("dados");
        AmbienteDoServidor a = AmbienteDoServidor.ler(pastas(Map.of("PENNA_APP_DIR", app.toString(), "PENNA_DADOS",
                dados.toString(), "PENNA_APAC_DIR", temp.resolve("sem-apac").toString()), trabalho, temp), null,
                () -> AGORA);
        assertThat(a.config().erroLeitura()).isEmpty();
        assertThat(a.estabelecimento().nome()).isEqualTo("CLINICA INVENTADA");
        assertThat(a.estabelecimento().indicador()).isEqualTo("E");

        Supplier<br.com.penna.nucleo.numeracao.Controle> controle = a.ambiente().controle();
        assertThat(controle.get().usados()).isEmpty();
        Files.createDirectories(dados);
        Files.writeString(dados.resolve("numeracao_usada.json"),
                "{\"usados\": {\"3326700000013\": {\"chave\": \"x\", \"quando\": \"2026-06-20T10:00:00\"}}}");
        assertThat(controle.get().usados()).containsKey("3326700000013");
    }

    @Test
    void modelosDoRepositorio() {
        Path raiz = PennaWebPontaAPontaTest.raiz();
        AmbienteDoServidor a = AmbienteDoServidor.ler(pastas(Map.of("PENNA_APP_DIR", raiz.toString(),
                "PENNA_CONFIG_DIR", temp.toString(), "PENNA_APAC_DIR", temp.resolve("sem-apac").toString()),
                temp, temp), null, () -> AGORA);
        assertThat(a.modeloProntuario()).isSameAs(a.modeloProntuario());
        assertThat(a.contextoDasFichas().modelo()).isNotNull();
        assertThat(a.ambiente().fichas().get().modelo()).as("memorizado").isSameAs(a.contextoDasFichas().modelo());
    }

    @Test
    void memorizadoNaoGuardaFalha() {
        AtomicInteger vezes = new AtomicInteger();
        Supplier<String> s = AmbienteDoServidor.memorizado(() -> {
            if (vezes.incrementAndGet() == 1) {
                throw new IOException("ainda não");
            }
            return "pronto";
        });
        assertThatThrownBy(s::get).isInstanceOf(UncheckedIOException.class);
        assertThat(s.get()).isEqualTo("pronto");
        assertThat(s.get()).isEqualTo("pronto");
        assertThat(vezes).hasValue(2);
    }

    @Test
    void ftpForaDoArNaoLanca() {
        BaixadorSigtapFtp ftp = new BaixadorSigtapFtp("ftp://127.0.0.1:1/pub/");
        assertThat(ftp.competenciasDisponiveis()).isEmpty();
        assertThat(ftp.nomeArquivo("202606")).isEmpty();
    }
}
