package br.com.penna.web.servicos;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Usuários e perfis ({@code ficha/servicos/usuarios.py}): senha com scrypt e sal próprio, compatível com o Python. */
public final class Usuarios {

    public static final List<String> PERFIS = List.of("digitador", "analista", "administrador", "master");
    public static final int SENHA_MINIMA = 8;

    private static final String SENHA_CURTA = "A senha precisa ter pelo menos " + SENHA_MINIMA + " caracteres.";

    private final Escrita escrita;
    private final Supplier<LocalDateTime> relogio;

    public Usuarios(Escrita escrita, Supplier<LocalDateTime> relogio) {
        this.escrita = escrita;
        this.relogio = relogio;
    }

    private static String login(String login) {
        return ComoPython.strip(login == null ? "" : login).toLowerCase(Locale.ROOT);
    }

    private JdbcClient jdbc() {
        return escrita.jdbc();
    }

    private Usuario deLinha(Map<String, Object> l) {
        return new Usuario((Integer) l.get("id"), (String) l.get("login"), (String) l.get("nome"),
                (String) l.get("perfil"), (String) l.get("setor"));
    }

    /** {@code existe_algum}. */
    public boolean existeAlgum() {
        return !jdbc().sql("SELECT 1 FROM usuario LIMIT 1").query().listOfRows().isEmpty();
    }

    private static final String IDS_OCULTOS = "SELECT usuario_id FROM atendimento.usuario_oculto";

    /** Os logins das contas escondidas: nada deles pode aparecer para outra pessoa. */
    public Set<String> loginsOcultos() {
        return new HashSet<>(jdbc().sql("SELECT login FROM usuario WHERE id IN (" + IDS_OCULTOS + ")")
                .query(String.class).list());
    }

    /** A auditoria e os "criado por" guardam o login, nunca o nome: é por ele que a conta escondida é filtrada. */
    public String loginDe(int id) {
        return jdbc().sql("SELECT login FROM usuario WHERE id = ?").param(id).query(String.class).single();
    }

    public boolean oculto(String login) {
        return loginsOcultos().contains(login(login));
    }

    /** O administrador escondido (criado só pela linha de comando do servidor). */
    public Usuario criarOculto(String login, String nome, String senha) {
        return escrita.executar(c -> {
            Usuario u = criar(login, nome, senha, "administrador", "", login(login));
            jdbc().sql("INSERT INTO atendimento.usuario_oculto (usuario_id) VALUES (?)").param(u.id()).update();
            return u;
        });
    }

    /** {@code criar}. */
    public Usuario criar(String login, String nome, String senha, String perfil, String setor, String por) {
        String l = login(login);
        String n = ComoPython.strip(nome == null ? "" : nome);
        String s = ComoPython.strip(setor == null ? "" : setor).toUpperCase(Locale.ROOT);
        if (l.isEmpty() || n.isEmpty()) {
            throw new ErroUsuario("Informe o login e o nome.");
        }
        if (perfil == null || !PERFIS.contains(perfil)) {
            throw new ErroUsuario("Perfil inválido.");
        }
        String pw = senha == null ? "" : senha;
        if (pw.codePointCount(0, pw.length()) < SENHA_MINIMA) {
            throw new ErroUsuario(SENHA_CURTA);
        }
        if (perfil.equals("digitador") && s.isEmpty()) {
            throw new ErroUsuario("O digitador precisa de um setor.");
        }
        byte[] sal = Senhas.novoSal();
        int id = escrita.executar(jdbc -> {
            LocalDateTime agora = relogio.get();
            int novo;
            try {
                novo = jdbc.sql("INSERT INTO usuario (login, nome, perfil, setor, sal, hash, criado_em) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id")
                        .params(l, n, perfil, s, HexFormat.of().formatHex(sal), Senhas.hash(pw, sal),
                                Auditoria.carimbo(agora))
                        .query(Integer.class).single();
            } catch (DataIntegrityViolationException e) {
                throw new ErroUsuario("Já existe um usuário com esse login.");
            }
            Map<String, Object> depois = new LinkedHashMap<>();
            depois.put("login", l);
            depois.put("perfil", perfil);
            depois.put("setor", s);
            Auditoria.registrar(jdbc, agora, por, "usuario", novo, "criar", null, depois);
            return novo;
        });
        return new Usuario(id, l, n, perfil, s);
    }

    /** {@code entrar}: sempre faz o cálculo, para não revelar se o login existe pelo tempo de resposta. */
    public Usuario entrar(String login, String senha) {
        Optional<Map<String, Object>> linha = jdbc().sql("SELECT * FROM usuario WHERE login = ?").param(login(login))
                .query().listOfRows().stream().findFirst();
        byte[] sal = linha.map(l -> HexFormat.of().parseHex((String) l.get("sal"))).orElse(new byte[16]);
        String calculado = Senhas.hash(senha == null ? "" : senha, sal);
        boolean correto = Senhas.iguais(calculado, linha.map(l -> (String) l.get("hash")).orElse("0".repeat(64)));
        if (linha.isEmpty() || !correto || ((Integer) linha.get().get("ativo")) == 0) {
            throw new AcessoRecusado("Login ou senha incorretos.");
        }
        Map<String, Object> l = linha.get();
        Auditoria.registrar(jdbc(), relogio.get(), (String) l.get("login"), "usuario", l.get("id"), "entrar", null,
                null);
        return deLinha(l);
    }

    /** {@code trocar_senha}. */
    public void trocarSenha(String login, String senhaAtual, String nova) {
        entrar(login, senhaAtual);
        String pw = nova == null ? "" : nova;
        if (pw.codePointCount(0, pw.length()) < SENHA_MINIMA) {
            throw new ErroUsuario(SENHA_CURTA);
        }
        byte[] sal = Senhas.novoSal();
        escrita.rodar(jdbc -> {
            jdbc.sql("UPDATE usuario SET sal = ?, hash = ? WHERE login = ?")
                    .params(HexFormat.of().formatHex(sal), Senhas.hash(pw, sal), login(login)).update();
            Auditoria.registrar(jdbc, relogio.get(), login, "usuario", login, "trocar_senha", null, null);
        });
    }

    /** {@code redefinir_senha}: o administrador define uma senha nova (esquecimento). */
    public void redefinirSenha(String login, String nova, String por) {
        String pw = nova == null ? "" : nova;
        if (pw.codePointCount(0, pw.length()) < SENHA_MINIMA) {
            throw new ErroUsuario(SENHA_CURTA);
        }
        byte[] sal = Senhas.novoSal();
        naoMexerEmOculto(login, por);
        escrita.rodar(jdbc -> {
            int alterados = jdbc.sql("UPDATE usuario SET sal = ?, hash = ? WHERE login = ?")
                    .params(HexFormat.of().formatHex(sal), Senhas.hash(pw, sal), login(login)).update();
            if (alterados == 0) {
                throw new ErroUsuario("Usuário não encontrado.");
            }
            Auditoria.registrar(jdbc, relogio.get(), por, "usuario", login, "redefinir_senha", null, null);
        });
    }

    /** {@code definir_ativo}: revoga (ou devolve) o acesso; nunca deixa o sistema sem administrador ativo. */
    public void definirAtivo(String login, boolean ativo, String por) {
        naoMexerEmOculto(login, por);
        escrita.rodar(jdbc -> {
            Map<String, Object> l = jdbc.sql("SELECT * FROM usuario WHERE login = ?").param(login(login)).query()
                    .listOfRows().stream().findFirst().orElseThrow(() -> new ErroUsuario("Usuário não encontrado."));
            if (!ativo && l.get("perfil").equals("administrador")) {
                long restantes = jdbc.sql("SELECT COUNT(*) FROM usuario WHERE perfil = 'administrador' AND ativo = 1 "
                        + "AND id != ? AND id NOT IN (" + IDS_OCULTOS + ")").param(l.get("id")).query(Long.class).single();
                if (restantes == 0) {
                    throw new ErroUsuario("Precisa existir pelo menos um administrador ativo.");
                }
            }
            jdbc.sql("UPDATE usuario SET ativo = ? WHERE id = ?").params(ativo ? 1 : 0, l.get("id")).update();
            Auditoria.registrar(jdbc, relogio.get(), por, "usuario", l.get("id"), ativo ? "ativar" : "revogar", null,
                    null);
        });
    }

    /** Para os outros, a conta escondida não existe. */
    private void naoMexerEmOculto(String login, String por) {
        if (oculto(login) && !oculto(por)) {
            throw new ErroUsuario("Usuário não encontrado.");
        }
    }

    /** {@code listar}: ordenado pelo nome, sem as contas escondidas. */
    public List<Map<String, Object>> listar() {
        return listar(false);
    }

    public List<Map<String, Object>> listar(boolean comOcultos) {
        String filtro = comOcultos ? "" : " WHERE id NOT IN (" + IDS_OCULTOS + ")";
        return jdbc().sql("SELECT * FROM usuario" + filtro + " ORDER BY nome").query().listOfRows().stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("login", r.get("login"));
            m.put("nome", r.get("nome"));
            m.put("perfil", r.get("perfil"));
            m.put("setor", r.get("setor"));
            m.put("ativo", ((Integer) r.get("ativo")) != 0);
            return m;
        }).toList();
    }

    /** Uma conta como está agora; {@code marca} muda a cada troca de senha. */
    public record Conta(Usuario usuario, String marca) {
    }

    /** A conta, se ainda existe e está ativa: a sessão confere a cada pedido. */
    public Optional<Conta> contaAtiva(String login) {
        return jdbc().sql("SELECT * FROM usuario WHERE login = ? AND ativo = 1").param(login(login)).query()
                .listOfRows().stream().findFirst().map(l -> new Conta(deLinha(l), (String) l.get("sal")));
    }

    /** {@code obter}: só usuário ativo. */
    public Optional<Usuario> obter(String login) {
        return jdbc().sql("SELECT * FROM usuario WHERE login = ? AND ativo = 1").param(login(login)).query()
                .listOfRows().stream().findFirst().map(this::deLinha);
    }
}
