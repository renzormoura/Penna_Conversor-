package br.com.penna.web.atendimento.dados;

import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/** O perfil de atendimento de cada usuário do Penna (administrador, coordenação ou funcionário) e o setor dele. */
@SemEscopo("é o perfil que define o escopo de cada usuário")
public final class PerfisRepo {

    /** Os perfis do Atendimento. */
    public enum Perfil {
        /** O administrador escondido: tudo. */
        ADMINISTRADOR,
        COORDENACAO, FUNCIONARIO,
        /** Não é gravado aqui: vem do perfil no Penna (analista ou administrador). */
        FATURAMENTO,
        /** Não é gravado aqui: o master do Penna. Só olha. */
        MASTER
    }

    /** O perfil de um usuário; {@code setorId} é nulo só para o administrador. */
    public record PerfilDeUsuario(int usuarioId, Perfil perfil, Integer setorId, boolean deveTrocarSenha) {
    }

    private final JdbcClient jdbc;

    public PerfisRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<PerfilDeUsuario> obter(int usuarioId) {
        return jdbc.sql("SELECT usuario_id, perfil, setor_id, deve_trocar_senha FROM atendimento.perfil_usuario WHERE usuario_id = :id")
                .param("id", usuarioId).query((r, n) -> new PerfilDeUsuario(r.getInt("usuario_id"),
                        Perfil.valueOf(r.getString("perfil")), (Integer) r.getObject("setor_id"), r.getBoolean("deve_trocar_senha"))).optional();
    }

    public boolean oculto(int usuarioId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM atendimento.usuario_oculto WHERE usuario_id = :id)")
                .param("id", usuarioId).query(Boolean.class).single();
    }

    /** Quem digita no Penna e ainda não tem perfil entra como funcionário do CEOF. */
    public void funcionarioDoCeof(int usuarioId) {
        jdbc.sql("INSERT INTO atendimento.perfil_usuario (usuario_id, perfil, setor_id) SELECT :id, 'FUNCIONARIO', id "
                + "FROM atendimento.setor WHERE slug = 'ceof' AND ativo ON CONFLICT DO NOTHING")
                .param("id", usuarioId).update();
    }

    /** A pessoa trocou a senha provisória. */
    public void senhaTrocada(int usuarioId) {
        jdbc.sql("UPDATE atendimento.perfil_usuario SET deve_trocar_senha = FALSE WHERE usuario_id = :id")
                .param("id", usuarioId).update();
    }

    /** As agendas de profissionais que este usuário NÃO enxerga (a coordenação as desmarca; por padrão vê todas). */
    public java.util.Set<Integer> agendasOcultas(int usuarioId) {
        return new java.util.HashSet<>(jdbc.sql("SELECT oculto_id FROM atendimento.agenda_oculta WHERE usuario_id = :id")
                .param("id", usuarioId).query(Integer.class).list());
    }
}
