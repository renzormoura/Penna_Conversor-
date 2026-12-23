package br.com.penna.web.web;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.web.Montagem;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.servicos.ErroUsuario;
import br.com.penna.web.servicos.Usuarios;
import com.zaxxer.hikari.HikariDataSource;
import java.io.Console;
import java.io.PrintStream;
import java.time.LocalDateTime;

/**
 * Cria o primeiro administrador do Penna Web, no servidor (a tela da internet não oferece isso): o
 * {@code ficha/web/criar_admin.py}.
 *
 * <pre>    docker compose exec -it penna-web java -jar penna-web.jar --criar-admin</pre>
 *
 * <p>Pergunta o login, o nome e a senha duas vezes (a senha não aparece). Só funciona enquanto não existir nenhum
 * usuário. As mensagens são as do Python.
 */
public final class CriarAdmin {

    /** O argumento da linha de comando que liga este modo. */
    public static final String ARGUMENTO = "--criar-admin";
    public static final String ARGUMENTO_OCULTO = "criar-admin-oculto";

    /** De onde vêm as respostas (o console de verdade, ou um de mentira nos testes). */
    public interface Entrada {

        /** Uma linha digitada ({@code input()}); {@code null} se a entrada acabou. */
        String linha(String pergunta);

        /** Uma senha digitada sem eco ({@code getpass}); {@code null} se a entrada acabou. */
        String senha(String pergunta);
    }

    private CriarAdmin() {
    }

    /** O modo de linha de comando: abre o banco do ambiente (com o Flyway), pergunta e devolve o código de saída. */
    public static int rodar(boolean oculto) {
        ConfiguracaoWeb configuracao = ConfiguracaoWeb.doAmbiente(ConfiguracaoWeb.ambienteDoProcesso());
        if (configuracao.banco().isEmpty()) {
            System.err.println(ConfiguracaoWeb.SEM_BANCO);
            return 1;
        }
        Console console = System.console();
        if (console == null) {
            System.err.println("Sem terminal para perguntar a senha: rode num terminal interativo "
                    + "(docker compose exec -it penna-web java -jar penna-web.jar " + ARGUMENTO + ").");
            return 2;
        }
        try (HikariDataSource dados = Montagem.abrirBanco(configuracao)) {
            Usuarios usuarios = new Usuarios(new Escrita(dados), LocalDateTime::now);
            return executar(usuarios, doConsole(console), System.out, oculto);
        }
    }

    private static Entrada doConsole(Console console) {
        return new Entrada() {
            @Override
            public String linha(String pergunta) {
                return console.readLine("%s", pergunta);
            }

            @Override
            public String senha(String pergunta) {
                char[] lida = console.readPassword("%s", pergunta);
                return lida == null ? null : new String(lida);
            }
        };
    }

    /** O {@code main()} do Python, com a entrada e a saída injetadas. */
    public static int executar(Usuarios usuarios, Entrada entrada, PrintStream saida) {
        return executar(usuarios, entrada, saida, false);
    }

    /** {@code oculto}: o administrador escondido, que pode ser criado com o sistema já em uso. */
    public static int executar(Usuarios usuarios, Entrada entrada, PrintStream saida, boolean oculto) {
        if (!oculto && usuarios.existeAlgum()) {
            saida.println("O sistema já tem usuários; entre pela página e cadastre os outros por lá.");
            return 1;
        }
        String login = ComoPython.strip(semNulo(entrada.linha("Login do administrador: ")));
        String nome = ComoPython.strip(semNulo(entrada.linha("Nome: ")));
        String senha = semNulo(entrada.senha("Senha (mínimo 8 caracteres): "));
        if (!senha.equals(semNulo(entrada.senha("Repita a senha: ")))) {
            saida.println("As senhas não conferem.");
            return 1;
        }
        try {
            if (oculto) {
                usuarios.criarOculto(login, nome, senha);
            } else {
                usuarios.criar(login, nome, senha, "administrador", "", login);
            }
        } catch (ErroUsuario erro) {
            saida.println(erro.getMessage());
            return 1;
        }
        saida.println("Administrador criado. Entre pela página.");
        return 0;
    }

    private static String semNulo(String s) {
        return s == null ? "" : s;
    }
}
