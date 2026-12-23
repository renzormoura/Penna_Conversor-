package br.com.penna.web.atendimento.dados;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;

/** A equipe de um setor: quem tem perfil nele e quem enxerga a agenda de quem. */
public final class EquipeRepo {

    /** Uma pessoa da equipe. */
    public record Membro(int usuarioId, String login, String nome, PerfisRepo.Perfil perfil, int setorId, boolean ativo,
            boolean deveTrocarSenha) {
    }

    private final JdbcClient jdbc;

    public EquipeRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Membro linha(java.sql.ResultSet r, int n) throws java.sql.SQLException {
        return new Membro(r.getInt("id"), r.getString("login"), r.getString("nome"),
                PerfisRepo.Perfil.valueOf(r.getString("perfil")), r.getInt("setor_id"), r.getInt("ativo") != 0,
                r.getBoolean("deve_trocar_senha"));
    }

    private static final String BASE = "SELECT u.id, u.login, u.nome, u.ativo, p.perfil, p.setor_id, p.deve_trocar_senha "
            + "FROM atendimento.perfil_usuario p JOIN public.usuario u ON u.id = p.usuario_id WHERE p.setor_id IS NOT NULL AND ";

    /** Quem tem perfil nos setores do escopo (o administrador do Penna não entra: ele não pertence a um setor). */
    public List<Membro> listar(Escopo escopo) {
        return escopo.aplicar(jdbc.sql(BASE + escopo.condicao("p.setor_id") + " ORDER BY u.ativo DESC, u.nome"))
                .query(EquipeRepo::linha).list();
    }

    public Optional<Membro> obter(Escopo escopo, int usuarioId) {
        return escopo.aplicar(jdbc.sql(BASE + escopo.condicao("p.setor_id") + " AND u.id = :id").param("id", usuarioId))
                .query(EquipeRepo::linha).optional();
    }

    /** O escopo é o setor CEOF? */
    public boolean doCeof(Escopo escopo) {
        return escopo.aplicar(jdbc.sql("SELECT EXISTS (SELECT 1 FROM atendimento.setor WHERE slug = 'ceof' AND "
                + escopo.condicao("id") + ")")).query(Boolean.class).single();
    }

    /** Dá o perfil ao usuário no setor do escopo (que precisa ser um só). */
    public void criarPerfil(Escopo escopo, int usuarioId, PerfisRepo.Perfil perfil, boolean deveTrocarSenha) {
        jdbc.sql("INSERT INTO atendimento.perfil_usuario (usuario_id, perfil, setor_id, deve_trocar_senha) "
                + "VALUES (:u, :p, :s, :t)").param("u", usuarioId).param("p", perfil.name()).param("s", escopo.exigirSetor())
                .param("t", deveTrocarSenha).update();
    }

    public void deveTrocarSenha(Escopo escopo, int usuarioId, boolean valor) {
        escopo.aplicar(jdbc.sql("UPDATE atendimento.perfil_usuario SET deve_trocar_senha = :v WHERE usuario_id = :u AND "
                + escopo.condicao("setor_id")).param("v", valor).param("u", usuarioId)).update();
    }

    /** Para cada pessoa do escopo, as agendas que ela NÃO enxerga. */
    public Map<Integer, Set<Integer>> ocultas(Escopo escopo) {
        Map<Integer, Set<Integer>> mapa = new HashMap<>();
        escopo.aplicar(jdbc.sql("SELECT o.usuario_id, o.oculto_id FROM atendimento.agenda_oculta o "
                + "JOIN atendimento.perfil_usuario p ON p.usuario_id = o.usuario_id WHERE " + escopo.condicao("p.setor_id")))
                .query((r, n) -> new int[] {r.getInt(1), r.getInt(2)}).list()
                .forEach(par -> mapa.computeIfAbsent(par[0], k -> new HashSet<>()).add(par[1]));
        return mapa;
    }

    /** Troca as agendas ocultas da pessoa (quem chama garante que todos são do mesmo setor). */
    public void definirOcultas(Escopo escopo, int usuarioId, Set<Integer> ocultos) {
        escopo.aplicar(jdbc.sql("DELETE FROM atendimento.agenda_oculta WHERE usuario_id = :u AND EXISTS (SELECT 1 FROM "
                + "atendimento.perfil_usuario p WHERE p.usuario_id = :u AND " + escopo.condicao("p.setor_id") + ")")
                .param("u", usuarioId)).update();
        for (int oculto : ocultos) {
            jdbc.sql("INSERT INTO atendimento.agenda_oculta (usuario_id, oculto_id) VALUES (:u, :o) ON CONFLICT DO NOTHING")
                    .param("u", usuarioId).param("o", oculto).update();
        }
    }
}
