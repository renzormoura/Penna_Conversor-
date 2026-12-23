package br.com.penna.web.atendimento.dados;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.web.atendimento.dados.ListasRepo.Lista;
import br.com.penna.web.atendimento.dados.PacientesRepo.NovoPaciente;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.dados.PostgresDeTeste;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Cada setor tem os seus dados, e o escopo é sempre dito (nada escondido): nenhum repositório mistura setores. */
class IsolamentoPorSetorTest {

    private static final String CPF = "52998224725";

    private Escrita escrita;
    private JdbcClient jdbc;
    private SetoresRepo setores;
    private ListasRepo listas;
    private TiposTratamentoRepo tipos;
    private PacientesRepo pacientes;
    private EncaminhamentosRepo encaminhamentos;
    private EventosRepo eventos;
    private Escopo fisio;
    private Escopo ci;

    @BeforeEach
    void preparar() {
        escrita = new Escrita(PostgresDeTeste.novoBanco());
        jdbc = escrita.jdbc();
        setores = new SetoresRepo(jdbc);
        listas = new ListasRepo(jdbc);
        tipos = new TiposTratamentoRepo(jdbc);
        pacientes = new PacientesRepo(jdbc);
        encaminhamentos = new EncaminhamentosRepo(jdbc);
        eventos = new EventosRepo(jdbc);
        fisio = Escopo.setor(setores.porSlug("fisioterapia").orElseThrow().id());
        ci = Escopo.setor(setores.porSlug("ci").orElseThrow().id());
    }

    private static NovoPaciente maria(String cpf) {
        return new NovoPaciente("Maria da Silva", "", LocalDate.of(1960, 5, 1), "F", cpf, null, "Ana da Silva", "2299990000",
                false);
    }

    @Test
    void amigracaoCriaOsSetores() {
        assertThat(setores.listar()).extracting(SetoresRepo.Setor::nome).containsExactly("CEOF", "CI", "Fisioterapia");
    }

    @Test
    void omesmoCpfPodeExistirEmDoisSetoresMasNaoDuasVezesNoMesmo() {
        pacientes.criar(fisio, maria(CPF), null);
        pacientes.criar(ci, maria(CPF), null);
        assertThatThrownBy(() -> pacientes.criar(fisio, maria(CPF), null)).isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void pacienteDeOutroSetorNaoApareceNemPorNumeroNemNaBusca() {
        int id = pacientes.criar(fisio, maria(CPF), null);
        assertThat(pacientes.obter(fisio, id)).isPresent();
        assertThat(pacientes.obter(ci, id)).isEmpty();
        assertThat(pacientes.obter(Escopo.nenhum(), id)).isEmpty();
        assertThat(pacientes.obter(Escopo.todos(), id)).isPresent();

        assertThat(pacientes.buscar(fisio, "maria", 10)).hasSize(1);
        assertThat(pacientes.buscar(fisio, "529982", 10)).hasSize(1);
        assertThat(pacientes.buscar(ci, "maria", 10)).isEmpty();
        assertThat(pacientes.buscar(ci, "529982", 10)).isEmpty();
        assertThat(pacientes.listar(ci, 10)).isEmpty();
        assertThat(pacientes.listar(Escopo.todos(), 10)).hasSize(1);
        assertThat(pacientes.listar(Escopo.nenhum(), 10)).isEmpty();
    }

    @Test
    void criarExigeUmSetorEscolhido() {
        assertThatThrownBy(() -> pacientes.criar(Escopo.todos(), maria(CPF), null)).isInstanceOf(SetorIndefinido.class);
        assertThatThrownBy(() -> pacientes.criar(Escopo.nenhum(), maria(CPF), null)).isInstanceOf(SetorIndefinido.class);
        assertThatThrownBy(() -> listas.criar(Escopo.todos(), Lista.DIAGNOSTICO, "Lombalgia"))
                .isInstanceOf(SetorIndefinido.class);
    }

    @Test
    void listasETratamentosSaoDeCadaSetor() {
        listas.criar(fisio, Lista.DIAGNOSTICO, "Outro");
        listas.criar(ci, Lista.DIAGNOSTICO, "Outro");
        assertThatThrownBy(() -> listas.criar(fisio, Lista.DIAGNOSTICO, "Outro")).isInstanceOf(DuplicateKeyException.class);
        int deFisio = listas.criar(fisio, Lista.UNIDADE_ORIGEM, "UBS Centro");

        assertThat(listas.listar(fisio, Lista.DIAGNOSTICO, false)).hasSize(1);
        assertThat(listas.listar(ci, Lista.UNIDADE_ORIGEM, false)).isEmpty();
        assertThat(listas.obter(ci, Lista.UNIDADE_ORIGEM, deFisio)).isEmpty();
        assertThat(listas.listar(Escopo.todos(), Lista.DIAGNOSTICO, false)).hasSize(2);

        tipos.criar(fisio, "Fisioterapia", "#0f766e", 1);
        tipos.criar(ci, "Fisioterapia", "#0f766e", 1);
        assertThat(tipos.listar(fisio, true)).hasSize(1);
        assertThat(tipos.listar(Escopo.todos(), true)).hasSize(2);
    }

    @Test
    void afilaNaoMisturaSetoresEPacienteNuncaEntraNoTratamentoDeOutroSetor() {
        int tipoFisio = tipos.criar(fisio, "Hidroterapia", "#0f766e", 1);
        int tipoCi = tipos.criar(ci, "Psicologia", "#7c3aed", 1);
        int normal = pacientes.criar(fisio, maria(CPF), null);
        int urgente = pacientes.criar(fisio, new NovoPaciente("Zeca Souza", "", null, "M", null, "700000000000005", "", "",
                false), null);

        escrita.rodar(c -> {
            encaminhamentos.criar(fisio, normal, "NORMAL", LocalDate.of(2027, 1, 5), List.of(tipoFisio), null);
            encaminhamentos.criar(fisio, urgente, "URGENTE", LocalDate.of(2027, 2, 1), List.of(tipoFisio), null);
        });

        assertThat(encaminhamentos.fila(fisio, tipoFisio)).extracting(EncaminhamentosRepo.NaFila::paciente)
                .containsExactly("Zeca Souza", "Maria da Silva");
        assertThat(encaminhamentos.fila(ci, tipoFisio)).isEmpty();
        assertThat(encaminhamentos.fila(Escopo.nenhum(), tipoFisio)).isEmpty();

        assertThatThrownBy(() -> escrita.rodar(c -> encaminhamentos.criar(fisio, normal, "NORMAL", null, List.of(tipoCi), null)))
                .isInstanceOf(NaoEncontrado.class);
        assertThatThrownBy(() -> escrita.rodar(c -> encaminhamentos.criar(ci, normal, "NORMAL", null, List.of(tipoCi), null)))
                .isInstanceOf(NaoEncontrado.class);
    }

    @Test
    void encaminhamentoComTipoInvalidoNaoDeixaRastro() {
        int tipoFisio = tipos.criar(fisio, "Hidroterapia", "#0f766e", 1);
        int tipoCi = tipos.criar(ci, "Psicologia", "#7c3aed", 1);
        int id = pacientes.criar(fisio, maria(CPF), null);

        assertThatThrownBy(() -> escrita.rodar(c -> encaminhamentos.criar(fisio, id, "NORMAL", null,
                List.of(tipoFisio, tipoCi), null))).isInstanceOf(NaoEncontrado.class);
        int quantos = jdbc.sql("SELECT count(*) FROM atendimento.encaminhamento").query(Integer.class).single();
        assertThat(quantos).isZero();
    }

    @Test
    void eventoSoParaPacienteDoEscopo() {
        int id = pacientes.criar(fisio, maria(CPF), null);
        eventos.registrar(fisio, id, "CADASTRO", "Cadastro feito", LocalDate.of(2027, 1, 5), null);
        assertThatThrownBy(() -> eventos.registrar(ci, id, "CONTATO", "Ligou", null, null)).isInstanceOf(NaoEncontrado.class);
        assertThat(eventos.doPaciente(fisio, id)).hasSize(1);
        assertThat(eventos.doPaciente(ci, id)).isEmpty();
    }

    @Test
    void perfilDeAtendimentoRespeitaASetorPorPerfil() {
        jdbc.sql("INSERT INTO usuario (login, nome, perfil, sal, hash, criado_em) VALUES ('adm', 'Adm', 'administrador', "
                + "'x', 'x', '2027-01-01T00:00:00')").update();
        int usuario = jdbc.sql("SELECT id FROM usuario WHERE login = 'adm'").query(Integer.class).single();
        int setor = fisio.exigirSetor();

        assertThatThrownBy(() -> jdbc.sql("INSERT INTO atendimento.perfil_usuario (usuario_id, perfil, setor_id) "
                + "VALUES (:u, 'ADMINISTRADOR', :s)").param("u", usuario).param("s", setor).update())
                .hasMessageContaining("perfil_usuario");
        assertThatThrownBy(() -> jdbc.sql("INSERT INTO atendimento.perfil_usuario (usuario_id, perfil) "
                + "VALUES (:u, 'FUNCIONARIO')").param("u", usuario).update()).hasMessageContaining("perfil_usuario");
        jdbc.sql("INSERT INTO atendimento.perfil_usuario (usuario_id, perfil, setor_id) VALUES (:u, 'COORDENACAO', :s)")
                .param("u", usuario).param("s", setor).update();
    }
}
