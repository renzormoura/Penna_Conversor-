package br.com.penna.web.atendimento.dados;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Encaminhamentos, os tratamentos pedidos neles e a fila de cada tratamento. */
public final class EncaminhamentosRepo {

    /** Alguém na fila de um tratamento. */
    public record NaFila(int tratamentoId, int pacienteId, String paciente, String prioridade, LocalDate entradaNaFila,
            String telefone, String diagnostico) {

        /** Construtor curto (sem telefone e diagnóstico). */
        public NaFila(int tratamentoId, int pacienteId, String paciente, String prioridade, LocalDate entradaNaFila) {
            this(tratamentoId, pacienteId, paciente, prioridade, entradaNaFila, "", "");
        }
    }

    /** Os dados do encaminhamento que a tela pede. */
    public record Dados(String prioridade, LocalDate dataEntrega, LocalDate dataPedido, Integer unidadeId, String medico,
            Integer diagnosticoId, String complemento, String regiao, String lado, String observacao) {

        /** O mínimo: prioridade e data de entrega. */
        public static Dados basico(String prioridade, LocalDate dataEntrega) {
            return new Dados(prioridade, dataEntrega, null, null, "", null, "", "", "", "");
        }
    }

    /** Um tratamento de um encaminhamento do paciente. */
    public record TratamentoDoPaciente(int id, int tipoId, String tipo, String cor, String situacao, LocalDate entrada,
            LocalDate primeiroAtendimento, LocalDate saida, String motivoSaida) {
    }

    /** Um encaminhamento do paciente, com os seus tratamentos. */
    public record EncaminhamentoDoPaciente(int id, LocalDate dataEntrega, String prioridade, String diagnostico,
            String unidade, String medico, String complemento, String observacao, boolean temAnexo,
            List<TratamentoDoPaciente> tratamentos) {
    }

    /** O estado de um tratamento, para as ações sobre ele. */
    public record Tratamento(int id, int encaminhamentoId, int pacienteId, int tipoId, String tipo, String situacao,
            String prioridade, LocalDate primeiroAtendimento) {
    }

    /** Quantos aguardam em um tipo e a espera média (dias) de quem foi atendido na janela recente. */
    public record ResumoDoTipo(int tipoId, int naFila, Integer esperaMediaDias) {
    }

    /** Um tratamento ainda em andamento de um paciente, para escolher na hora de agendar. */
    public record Ativo(int tratamentoId, int pacienteId, String paciente, String tipo, String situacao) {
    }

    private final JdbcClient jdbc;

    public EncaminhamentosRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** O mínimo (prioridade e data de entrega). */
    public int criar(Escopo escopo, int pacienteId, String prioridade, LocalDate dataEntrega, List<Integer> tipos,
            Integer usuarioId) {
        return criar(escopo, pacienteId, Dados.basico(prioridade, dataEntrega), tipos, usuarioId);
    }

    /**
     * Cria o encaminhamento do paciente e um tratamento "Aguardando" para cada tipo pedido. Deve rodar dentro de uma
     * transação (os passos valem juntos ou nenhum). Falha com {@link NaoEncontrado} se o paciente não é do escopo ou se
     * algum tipo é de outro setor (um paciente nunca entra na fila de um tratamento de outro setor).
     */
    public int criar(Escopo escopo, int pacienteId, Dados d, List<Integer> tipos, Integer usuarioId) {
        int setorDoPaciente = escopo.aplicar(jdbc.sql("SELECT setor_id FROM atendimento.paciente WHERE id = :id AND "
                + escopo.condicao("setor_id")).param("id", pacienteId)).query(Integer.class).optional()
                .orElseThrow(() -> new NaoEncontrado("Paciente"));
        int validos = jdbc.sql("SELECT count(*) FROM atendimento.tipo_tratamento WHERE setor_id = :setor AND id IN (:tipos)")
                .param("setor", setorDoPaciente).param("tipos", tipos).query(Integer.class).single();
        if (tipos.isEmpty() || validos != tipos.stream().distinct().count()) {
            throw new NaoEncontrado("Tratamento");
        }
        if (d.unidadeId() != null) {
            exigirDoSetor("unidade_origem", d.unidadeId(), setorDoPaciente, "Unidade de origem");
        }
        if (d.diagnosticoId() != null) {
            exigirDoSetor("diagnostico", d.diagnosticoId(), setorDoPaciente, "Diagnóstico");
        }
        int encaminhamento = jdbc.sql("INSERT INTO atendimento.encaminhamento (paciente_id, prioridade, data_entrega, "
                + "data_pedido, unidade_origem_id, medico_solicitante, diagnostico_id, complemento, regiao, lado, "
                + "observacao, criado_por_id) VALUES (:paciente, :prioridade, :entrega, :pedido, :unidade, :medico, "
                + ":diagnostico, :complemento, :regiao, :lado, :obs, :usuario) RETURNING id")
                .param("paciente", pacienteId).param("prioridade", d.prioridade()).param("entrega", d.dataEntrega())
                .param("pedido", d.dataPedido()).param("unidade", d.unidadeId()).param("medico", d.medico())
                .param("diagnostico", d.diagnosticoId()).param("complemento", d.complemento())
                .param("regiao", d.regiao()).param("lado", d.lado()).param("obs", d.observacao())
                .param("usuario", usuarioId).query(Integer.class).single();
        for (int tipo : tipos.stream().distinct().toList()) {
            jdbc.sql("INSERT INTO atendimento.tratamento (encaminhamento_id, tipo_id, data_entrada_fila) "
                    + "VALUES (:encaminhamento, :tipo, :entrada)").param("encaminhamento", encaminhamento)
                    .param("tipo", tipo).param("entrada", d.dataEntrega()).update();
        }
        return encaminhamento;
    }

    /** Uma lista de apoio só vale se for do mesmo setor do paciente (o nome da tabela vem só do código). */
    private void exigirDoSetor(String tabela, int id, int setor, String o_que) {
        boolean existe = jdbc.sql("SELECT count(*) FROM atendimento." + tabela + " WHERE id = :id AND setor_id = :setor")
                .param("id", id).param("setor", setor).query(Integer.class).single() > 0;
        if (!existe) {
            throw new NaoEncontrado(o_que);
        }
    }

    /** A fila de um tratamento: urgentes primeiro, depois quem espera há mais tempo. */
    public List<NaFila> fila(Escopo escopo, int tipoId) {
        String sql = "SELECT t.id AS tratamento_id, p.id AS paciente_id, p.nome, p.telefone, e.prioridade, "
                + "t.data_entrada_fila, d.nome AS diagnostico "
                + "FROM atendimento.tratamento t JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id "
                + "LEFT JOIN atendimento.diagnostico d ON d.id = e.diagnostico_id "
                + "WHERE t.tipo_id = :tipo AND t.situacao = 'AGUARDANDO' AND NOT p.arquivado AND "
                + escopo.condicao("p.setor_id")
                + " ORDER BY CASE e.prioridade WHEN 'URGENTE' THEN 0 WHEN 'PRIORIDADE' THEN 1 WHEN 'NORMAL' THEN 2 ELSE 3 END, "
                + "t.data_entrada_fila NULLS LAST, t.id";
        return escopo.aplicar(jdbc.sql(sql).param("tipo", tipoId)).query((r, n) -> new NaFila(r.getInt("tratamento_id"),
                r.getInt("paciente_id"), r.getString("nome"), r.getString("prioridade"),
                r.getObject("data_entrada_fila", LocalDate.class), r.getString("telefone"),
                r.getString("diagnostico") == null ? "" : r.getString("diagnostico"))).list();
    }

    /** Para cada tipo do escopo: quantos aguardam e a espera média de quem começou a ser atendido nos últimos 180 dias. */
    public List<ResumoDoTipo> resumoPorTipo(Escopo escopo, LocalDate hoje) {
        String sql = "SELECT tt.id, "
                + "(SELECT count(*) FROM atendimento.tratamento t JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
                + " JOIN atendimento.paciente p ON p.id = e.paciente_id WHERE t.tipo_id = tt.id AND t.situacao = 'AGUARDANDO' "
                + " AND NOT p.arquivado) AS na_fila, "
                + "(SELECT round(avg(t.data_primeiro_atendimento - t.data_entrada_fila)) FROM atendimento.tratamento t "
                + " WHERE t.tipo_id = tt.id AND t.data_entrada_fila IS NOT NULL AND t.data_primeiro_atendimento >= :desde) "
                + " AS espera FROM atendimento.tipo_tratamento tt WHERE tt.ativo AND " + escopo.condicao("tt.setor_id")
                + " ORDER BY tt.ordem, tt.nome";
        return escopo.aplicar(jdbc.sql(sql).param("desde", hoje.minusDays(180))).query((r, n) -> new ResumoDoTipo(
                r.getInt("id"), r.getInt("na_fila"), r.getObject("espera") == null ? null : r.getInt("espera"))).list();
    }

    /** O anexo (foto/PDF) de um encaminhamento: de quem é e o nome guardado ("" = sem anexo). Vazio se não é do escopo. */
    public record Anexo(int pacienteId, String arquivo) {
    }

    public Optional<Anexo> anexo(Escopo escopo, int encaminhamentoId) {
        return escopo.aplicar(jdbc.sql("SELECT e.paciente_id, e.arquivo FROM atendimento.encaminhamento e "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id WHERE e.id = :id AND " + escopo.condicao("p.setor_id"))
                .param("id", encaminhamentoId)).query((r, n) -> new Anexo(r.getInt(1), r.getString(2))).optional();
    }

    public void definirAnexo(Escopo escopo, int encaminhamentoId, String arquivo) {
        escopo.aplicar(jdbc.sql("UPDATE atendimento.encaminhamento SET arquivo = :a WHERE id = :id AND paciente_id IN "
                + "(SELECT p.id FROM atendimento.paciente p WHERE " + escopo.condicao("p.setor_id") + ")")
                .param("a", arquivo).param("id", encaminhamentoId)).update();
    }

    /** Os encaminhamentos do paciente (do mais novo ao mais antigo), cada um com os seus tratamentos. */
    public List<EncaminhamentoDoPaciente> doPaciente(Escopo escopo, int pacienteId) {
        record Cabeca(int id, LocalDate entrega, String prioridade, String diagnostico, String unidade, String medico,
                String complemento, String obs, boolean anexo) {
        }
        List<Cabeca> cabecas = escopo.aplicar(jdbc.sql("SELECT e.id, e.data_entrega, e.prioridade, d.nome AS diagnostico, "
                + "u.nome AS unidade, e.medico_solicitante, e.complemento, e.observacao, e.arquivo <> '' AS anexo FROM atendimento.encaminhamento e "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id "
                + "LEFT JOIN atendimento.diagnostico d ON d.id = e.diagnostico_id "
                + "LEFT JOIN atendimento.unidade_origem u ON u.id = e.unidade_origem_id "
                + "WHERE e.paciente_id = :paciente AND " + escopo.condicao("p.setor_id")
                + " ORDER BY e.data_entrega DESC NULLS LAST, e.id DESC").param("paciente", pacienteId))
                .query((r, n) -> new Cabeca(r.getInt("id"), r.getObject("data_entrega", LocalDate.class),
                        r.getString("prioridade"), r.getString("diagnostico"), r.getString("unidade"),
                        r.getString("medico_solicitante"), r.getString("complemento"), r.getString("observacao"), r.getBoolean("anexo"))).list();
        List<EncaminhamentoDoPaciente> resultado = new ArrayList<>();
        for (Cabeca c : cabecas) {
            List<TratamentoDoPaciente> tratamentos = jdbc.sql("SELECT t.id, t.tipo_id, tt.nome, tt.cor, t.situacao, "
                    + "t.data_entrada_fila, t.data_primeiro_atendimento, t.data_saida, m.nome AS motivo "
                    + "FROM atendimento.tratamento t JOIN atendimento.tipo_tratamento tt ON tt.id = t.tipo_id "
                    + "LEFT JOIN atendimento.motivo_saida m ON m.id = t.motivo_saida_id "
                    + "WHERE t.encaminhamento_id = :enc ORDER BY tt.ordem, tt.nome").param("enc", c.id())
                    .query((r, n) -> new TratamentoDoPaciente(r.getInt("id"), r.getInt("tipo_id"), r.getString("nome"),
                            r.getString("cor"), r.getString("situacao"), r.getObject("data_entrada_fila", LocalDate.class),
                            r.getObject("data_primeiro_atendimento", LocalDate.class),
                            r.getObject("data_saida", LocalDate.class), r.getString("motivo"))).list();
            resultado.add(new EncaminhamentoDoPaciente(c.id(), c.entrega(), c.prioridade(), c.diagnostico(), c.unidade(),
                    c.medico(), c.complemento(), c.obs(), c.anexo(), tratamentos));
        }
        return resultado;
    }

    /** Tratamentos em andamento (aguardando, agendado ou atendido) de pacientes que casam com a busca. */
    public List<Ativo> ativosDe(Escopo escopo, String nomeNormalizado, String digitos, int limite) {
        String sql = "SELECT t.id, p.id AS paciente_id, p.nome, tt.nome AS tipo, t.situacao "
                + "FROM atendimento.tratamento t JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id "
                + "JOIN atendimento.tipo_tratamento tt ON tt.id = t.tipo_id "
                + "WHERE t.situacao IN ('AGUARDANDO', 'AGENDADO', 'ATENDIDO') AND NOT p.arquivado AND "
                + escopo.condicao("p.setor_id") + " AND (p.nome_norm LIKE :nome"
                + (digitos.length() >= 3 ? " OR p.cpf LIKE :digitos OR p.cns LIKE :digitos" : "")
                + ") ORDER BY p.nome_norm, tt.ordem LIMIT :limite";
        JdbcClient.StatementSpec c = jdbc.sql(sql).param("nome", "%" + nomeNormalizado + "%").param("limite", limite);
        if (digitos.length() >= 3) {
            c = c.param("digitos", "%" + digitos + "%");
        }
        return escopo.aplicar(c).query((r, n) -> new Ativo(r.getInt("id"), r.getInt("paciente_id"), r.getString("nome"),
                r.getString("tipo"), r.getString("situacao"))).list();
    }

    /** O tratamento, se for do escopo. */
    public Optional<Tratamento> tratamento(Escopo escopo, int tratamentoId) {
        return escopo.aplicar(jdbc.sql("SELECT t.id, t.encaminhamento_id, p.id AS paciente_id, t.tipo_id, tt.nome, "
                + "t.situacao, e.prioridade, t.data_primeiro_atendimento FROM atendimento.tratamento t "
                + "JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id "
                + "JOIN atendimento.tipo_tratamento tt ON tt.id = t.tipo_id WHERE t.id = :id AND "
                + escopo.condicao("p.setor_id")).param("id", tratamentoId))
                .query((r, n) -> new Tratamento(r.getInt("id"), r.getInt("encaminhamento_id"), r.getInt("paciente_id"),
                        r.getInt("tipo_id"), r.getString("nome"), r.getString("situacao"), r.getString("prioridade"),
                        r.getObject("data_primeiro_atendimento", LocalDate.class))).optional();
    }

    /**
     * Muda a situação do tratamento do jeito do FisioViewer: voltar à fila de quem teve alta ou saiu recomeça a espera na
     * data dada; "Atendido" marca o primeiro atendimento se ainda não houver; alta e saída guardam data e motivo.
     * {@code motivoId} (opcional) deve ser do setor do paciente.
     */
    public void mudarSituacao(Escopo escopo, Tratamento atual, String nova, LocalDate data, Integer motivoId) {
        if (motivoId != null) {
            int setor = escopo.aplicar(jdbc.sql("SELECT setor_id FROM atendimento.paciente WHERE id = :id AND "
                    + escopo.condicao("setor_id")).param("id", atual.pacienteId())).query(Integer.class).single();
            exigirDoSetor("motivo_saida", motivoId, setor, "Motivo de saída");
        }
        boolean recolocou = "AGUARDANDO".equals(nova) && ("ALTA".equals(atual.situacao()) || "SAIU".equals(atual.situacao()));
        boolean saida = "ALTA".equals(nova) || "SAIU".equals(nova);
        String sql = "UPDATE atendimento.tratamento SET situacao = :nova"
                + (recolocou ? ", data_entrada_fila = :data" : "")
                + ("AGUARDANDO".equals(nova) ? ", data_primeiro_atendimento = NULL" : "")
                + ("ATENDIDO".equals(nova) ? ", data_primeiro_atendimento = COALESCE(data_primeiro_atendimento, :data)" : "")
                + (saida ? ", data_saida = :data, motivo_saida_id = :motivo" : ", data_saida = NULL, motivo_saida_id = NULL")
                + " WHERE id = :id";
        JdbcClient.StatementSpec consulta = jdbc.sql(sql).param("nova", nova).param("id", atual.id());
        if (recolocou || "ATENDIDO".equals(nova) || saida) {
            consulta = consulta.param("data", data);
        }
        if (saida) {
            consulta = consulta.param("motivo", motivoId);
        }
        consulta.update();
    }

    /** Muda a prioridade do encaminhamento (do escopo). */
    public void mudarPrioridade(Escopo escopo, int encaminhamentoId, String nova) {
        int linhas = escopo.aplicar(jdbc.sql("UPDATE atendimento.encaminhamento SET prioridade = :nova WHERE id = :id "
                + "AND paciente_id IN (SELECT id FROM atendimento.paciente WHERE " + escopo.condicao("setor_id") + ")")
                .param("nova", nova).param("id", encaminhamentoId)).update();
        if (linhas == 0) {
            throw new NaoEncontrado("Encaminhamento");
        }
    }
}
