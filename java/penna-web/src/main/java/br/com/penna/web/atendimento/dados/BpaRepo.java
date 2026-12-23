package br.com.penna.web.atendimento.dados;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Tudo que o BPA individualizado lê e grava: os códigos do setor, os dados do paciente e as remessas. */
public final class BpaRepo {

    /** Os campos do BPA no formulário do paciente, com o mesmo nome da coluna. */
    public static final List<String> CAMPOS_DO_PACIENTE = List.of("raca", "etnia", "nacionalidade", "cep", "cod_logradouro",
            "complemento", "municipio_ibge", "situacao_rua", "sem_cpf");

    /** O cabeçalho do arquivo. */
    public record Orgao(String nome, String sigla, String cnpj, String destino, String indicador,
            String municipioIbge) {
        public static final Orgao VAZIO = new Orgao("", "", "", "", "M", "");
    }

    /** Os códigos de um tratamento. */
    public record Tratamento(int id, String nome, String procedimento, String servico, String classificacao, String cid) {
    }

    /** O CID de uma indicação. */
    public record Indicacao(int id, String nome, String cid) {
    }

    /** Um "Atendido" com tudo que o BPA precisa; o que o setor não tem vem do banco de pacientes do Penna. */
    public record Atendido(int id, LocalDateTime inicio, int pacienteId, String paciente, LocalDate nascimento, String sexo,
            String cpf, String cns, String telefone, String endereco, String bairro, Map<String, String> bpa,
            String tratamento, String procedimento, String servico, String classificacao, String cid,
            Integer profissionalId, String profissional, String profissionalCns, String profissionalCbo, Integer remessaId,
            String recusa) {
    }

    /** Um arquivo gerado. */
    public record Remessa(int id, String cnes, String competencia, String apresentacao, String sigtap, int linhas,
            int folhaInicial, int folhaFinal, int controle, LocalDateTime geradaEm, String geradaPor, boolean desfeita,
            String parte, int recusadas) {
    }

    /** De onde saiu uma linha do arquivo: um atendimento da agenda ou uma linha digitada. */
    public record Origem(int folha, int sequencia, Integer atendimentoId, Integer lancamentoId, String recusa) {
    }

    /** O que gravar de uma remessa nova. */
    public record NovaRemessa(String cnes, String competencia, String apresentacao, String sigtap, int linhas,
            int folhaInicial, int folhaFinal, int controle, byte[] arquivo, String parte) {
    }

    /** O cadastro do Penna da mesma pessoa. Pelo CNS só vale se o CPF não disser que é outra. */
    private static final String NO_BANCO = "LEFT JOIN LATERAL (SELECT x.* FROM public.paciente x WHERE (p.cpf IS NOT NULL "
            + "AND x.cpf = p.cpf) OR (p.cns IS NOT NULL AND x.cns = p.cns AND (p.cpf IS NULL OR COALESCE(x.cpf, '') = '')) "
            + "ORDER BY (x.cpf IS NOT NULL AND x.cpf = p.cpf) DESC NULLS LAST, x.atualizado_em DESC LIMIT 1) pub ON TRUE ";

    private static final String DO_ATENDIMENTO = "FROM atendimento.atendimento a "
            + "JOIN atendimento.tratamento t ON t.id = a.tratamento_id "
            + "JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
            + "JOIN atendimento.paciente p ON p.id = e.paciente_id "
            + "JOIN atendimento.tipo_tratamento tt ON tt.id = t.tipo_id ";

    private final JdbcClient jdbc;

    public BpaRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------------ códigos

    public String cnes(Escopo escopo) {
        return jdbc.sql("SELECT cnes FROM atendimento.setor WHERE id = :s").param("s", escopo.exigirSetor())
                .query(String.class).single();
    }

    public void gravarCnes(Escopo escopo, String cnes) {
        jdbc.sql("UPDATE atendimento.setor SET cnes = :c WHERE id = :s").param("c", cnes).param("s", escopo.exigirSetor())
                .update();
    }

    /** O órgão é um só para todos os setores; o escopo está aqui pela regra dos repositórios. */
    public Orgao orgao(Escopo escopo) {
        return jdbc.sql("SELECT nome, sigla, cnpj, destino, indicador, municipio_ibge "
                + "FROM atendimento.bpa_orgao WHERE id = 1")
                .query((r, n) -> new Orgao(r.getString(1), r.getString(2), r.getString(3), r.getString(4), r.getString(5),
                        r.getString(6))).optional().orElse(Orgao.VAZIO);
    }

    public void gravarOrgao(Escopo escopo, Orgao o) {
        jdbc.sql("INSERT INTO atendimento.bpa_orgao (id, nome, sigla, cnpj, destino, indicador, municipio_ibge) VALUES (1, :n, :s, :c, :d, :i, :m) "
                + "ON CONFLICT (id) DO UPDATE SET nome = EXCLUDED.nome, sigla = EXCLUDED.sigla, cnpj = EXCLUDED.cnpj, "
                + "destino = EXCLUDED.destino, indicador = EXCLUDED.indicador, municipio_ibge = EXCLUDED.municipio_ibge")
                .param("m", o.municipioIbge()).param("n", o.nome()).param("s", o.sigla())
                .param("c", o.cnpj()).param("d", o.destino()).param("i", o.indicador()).update();
    }

    public List<Tratamento> tratamentos(Escopo escopo) {
        return tratamentos(escopo, true);
    }

    public List<Tratamento> tratamentos(Escopo escopo, boolean soAtivos) {
        return escopo.aplicar(jdbc.sql("SELECT id, nome, bpa_procedimento, bpa_servico, bpa_classificacao, bpa_cid "
                + "FROM atendimento.tipo_tratamento WHERE " + (soAtivos ? "ativo AND " : "") + escopo.condicao("setor_id") + " ORDER BY ordem, nome"))
                .query((r, n) -> new Tratamento(r.getInt(1), r.getString(2), r.getString(3), r.getString(4), r.getString(5),
                        r.getString(6))).list();
    }

    public void gravarTratamento(Escopo escopo, Tratamento t) {
        escopo.aplicar(jdbc.sql("UPDATE atendimento.tipo_tratamento SET bpa_procedimento = :p, bpa_servico = :sv, "
                + "bpa_classificacao = :cl, bpa_cid = :cid WHERE id = :id AND " + escopo.condicao("setor_id"))
                .param("p", t.procedimento()).param("sv", t.servico()).param("cl", t.classificacao()).param("cid", t.cid())
                .param("id", t.id())).update();
    }

    public List<Indicacao> indicacoes(Escopo escopo) {
        return escopo.aplicar(jdbc.sql("SELECT id, nome, cid FROM atendimento.diagnostico WHERE ativo AND "
                + escopo.condicao("setor_id") + " ORDER BY nome"))
                .query((r, n) -> new Indicacao(r.getInt(1), r.getString(2), r.getString(3))).list();
    }

    public void gravarIndicacao(Escopo escopo, int id, String cid) {
        escopo.aplicar(jdbc.sql("UPDATE atendimento.diagnostico SET cid = :c WHERE id = :id AND " + escopo.condicao("setor_id"))
                .param("c", cid).param("id", id)).update();
    }

    // ------------------------------------------------------------------ paciente

    public Map<String, String> dadosDoPaciente(Escopo escopo, int pacienteId) {
        return escopo.aplicar(jdbc.sql("SELECT b.* FROM atendimento.paciente_bpa b JOIN atendimento.paciente p "
                + "ON p.id = b.paciente_id WHERE b.paciente_id = :id AND " + escopo.condicao("p.setor_id")).param("id", pacienteId))
                .query((r, n) -> {
                    Map<String, String> m = new LinkedHashMap<>();
                    for (String c : CAMPOS_DO_PACIENTE) {
                        m.put(c, r.getString(c));
                    }
                    return m;
                }).optional().orElse(Map.of());
    }

    /**
     * O cadastro do Penna de quem tem este CPF (ou, sem CPF, este CNS), com os nomes dos campos do formulário do paciente;
     * vazio se não há. Só por documento inteiro, nunca por nome.
     */
    public Map<String, String> doBanco(Escopo escopo, String cpf, String cns) {
        boolean porCpf = cpf != null && cpf.length() == 11;
        if (!escopo.veTudo() && escopo.setorId().isEmpty() || !porCpf && (cns == null || cns.length() != 15)) {
            return Map.of();
        }
        return jdbc.sql("SELECT * FROM public.paciente WHERE " + (porCpf ? "cpf" : "cns") + " = :d "
                + "ORDER BY atualizado_em DESC LIMIT 1").param("d", porCpf ? cpf : cns).query((r, n) -> {
                    Map<String, String> m = new LinkedHashMap<>();
                    m.put("nome", texto(r, "nome"));
                    String nasc = texto(r, "nascimento");
                    m.put("data_nascimento", nasc.matches("\\d{8}")
                            ? nasc.substring(0, 4) + "-" + nasc.substring(4, 6) + "-" + nasc.substring(6) : "");
                    m.put("sexo", texto(r, "sexo"));
                    m.put("cpf", texto(r, "cpf"));
                    m.put("cns", texto(r, "cns"));
                    m.put("nome_mae", texto(r, "mae"));
                    m.put("telefone", texto(r, "telefone"));
                    String numero = texto(r, "numero");
                    m.put("endereco", texto(r, "logradouro") + (numero.isEmpty() ? "" : ", " + numero));
                    m.put("bairro", texto(r, "bairro"));
                    m.put("responsavel_nome", texto(r, "responsavel"));
                    for (String c : CAMPOS_DO_PACIENTE) {
                        if (!"sem_cpf".equals(c)) {
                            m.put(c, texto(r, c));
                        }
                    }
                    m.values().removeIf(String::isEmpty);
                    return m;
                }).optional().orElse(Map.of());
    }

    public void gravarDadosDoPaciente(Escopo escopo, int pacienteId, Map<String, String> dados) {
        String colunas = String.join(", ", CAMPOS_DO_PACIENTE);
        JdbcClient.StatementSpec c = jdbc.sql("INSERT INTO atendimento.paciente_bpa (paciente_id, " + colunas + ") SELECT p.id, :"
                + String.join(", :", CAMPOS_DO_PACIENTE) + " FROM atendimento.paciente p WHERE p.id = :id AND "
                + escopo.condicao("p.setor_id") + " ON CONFLICT (paciente_id) DO UPDATE SET "
                + String.join(", ", CAMPOS_DO_PACIENTE.stream().map(x -> x + " = EXCLUDED." + x).toList())).param("id", pacienteId);
        for (String campo : CAMPOS_DO_PACIENTE) {
            c = c.param(campo, dados.getOrDefault(campo, ""));
        }
        escopo.aplicar(c).update();
    }

    // ------------------------------------------------------------------ atendimentos

    private static String ou(java.sql.ResultSet r, String nosso, String doBanco) throws java.sql.SQLException {
        String a = r.getString(nosso);
        String b = a == null || a.isBlank() ? r.getString(doBanco) : a;
        return b == null ? "" : b.strip();
    }

    private static String texto(java.sql.ResultSet r, String coluna) throws java.sql.SQLException {
        String v = r.getString(coluna);
        return v == null ? "" : v.strip();
    }

    /** Os "Atendido" do período, por profissional e data, com a remessa em que cada um já foi (se foi). */
    public List<Atendido> atendidos(Escopo escopo, LocalDate de, LocalDate ate) {
        StringBuilder campos = new StringBuilder();
        for (String c : CAMPOS_DO_PACIENTE) {
            campos.append(", b.").append(c).append(" AS b_").append(c).append(", ")
                    .append("sem_cpf".equals(c) ? "''" : "pub." + c).append(" AS pub_").append(c);
        }
        String sql = "SELECT a.id, a.inicio, a.bpa_remessa_id, a.bpa_recusa, p.id AS paciente_id, p.nome, p.data_nascimento, p.sexo, p.cpf, "
                + "pub.cpf AS pub_cpf, p.cns, pub.cns AS pub_cns, p.telefone, pub.telefone AS pub_telefone, p.endereco, "
                + "CASE WHEN COALESCE(pub.logradouro, '') = '' THEN '' WHEN pub.numero = '' THEN pub.logradouro "
                + "ELSE pub.logradouro || ', ' || pub.numero END AS pub_endereco, ba.nome AS bairro, pub.bairro AS pub_bairro"
                + campos + ", tt.nome AS tratamento, tt.bpa_procedimento, tt.bpa_servico, tt.bpa_classificacao, "
                + "COALESCE(NULLIF(dg.cid, ''), tt.bpa_cid) AS cid, u.id AS prof_id, u.nome AS prof_nome, dp.cns AS prof_cns, "
                + "dp.cbo AS prof_cbo " + DO_ATENDIMENTO + "LEFT JOIN atendimento.bairro ba ON ba.id = p.bairro_id "
                + "LEFT JOIN atendimento.diagnostico dg ON dg.id = e.diagnostico_id "
                + "LEFT JOIN atendimento.paciente_bpa b ON b.paciente_id = p.id "
                + "LEFT JOIN public.usuario u ON u.id = a.profissional_id "
                + "LEFT JOIN atendimento.dados_profissionais dp ON dp.usuario_id = a.profissional_id " + NO_BANCO
                + "WHERE a.resultado = 'ATENDIDO' AND (a.bpa_remessa_id IS NOT NULL OR NOT p.arquivado) AND a.inicio >= :de "
                + "AND a.inicio < :ate AND " + escopo.condicao("p.setor_id")
                + " ORDER BY u.nome NULLS LAST, u.id, a.inicio, p.nome_norm, a.id";
        return escopo.aplicar(jdbc.sql(sql).param("de", de.atStartOfDay()).param("ate", ate.atStartOfDay())).query((r, n) -> {
            Map<String, String> bpa = new HashMap<>();
            for (String c : CAMPOS_DO_PACIENTE) {
                bpa.put(c, ou(r, "b_" + c, "pub_" + c));
            }
            return new Atendido(r.getInt("id"), r.getObject("inicio", LocalDateTime.class), r.getInt("paciente_id"),
                    r.getString("nome"), r.getObject("data_nascimento", LocalDate.class), texto(r, "sexo"),
                    ou(r, "cpf", "pub_cpf"), ou(r, "cns", "pub_cns"), ou(r, "telefone", "pub_telefone"),
                    ou(r, "endereco", "pub_endereco"), ou(r, "bairro", "pub_bairro"), bpa, r.getString("tratamento"),
                    texto(r, "bpa_procedimento"), texto(r, "bpa_servico"), texto(r, "bpa_classificacao"), texto(r, "cid"),
                    (Integer) r.getObject("prof_id"), texto(r, "prof_nome"), texto(r, "prof_cns"), texto(r, "prof_cbo"),
                    (Integer) r.getObject("bpa_remessa_id"), texto(r, "bpa_recusa"));
        }).list();
    }

    // ------------------------------------------------------------------ remessas

    /** A última folha usada na competência, em qualquer unidade: folha repetida no mesmo CNES é recusada. */
    public int ultimaFolha(Escopo escopo, String competencia) {
        return jdbc.sql("SELECT COALESCE(MAX(folha_final), 0) FROM atendimento.bpa_remessa WHERE "
                + "competencia = :m AND desfeita_em IS NULL").param("m", competencia)
                .query(Integer.class).single();
    }

    public int criarRemessa(Escopo escopo, NovaRemessa r, int usuarioId, LocalDateTime quando) {
        return jdbc.sql("INSERT INTO atendimento.bpa_remessa (setor_id, cnes, competencia, apresentacao, sigtap, linhas, "
                + "folha_inicial, folha_final, controle, arquivo, parte, gerada_em, gerada_por_id) VALUES (:s, :c, :m, :ap, :sg, :l, "
                + ":fi, :ff, :ct, :arq, :pt, :q, :u) RETURNING id").param("s", escopo.exigirSetor()).param("c", r.cnes())
                .param("m", r.competencia()).param("ap", r.apresentacao()).param("sg", r.sigtap()).param("l", r.linhas())
                .param("fi", r.folhaInicial()).param("ff", r.folhaFinal()).param("ct", r.controle()).param("arq", r.arquivo())
                .param("pt", r.parte())
                .param("q", quando).param("u", usuarioId).query(Integer.class).single();
    }

    /** Prende os atendimentos ainda soltos; devolve quantos prendeu. */
    public int prender(Escopo escopo, int remessaId, List<Integer> atendimentos) {
        return atendimentos.isEmpty() ? 0 : jdbc.sql("UPDATE atendimento.atendimento SET bpa_remessa_id = :r WHERE id IN (:ids) "
                + "AND bpa_remessa_id IS NULL AND resultado = 'ATENDIDO' AND EXISTS (SELECT 1 FROM "
                + "atendimento.bpa_remessa x WHERE x.id = :r AND x.setor_id = :s)").param("r", remessaId)
                .param("ids", atendimentos).param("s", escopo.exigirSetor()).update();
    }

    private static final String REMESSAS = "SELECT x.*, COALESCE(u.nome, '') AS por, (SELECT COUNT(DISTINCT (l.folha, l.sequencia)) "
            + "FROM atendimento.bpa_linha l WHERE l.remessa_id = x.id AND l.recusa <> '') AS recusadas "
            + "FROM atendimento.bpa_remessa x LEFT JOIN public.usuario u ON u.id = x.gerada_por_id WHERE ";

    public List<Remessa> remessas(Escopo escopo, String competencia) {
        return escopo.aplicar(jdbc.sql(REMESSAS + "x.competencia = :m AND " + escopo.condicao("x.setor_id") + " ORDER BY x.id DESC")
                .param("m", competencia)).query((r, n) -> remessa(r)).list();
    }

    public Optional<Remessa> remessa(Escopo escopo, int id) {
        return escopo.aplicar(jdbc.sql(REMESSAS + "x.id = :id AND " + escopo.condicao("x.setor_id")).param("id", id))
                .query((r, n) -> remessa(r)).optional();
    }

    private static Remessa remessa(java.sql.ResultSet r) throws java.sql.SQLException {
        return new Remessa(r.getInt("id"), r.getString("cnes"), r.getString("competencia"),
                        r.getString("apresentacao"), r.getString("sigtap"), r.getInt("linhas"), r.getInt("folha_inicial"),
                        r.getInt("folha_final"), r.getInt("controle"), r.getObject("gerada_em", LocalDateTime.class),
                        r.getString("por"), r.getObject("desfeita_em") != null, r.getString("parte"), r.getInt("recusadas"));
    }

    // ------------------------------------------------------------------ linhas do arquivo e recusas do SIA

    public void gravarOrigens(Escopo escopo, int remessaId, List<Origem> origens) {
        for (Origem o : origens) {
            escopo.aplicar(jdbc.sql("INSERT INTO atendimento.bpa_linha (remessa_id, folha, sequencia, atendimento_id, lancamento_id) "
                    + "SELECT x.id, :f, :q, :a, :l FROM atendimento.bpa_remessa x WHERE x.id = :r AND " + escopo.condicao("x.setor_id"))
                    .param("f", o.folha()).param("q", o.sequencia()).param("a", o.atendimentoId(), java.sql.Types.INTEGER)
                    .param("l", o.lancamentoId(), java.sql.Types.INTEGER).param("r", remessaId)).update();
        }
    }

    public List<Origem> origens(Escopo escopo, int remessaId) {
        return escopo.aplicar(jdbc.sql("SELECT l.* FROM atendimento.bpa_linha l JOIN atendimento.bpa_remessa x ON x.id = l.remessa_id "
                + "WHERE x.id = :r AND " + escopo.condicao("x.setor_id") + " ORDER BY l.folha, l.sequencia, l.id").param("r", remessaId))
                .query((r, n) -> new Origem(r.getInt("folha"), r.getInt("sequencia"), (Integer) r.getObject("atendimento_id"),
                        (Integer) r.getObject("lancamento_id"), r.getString("recusa"))).list();
    }

    /** O SIA recusou a linha: guarda o motivo e solta o que estava nela. Devolve se havia o que recusar. */
    public boolean recusar(Escopo escopo, int remessaId, int folha, int sequencia, String motivo) {
        List<Origem> linha = origens(escopo, remessaId).stream()
                .filter(o -> o.folha() == folha && o.sequencia() == sequencia && o.recusa().isEmpty()).toList();
        if (linha.isEmpty()) {
            return false;
        }
        jdbc.sql("UPDATE atendimento.bpa_linha SET recusa = :m WHERE remessa_id = :r AND folha = :f AND sequencia = :q")
                .param("m", motivo).param("r", remessaId).param("f", folha).param("q", sequencia).update();
        for (Origem o : linha) {
            jdbc.sql("UPDATE atendimento.atendimento SET bpa_remessa_id = NULL, bpa_recusa = :m WHERE id = :i AND bpa_remessa_id = :r")
                    .param("m", motivo).param("i", o.atendimentoId(), java.sql.Types.INTEGER).param("r", remessaId).update();
            jdbc.sql("UPDATE atendimento.bpa_lancamento SET bpa_remessa_id = NULL, recusa = :m WHERE id = :i AND bpa_remessa_id = :r")
                    .param("m", motivo).param("i", o.lancamentoId(), java.sql.Types.INTEGER).param("r", remessaId).update();
        }
        return true;
    }

    /** "Já corrigi": a recusa deixa de segurar a produção. */
    public boolean corrigido(Escopo escopo, Integer atendimentoId, Integer lancamentoId) {
        return atendimentoId != null
                ? escopo.aplicar(jdbc.sql("UPDATE atendimento.atendimento a SET bpa_recusa = '' FROM atendimento.tratamento t "
                        + "JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id JOIN atendimento.paciente p "
                        + "ON p.id = e.paciente_id WHERE t.id = a.tratamento_id AND a.id = :i AND " + escopo.condicao("p.setor_id"))
                        .param("i", atendimentoId)).update() > 0
                : escopo.aplicar(jdbc.sql("UPDATE atendimento.bpa_lancamento SET recusa = '' WHERE id = :i AND "
                        + escopo.condicao("setor_id")).param("i", lancamentoId, java.sql.Types.INTEGER)).update() > 0;
    }

    /** O mesmo que {@link #prender}, para as linhas digitadas. */
    public int prenderLancamentos(Escopo escopo, int remessaId, List<Integer> lancamentos) {
        return lancamentos.isEmpty() ? 0 : jdbc.sql("UPDATE atendimento.bpa_lancamento SET bpa_remessa_id = :r WHERE id IN (:ids) "
                + "AND bpa_remessa_id IS NULL AND setor_id = :s").param("r", remessaId).param("ids", lancamentos)
                .param("s", escopo.exigirSetor()).update();
    }

    /** O arquivo de uma remessa que vale (desfeita não se baixa mais). */
    public Optional<byte[]> arquivo(Escopo escopo, int id) {
        return escopo.aplicar(jdbc.sql("SELECT arquivo FROM atendimento.bpa_remessa WHERE id = :id AND desfeita_em IS NULL AND "
                + escopo.condicao("setor_id")).param("id", id)).query((r, n) -> r.getBytes(1)).optional();
    }

    /** Solta os atendimentos e marca a remessa; falso se ela não existe ou já foi desfeita. */
    public boolean desfazer(Escopo escopo, int id, int usuarioId, LocalDateTime quando) {
        int n = escopo.aplicar(jdbc.sql("UPDATE atendimento.bpa_remessa SET desfeita_em = :q, desfeita_por_id = :u "
                + "WHERE id = :id AND desfeita_em IS NULL AND " + escopo.condicao("setor_id")).param("q", quando)
                .param("u", usuarioId).param("id", id)).update();
        if (n > 0) {
            jdbc.sql("UPDATE atendimento.atendimento SET bpa_remessa_id = NULL WHERE bpa_remessa_id = :id").param("id", id).update();
            jdbc.sql("UPDATE atendimento.bpa_lancamento SET bpa_remessa_id = NULL WHERE bpa_remessa_id = :id").param("id", id).update();
        }
        return n > 0;
    }
}
