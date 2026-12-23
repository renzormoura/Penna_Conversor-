package br.com.penna.web.atendimento.dados;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/** As linhas de BPA digitadas ou importadas (sem agenda), com os nomes dos campos do layout. */
public final class LancamentosRepo {

    /** As colunas que a tela e o arquivo preenchem. São também os nomes dos campos de toda a produção do BPA. */
    public static final List<String> CAMPOS = List.of("instrumento", "competencia", "cnes", "procedimento", "cbo", "quantidade",
            "idade", "prof_cns", "prof_nome", "dia", "servico", "classificacao", "cid", "carater", "autorizacao", "ine", "cnpj",
            "nome", "nascimento", "sexo", "cpf", "cns", "nacionalidade", "raca", "etnia", "cep", "cod_logradouro", "endereco",
            "numero", "complemento", "bairro", "municipio_ibge", "telefone", "email", "situacao_rua", "sem_cpf");

    /** Os campos que identificam o paciente: voltam sozinhos quando ele aparece de novo. */
    public static final List<String> DO_PACIENTE = List.of("nome", "nascimento", "sexo", "cpf", "cns", "nacionalidade", "raca",
            "etnia", "cep", "cod_logradouro", "endereco", "numero", "complemento", "bairro", "municipio_ibge", "telefone", "email",
            "situacao_rua", "sem_cpf");

    public record Lancamento(int id, Map<String, String> campos, String origem, String folhaOrigem, String recusa,
            Integer remessaId) {
    }

    private final JdbcClient jdbc;

    public LancamentosRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Lancamento ler(java.sql.ResultSet r) throws java.sql.SQLException {
        Map<String, String> m = new LinkedHashMap<>();
        for (String c : CAMPOS) {
            m.put(c, r.getString(c));
        }
        return new Lancamento(r.getInt("id"), m, r.getString("origem"), r.getString("folha_origem"), r.getString("recusa"),
                (Integer) r.getObject("bpa_remessa_id"));
    }

    public List<Lancamento> doMes(Escopo escopo, String competencia) {
        return escopo.aplicar(jdbc.sql("SELECT * FROM atendimento.bpa_lancamento WHERE competencia = :m AND "
                + escopo.condicao("setor_id") + " ORDER BY id").param("m", competencia)).query((r, n) -> ler(r)).list();
    }

    public Optional<Lancamento> porId(Escopo escopo, int id) {
        return escopo.aplicar(jdbc.sql("SELECT * FROM atendimento.bpa_lancamento WHERE id = :id AND "
                + escopo.condicao("setor_id")).param("id", id)).query((r, n) -> ler(r)).optional();
    }

    private static JdbcClient.StatementSpec campos(JdbcClient.StatementSpec c, Map<String, String> v) {
        for (String campo : CAMPOS) {
            c = c.param(campo, v.getOrDefault(campo, ""));
        }
        return c;
    }

    public int criar(Escopo escopo, Map<String, String> v, String origem, String folhaOrigem, int usuarioId, LocalDateTime quando) {
        return campos(jdbc.sql("INSERT INTO atendimento.bpa_lancamento (setor_id, origem, folha_origem, criado_em, criado_por_id, "
                + String.join(", ", CAMPOS) + ") VALUES (:s_, :o_, :f_, :q_, :u_, :" + String.join(", :", CAMPOS) + ") RETURNING id"), v)
                .param("s_", escopo.exigirSetor()).param("o_", origem).param("f_", folhaOrigem).param("q_", quando)
                .param("u_", usuarioId).query(Integer.class).single();
    }

    /** Regrava uma linha que ainda não está em arquivo; quem corrige também dá baixa na recusa do SIA. */
    public boolean alterar(Escopo escopo, int id, Map<String, String> v) {
        return escopo.aplicar(campos(jdbc.sql("UPDATE atendimento.bpa_lancamento SET recusa = '', "
                + String.join(", ", CAMPOS.stream().map(c -> c + " = :" + c).toList())
                + " WHERE id = :id_ AND bpa_remessa_id IS NULL AND " + escopo.condicao("setor_id")), v).param("id_", id)).update() > 0;
    }

    /** Apaga as linhas que ainda não estão em arquivo; devolve quantas. */
    public int excluir(Escopo escopo, Collection<Integer> ids) {
        return ids.isEmpty() ? 0 : escopo.aplicar(jdbc.sql("DELETE FROM atendimento.bpa_lancamento WHERE id IN (:ids) "
                + "AND bpa_remessa_id IS NULL AND " + escopo.condicao("setor_id")).param("ids", new ArrayList<>(ids))).update();
    }

    /** O paciente da digitação mais recente com este documento; vazio se não há. */
    public Map<String, String> ultimoPaciente(Escopo escopo, String cpf, String cns) {
        boolean porCpf = cpf.length() == 11;
        if (!porCpf && cns.length() != 15) {
            return Map.of();
        }
        return escopo.aplicar(jdbc.sql("SELECT * FROM atendimento.bpa_lancamento WHERE " + (porCpf ? "cpf" : "cns")
                + " = :d AND nome <> '' AND " + escopo.condicao("setor_id") + " ORDER BY id DESC LIMIT 1")
                .param("d", porCpf ? cpf : cns)).query((r, n) -> {
                    Map<String, String> m = new LinkedHashMap<>(ler(r).campos());
                    m.keySet().retainAll(DO_PACIENTE);
                    m.values().removeIf(String::isEmpty);
                    return m;
                }).optional().orElse(Map.of());
    }

    /** Nome e CBO do profissional na digitação mais recente com este Cartão SUS. */
    public Map<String, String> ultimoProfissional(Escopo escopo, String cns) {
        return escopo.aplicar(jdbc.sql("SELECT prof_nome, cbo FROM atendimento.bpa_lancamento WHERE prof_cns = :c AND prof_nome <> '' "
                + "AND " + escopo.condicao("setor_id") + " ORDER BY id DESC LIMIT 1").param("c", cns))
                .query((r, n) -> Map.of("prof_nome", r.getString(1), "cbo", r.getString(2))).optional().orElse(Map.of());
    }
}
