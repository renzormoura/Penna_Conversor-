package br.com.penna.web.servicos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.dados.PostgresDeTeste;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/** Usuários, perfis e senhas (os testes de {@code tests_ficha/test_acesso_e_dados.py} e do plano da F4). */
class UsuariosTest {

    private static final LocalDateTime AGORA = LocalDateTime.of(2026, 12, 9, 10, 0, 0);

    Escrita escrita;
    Usuarios usuarios;
    Configuracao configuracao;

    @BeforeEach
    void abrir() {
        escrita = new Escrita(PostgresDeTeste.novoBanco());
        usuarios = new Usuarios(escrita, () -> AGORA);
        configuracao = new Configuracao(escrita, () -> AGORA);
    }

    @Test
    void senhasDoPythonValemNoJavaECriadasNoJavaTemOMesmoHash() {
        for (JsonNode s : PostgresDeTeste.vetor("ficha/senhas.json")) {
            byte[] sal = HexFormat.of().parseHex(s.get("sal").asString());
            assertThat(Senhas.hash(s.get("senha").asString(), sal)).isEqualTo(s.get("hash").asString());
        }
    }

    @Test
    void usuarioGravadoPeloPythonEntraComASenhaCertaERecusaAErrada() {
        JsonNode s = PostgresDeTeste.vetor("ficha/senhas.json").get(0);
        escrita.jdbc().sql("INSERT INTO usuario (login, nome, perfil, setor, sal, hash, criado_em) "
                + "VALUES ('py', 'DO PYTHON', 'analista', '', ?, ?, '2026-01-01T00:00:00')")
                .params(s.get("sal").asString(), s.get("hash").asString()).update();
        assertThat(usuarios.entrar("PY ", s.get("senha").asString()).perfil()).isEqualTo("analista");
        assertThatThrownBy(() -> usuarios.entrar("py", "senha errada!")).isInstanceOf(AcessoRecusado.class);
    }

    @Test
    void usuarioCriadoNoJavaTemHashQueOPythonConfere() {
        usuarios.criar("Ana", "Ana Exemplo", "senha-boa-123", "digitador", "uti", "adm");
        Map<String, Object> l = escrita.jdbc().sql("SELECT sal, hash, setor, login FROM usuario").query().singleRow();
        assertThat(Senhas.hash("senha-boa-123", HexFormat.of().parseHex((String) l.get("sal"))))
                .isEqualTo(l.get("hash"));
        assertThat(l).containsEntry("setor", "UTI").containsEntry("login", "ana");
    }

    @Test
    void validacoesDeCriacao() {
        assertThatThrownBy(() -> usuarios.criar(" ", "x", "senha-boa-123", "master", "", "adm"))
                .hasMessage("Informe o login e o nome.");
        assertThatThrownBy(() -> usuarios.criar("a", "x", "senha-boa-123", "chefe", "", "adm"))
                .hasMessage("Perfil inválido.");
        assertThatThrownBy(() -> usuarios.criar("a", "x", "curta", "master", "", "adm"))
                .hasMessage("A senha precisa ter pelo menos 8 caracteres.");
        assertThatThrownBy(() -> usuarios.criar("a", "x", "senha-boa-123", "digitador", "", "adm"))
                .hasMessage("O digitador precisa de um setor.");
        usuarios.criar("a", "x", "senha-boa-123", "master", "", "adm");
        assertThatThrownBy(() -> usuarios.criar("A", "y", "senha-boa-123", "master", "", "adm"))
                .hasMessage("Já existe um usuário com esse login.");
        assertThat(usuarios.listar()).hasSize(1);
    }

    @Test
    void espacosUnicodeNasPontasESenhaInvalida() {
        usuarios.criar("zé ", "Zé ", "senha-boa-123", "digitador", "uti ", "adm");
        assertThat(usuarios.entrar(" zé", "senha-boa-123").setor()).isEqualTo("UTI");
        assertThatThrownBy(() -> usuarios.criar("zé", "Z", "senha-boa-123", "master", "", "adm"))
                .hasMessage("Já existe um usuário com esse login.");
        assertThatThrownBy(() -> usuarios.criar("q", "Q", "senha-boa-123", null, "", "adm"))
                .hasMessage("Perfil inválido.");
        assertThatThrownBy(() -> usuarios.criar("q", "Q", "\ud800abcdefg", "master", "", "adm"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void loginErradoSenhaErradaEUsuarioRevogadoRecebemAMesmaMensagem() {
        usuarios.criar("b", "B", "senha-boa-123", "analista", "", "adm");
        usuarios.criar("c", "C", "senha-boa-123", "administrador", "", "adm");
        usuarios.definirAtivo("b", false, "adm");
        for (String[] t : new String[][] {{"nao-existe", "senha-boa-123"}, {"c", "outra-senha"}, {"b", "senha-boa-123"}}) {
            assertThatThrownBy(() -> usuarios.entrar(t[0], t[1])).isInstanceOf(AcessoRecusado.class)
                    .hasMessage("Login ou senha incorretos.");
        }
        assertThat(usuarios.obter("b")).isEmpty();
        assertThat(usuarios.obter("c")).isPresent();
    }

    @Test
    void perfisDefinemOQueCadaUmVe() {
        Usuario dig = usuarios.criar("d", "D", "senha-boa-123", "digitador", "uti", "adm");
        Usuario ana = usuarios.criar("e", "E", "senha-boa-123", "analista", "", "adm");
        Usuario adm = usuarios.criar("f", "F", "senha-boa-123", "administrador", "", "adm");
        Usuario mas = usuarios.criar("g", "G", "senha-boa-123", "master", "", "adm");
        assertThat(List.of(dig.veTodosOsSetores(), ana.veTodosOsSetores(), adm.veTodosOsSetores(),
                mas.veTodosOsSetores())).containsExactly(false, true, true, false);
        assertThat(List.of(dig.reabreFichas(), ana.reabreFichas(), adm.reabreFichas())).containsExactly(false, true,
                true);
        assertThat(List.of(dig.administra(), ana.administra(), adm.administra())).containsExactly(false, false, true);
        assertThat(mas.somenteTotais()).isTrue();
        assertThat(dig.somenteTotais()).isFalse();
    }

    @Test
    void trocarERedefinirSenha() {
        usuarios.criar("h", "H", "senha-boa-123", "analista", "", "adm");
        assertThatThrownBy(() -> usuarios.trocarSenha("h", "errada!!!", "nova-senha-1"))
                .isInstanceOf(AcessoRecusado.class);
        assertThatThrownBy(() -> usuarios.trocarSenha("h", "senha-boa-123", "curta"))
                .isInstanceOf(ErroUsuario.class);
        usuarios.trocarSenha("h", "senha-boa-123", "nova-senha-1");
        assertThat(usuarios.entrar("h", "nova-senha-1")).isNotNull();
        usuarios.redefinirSenha("h", "outra-senha-2", "adm");
        assertThat(usuarios.entrar("h", "outra-senha-2")).isNotNull();
        assertThatThrownBy(() -> usuarios.redefinirSenha("zz", "outra-senha-2", "adm"))
                .hasMessage("Usuário não encontrado.");
        assertThatThrownBy(() -> usuarios.redefinirSenha("h", "x", "adm")).isInstanceOf(ErroUsuario.class);
    }

    @Test
    void nuncaFicaSemAdministradorAtivo() {
        usuarios.criar("adm1", "A", "senha-boa-123", "administrador", "", "adm");
        usuarios.criar("adm2", "B", "senha-boa-123", "administrador", "", "adm");
        usuarios.definirAtivo("adm1", false, "adm2");
        assertThatThrownBy(() -> usuarios.definirAtivo("adm2", false, "adm2"))
                .hasMessage("Precisa existir pelo menos um administrador ativo.");
        assertThatThrownBy(() -> usuarios.definirAtivo("nada", true, "adm2")).hasMessage("Usuário não encontrado.");
        usuarios.definirAtivo("adm1", true, "adm2");
        assertThat(usuarios.existeAlgum()).isTrue();
    }

    @Test
    void auditoriaGravadaNosMesmosPontos() {
        usuarios.criar("i", "I", "senha-boa-123", "digitador", "uti", "adm");
        usuarios.entrar("i", "senha-boa-123");
        usuarios.definirAtivo("i", false, "adm");
        List<Map<String, Object>> fatos = Auditoria.ultimos(escrita.jdbc(), 10, "usuario");
        assertThat(fatos).extracting(f -> f.get("acao")).containsExactly("revogar", "entrar", "criar");
        assertThat(fatos.get(2).get("depois")).isEqualTo("{\"login\": \"i\", \"perfil\": \"digitador\", \"setor\": \"UTI\"}");
        assertThat(fatos.get(2)).containsEntry("usuario", "adm").containsEntry("quando", "2026-12-09T10:00:00");
    }

    @Test
    void configuracaoComPadroesAuditoriaECompetencia() {
        assertThat(configuracao.obter("validade_meses")).isEqualTo("3");
        assertThat(configuracao.obter("inexistente")).isEmpty();
        assertThat(configuracao.todas()).containsEntry("tema", "escuro").hasSize(7);
        assertThat(configuracao.competenciaDeTrabalho(LocalDate.of(2026, 3, 5))).isEqualTo("202603");
        configuracao.definir("competencia_trabalho", "202611", "adm");
        configuracao.definir("competencia_trabalho", "202611", "adm");
        assertThat(configuracao.competenciaDeTrabalho(LocalDate.of(2026, 3, 5))).isEqualTo("202611");
        assertThatThrownBy(() -> configuracao.definir("xis", "1", "adm")).isInstanceOf(IllegalArgumentException.class);
        List<Map<String, Object>> fatos = Auditoria.ultimos(escrita.jdbc(), 10, "configuracao");
        assertThat(fatos).hasSize(1);
        assertThat(fatos.get(0)).containsEntry("antes", "").containsEntry("depois", "202611")
                .containsEntry("entidade_id", "competencia_trabalho");
    }
}
