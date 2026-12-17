package br.com.penna.web.atendimento.dados;

import br.com.penna.web.servicos.Normalizacao;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Pacientes do Atendimento. Cada setor tem os seus: o mesmo CPF pode existir em dois setores, nunca duas vezes no mesmo. */
public final class PacientesRepo {

    /** Um paciente (o bairro vem pelo nome, para mostrar). */
    public record Paciente(int id, int setorId, String nome, String nomeSocial, LocalDate dataNascimento, String sexo,
            String cpf, String cns, String nomeMae, String telefone, boolean arquivado, String telefoneRecado,
            String endereco, Integer bairroId, String bairro, String pontoReferencia, String responsavelNome,
            String responsavelTelefone, String observacoes) {

        /** A idade em anos na data dada, ou nulo sem data de nascimento. */
        public Integer idade(LocalDate hoje) {
            return dataNascimento == null ? null : (int) java.time.temporal.ChronoUnit.YEARS.between(dataNascimento, hoje);
        }

        /** Falta algo que a tela exige no cadastro novo (importados e antigos podem ter lacunas). */
        public boolean cadastroIncompleto() {
            return dataNascimento == null || sexo.isEmpty() || telefone.isEmpty() || (cpf == null && cns == null);
        }
    }

    /** O que o cadastro informa (CPF e CNS vazios viram nulos; pelo menos um dos dois é regra do serviço). */
    public record NovoPaciente(String nome, String nomeSocial, LocalDate dataNascimento, String sexo, String cpf,
            String cns, String nomeMae, String telefone, String telefoneRecado, String endereco, Integer bairroId,
            String pontoReferencia, String responsavelNome, String responsavelTelefone, String observacoes,
            boolean importado) {

        /** O cadastro curto (só o essencial). */
        public NovoPaciente(String nome, String nomeSocial, LocalDate dataNascimento, String sexo, String cpf, String cns,
                String nomeMae, String telefone, boolean importado) {
            this(nome, nomeSocial, dataNascimento, sexo, cpf, cns, nomeMae, telefone, "", "", null, "", "", "", "",
                    importado);
        }
    }

    private static final String COLUNAS = "p.id, p.setor_id, p.nome, p.nome_social, p.data_nascimento, p.sexo, p.cpf, "
            + "p.cns, p.nome_mae, p.telefone, p.arquivado, p.telefone_recado, p.endereco, p.bairro_id, b.nome AS bairro, "
            + "p.ponto_referencia, p.responsavel_nome, p.responsavel_telefone, p.observacoes";
    private static final String DE = " FROM atendimento.paciente p LEFT JOIN atendimento.bairro b ON b.id = p.bairro_id ";

    private final JdbcClient jdbc;

    public PacientesRepo(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    private static Paciente linha(java.sql.ResultSet r, int n) throws java.sql.SQLException {
        return new Paciente(r.getInt("id"), r.getInt("setor_id"), r.getString("nome"), r.getString("nome_social"),
                r.getObject("data_nascimento", LocalDate.class), r.getString("sexo"), r.getString("cpf"), r.getString("cns"),
                r.getString("nome_mae"), r.getString("telefone"), r.getBoolean("arquivado"),
                r.getString("telefone_recado"), r.getString("endereco"), (Integer) r.getObject("bairro_id"),
                r.getString("bairro"), r.getString("ponto_referencia"), r.getString("responsavel_nome"),
                r.getString("responsavel_telefone"), r.getString("observacoes"));
    }

    private static String vazioViraNulo(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private static String texto(String s) {
        return s == null ? "" : s.strip();
    }

    /** Cria no setor do escopo. CPF ou CNS repetido no mesmo setor lança {@code DuplicateKeyException}. */
    public int criar(Escopo escopo, NovoPaciente p, Integer usuarioId) {
        return escopo.aplicar(jdbc.sql("INSERT INTO atendimento.paciente (setor_id, nome, nome_social, nome_norm, "
                + "data_nascimento, sexo, cpf, cns, nome_mae, telefone, telefone_recado, endereco, bairro_id, "
                + "ponto_referencia, responsavel_nome, responsavel_telefone, observacoes, importado, criado_por_id, "
                + "atualizado_por_id) VALUES (:setorNovo, :nome, :social, :norm, :nasc, :sexo, :cpf, :cns, :mae, :tel, "
                + ":recado, :endereco, :bairro, :ponto, :respNome, :respTel, :obs, :imp, :usuario, :usuario) RETURNING id")
                .param("setorNovo", escopo.exigirSetor()).param("nome", p.nome().strip())
                .param("social", texto(p.nomeSocial())).param("norm", Normalizacao.normalizarNome(p.nome()))
                .param("nasc", p.dataNascimento()).param("sexo", texto(p.sexo())).param("cpf", vazioViraNulo(p.cpf()))
                .param("cns", vazioViraNulo(p.cns())).param("mae", texto(p.nomeMae())).param("tel", texto(p.telefone()))
                .param("recado", texto(p.telefoneRecado())).param("endereco", texto(p.endereco()))
                .param("bairro", p.bairroId()).param("ponto", texto(p.pontoReferencia()))
                .param("respNome", texto(p.responsavelNome())).param("respTel", texto(p.responsavelTelefone()))
                .param("obs", texto(p.observacoes())).param("imp", p.importado()).param("usuario", usuarioId))
                .query(Integer.class).single();
    }

    /** Muda os dados de um paciente do escopo (não muda o setor). {@link NaoEncontrado} se não for do escopo. */
    public void atualizar(Escopo escopo, int id, NovoPaciente p, Integer usuarioId) {
        int linhas = escopo.aplicar(jdbc.sql("UPDATE atendimento.paciente SET nome = :nome, nome_social = :social, "
                + "nome_norm = :norm, data_nascimento = :nasc, sexo = :sexo, cpf = :cpf, cns = :cns, nome_mae = :mae, "
                + "telefone = :tel, telefone_recado = :recado, endereco = :endereco, bairro_id = :bairro, "
                + "ponto_referencia = :ponto, responsavel_nome = :respNome, responsavel_telefone = :respTel, "
                + "observacoes = :obs, atualizado_em = now(), atualizado_por_id = :usuario WHERE id = :id AND "
                + escopo.condicao("setor_id")).param("id", id).param("nome", p.nome().strip())
                .param("social", texto(p.nomeSocial())).param("norm", Normalizacao.normalizarNome(p.nome()))
                .param("nasc", p.dataNascimento()).param("sexo", texto(p.sexo())).param("cpf", vazioViraNulo(p.cpf()))
                .param("cns", vazioViraNulo(p.cns())).param("mae", texto(p.nomeMae())).param("tel", texto(p.telefone()))
                .param("recado", texto(p.telefoneRecado())).param("endereco", texto(p.endereco()))
                .param("bairro", p.bairroId()).param("ponto", texto(p.pontoReferencia()))
                .param("respNome", texto(p.responsavelNome())).param("respTel", texto(p.responsavelTelefone()))
                .param("obs", texto(p.observacoes())).param("usuario", usuarioId)).update();
        if (linhas == 0) {
            throw new NaoEncontrado("Paciente");
        }
    }

    /** Arquiva (os dados continuam guardados). {@link NaoEncontrado} se não for do escopo. */
    public void arquivar(Escopo escopo, int id, Integer usuarioId) {
        int linhas = escopo.aplicar(jdbc.sql("UPDATE atendimento.paciente SET arquivado = TRUE, atualizado_em = now(), "
                + "atualizado_por_id = :usuario WHERE id = :id AND " + escopo.condicao("setor_id"))
                .param("id", id).param("usuario", usuarioId)).update();
        if (linhas == 0) {
            throw new NaoEncontrado("Paciente");
        }
    }

    public Optional<Paciente> obter(Escopo escopo, int id) {
        String sql = "SELECT " + COLUNAS + DE + "WHERE p.id = :id AND " + escopo.condicao("p.setor_id");
        return escopo.aplicar(jdbc.sql(sql).param("id", id)).query(PacientesRepo::linha).optional();
    }

    /** Busca por pedaço do nome (sem acento) ou por dígitos do CPF/CNS (a partir de 3). Não traz arquivados. */
    public List<Paciente> buscar(Escopo escopo, String termo, int limite) {
        String nome = Normalizacao.normalizarNome(termo);
        String digitos = Normalizacao.soDigitos(termo);
        StringBuilder filtro = new StringBuilder("(p.nome_norm LIKE :nome");
        if (digitos.length() >= 3) {
            filtro.append(" OR p.cpf LIKE :digitos OR p.cns LIKE :digitos");
        }
        filtro.append(")");
        String sql = "SELECT " + COLUNAS + DE + "WHERE NOT p.arquivado AND " + escopo.condicao("p.setor_id") + " AND "
                + filtro + " ORDER BY p.nome_norm LIMIT :limite";
        JdbcClient.StatementSpec consulta = jdbc.sql(sql).param("nome", "%" + nome + "%").param("limite", limite);
        if (digitos.length() >= 3) {
            consulta = consulta.param("digitos", "%" + digitos + "%");
        }
        return escopo.aplicar(consulta).query(PacientesRepo::linha).list();
    }

    public List<Paciente> listar(Escopo escopo, int limite) {
        String sql = "SELECT " + COLUNAS + DE + "WHERE NOT p.arquivado AND " + escopo.condicao("p.setor_id")
                + " ORDER BY p.nome_norm LIMIT :limite";
        return escopo.aplicar(jdbc.sql(sql).param("limite", limite)).query(PacientesRepo::linha).list();
    }

    /** O nome de outro paciente do mesmo setor (arquivado ou não) com este CPF ou CNS, se houver. */
    public Optional<String> donoDoDocumento(Escopo escopo, String cpf, String cns, Integer exceto) {
        String sql = "SELECT p.nome FROM atendimento.paciente p WHERE " + escopo.condicao("p.setor_id")
                + " AND ((CAST(:cpf AS TEXT) IS NOT NULL AND p.cpf = :cpf) OR (CAST(:cns AS TEXT) IS NOT NULL AND p.cns = :cns))"
                + " AND (CAST(:exceto AS INTEGER) IS NULL OR p.id <> :exceto) LIMIT 1";
        return escopo.aplicar(jdbc.sql(sql).param("cpf", vazioViraNulo(cpf)).param("cns", vazioViraNulo(cns))
                .param("exceto", exceto)).query(String.class).optional();
    }

    /** Quantos pacientes ativos o escopo enxerga. */
    public int contar(Escopo escopo) {
        return escopo.aplicar(jdbc.sql("SELECT count(*) FROM atendimento.paciente p WHERE NOT p.arquivado AND "
                + escopo.condicao("p.setor_id"))).query(Integer.class).single();
    }
}
