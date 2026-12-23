package br.com.penna.web.ponte;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * As regras de perfil que a ponte aplica ({@code test_digitador_nao_faz_o_que_e_do_administrador},
 * {@code test_master_nao_envia_e_nao_chama_mais_nada}, {@code test_setores_do_digitador_e_do_analista} e a
 * administração pela ponte). Dados inventados.
 */
class PontePerfisTest extends BasePonte {

    private static List<Object> nulos(int n) {
        List<Object> r = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            r.add(null);
        }
        return r;
    }

    @Test
    void masterNaoEnviaENaoChamaMaisNada() {
        PonteWeb master = entrar("mas");
        assertThat(chamar(master, "enviar_resumo_master", COMPETENCIA)).containsEntry("ok", false);
        List<String> fora = PonteSessaoTest.ARIDADE.keySet().stream().filter(n -> !Ponte.MASTER_PODE.contains(n))
                .toList();
        assertThat(fora).hasSize(53);
        for (String nome : fora) {
            int[] a = PonteSessaoTest.ARIDADE.get(nome);
            for (int n = a[0]; n <= a[1]; n++) {
                Map<String, Object> r = master.chamar(nome, nulos(n));
                assertThat(r).as(nome).containsEntry("ok", false);
                assertThat((String) r.get("erro")).as(nome).contains("Master");
            }
        }
        assertThat(master.entrou()).isTrue();
    }

    @Test
    void masterVeSoOResumoEnviado() {
        PonteWeb master = entrar("mas");
        Map<String, Object> r = chamar(master, "resumo_master");
        assertThat(r).containsEntry("ok", true).containsEntry("enviado", null).containsEntry("competencia",
                COMPETENCIA).doesNotContainKeys("previa", "envios");
        PonteWeb analista = entrar("ceci");
        Map<String, Object> previa = chamar(analista, "resumo_master", "");
        assertThat(previa).containsEntry("ok", true).containsKeys("previa", "envios");
        assertThat(chamar(analista, "enviar_resumo_master", "2026-06")).containsEntry("ok", true);
        Map<String, Object> visto = chamar(master, "resumo_master");
        assertThat(this.<Map<String, Object>>pegar(visto, "enviado")).containsEntry("enviado_por", "ceci");
        assertThat(this.<List<Map<String, Object>>>pegar(visto, "competencias")).singleElement()
                .isEqualTo(Map.of("competencia", COMPETENCIA, "rotulo", "jun/26"));
        // o digitador não vê os totais de outros setores: sem prévia, sem envios e sem o resumo enviado
        Map<String, Object> doDigitador = chamar(entrar("ana"), "resumo_master");
        assertThat(doDigitador).containsEntry("ok", true).containsEntry("enviado", null)
                .doesNotContainKeys("previa", "envios");
        assertThat(chamar(master, "trocar_minha_senha", SENHA, "senha-nova-22", "senha-nova-22"))
                .containsEntry("ok", true);
        assertThat(chamar(master, "sair")).containsEntry("ok", true);
    }

    @Test
    void digitadorNaoFazOQueEDoAdministrador() {
        PonteWeb ana = entrar("ana");
        for (Object[] c : List.<Object[]>of(
                new Object[] {"criar_usuario", "x", "X", SENHA, "analista", ""},
                new Object[] {"numeros_importar", List.of()},
                new Object[] {"numeros_previa", List.of()},
                new Object[] {"salvar_profissional", Map.of("nome", "A", "cbo", "225265")},
                new Object[] {"ativar_profissional", profissionalId, false},
                new Object[] {"importar_excel"},
                new Object[] {"importar_profissionais"},
                new Object[] {"exportar_pacientes_excel"},
                new Object[] {"backup"},
                new Object[] {"usuarios"},
                new Object[] {"ativar_usuario", "bia", false},
                new Object[] {"redefinir_senha", "bia", "senha-nova-22"},
                new Object[] {"configuracao"},
                new Object[] {"salvar_configuracao", Map.of()},
                new Object[] {"numeros_baixar", COMPETENCIA, "sobras"},
                new Object[] {"auditoria"},
                new Object[] {"enviar_resumo_master"},
                new Object[] {"conversor_estado"})) {
            Object[] args = new Object[c.length - 1];
            System.arraycopy(c, 1, args, 0, args.length);
            assertThat(chamar(ana, (String) c[0], args)).as((String) c[0]).containsEntry("ok", false);
        }
        assertThat(chamar(ana, "auditoria")).containsEntry("erro", "Esta ação é só do analista ou do administrador.");
        assertThat(chamar(ana, "usuarios")).containsEntry("erro", "Esta ação é só do administrador.");
    }

    @Test
    void soOAdministradorAdministraUsuarios() {
        PonteWeb analista = entrar("ceci");
        assertThat(chamar(analista, "criar_usuario", "dani", "Dani", SENHA, "digitador", "HOSPITAL"))
                .containsEntry("erro", "Esta ação é só do administrador.");
        assertThat(chamar(analista, "auditoria", 10)).containsEntry("ok", true);
        PonteWeb adm = entrar("adm");
        assertThat(chamar(adm, "criar_usuario", "dani", "Dani", SENHA, "digitador", "HOSPITAL"))
                .containsEntry("ok", true);
        assertThat(chamar(adm, "criar_usuario", "dani", "Dani", SENHA, "digitador", "HOSPITAL"))
                .containsEntry("erro", "Já existe um usuário com esse login.");
        assertThat(chamar(adm, "ativar_usuario", "dani", false)).containsEntry("ok", true);
        assertThat(chamar(adm, "ativar_usuario", "adm", false)).containsEntry("ok", false)
                .containsEntry("erro", "Precisa existir pelo menos um administrador ativo.");
        assertThat(chamar(adm, "redefinir_senha", "dani", "senha-nova-22")).containsEntry("ok", true);
        List<Map<String, Object>> lista = pegar(chamar(adm, "usuarios"), "usuarios");
        assertThat(lista).extracting(u -> u.get("login")).contains("adm", "ana", "dani");
        List<Map<String, Object>> eventos = pegar(chamar(adm, "auditoria", 1000000), "eventos");
        assertThat(eventos).isNotEmpty();
    }

    @Test
    void administradorCuidaDosProfissionaisEDaConfiguracao() {
        PonteWeb adm = entrar("adm");
        assertThat(chamar(adm, "salvar_profissional", Map.of("nome", "Dra Nova", "cbo", "225250")))
                .containsEntry("ok", true);
        assertThat(chamar(adm, "salvar_profissional", Map.of("nome", "Sem CBO", "cbo", "12"))).containsEntry("erro",
                "O CBO tem 6 dígitos.");
        assertThat(chamar(adm, "ativar_profissional", profissionalId, false)).containsEntry("ok", true);
        assertThat(this.<List<?>>pegar(chamar(adm, "profissionais"), "profissionais")).hasSize(1);
        assertThat(this.<List<?>>pegar(chamar(adm, "profissionais", true), "profissionais")).hasSize(2);
        assertThat(chamar(adm, "salvar_configuracao", Map.of("validade_meses", "20"))).containsEntry("erro",
                "A validade deve ser de 1 a 12 competências.");
        assertThat(chamar(adm, "salvar_configuracao", Map.of("validade_meses", "abc"))).containsEntry("ok", false);
        Map<String, Object> r = chamar(adm, "salvar_configuracao", Map.of("validade_meses", " 02 ",
                "autorizador_nome", "FULANO DE TESTE", "chave_estranha", "x"));
        assertThat(this.<Map<String, Object>>pegar(r, "valores")).containsEntry("validade_meses", "02")
                .containsEntry("autorizador_nome", "FULANO DE TESTE").doesNotContainKey("chave_estranha");
    }

    @Test
    void setoresDoDigitadorEDoAnalista() {
        assertThat(chamar(entrar("ana"), "setores")).containsEntry("setores", List.of("FATURAMENTO"));
        assertThat(this.<List<String>>pegar(chamar(entrar("ceci"), "setores"), "setores"))
                .containsExactly("FATURAMENTO", "SAMU");
    }

    @Test
    void digitadorSoGeraEConfereOProprioSetor() {
        PonteWeb ana = entrar("ana");
        Map<String, Object> r = chamar(ana, "conferir_lote", "SAMU", COMPETENCIA);
        assertThat(r).containsEntry("ok", true).containsEntry("fichas", 0);
        PonteWeb bia = entrar("bia");
        int pid = (Integer) chamar(bia, "salvar_paciente", paciente("PESSOA DO SAMU")).get("id");
        Map<String, Object> salva = chamar(bia, "salvar_ficha", entrada(pid));
        assertThat(salva).containsEntry("ok", true);
        Object fichaId = this.<Map<String, Object>>pegar(salva, "ficha").get("id");
        assertThat(chamar(ana, "conferir_lote", "SAMU", COMPETENCIA)).containsEntry("fichas", 0);
        assertThat(chamar(ana, "obter_ficha", fichaId)).containsEntry("ok", false);
        assertThat(chamar(ana, "historico_ficha", fichaId)).containsEntry("ok", false);
        assertThat(this.<List<?>>pegar(chamar(ana, "listar_fichas", "", "", "SAMU", ""), "fichas")).isEmpty();
        assertThat(chamar(entrar("ceci"), "conferir_lote", "samu", COMPETENCIA)).containsEntry("fichas", 1);
    }

    @Test
    void analistaEAdministradorReabremODigitadorNao() {
        PonteWeb ana = entrar("ana");
        int pid = (Integer) chamar(ana, "salvar_paciente", paciente("PESSOA REABRIR")).get("id");
        Object fichaId = this.<Map<String, Object>>pegar(chamar(ana, "salvar_ficha", entrada(pid)), "ficha")
                .get("id");
        PonteWeb ceci = entrar("ceci");
        assertThat(chamar(ceci, "gerar_arquivos", "FATURAMENTO", COMPETENCIA, true, false)).containsEntry("ok", true);
        Map<String, Object> recusada = chamar(ana, "reabrir_ficha", fichaId);
        assertThat(recusada).containsEntry("ok", false).containsEntry("erro",
                "Só o analista pode reabrir uma ficha enviada.");
        assertThat(this.<List<String>>pegar(recusada, "problemas")).containsExactly(
                "Só o analista pode reabrir uma ficha enviada.");
        assertThat(chamar(ceci, "reabrir_ficha", fichaId)).containsEntry("ok", true);
        assertThat(this.<Map<String, Object>>pegar(chamar(ana, "obter_ficha", fichaId), "ficha"))
                .containsEntry("estado", "pronta");
        Map<String, Object> resumo = chamar(ana, "numeros_resumo");
        assertThat(resumo).containsEntry("pode_importar", false).containsEntry("competencia", COMPETENCIA);
        assertThat(chamar(ceci, "numeros_resumo", COMPETENCIA)).containsEntry("pode_importar", true);
    }

    @Test
    void aContaEscondidaNaoSaiPelaTelaDoPenna() {
        servicos.usuarios().criarOculto("sombra", "Pessoa Sombra", SENHA);
        PonteWeb sombra = entrar("sombra");
        assertThat(chamar(sombra, "usuarios").toString()).contains("sombra");
        PonteWeb adm = entrar("adm");
        assertThat(chamar(adm, "usuarios").toString()).contains("ceci").doesNotContain("sombra");
        assertThat(chamar(adm, "auditoria", 1000).toString()).contains("ceci").doesNotContain("sombra");
        assertThat(chamar(adm, "painel").toString()).doesNotContain("sombra").doesNotContain("Sombra");
        assertThat(chamar(adm, "ativar_usuario", "sombra", false)).containsEntry("ok", false)
                .containsEntry("erro", "Usuário não encontrado.");
        assertThat(chamar(adm, "redefinir_senha", "sombra", "senha-nova-22")).containsEntry("ok", false);
        // sobra um administrador visível: o escondido não conta
        assertThat(chamar(sombra, "ativar_usuario", "adm", false)).containsEntry("ok", false);
    }

    @Test
    void quemESoDoAtendimentoNaoMexeNoPenna() {
        servicos.usuarios().criar("fisio1", "Fisio Um", SENHA, "digitador", "ATENDIMENTO", "adm");
        PonteWeb fisio = entrar("fisio1");
        assertThat(chamar(fisio, "painel")).containsEntry("ok", false);
        assertThat(chamar(fisio, "numeros_resumo")).containsEntry("ok", false);
        assertThat(chamar(fisio, "estado")).containsEntry("ok", true);
    }
}
