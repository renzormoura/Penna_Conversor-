package br.com.penna.web.servicos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.web.dados.Auditoria;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Os números da tela inicial e o resumo do master ({@code test_painel.py} e {@code test_resumo_master.py}). */
class PainelResumoTest extends BaseFicha {

    Painel painel;
    ResumoMaster resumo;
    Usuario master;

    @BeforeEach
    void montarPainel() {
        painel = new Painel(escrita, estoque, fichas, pacientes, profissionais, usuarios);
        resumo = new ResumoMaster(escrita, () -> AGORA, estoque, painel);
        master = usuarios.criar("mas", "Master", "senha-segura-1", "master", "", "adm");
    }

    private void fichas(int quantidade, Usuario u, String competencia) {
        for (int i = 0; i < quantidade; i++) {
            salvarPronta(u, entrada(paciente("nome", "PESSOA PAINEL " + competencia + " " + i), "competencia",
                    competencia, "segundos", 60 + i));
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T pegar(Map<String, Object> m, String chave) {
        return (T) m.get(chave);
    }

    // ---- painel ----

    @Test
    void mesAnteriorERotulo() {
        assertThat(Painel.mesAnterior("202601", 1)).isEqualTo("202512");
        assertThat(Painel.mesAnterior("202606", 3)).isEqualTo("202603");
        assertThat(Painel.rotuloDoMes("202606")).isEqualTo("jun/26");
    }

    @Test
    void totaisEstadosETempoMedio() {
        fichas(3, ana, COMPETENCIA);
        Map<String, Object> p = painel.montar(ana, COMPETENCIA, null);
        assertThat(p).containsEntry("total", 3L).containsEntry("media_segundos", 61L);
        assertThat(this.<Map<String, Long>>pegar(p, "contagem")).containsEntry("pronta", 3L);
        assertThat(painel.montar(ana, COMPETENCIA, null).get("estados").toString()).contains("estado=pronta, "
                + "rotulo=Prontas, valor=3");
        assertThat(p).containsEntry("numeros_restantes", 97L).containsEntry("numeros_total", 100L);
    }

    @Test
    void comparacaoComOMesAnteriorESerieDeSeisMeses() throws Exception {
        importar("7", 500, 510, "202605");
        fichas(2, ana, "202605");
        fichas(3, ana, COMPETENCIA);
        Map<String, Object> p = painel.montar(ana, COMPETENCIA, null);
        assertThat(p).containsEntry("total", 3L).containsEntry("anterior", 2L);
        List<Map<String, Object>> serie = pegar(p, "serie");
        assertThat(serie.stream().map(s -> s.get("rotulo"))).containsExactly("jan/26", "fev/26", "mar/26", "abr/26",
                "mai/26", "jun/26");
        assertThat(serie.stream().map(s -> s.get("total"))).containsExactly(0L, 0L, 0L, 0L, 2L, 3L);
    }

    @Test
    void procedimentosMaisRealizadosComNome() {
        fichas(2, ana, COMPETENCIA);
        Map<String, Object> p = painel.montar(ana, COMPETENCIA, Map.of("0905010035", "OCI AVALIACAO INICIAL"));
        assertThat(this.<List<Map<String, Object>>>pegar(p, "procedimentos")).containsExactly(
                new LinkedHashMap<>(Map.of("codigo", "0905010035", "nome", "OCI AVALIACAO INICIAL", "total", 2L)));
    }

    @Test
    void digitadorSoContaOProprioSetor() {
        fichas(2, ana, COMPETENCIA);
        fichas(1, bia, COMPETENCIA);
        assertThat(painel.montar(ana, COMPETENCIA, null)).containsEntry("total", 2L);
        assertThat(painel.montar(ceci, COMPETENCIA, null)).containsEntry("total", 3L);
    }

    @Test
    void atividadeRecenteEmLinguagemSimples() {
        fichas(1, ana, COMPETENCIA);
        escrita.rodar(jdbc -> Auditoria.registrar(jdbc, AGORA, "ana", "lote", 1, "gerar", null, null));
        escrita.rodar(jdbc -> Auditoria.registrar(jdbc, AGORA, "ana", "usuario", 1, "entrar", null, null));
        List<Map<String, Object>> atividade = pegar(painel.montar(ceci, COMPETENCIA, null), "atividade");
        List<String> textos = atividade.stream().map(a -> a.get("quem") + ": " + a.get("texto")).toList();
        assertThat(textos).contains("Ana: gerou os arquivos", "Ana: criou uma ficha")
                .noneMatch(t -> t.contains("entrou no sistema"));
        assertThat((String) atividade.get(0).get("quando")).matches("\\d\\d/\\d\\d \\d\\d:\\d\\d");
    }

    @Test
    void digitadorSoVeAPropriaAtividade() {
        fichas(1, ana, COMPETENCIA);
        fichas(1, bia, COMPETENCIA);
        List<Map<String, Object>> atividade = pegar(painel.montar(ana, COMPETENCIA, null), "atividade");
        assertThat(atividade.stream().map(a -> a.get("quem")).collect(Collectors.toSet())).containsExactly("Ana");
    }

    @Test
    void listaParaFazerSoParaOAdministrador() {
        assertThat(this.<List<?>>pegar(painel.montar(ana, COMPETENCIA, null), "para_fazer")).isEmpty();
        List<Map<String, Object>> itens = pegar(painel.montar(adm, COMPETENCIA, null), "para_fazer");
        assertThat(itens.stream().collect(Collectors.toMap(i -> i.get("id"), i -> i.get("feito")))).isEqualTo(
                Map.of("numeros", true, "profissionais", true, "pacientes", false, "usuarios", true));
        paciente();
        List<Map<String, Object>> depois = pegar(painel.montar(adm, COMPETENCIA, null), "para_fazer");
        assertThat(depois.stream().filter(i -> i.get("id").equals("pacientes")).findFirst().orElseThrow())
                .containsEntry("feito", true);
    }

    @Test
    void semNadaNaoQuebra() {
        Map<String, Object> p = painel.montar(ceci, "202701", null);
        assertThat(p).containsEntry("total", 0L).containsEntry("anterior", 0L).containsEntry("media_segundos", 0L);
        assertThat(this.<List<?>>pegar(p, "procedimentos")).isEmpty();
        assertThat(this.<List<?>>pegar(p, "avisos_numeracao")).hasSize(1);
    }

    // ---- resumo do master ----

    private void quatroFichas() {
        for (int i = 0; i < 3; i++) {
            salvarPronta(ana, entrada(paciente("nome", "PESSOA RESUMO " + i)));
        }
        salvarPronta(bia, entrada(paciente("nome", "PESSOA RESUMO SAMU")));
    }

    @Test
    void totaisPorSetorEProcedimentos() {
        quatroFichas();
        Map<String, Object> r = resumo.montar(COMPETENCIA, Map.of("0905010035", "OCI AVALIACAO INICIAL"));
        assertThat(r).containsEntry("total_fichas", 4L).containsEntry("total_procedimentos", 16L);
        List<Map<String, Object>> setores = pegar(r, "setores");
        assertThat(setores.stream().collect(Collectors.toMap(s -> s.get("setor"), s -> s.get("total"))))
                .isEqualTo(Map.of("FATURAMENTO", 3L, "SAMU", 1L));
        List<Map<String, Object>> procedimentos = pegar(r, "procedimentos");
        assertThat(procedimentos.stream().filter(p -> p.get("codigo").equals("0905010035")).findFirst().orElseThrow())
                .containsEntry("total", 4L).containsEntry("nome", "OCI AVALIACAO INICIAL");
        List<Map<String, Object>> serie = pegar(r, "serie");
        assertThat(serie.get(serie.size() - 1)).containsEntry("total", 4L);
    }

    @Test
    void nadaDePacienteNoResumo() {
        quatroFichas();
        String texto = resumo.montar(COMPETENCIA, null).toString();
        assertThat(texto).doesNotContain("PESSOA RESUMO");
        for (String chave : List.of("cpf=", "cns=", "mae=", "nascimento=", "numero_apac=")) {
            assertThat(texto).doesNotContain(chave);
        }
    }

    @Test
    void descartadaNaoConta() {
        quatroFichas();
        Map<String, Object> outra = salvarPronta(ana, entrada(paciente("nome", "PESSOA DESCARTADA")));
        fichas.descartar(ana, (Integer) outra.get("id"));
        assertThat(resumo.montar(COMPETENCIA, null)).containsEntry("total_fichas", 4L);
    }

    @Test
    void soAnalistaOuAdministradorEnvia() {
        quatroFichas();
        for (Usuario quem : List.of(ana, master)) {
            assertThatThrownBy(() -> resumo.enviar(quem, COMPETENCIA, null)).isInstanceOf(AcessoRecusado.class);
        }
        resumo.enviar(ceci, COMPETENCIA, null);
        resumo.enviar(adm, COMPETENCIA, null);
    }

    @Test
    void masterVeAFotoDoEnvioENaoOQueMudouDepois() {
        quatroFichas();
        assertThat(resumo.ultimo(COMPETENCIA)).isEmpty();
        resumo.enviar(ceci, COMPETENCIA, null);
        salvarPronta(ana, entrada(paciente("nome", "PESSOA DEPOIS DO ENVIO")));
        Map<String, Object> visto = resumo.ultimo(COMPETENCIA).orElseThrow();
        assertThat(visto).containsEntry("enviado_por", "ceci");
        assertThat(((Number) visto.get("total_fichas")).longValue()).isEqualTo(4L);
        assertThat(resumo.montar(COMPETENCIA, null)).containsEntry("total_fichas", 5L);
        resumo.enviar(ceci, COMPETENCIA, null);
        assertThat(((Number) resumo.ultimo(COMPETENCIA).orElseThrow().get("total_fichas")).longValue()).isEqualTo(5L);
        assertThat(resumo.competenciasEnviadas()).containsExactly(COMPETENCIA);
        assertThat(resumo.envios(20)).hasSize(2);
    }

    @Test
    void envioFicaNaAuditoriaSoComTotais() {
        quatroFichas();
        resumo.enviar(ceci, COMPETENCIA, null);
        var linhas = escrita.jdbc().sql("SELECT * FROM auditoria WHERE entidade = 'resumo'").query().listOfRows();
        assertThat(linhas).hasSize(1);
        assertThat(linhas.get(0)).containsEntry("usuario", "ceci").containsEntry("acao", "enviar");
        assertThat(linhas.get(0).toString()).doesNotContain("PESSOA");
    }
}
