package br.com.penna.web.atendimento.dados;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Os dados de faturamento de quem atende (CNS, CBO, conselho), um registro por conta. */
@SemEscopo("são da conta, não de um setor: quem chama já conferiu se pode ver a pessoa")
public final class DadosProfissionaisRepo {

    /** Textos já limpos; vazio = ainda não informado. */
    public record Dados(String cns, String cpf, String cbo, String conselho, String registro, String registroUf) {

        public static final Dados VAZIO = new Dados("", "", "", "", "", "");

        /** Com os nomes dos campos do formulário. */
        public Map<String, String> campos() {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("cns", cns);
            m.put("cpf", cpf);
            m.put("cbo", cbo);
            m.put("conselho", conselho);
            m.put("registro", registro);
            m.put("registroUf", registroUf);
            return m;
        }
    }

    private final JdbcClient jdbc;

    public DadosProfissionaisRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<Dados> obter(int usuarioId) {
        return jdbc.sql("SELECT * FROM atendimento.dados_profissionais WHERE usuario_id = :u").param("u", usuarioId)
                .query((r, n) -> new Dados(r.getString("cns"), r.getString("cpf"), r.getString("cbo"),
                        r.getString("conselho"), r.getString("registro"), r.getString("registro_uf"))).optional();
    }

    public void gravar(int usuarioId, Dados d, int porId) {
        jdbc.sql("INSERT INTO atendimento.dados_profissionais (usuario_id, cns, cpf, cbo, conselho, registro, registro_uf, "
                + "atualizado_por_id) VALUES (:u, :cns, :cpf, :cbo, :conselho, :registro, :uf, :por) "
                + "ON CONFLICT (usuario_id) DO UPDATE SET cns = EXCLUDED.cns, cpf = EXCLUDED.cpf, cbo = EXCLUDED.cbo, "
                + "conselho = EXCLUDED.conselho, registro = EXCLUDED.registro, registro_uf = EXCLUDED.registro_uf, "
                + "atualizado_por_id = EXCLUDED.atualizado_por_id, atualizado_em = now()")
                .param("u", usuarioId).param("cns", d.cns()).param("cpf", d.cpf()).param("cbo", d.cbo())
                .param("conselho", d.conselho()).param("registro", d.registro()).param("uf", d.registroUf())
                .param("por", porId).update();
    }

    /** As contas que já têm o mínimo que o BPA exige de quem atende: CNS e CBO. */
    public Set<Integer> prontos() {
        return new HashSet<>(jdbc.sql("SELECT usuario_id FROM atendimento.dados_profissionais WHERE cns <> '' AND cbo <> ''")
                .query(Integer.class).list());
    }
}
