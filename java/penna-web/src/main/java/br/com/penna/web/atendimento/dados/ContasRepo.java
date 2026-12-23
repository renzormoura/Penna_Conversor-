package br.com.penna.web.atendimento.dados;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Todas as contas do sistema, com o tipo e o setor de cada uma, para o cadastro de usuários e a auditoria. */
@SemEscopo("contas do sistema inteiro: só quem vê todos os setores chega aqui")
public final class ContasRepo {

    /** Uma conta. {@code tipo}: ADMINISTRADOR, FATURAMENTO, MASTER, COORDENACAO ou FUNCIONARIO. */
    public record Conta(int id, String login, String nome, String tipo, String setor, boolean ativo) {

        public String rotulo() {
            return switch (tipo) {
                case "ADMINISTRADOR" -> "Administrador";
                case "FATURAMENTO" -> "Faturamento";
                case "MASTER" -> "Master";
                case "COORDENACAO" -> "Coordenação";
                default -> "Funcionário";
            };
        }
    }

    private static final String TODAS = "SELECT * FROM (SELECT u.id, u.login, u.nome, u.ativo, "
            + "CASE WHEN o.usuario_id IS NOT NULL THEN 'ADMINISTRADOR' WHEN u.perfil = 'master' THEN 'MASTER' "
            + "WHEN p.perfil IN ('COORDENACAO', 'FUNCIONARIO') THEN p.perfil "
            + "WHEN u.perfil IN ('analista', 'administrador') OR p.perfil = 'ADMINISTRADOR' THEN 'FATURAMENTO' "
            + "ELSE 'FUNCIONARIO' END AS tipo, "
            + "COALESCE(s.nome, CASE WHEN u.perfil = 'digitador' AND p.usuario_id IS NULL THEN 'CEOF' ELSE '' END) "
            + "AS setor, o.usuario_id IS NOT NULL AS oculto FROM public.usuario u "
            + "LEFT JOIN atendimento.perfil_usuario p ON p.usuario_id = u.id "
            + "LEFT JOIN atendimento.setor s ON s.id = p.setor_id "
            + "LEFT JOIN atendimento.usuario_oculto o ON o.usuario_id = u.id) c WHERE (:ocultas OR NOT c.oculto)";

    private final JdbcClient jdbc;

    public ContasRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Conta linha(java.sql.ResultSet r, int n) throws java.sql.SQLException {
        return new Conta(r.getInt("id"), r.getString("login"), r.getString("nome"), r.getString("tipo"),
                r.getString("setor"), r.getInt("ativo") != 0);
    }

    public List<Conta> listar(boolean comOcultas) {
        return jdbc.sql(TODAS + " ORDER BY c.ativo DESC, c.nome").param("ocultas", comOcultas)
                .query(ContasRepo::linha).list();
    }

    public Optional<Conta> obter(int id, boolean comOcultas) {
        return jdbc.sql(TODAS + " AND c.id = :id").param("ocultas", comOcultas).param("id", id)
                .query(ContasRepo::linha).optional();
    }
}
