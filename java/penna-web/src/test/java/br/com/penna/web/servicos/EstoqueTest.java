package br.com.penna.web.servicos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.web.dados.Escrita;
import br.com.penna.web.dados.PostgresDeTeste;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Estoque de números: importar por mês, entregar por tipo e mês, devolver, travar e avisar (números inventados). */
class EstoqueTest {

    private static final LocalDateTime AGORA = LocalDateTime.of(2026, 12, 9, 10, 0, 0);

    @TempDir
    Path pasta;

    Escrita escrita;
    Estoque estoque;

    @BeforeEach
    void abrir() {
        escrita = new Escrita(PostgresDeTeste.novoBanco());
        estoque = new Estoque(escrita, () -> AGORA);
    }

    static String numero(String quinto, int sequencia, String mes) {
        String base = "33" + mes.substring(2, 4) + quinto + String.format("%07d", sequencia);
        return base + (Long.parseLong(base) % 11) % 10;
    }

    static String textoDaSecretaria(String titulo, String mes, List<String> numeros) {
        StringBuilder sb = new StringBuilder("\"Distribuição de " + titulo + " (Competência: " + mes.substring(4) + "/"
                + mes.substring(0, 4) + " - Quantidade: " + numeros.size() + ")\"\n");
        sb.append("Município: Cidade Inventada(0000000)\"\n\n");
        for (int i = 0; i < numeros.size(); i += 4) {
            List<String> parte = numeros.subList(i, Math.min(i + 4, numeros.size()));
            sb.append('"').append(String.join(" | ", parte.stream().map(n -> n.substring(0, 12) + "-" + n.charAt(12))
                    .toList())).append("\"\n");
        }
        return sb.toString();
    }

    Map<String, Object> arquivo(String nome, String titulo, String mes, String quinto, int de, int ate,
            boolean cabecalho) throws IOException {
        List<String> numeros = new ArrayList<>();
        for (int s = de; s <= ate; s++) {
            numeros.add(numero(quinto, s, mes));
        }
        String texto = cabecalho ? textoDaSecretaria(titulo, mes, numeros) : String.join("\n", numeros) + "\n";
        Path caminho = pasta.resolve(nome);
        Files.writeString(caminho, texto, StandardCharsets.UTF_8);
        return Map.of("caminho", caminho.toString());
    }

    Map<String, Object> arquivo(String nome, String titulo, String mes, String quinto, int de, int ate)
            throws IOException {
        return arquivo(nome, titulo, mes, quinto, de, ate, true);
    }

    Map<String, Object> comMes(Map<String, Object> item, String mes) {
        return Map.of("caminho", item.get("caminho"), "mes", mes);
    }

    long contar() {
        return escrita.jdbc().sql("SELECT COUNT(*) FROM numero").query(Long.class).single();
    }

    @Test
    void previaNaoGravaEImportarGravaNoMesDoCabecalho() throws IOException {
        Map<String, Object> item = arquivo("oci.txt", "APAC OCI", "202606", "7", 1, 10);
        Map<String, Object> p = estoque.previa(List.of(item)).get(0);
        assertThat(p).containsEntry("mes", "202606").containsEntry("lidos", 10).containsEntry("novos", 10)
                .containsEntry("importavel", true).containsEntry("mes_origem", "cabecalho");
        assertThat(contar()).isZero();
        assertThat(estoque.importar("ceci", List.of(item))).containsEntry("total", 10);
        assertThat(estoque.meses()).extracting(m -> m.get("competencia")).containsExactly("202606");
        assertThat(estoque.livres("202606", "oci")).isEqualTo(10);
    }

    @Test
    void numeroQueJaExisteNaoEntraDeNovo() throws IOException {
        estoque.importar("ceci", List.of(arquivo("a.txt", "APAC OCI", "202606", "7", 1, 10)));
        Map<String, Object> b = arquivo("b.txt", "APAC OCI", "202606", "7", 6, 15);
        Map<String, Object> p = estoque.previa(List.of(b)).get(0);
        assertThat(p).containsEntry("novos", 5).containsEntry("existentes", 5);
        estoque.importar("ceci", List.of(b));
        assertThat(estoque.livres("202606", "oci")).isEqualTo(15);
    }

    @Test
    void arquivoJaUtilizadaEntraComoUsado() throws IOException {
        estoque.importar("ceci", List.of(arquivo("APAC OCI - JA UTILIZADA.txt", "APAC OCI", "202602", "7", 1, 5)));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> tipos = (List<Map<String, Object>>) estoque.situacao("202602").get("tipos");
        assertThat(tipos).hasSize(1);
        assertThat(tipos.get(0)).containsEntry("livres", 0L).containsEntry("usados_fora", 5L);
        assertThatThrownBy(() -> estoque.reservar(null, "SAMU", "202602", "oci", "bia")).isInstanceOf(SemNumero.class);
    }

    @Test
    void arquivoSemMesExigeQueOMesSejaEscolhido() throws IOException {
        Map<String, Object> item = arquivo("solto.txt", "", "202606", "7", 1, 3, false);
        Map<String, Object> p = estoque.previa(List.of(item)).get(0);
        assertThat(p).containsEntry("importavel", false);
        assertThat((String) p.get("motivo")).contains("não diz o mês");
        assertThatThrownBy(() -> estoque.importar("ceci", List.of(item))).isInstanceOf(ErroEstoque.class);
        estoque.importar("ceci", List.of(comMes(item, "202606")));
        assertThat(estoque.livres("202606", "oci")).isEqualTo(3);
        Map<String, Object> ruim = estoque.previa(List.of(comMes(item, "202613"))).get(0);
        assertThat(ruim).containsEntry("motivo", "Mês inválido: 202613.");
    }

    @Test
    void mesEscolhidoDiferenteDoCabecalhoERecusado() throws IOException {
        Map<String, Object> item = comMes(arquivo("x.txt", "APAC OCI", "202606", "7", 1, 3), "202607");
        assertThat((String) estoque.previa(List.of(item)).get(0).get("motivo")).contains("06/2026");
        assertThatThrownBy(() -> estoque.importar("ceci", List.of(item))).isInstanceOf(ErroEstoque.class);
        assertThat(contar()).isZero();
        assertThatThrownBy(() -> estoque.importar("ceci", List.of())).hasMessage("Nenhum arquivo para importar.");
        assertThatThrownBy(() -> estoque.previa(List.of(Map.of("caminho", pasta.resolve("nada.txt").toString()))))
                .hasMessage("Arquivo não encontrado: nada.txt");
    }

    @Test
    @SuppressWarnings("unchecked")
    void numerosDeVariosTiposFicamCadaUmNoSeu() throws IOException {
        estoque.importar("ceci", List.of(arquivo("oci.txt", "APAC OCI", "202606", "7", 1, 3),
                arquivo("comum.txt", "APAC Comum", "202606", "2", 1, 4),
                arquivo("aih.txt", "AIH Eletiva", "202606", "5", 1, 1)));
        List<Map<String, Object>> tipos = (List<Map<String, Object>>) estoque.situacao("202606").get("tipos");
        assertThat(tipos).extracting(t -> t.get("tipo")).containsExactly("comum", "oci", "aih_cirurgia");
        assertThat(tipos.get(0)).containsEntry("livres", 4L);
        assertThat(tipos.get(2)).containsEntry("entregue", false);
        assertThatThrownBy(() -> estoque.reservar(null, "SAMU", "202606", "aih_cirurgia", "bia"))
                .isInstanceOf(ErroEstoque.class).hasMessage("Este tipo de número não é entregue a uma ficha.");
    }

    @Test
    void aImportacaoFicaNaAuditoria() throws IOException {
        estoque.importar("ceci", List.of(arquivo("oci.txt", "APAC OCI", "202606", "7", 1, 3)));
        Map<String, Object> l = escrita.jdbc().sql("SELECT usuario, acao, depois FROM auditoria "
                + "WHERE entidade = 'numeros'").query().singleRow();
        assertThat(l).containsEntry("usuario", "ceci").containsEntry("acao", "importar");
        assertThat((String) l.get("depois")).isEqualTo(
                "{\"arquivo\": \"oci.txt\", \"estado\": \"livre\", \"mes\": \"202606\", \"total\": 3}");
    }

    private void doisMeses() throws IOException {
        estoque.importar("ceci", List.of(arquivo("jun.txt", "APAC OCI", "202606", "7", 1, 5),
                arquivo("jul.txt", "APAC OCI", "202607", "7", 100, 102)));
    }

    @Test
    void entregaNaOrdemESoDoMesPedido() throws IOException {
        doisMeses();
        assertThat(estoque.reservar(null, "faturamento", "202606", "oci", "ana")).isEqualTo(numero("7", 1, "202606"));
        assertThat(estoque.reservar(null, "SAMU", "202606", "oci", "bia")).isEqualTo(numero("7", 2, "202606"));
        assertThat(estoque.reservar(null, "SAMU", "202607", "oci", "bia")).isEqualTo(numero("7", 100, "202607"));
        assertThat(escrita.jdbc().sql("SELECT setor FROM numero WHERE numero = ?").param(numero("7", 1, "202606"))
                .query(String.class).single()).isEqualTo("FATURAMENTO");
    }

    @Test
    void mesSemNumeroNaoPegaDeOutroMes() throws IOException {
        doisMeses();
        assertThatThrownBy(() -> estoque.reservar(null, "SAMU", "202608", "oci", "bia"))
                .isInstanceOf(SemNumero.class).hasMessageContaining("08/2026");
    }

    @Test
    void devolverAntesDeEnviarETravarDepois() throws IOException {
        doisMeses();
        String a = estoque.reservar(null, "ANA", "202606", "oci", "ana");
        estoque.liberar(a, "ana");
        assertThat(estoque.estadoDoNumero(a)).hasValue("livre");
        assertThat(estoque.reservar(null, "ANA", "202606", "oci", "ana")).isEqualTo(a);
        estoque.marcarEnviado(a, "ana");
        assertThatThrownBy(() -> estoque.liberar(a, "ana")).isInstanceOf(ErroEstoque.class);
        assertThat(estoque.estadoDoNumero(a)).hasValue("enviado");
        estoque.liberar("0000000000000", "ana");
        estoque.marcarEnviado("0000000000000", "ana");
        assertThat(estoque.confere(a, "202606", "oci")).isTrue();
        assertThat(estoque.confere(a, "202607", "oci")).isFalse();
        assertThat(estoque.confere(a, "202606", "comum")).isFalse();
        assertThat(estoque.confere("0000000000000", "202607", "x")).isTrue();
    }

    @Test
    void baixarSobrasEUsados() throws IOException {
        doisMeses();
        String a = estoque.reservar(null, "ANA", "202606", "oci", "ana");
        assertThat(estoque.numerosParaBaixar("202606", "usados")).containsExactly(a);
        assertThat(estoque.numerosParaBaixar("202606", "sobras")).containsExactly(numero("7", 2, "202606"),
                numero("7", 3, "202606"), numero("7", 4, "202606"), numero("7", 5, "202606"));
        assertThatThrownBy(() -> estoque.numerosParaBaixar("202606", "outra")).isInstanceOf(ErroEstoque.class);
        assertThat(estoque.resumoDoMes("202606")).containsEntry("livres", 4L).containsEntry("total", 5L);
        assertThat(estoque.resumoDoMes("209901")).containsEntry("livres", 0L).containsEntry("total", 0L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void avisoDeEstoqueBaixoPeloMaiorEntre20E15PorCento() throws IOException {
        estoque.importar("ceci", List.of(arquivo("oci.txt", "APAC OCI", "202606", "7", 1, 420)));
        Map<String, Object> oci = ((List<Map<String, Object>>) estoque.situacao("202606").get("tipos")).get(0);
        assertThat(oci).containsEntry("limite", 63L);
        escrita.jdbc().sql("UPDATE numero SET estado = 'enviado' WHERE ordem <= (SELECT MIN(ordem) + 356 FROM numero)")
                .update();
        assertThat(((List<Map<String, Object>>) estoque.situacao("202606").get("tipos")).get(0))
                .containsEntry("alerta", false);
        escrita.jdbc().sql("UPDATE numero SET estado = 'enviado' WHERE ordem = (SELECT MIN(ordem) + 357 FROM numero)")
                .update();
        Map<String, Object> sit = estoque.situacao("202606");
        assertThat(((List<Map<String, Object>>) sit.get("tipos")).get(0)).containsEntry("alerta", true);
        assertThat(((List<String>) sit.get("mensagens")).get(0)).contains("Estoque baixo de OCI (7) em 06/2026");
    }

    @Test
    @SuppressWarnings("unchecked")
    void poucosImportadosUsamOMinimoDe20() throws IOException {
        estoque.importar("ceci", List.of(arquivo("c.txt", "APAC Comum", "202606", "2", 1, 150)));
        assertThat(((List<Map<String, Object>>) estoque.situacao("202606").get("tipos")).get(0))
                .containsEntry("limite", 23L);
        estoque.importar("ceci", List.of(arquivo("d.txt", "APAC OCI", "202606", "7", 1, 40)));
        List<Map<String, Object>> tipos = (List<Map<String, Object>>) estoque.situacao("202606").get("tipos");
        assertThat(tipos.get(1)).containsEntry("tipo", "oci").containsEntry("limite", 20L);
    }

    @Test
    void mesSemNenhumNumeroAvisa() {
        assertThat(estoque.mensagens("202606", null).get(0)).contains("Nenhum número de APAC de 06/2026");
    }

    @Test
    void variasConexoesAoMesmoTempoNuncaRepetemNumero() throws Exception {
        estoque.importar("adm", List.of(arquivo("oci.txt", "APAC OCI", "202606", "7", 1, 200)));
        ConcurrentLinkedQueue<String> recebidos = new ConcurrentLinkedQueue<>();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch largada = new CountDownLatch(1);
        List<Future<?>> tarefas = new ArrayList<>();
        for (int t = 0; t < 8; t++) {
            tarefas.add(pool.submit(() -> {
                largada.await();
                for (int i = 0; i < 20; i++) {
                    recebidos.add(estoque.reservar(null, "FATURAMENTO", "202606", "oci", "ana"));
                }
                return null;
            }));
        }
        largada.countDown();
        for (Future<?> f : tarefas) {
            f.get();
        }
        pool.shutdown();
        assertThat(recebidos).hasSize(160).doesNotHaveDuplicates();
    }
}
