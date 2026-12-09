package br.com.penna.web.servicos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.dados.PostgresDeTeste;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Cadastro e busca de pacientes (os testes de {@code tests_ficha/test_pacientes.py}); dados fictícios. */
class PacientesTest {

    final AtomicReference<LocalDateTime> agora = new AtomicReference<>(LocalDateTime.of(2026, 12, 9, 10, 0, 0));
    Escrita escrita;
    Pacientes pacientes;

    @BeforeEach
    void abrir() {
        escrita = new Escrita(PostgresDeTeste.novoBanco());
        pacientes = new Pacientes(escrita, agora::get);
    }

    private List<String> nomes(String termo) {
        return pacientes.buscar(termo, Pacientes.LIMITE_PADRAO).stream().map(a -> (String) a.get("nome")).toList();
    }

    @Test
    void salvarCriaEDepoisAtualizaPeloCpf() {
        Map<String, Object> dados = Amostras.paciente();
        Pacientes.Salvo a = pacientes.salvar(dados, "ana");
        assertThat(a.criado()).isTrue();
        Pacientes.Salvo b = pacientes.salvar(Amostras.com(dados, "telefone", "24988887777", "bairro", "NOVO BAIRRO"),
                "ana");
        assertThat(b).isEqualTo(new Pacientes.Salvo(a.id(), false));
        assertThat(pacientes.obter(a.id()).orElseThrow()).containsEntry("bairro", "NOVO BAIRRO")
                .doesNotContainKey("nome_norm");
        assertThat(pacientes.total()).isEqualTo(1);
    }

    @Test
    void alteracaoVaiParaAAuditoriaSemOCpfInteiro() {
        Map<String, Object> dados = Amostras.paciente();
        int id = pacientes.salvar(dados, "ana").id();
        pacientes.salvar(Amostras.com(dados, "telefone", "24911112222"), "bia");
        List<Map<String, Object>> h = Auditoria.historico(escrita.jdbc(), "paciente", id, 200);
        assertThat(h).extracting(x -> x.get("acao")).containsExactly("alterar", "criar");
        assertThat((String) h.get(0).get("depois")).isEqualTo(
                "{\"telefone\": {\"de\": \"24999990000\", \"para\": \"24911112222\"}}");
        assertThat((String) h.get(1).get("depois")).isEqualTo("{\"cpf_final\": \""
                + ((String) dados.get("cpf")).substring(7) + "\", \"origem\": \"ficha\"}");
        assertThat(h.get(0).get("depois").toString() + h.get(1).get("depois")).doesNotContain((String) dados.get("cpf"));
    }

    @Test
    void validaOQueFaltaEOQueEstaErrado() {
        Map<String, Object> d = new HashMap<>();
        d.put("cpf", "123");
        d.put("nome", "");
        d.put("nascimento", "31/02/1990");
        d.put("sexo", "X");
        d.put("cep", "000");
        String texto = String.join(" ", Pacientes.validar(d, LocalDate.of(2026, 10, 28)));
        for (String t : List.of("CPF inválido", "Informe nome", "Informe nome da mãe", "Data de nascimento inválida",
                "Sexo deve ser", "CEP inválido")) {
            assertThat(texto).contains(t);
        }
        assertThat(Pacientes.validar(new HashMap<>(), LocalDate.of(2026, 10, 28))).startsWith("Informe o CPF.",
                "Informe nome.", "Informe nome da mãe.", "Informe data de nascimento.", "Informe sexo.");
    }

    @Test
    void nascimentoNoFuturo() {
        assertThat(String.join(" ", Pacientes.validar(Amostras.paciente("nascimento", "20300101"),
                LocalDate.of(2026, 10, 28)))).contains("futuro");
        assertThat(Pacientes.validar(Amostras.paciente("nascimento", "20261028"), LocalDate.of(2026, 10, 28)))
                .isEmpty();
    }

    @Test
    void semCpfNaoExiste() {
        assertThatThrownBy(() -> pacientes.salvar(Amostras.paciente("cpf", ""), "ana"))
                .isInstanceOfSatisfying(ErroPaciente.class, e -> assertThat(e.problemas().get(0)).contains("CPF"));
        assertThat(pacientes.total()).isZero();
    }

    @Test
    void camposDesconhecidosSaoIgnorados() {
        int id = pacientes.salvar(Amostras.paciente("campo_estranho", "x"), "ana").id();
        assertThat(pacientes.obter(id).orElseThrow()).doesNotContainKey("campo_estranho");
    }

    @Test
    void limparAplicaOsPadroes() {
        Map<String, Object> d = new HashMap<>();
        d.put("nome", "  ana   maria ");
        d.put("sexo", "feminino");
        d.put("nascimento", "15/03/1990");
        d.put("cep", "2710000");
        d.put("telefone", "(24) 9999-0000");
        Map<String, String> s = Pacientes.limpar(d);
        assertThat(s).containsEntry("nome", "ana maria").containsEntry("sexo", "F")
                .containsEntry("nascimento", "19900315").containsEntry("cep", "02710000")
                .containsEntry("telefone", "2499990000").containsEntry("situacao_rua", "N")
                .containsEntry("cod_logradouro", "081").containsEntry("cpf", "");
    }

    @Test
    void confirmarAtualizaAData() {
        int id = pacientes.salvar(Amostras.paciente(), "ana").id();
        agora.set(LocalDateTime.of(2027, 1, 2, 3, 4, 5));
        pacientes.confirmar(id, "bia");
        assertThat(pacientes.obter(id).orElseThrow()).containsEntry("atualizado_em", "2027-01-02T03:04:05")
                .containsEntry("atualizado_por", "bia");
    }

    private Map<String, Object> maria;

    private void popular() {
        maria = Amostras.paciente("nome", "MARIA CLARA DE ALMEIDA", "mae", "JOANA PEREIRA DE ALMEIDA", "cns",
                Amostras.cnsProvisorio("70000000000002"));
        pacientes.salvar(maria, "ana");
        pacientes.salvar(Amostras.paciente("nome", "MÁRIO CÉSAR DA SILVA", "mae", "ROSA DA SILVA"), "ana");
        pacientes.salvar(Amostras.paciente("nome", "JOANA SANTOS", "mae", "MARIA CLARA DE ALMEIDA"), "ana");
    }

    @Test
    void buscaPorCpfComOuSemPontuacao() {
        popular();
        String cpf = (String) maria.get("cpf");
        for (String termo : List.of(cpf, cpf.substring(0, 3) + "." + cpf.substring(3, 6) + "." + cpf.substring(6, 9)
                + "-" + cpf.substring(9))) {
            List<Map<String, Object>> a = pacientes.buscar(termo, 20);
            assertThat(a).extracting(x -> x.get("nome")).containsExactly("MARIA CLARA DE ALMEIDA");
            assertThat(a.get(0)).containsEntry("achado_por", "cpf");
        }
        assertThat(pacientes.buscar("12345678", 20)).isEmpty();
    }

    @Test
    void buscaPorCns() {
        popular();
        List<Map<String, Object>> a = pacientes.buscar((String) maria.get("cns"), 20);
        assertThat(a.get(0)).containsEntry("nome", "MARIA CLARA DE ALMEIDA").containsEntry("achado_por", "cns");
        assertThat(pacientes.buscar("1234567890123456", 20)).isEmpty();
    }

    @Test
    void buscaPorNomeSemAcentoEmQualquerOrdem() {
        popular();
        for (String termo : List.of("mario cesar", "silva mario", "MÁRIO")) {
            assertThat(nomes(termo)).as(termo).containsExactly("MÁRIO CÉSAR DA SILVA");
        }
    }

    @Test
    void buscaPeloNomeDaMaeTambem() {
        popular();
        List<Map<String, Object>> a = pacientes.buscar("joana almeida", 20);
        assertThat(a).extracting(x -> x.get("nome") + "/" + x.get("achado_por"))
                .containsExactly("MARIA CLARA DE ALMEIDA/mae");
    }

    @Test
    void oMaisParecidoVemPrimeiroEMostraDeOndeVeio() {
        popular();
        List<Map<String, Object>> a = pacientes.buscar("maria clara de almeida", 20);
        assertThat(a.get(0)).containsEntry("nome", "MARIA CLARA DE ALMEIDA").containsEntry("achado_por", "nome");
        assertThat(a.get(1)).containsEntry("nome", "JOANA SANTOS").containsEntry("achado_por", "mae");
    }

    @Test
    void nadaAchadoETermoVazio() {
        popular();
        assertThat(pacientes.buscar("ZZZZ", 20)).isEmpty();
        assertThat(pacientes.buscar("   ", 20)).isEmpty();
        assertThat(pacientes.buscar(null, 20)).isEmpty();
        assertThat(pacientes.buscar("de da", 20)).isEmpty();
        assertThat(pacientes.buscar(Amostras.cpfComDigitos("999999999"), 20)).isEmpty();
    }

    @Test
    void limiteDeResultados() {
        popular();
        for (int i = 0; i < 30; i++) {
            pacientes.salvar(Amostras.paciente("nome", "PESSOA TESTE " + i), "ana");
        }
        assertThat(pacientes.buscar("pessoa teste", 10)).hasSize(10);
    }

    @Test
    void enderecoMaisComumDoCep() {
        pacientes.salvar(Amostras.paciente("logradouro", "RUA A"), "ana");
        pacientes.salvar(Amostras.paciente("logradouro", "RUA B"), "ana");
        pacientes.salvar(Amostras.paciente("logradouro", "RUA B"), "ana");
        assertThat(pacientes.enderecoDoCep("26.700-000").orElseThrow()).containsEntry("logradouro", "RUA B")
                .doesNotContainKey("n");
        assertThat(pacientes.enderecoDoCep("123")).isEmpty();
        assertThat(pacientes.enderecoDoCep("99999999")).isEmpty();
    }
}
