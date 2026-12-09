package br.com.penna.web.web;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.penna.web.dados.Escrita;
import br.com.penna.web.dados.PostgresDeTeste;
import br.com.penna.web.servicos.Usuario;
import br.com.penna.web.servicos.Usuarios;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** O {@code --criar-admin} ({@code ficha/web/criar_admin.py}): mesmas perguntas, mesmas mensagens, só com banco vazio. */
class CriarAdminTest {

    private Usuarios usuarios;
    private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    private final PrintStream saida = new PrintStream(bytes, true, StandardCharsets.UTF_8);
    private final List<String> perguntas = new ArrayList<>();

    @BeforeEach
    void banco() {
        usuarios = new Usuarios(new Escrita(PostgresDeTeste.novoBanco()), () -> LocalDateTime.of(2026, 12, 9, 10, 0));
    }

    private CriarAdmin.Entrada entrada(String... respostas) {
        Deque<String> fila = new ArrayDeque<>(List.of(respostas));
        return new CriarAdmin.Entrada() {
            @Override
            public String linha(String pergunta) {
                perguntas.add("linha:" + pergunta);
                return fila.poll();
            }

            @Override
            public String senha(String pergunta) {
                perguntas.add("senha:" + pergunta);
                return fila.poll();
            }
        };
    }

    private String texto() {
        return bytes.toString(StandardCharsets.UTF_8);
    }

    @Test
    void criaOPrimeiroAdministrador() {
        int codigo = CriarAdmin.executar(usuarios, entrada("  Chefe  ", " Pessoa Inventada ", "senha-segura-1",
                "senha-segura-1"), saida);
        assertThat(codigo).isZero();
        assertThat(texto()).isEqualTo("Administrador criado. Entre pela página." + System.lineSeparator());
        assertThat(perguntas).containsExactly("linha:Login do administrador: ", "linha:Nome: ",
                "senha:Senha (mínimo 8 caracteres): ", "senha:Repita a senha: ");
        Optional<Usuario> criado = usuarios.obter("chefe");
        assertThat(criado).isPresent();
        assertThat(criado.get().perfil()).isEqualTo("administrador");
        assertThat(criado.get().nome()).isEqualTo("Pessoa Inventada");
    }

    @Test
    void comUsuarioJaExistenteNaoPerguntaNada() {
        usuarios.criar("adm", "Administrador", "senha-segura-1", "administrador", "", "adm");
        assertThat(CriarAdmin.executar(usuarios, entrada(), saida)).isEqualTo(1);
        assertThat(texto()).startsWith("O sistema já tem usuários; entre pela página e cadastre os outros por lá.");
        assertThat(perguntas).isEmpty();
    }

    @Test
    void senhasDiferentes() {
        assertThat(CriarAdmin.executar(usuarios, entrada("adm", "Adm", "senha-segura-1", "senha-segura-2"), saida))
                .isEqualTo(1);
        assertThat(texto()).startsWith("As senhas não conferem.");
        assertThat(usuarios.existeAlgum()).isFalse();
    }

    @Test
    void erroDeUsuarioMostraAMensagem() {
        assertThat(CriarAdmin.executar(usuarios, entrada("adm", "Adm", "curta", "curta"), saida)).isEqualTo(1);
        assertThat(texto()).startsWith("A senha precisa ter pelo menos 8 caracteres.");
        assertThat(CriarAdmin.executar(usuarios, entrada(), saida)).as("entrada acabou: login vazio").isEqualTo(1);
        assertThat(usuarios.existeAlgum()).isFalse();
    }
}
