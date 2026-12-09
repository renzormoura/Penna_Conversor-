package br.com.penna.web.servicos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.dados.PostgresDeTeste;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Profissionais (validação, auditoria, ativar) e programas de pagamento. Dados inventados. */
class ProfissionaisProgramasTest {

    private static final LocalDateTime AGORA = LocalDateTime.of(2026, 12, 9, 10, 0, 0);
    private static final String CPF_OK = "52998224725";

    Escrita escrita;
    Profissionais profissionais;

    @BeforeEach
    void abrir() {
        escrita = new Escrita(PostgresDeTeste.novoBanco());
        profissionais = new Profissionais(escrita, () -> AGORA);
    }

    private static Map<String, Object> dados(String nome, String cbo) {
        Map<String, Object> d = new HashMap<>();
        d.put("nome", nome);
        d.put("cbo", cbo);
        d.put("cnes", "1234567");
        return d;
    }

    @Test
    void salvaNormalizaEAudita() {
        Map<String, Object> d = dados("  maria   de ávila ", "225-124");
        d.put("cpf", "529.982.247-25");
        int id = profissionais.salvar(d, "adm", null);
        Map<String, Object> p = profissionais.obter(id).orElseThrow();
        assertThat(p).containsEntry("nome", "MARIA DE ÁVILA").containsEntry("cbo", "225124")
                .containsEntry("cpf", CPF_OK).containsEntry("cns", "").containsEntry("ativo", 1);
        assertThat(Auditoria.historico(escrita.jdbc(), "profissional", id, 5)).hasSize(1);
        assertThat(Auditoria.historico(escrita.jdbc(), "profissional", id, 5).get(0))
                .containsEntry("acao", "criar").containsEntry("depois", "{\"cbo\": \"225124\", \"nome\": \"MARIA DE ÁVILA\"}");
    }

    @Test
    void alteraOMesmoRegistro() {
        int id = profissionais.salvar(dados("Ana", "225124"), "adm", null);
        assertThat(profissionais.salvar(dados("Ana Maria", "225125"), "adm", id)).isEqualTo(id);
        assertThat(profissionais.listar(false)).hasSize(1);
        assertThat(profissionais.obter(id).orElseThrow()).containsEntry("nome", "ANA MARIA");
        assertThat(Auditoria.historico(escrita.jdbc(), "profissional", id, 5)).extracting(h -> h.get("acao"))
                .containsExactly("alterar", "criar");
    }

    @Test
    void recusaDadosInvalidos() {
        assertThatThrownBy(() -> profissionais.salvar(dados(" ", "225124"), "adm", null))
                .hasMessage("Informe o nome do profissional.");
        Map<String, Object> cns = dados("A", "225124");
        cns.put("cns", "123");
        assertThatThrownBy(() -> profissionais.salvar(cns, "adm", null)).hasMessage("CNS do profissional inválido.");
        Map<String, Object> cpf = dados("A", "225124");
        cpf.put("cpf", "11111111111");
        assertThatThrownBy(() -> profissionais.salvar(cpf, "adm", null)).hasMessage("CPF do profissional inválido.");
        assertThatThrownBy(() -> profissionais.salvar(dados("A", "2251"), "adm", null))
                .hasMessage("O CBO tem 6 dígitos.");
        assertThat(profissionais.listar(false)).isEmpty();
    }

    @Test
    void desativarTiraDaListaPadrao() {
        int a = profissionais.salvar(dados("Bia", "225124"), "adm", null);
        profissionais.salvar(dados("Ana", "225124"), "adm", null);
        profissionais.definirAtivo(a, false, "adm");
        assertThat(profissionais.listar(true)).extracting(p -> p.get("nome")).containsExactly("ANA");
        assertThat(profissionais.listar(false)).extracting(p -> p.get("nome")).containsExactly("ANA", "BIA");
    }

    @Test
    void zeroEFalsoViramVazioComoNoPython() {
        assertThat(Profissionais.texto(0)).isEmpty();
        assertThat(Profissionais.texto(0.0)).isEmpty();
        assertThat(Profissionais.texto(false)).isEmpty();
        assertThat(Profissionais.texto(12)).isEqualTo("12");
    }

    @Test
    void programasPorProcedimento() {
        assertThat(Programas.opcoes("0000000000")).isEmpty();
        assertThat(Programas.fontes()).hasSize(4);
        assertThat(Programas.fontes().get(0)).containsEntry("codigo", "01");
        var ex = br.com.penna.nucleo.numeracao.Indefinidos.IMAGEM_E_PMAE.iterator().next();
        assertThat(Programas.opcoes(ex.substring(0, 2) + "." + ex.substring(2) + "-0")).extracting(o -> o.get("serie"))
                .containsExactly("7", "9");
        var cir = br.com.penna.nucleo.numeracao.Indefinidos.CIRURGIA_AMBULATORIAL.iterator().next();
        assertThat(Programas.opcoes(cir)).extracting(o -> o.get("serie")).containsExactly("6", "9");
        var rad = br.com.penna.nucleo.numeracao.Indefinidos.RADIOTERAPIA.iterator().next();
        assertThat(Programas.opcoes(rad)).extracting(o -> o.get("serie")).containsExactly("2", "9");
    }

    @Test
    void serie9ExigeFonteECpfExcetoIndigena() {
        Map<String, Object> semCpf = new HashMap<>();
        semCpf.put("cpf", "");
        semCpf.put("raca", "01");
        assertThat(Programas.problemasDaSerie("7", "", semCpf)).isEmpty();
        assertThat(Programas.problemasDaSerie("9", "", semCpf)).containsExactly(
                "A série 9 exige a fonte orçamentária.",
                "A série 9 exige o CPF do paciente (só indígena pode usar o CNS).");
        semCpf.put("raca", "05");
        assertThat(Programas.problemasDaSerie("9", "03", semCpf)).isEmpty();
        assertThat(Programas.problemasDaSerie("9", "99", Map.of("cpf", "1"))).containsExactly(
                "A série 9 exige a fonte orçamentária.");
        assertThat(List.copyOf(Programas.TIPO_DA_SERIE.values())).hasSize(4);
    }
}
