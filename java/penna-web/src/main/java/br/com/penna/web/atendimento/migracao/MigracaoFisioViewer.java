package br.com.penna.web.atendimento.migracao;

import br.com.penna.web.atendimento.servicos.AnexosServico;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.servicos.ErroUsuario;
import br.com.penna.web.servicos.Normalizacao;
import br.com.penna.web.servicos.Usuarios;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Passa os dados do FisioViewer para o esquema {@code atendimento} (Fase 9). Lê o JSON do
 * {@code ferramentas/migracao/exportar_fisioviewer.py}; tudo numa transação só, com os ids refeitos (nada colide com o
 * que já existe). No fim confere, por setor, o que saiu da origem com o que ficou no destino: se algo não bater,
 * desfaz tudo. No modo ensaio desfaz sempre e só mostra o relatório.
 */
public final class MigracaoFisioViewer {

    /** O que a migração produziu. {@code senhas}: login → senha provisória (vão para um arquivo só do administrador). */
    public record Resultado(List<String> relatorio, Map<String, String> senhas, boolean gravou) {
    }

    /** Qualquer motivo para a migração não prosseguir; desfaz tudo. */
    public static final class Recusa extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public Recusa(String mensagem) {
            super(mensagem);
        }
    }

    private static final class Ensaio extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Ensaio() {
            super("ensaio", null, false, false);
        }
    }

    private static final String ALFABETO = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final Escrita escrita;
    private final Usuarios usuarios;
    private final SecureRandom sorteio = new SecureRandom();
    private final List<String> relatorio = new ArrayList<>();
    private final Map<String, String> senhas = new LinkedHashMap<>();

    private final Map<Integer, Integer> setores = new HashMap<>();
    private final Map<Integer, Integer> usuariosMapa = new HashMap<>();
    private final Map<Integer, Integer> bairros = new HashMap<>();
    private final Map<String, Map<Integer, Integer>> listas = new HashMap<>();
    private final Map<Integer, Integer> tipos = new HashMap<>();
    private final Map<Integer, Integer> pacientes = new HashMap<>();
    private final Map<Integer, Integer> encaminhamentos = new HashMap<>();
    private final Map<Integer, Integer> tratamentos = new HashMap<>();
    private final Map<Integer, Integer> atendimentosMapa = new HashMap<>();
    private final Map<Integer, String> anexosPendentes = new LinkedHashMap<>();
    private Path pastaMedia;
    private Path pastaAnexos;

    public MigracaoFisioViewer(Escrita escrita, Usuarios usuarios) {
        this.escrita = escrita;
        this.usuarios = usuarios;
    }

    /** Liga a cópia das fotos/PDFs: {@code media} é a pasta media do FisioViewer; {@code anexos}, a do Atendimento. */
    public MigracaoFisioViewer comAnexos(Path media, Path anexos) {
        this.pastaMedia = media.toAbsolutePath().normalize();
        this.pastaAnexos = anexos;
        return this;
    }

    /** Roda a migração. {@code ensaio}: faz tudo e desfaz no fim. Lança {@link Recusa} (e nada fica) se algo não bater. */
    public Resultado migrar(Path arquivo, boolean ensaio) {
        JsonNode dados;
        try {
            dados = new ObjectMapper().readTree(Files.readString(arquivo, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new Recusa("Não consegui ler " + arquivo + ": " + e.getMessage());
        }
        if (!"fisioviewer-1".equals(texto(dados, "formato"))) {
            throw new Recusa("O arquivo não é uma exportação do FisioViewer (formato fisioviewer-1).");
        }
        try {
            escrita.rodar(c -> {
                importar(c, dados);
                if (ensaio) {
                    throw new Ensaio();
                }
            });
        } catch (Ensaio e) {
            copiarAnexos(true);
            return new Resultado(relatorio, senhas, false);
        }
        copiarAnexos(false);
        return new Resultado(relatorio, senhas, true);
    }

    // ------------------------------------------------------------------ passos

    private void importar(JdbcClient c, JsonNode d) {
        Integer jaTem = c.sql("SELECT count(*) FROM atendimento.paciente").query(Integer.class).single();
        if (jaTem > 0) {
            throw new Recusa("O destino já tem " + jaTem + " paciente(s) no Atendimento. A migração só roda em banco vazio.");
        }
        setores(c, d.get("setor"));
        apoio(c, d);
        pessoas(c, d);
        pacientes(c, d.get("paciente"));
        encaminhamentos(c, d);
        eventosEAgenda(c, d);
        conferir(c, d);
    }

    private void setores(JdbcClient c, JsonNode lista) {
        for (JsonNode s : lista) {
            String slug = texto(s, "slug");
            // casa pelo identificador e, se for outro (o CI é "centro-integrado" lá e "ci" aqui), pelo nome
            Optional<Integer> id = c.sql("SELECT id FROM atendimento.setor WHERE slug = :s OR lower(nome) = lower(:n) "
                    + "ORDER BY (slug = :s) DESC LIMIT 1").param("s", slug).param("n", texto(s, "nome"))
                    .query(Integer.class).optional();
            int novo = id.orElseGet(() -> c.sql("INSERT INTO atendimento.setor (nome, slug, ativo) VALUES (:n, :s, :a) RETURNING id")
                    .param("n", texto(s, "nome")).param("s", slug).param("a", booleano(s, "ativo")).query(Integer.class).single());
            setores.put(inteiro(s, "id"), novo);
            relatorio.add("Setor " + texto(s, "nome") + (id.isPresent() ? " (já existia)" : " (criado)"));
        }
    }

    private int setor(JsonNode linha) {
        Integer s = setores.get(inteiro(linha, "setor_id"));
        if (s == null) {
            throw new Recusa("Registro com setor desconhecido: " + linha);
        }
        return s;
    }

    private void apoio(JdbcClient c, JsonNode d) {
        for (JsonNode b : d.get("bairro")) {
            bairros.put(inteiro(b, "id"), c.sql("INSERT INTO atendimento.bairro (nome, ativo) VALUES (:n, :a) "
                    + "ON CONFLICT (nome) DO UPDATE SET nome = EXCLUDED.nome RETURNING id").param("n", texto(b, "nome"))
                    .param("a", booleano(b, "ativo")).query(Integer.class).single());
        }
        for (String[] t : new String[][] {{"unidade_origem", "unidade_origem"}, {"diagnostico", "diagnostico"},
            {"motivo_saida", "motivo_saida"}}) {
            Map<Integer, Integer> mapa = new HashMap<>();
            listas.put(t[0], mapa);
            for (JsonNode i : d.get(t[0])) {
                mapa.put(inteiro(i, "id"), c.sql("INSERT INTO atendimento." + t[1] + " (setor_id, nome, ativo) VALUES (:s, :n, :a) "
                        + "ON CONFLICT (setor_id, nome) DO UPDATE SET nome = EXCLUDED.nome RETURNING id").param("s", setor(i))
                        .param("n", texto(i, "nome")).param("a", booleano(i, "ativo")).query(Integer.class).single());
            }
        }
        for (JsonNode t : d.get("tipo_tratamento")) {
            tipos.put(inteiro(t, "id"), c.sql("INSERT INTO atendimento.tipo_tratamento (setor_id, nome, cor, ordem, ativo) "
                    + "VALUES (:s, :n, :c, :o, :a) ON CONFLICT (setor_id, nome) DO UPDATE SET cor = EXCLUDED.cor, "
                    + "ordem = EXCLUDED.ordem RETURNING id").param("s", setor(t)).param("n", texto(t, "nome"))
                    .param("c", texto(t, "cor")).param("o", inteiro(t, "ordem")).param("a", booleano(t, "ativo"))
                    .query(Integer.class).single());
        }
        relatorio.add("Listas de apoio: " + d.get("bairro").size() + " bairros, " + d.get("unidade_origem").size()
                + " unidades, " + d.get("diagnostico").size() + " indicações, " + d.get("motivo_saida").size() + " motivos, "
                + d.get("tipo_tratamento").size() + " tratamentos.");
    }

    private void pessoas(JdbcClient c, JsonNode d) {
        int criados = 0;
        int administradores = 0;
        for (JsonNode u : d.get("usuario")) {
            String login = texto(u, "username").strip().toLowerCase(java.util.Locale.ROOT);
            boolean admin = "ADMIN".equals(texto(u, "perfil")) || booleano(u, "is_superuser");
            if (admin) {
                // Administrador do Penna não pertence a setor: liga ao que já existe com o mesmo login, senão fica sem autor.
                usuarios.obter(login).ifPresent(x -> usuariosMapa.put(inteiro(u, "id"), x.id()));
                administradores++;
                continue;
            }
            if (usuarios.obter(login).isPresent()) {
                throw new Recusa("Já existe no Penna um usuário com o login \"" + login + "\". Renomeie um dos dois e exporte de novo.");
            }
            String nome = (nulo(texto(u, "first_name")) + " " + nulo(texto(u, "last_name"))).strip();
            String senha = senhaProvisoria();
            int id;
            try {
                id = usuarios.criar(login, nome.isEmpty() ? login : nome, senha, "digitador", "ATENDIMENTO", "migracao").id();
            } catch (ErroUsuario e) {
                throw new Recusa("Não consegui criar o usuário \"" + login + "\": " + e.getMessage());
            }
            String perfil = "COORDENADOR".equals(texto(u, "perfil")) ? "COORDENACAO" : "FUNCIONARIO";
            c.sql("INSERT INTO atendimento.perfil_usuario (usuario_id, perfil, setor_id, deve_trocar_senha) VALUES (:u, :p, :s, TRUE)")
                    .param("u", id).param("p", perfil).param("s", setor(u)).update();
            if (!booleano(u, "is_active")) {
                usuarios.definirAtivo(login, false, "migracao");
            }
            usuariosMapa.put(inteiro(u, "id"), id);
            senhas.put(login, senha);
            criados++;
        }
        for (JsonNode o : d.get("agendas_ocultas")) {
            Integer de = usuariosMapa.get(inteiro(o, "from_usuario_id"));
            Integer para = usuariosMapa.get(inteiro(o, "to_usuario_id"));
            if (de != null && para != null) {
                c.sql("INSERT INTO atendimento.agenda_oculta (usuario_id, oculto_id) VALUES (:a, :b) ON CONFLICT DO NOTHING")
                        .param("a", de).param("b", para).update();
            }
        }
        relatorio.add("Pessoas: " + criados + " contas criadas com senha provisória; " + administradores
                + " administrador(es) do FisioViewer não viram conta (o administrador é o do Penna).");
    }

    private String senhaProvisoria() {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 14; i++) {
            s.append(ALFABETO.charAt(sorteio.nextInt(ALFABETO.length())));
        }
        return s.toString();
    }

    private Integer autor(JsonNode linha, String campo) {
        Integer v = inteiroOuNulo(linha, campo);
        return v == null ? null : usuariosMapa.get(v);
    }

    private void pacientes(JdbcClient c, JsonNode lista) {
        for (JsonNode p : lista) {
            Integer bairro = inteiroOuNulo(p, "bairro_id") == null ? null : bairros.get(inteiro(p, "bairro_id"));
            pacientes.put(inteiro(p, "id"), c.sql("INSERT INTO atendimento.paciente (setor_id, nome, nome_social, nome_norm, "
                    + "data_nascimento, sexo, cpf, cns, nome_mae, telefone, telefone_recado, endereco, bairro_id, ponto_referencia, "
                    + "responsavel_nome, responsavel_telefone, observacoes, importado, arquivado, criado_em, atualizado_em, "
                    + "criado_por_id, atualizado_por_id) VALUES (:setor, :nome, :social, :norm, :nasc, :sexo, :cpf, :cns, :mae, "
                    + ":tel, :rec, :end, :bairro, :ref, :resp, :resptel, :obs, :imp, :arq, :cri, :atu, :cpor, :apor) RETURNING id")
                    .param("setor", setor(p)).param("nome", texto(p, "nome")).param("social", nulo(texto(p, "nome_social")))
                    .param("norm", Normalizacao.normalizarNome(texto(p, "nome"))).param("nasc", data(p, "data_nascimento"))
                    .param("sexo", nulo(texto(p, "sexo"))).param("cpf", texto(p, "cpf")).param("cns", texto(p, "cns"))
                    .param("mae", nulo(texto(p, "nome_mae"))).param("tel", nulo(texto(p, "telefone")))
                    .param("rec", nulo(texto(p, "telefone_recado"))).param("end", nulo(texto(p, "endereco")))
                    .param("bairro", bairro).param("ref", nulo(texto(p, "ponto_referencia")))
                    .param("resp", nulo(texto(p, "responsavel_nome"))).param("resptel", nulo(texto(p, "responsavel_telefone")))
                    .param("obs", nulo(texto(p, "observacoes"))).param("imp", booleano(p, "importado"))
                    .param("arq", booleano(p, "arquivado")).param("cri", hora(p, "criado_em")).param("atu", hora(p, "atualizado_em"))
                    .param("cpor", autor(p, "criado_por_id")).param("apor", autor(p, "atualizado_por_id"))
                    .query(Integer.class).single());
        }
        relatorio.add("Pacientes copiados: " + pacientes.size());
    }

    private Integer apoioId(String lista, JsonNode linha, String campo) {
        Integer v = inteiroOuNulo(linha, campo);
        return v == null ? null : listas.get(lista).get(v);
    }

    private void encaminhamentos(JdbcClient c, JsonNode d) {
        int comArquivo = 0;
        for (JsonNode e : d.get("encaminhamento")) {
            boolean temArquivo = !nulo(texto(e, "arquivo")).isEmpty();
            if (temArquivo) {
                comArquivo++;
            }
            int novoEnc = c.sql("INSERT INTO atendimento.encaminhamento (paciente_id, data_entrega, "
                    + "data_pedido, unidade_origem_id, medico_solicitante, diagnostico_id, origem_importacao, complemento, regiao, "
                    + "lado, prioridade, arquivo, observacao, criado_em, criado_por_id) VALUES (:p, :ent, :ped, :uni, :med, :dia, "
                    + ":orig, :comp, :reg, :lado, :pri, :arq, :obs, :cri, :cpor) RETURNING id")
                    .param("p", pacientes.get(inteiro(e, "paciente_id"))).param("ent", data(e, "data_entrega"))
                    .param("ped", data(e, "data_pedido")).param("uni", apoioId("unidade_origem", e, "unidade_origem_id"))
                    .param("med", nulo(texto(e, "medico_solicitante"))).param("dia", apoioId("diagnostico", e, "diagnostico_id"))
                    .param("orig", nulo(texto(e, "origem_importacao"))).param("comp", nulo(texto(e, "complemento")))
                    .param("reg", nulo(texto(e, "regiao"))).param("lado", nulo(texto(e, "lado")))
                    .param("pri", texto(e, "prioridade")).param("arq", "")
                    .param("obs", nulo(texto(e, "observacao"))).param("cri", hora(e, "criado_em"))
                    .param("cpor", autor(e, "criado_por_id")).query(Integer.class).single();
            encaminhamentos.put(inteiro(e, "id"), novoEnc);
            if (temArquivo) {
                anexosPendentes.put(novoEnc, texto(e, "arquivo"));
            }
        }
        for (JsonNode t : d.get("tratamento")) {
            tratamentos.put(inteiro(t, "id"), c.sql("INSERT INTO atendimento.tratamento (encaminhamento_id, tipo_id, situacao, "
                    + "data_entrada_fila, data_primeiro_atendimento, data_saida, motivo_saida_id, profissional_id) VALUES "
                    + "(:e, :t, :s, :ent, :prim, :sai, :mot, :prof) RETURNING id")
                    .param("e", encaminhamentos.get(inteiro(t, "encaminhamento_id"))).param("t", tipos.get(inteiro(t, "tipo_id")))
                    .param("s", texto(t, "situacao")).param("ent", data(t, "data_entrada_fila"))
                    .param("prim", data(t, "data_primeiro_atendimento")).param("sai", data(t, "data_saida"))
                    .param("mot", apoioId("motivo_saida", t, "motivo_saida_id")).param("prof", autor(t, "profissional_id"))
                    .query(Integer.class).single());
        }
        relatorio.add("Encaminhamentos: " + encaminhamentos.size() + "; tratamentos: " + tratamentos.size());
        if (comArquivo > 0 && pastaMedia == null) {
            relatorio.add("ATENÇÃO: " + comArquivo + " encaminhamento(s) têm foto/PDF anexado. Sem --media os arquivos NÃO "
                    + "são copiados (e o anexo fica vazio no Penna).");
        }
    }

    private void eventosEAgenda(JdbcClient c, JsonNode d) {
        for (JsonNode e : d.get("evento")) {
            Integer enc = inteiroOuNulo(e, "encaminhamento_id");
            Integer tra = inteiroOuNulo(e, "tratamento_id");
            c.sql("INSERT INTO atendimento.evento (paciente_id, encaminhamento_id, tratamento_id, tipo, descricao, data, "
                    + "registrado_em, usuario_id) VALUES (:p, :e, :t, :tipo, :d, :data, :reg, :u)")
                    .param("p", pacientes.get(inteiro(e, "paciente_id"))).param("e", enc == null ? null : encaminhamentos.get(enc))
                    .param("t", tra == null ? null : tratamentos.get(tra)).param("tipo", texto(e, "tipo"))
                    .param("d", texto(e, "descricao")).param("data", data(e, "data")).param("reg", hora(e, "registrado_em"))
                    .param("u", autor(e, "usuario_id")).update();
        }
        for (JsonNode r : d.get("retrato_fila")) {
            c.sql("INSERT INTO atendimento.retrato_fila (data, tipo_id, quantidade) VALUES (:d, :t, :q)")
                    .param("d", data(r, "data")).param("t", tipos.get(inteiro(r, "tipo_id"))).param("q", inteiro(r, "quantidade"))
                    .update();
        }
        for (JsonNode a : d.get("atendimento")) {
            atendimentosMapa.put(inteiro(a, "id"), c.sql("INSERT INTO atendimento.atendimento (tratamento_id, inicio, duracao_min, "
                    + "tipo, profissional_id, resultado, observacao, criado_em, atualizado_em, criado_por_id) VALUES (:t, :i, :du, "
                    + ":tipo, :prof, :res, :obs, :cri, :atu, :cpor) RETURNING id")
                    .param("t", tratamentos.get(inteiro(a, "tratamento_id"))).param("i", hora(a, "inicio"))
                    .param("du", inteiro(a, "duracao_min")).param("tipo", texto(a, "tipo")).param("prof", autor(a, "profissional_id"))
                    .param("res", texto(a, "resultado")).param("obs", nulo(texto(a, "observacao")))
                    .param("cri", hora(a, "criado_em")).param("atu", hora(a, "atualizado_em")).param("cpor", autor(a, "criado_por_id"))
                    .query(Integer.class).single());
        }
        relatorio.add("Histórico: " + d.get("evento").size() + " eventos; " + d.get("retrato_fila").size()
                + " retratos da fila; agenda: " + atendimentosMapa.size() + " horários.");
    }

    /** Depois de gravar: copia cada foto/PDF para a pasta do Atendimento (só PDF/JPG/PNG de verdade, até 10 MB). */
    private void copiarAnexos(boolean ensaio) {
        if (pastaMedia == null || anexosPendentes.isEmpty()) {
            return;
        }
        int copiados = 0;
        List<String> problemas = new ArrayList<>();
        for (Map.Entry<Integer, String> a : anexosPendentes.entrySet()) {
            Path origem = pastaMedia.resolve(a.getValue()).normalize();
            try {
                if (!origem.startsWith(pastaMedia) || !Files.isRegularFile(origem)) {
                    problemas.add(a.getValue() + " (não encontrado)");
                    continue;
                }
                if (Files.size(origem) > AnexosServico.MAXIMO_BYTES) {
                    problemas.add(a.getValue() + " (passa de 10 MB)");
                    continue;
                }
                byte[] conteudo = Files.readAllBytes(origem);
                String[] tipo = AnexosServico.tipoPeloConteudo(conteudo);
                if (tipo == null) {
                    problemas.add(a.getValue() + " (não é PDF, JPG nem PNG)");
                    continue;
                }
                if (!ensaio) {
                    String nome = java.util.UUID.randomUUID() + "." + tipo[0];
                    Files.createDirectories(pastaAnexos);
                    Files.write(pastaAnexos.resolve(nome), conteudo);
                    escrita.jdbc().sql("UPDATE atendimento.encaminhamento SET arquivo = :a WHERE id = :id").param("a", nome)
                            .param("id", a.getKey()).update();
                }
                copiados++;
            } catch (IOException e) {
                problemas.add(a.getValue() + " (" + e.getMessage() + ")");
            }
        }
        relatorio.add("Anexos: " + copiados + " de " + anexosPendentes.size() + (ensaio ? " estão prontos para copiar." : " copiados.")
                + (problemas.isEmpty() ? "" : " NÃO copiados: " + problemas));
    }

    // ------------------------------------------------------------------ conferência

    private void igual(String o, Object origem, Object destino) {
        if (!origem.equals(destino)) {
            throw new Recusa("Não bateu (" + o + "): origem " + origem + ", destino " + destino + ". Nada foi gravado.");
        }
    }

    private Map<String, Integer> destino(JdbcClient c, String sql) {
        Map<String, Integer> r = new LinkedHashMap<>();
        c.sql(sql).query((rs, n) -> {
            r.put(rs.getString(1), rs.getInt(2));
            return null;
        }).list();
        return r;
    }

    private void conferir(JdbcClient c, JsonNode d) {
        // Pacientes por setor (id do setor no destino) e situação dos tratamentos por setor.
        Map<String, Integer> pacOrigem = new LinkedHashMap<>();
        for (JsonNode p : d.get("paciente")) {
            pacOrigem.merge(String.valueOf(setor(p)), 1, Integer::sum);
        }
        Map<String, Integer> pacDestino = destino(c, "SELECT setor_id::text, count(*)::int FROM atendimento.paciente GROUP BY 1");
        igual("pacientes por setor", sorted(pacOrigem), sorted(pacDestino));

        Map<Integer, Integer> setorDoPac = new HashMap<>();
        for (JsonNode p : d.get("paciente")) {
            setorDoPac.put(inteiro(p, "id"), setor(p));
        }
        Map<Integer, Integer> setorDoEnc = new HashMap<>();
        for (JsonNode e : d.get("encaminhamento")) {
            setorDoEnc.put(inteiro(e, "id"), setorDoPac.get(inteiro(e, "paciente_id")));
        }
        Map<String, Integer> sitOrigem = new LinkedHashMap<>();
        for (JsonNode t : d.get("tratamento")) {
            sitOrigem.merge(setorDoEnc.get(inteiro(t, "encaminhamento_id")) + "/" + texto(t, "situacao"), 1, Integer::sum);
        }
        Map<String, Integer> sitDestino = destino(c, "SELECT p.setor_id || '/' || t.situacao, count(*)::int FROM atendimento.tratamento t "
                + "JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id JOIN atendimento.paciente p ON p.id = e.paciente_id "
                + "GROUP BY 1");
        igual("tratamentos por setor e situação", sorted(sitOrigem), sorted(sitDestino));

        Map<String, Integer> encDestino = destino(c, "SELECT p.setor_id::text, count(*)::int FROM atendimento.encaminhamento e "
                + "JOIN atendimento.paciente p ON p.id = e.paciente_id GROUP BY 1");
        Map<String, Integer> encOrigem = new LinkedHashMap<>();
        setorDoEnc.values().forEach(s -> encOrigem.merge(String.valueOf(s), 1, Integer::sum));
        igual("encaminhamentos por setor", sorted(encOrigem), sorted(encDestino));

        Map<String, Integer> evOrigem = new LinkedHashMap<>();
        for (JsonNode e : d.get("evento")) {
            evOrigem.merge(setorDoPac.get(inteiro(e, "paciente_id")) + "/" + texto(e, "tipo"), 1, Integer::sum);
        }
        igual("eventos por setor e tipo", sorted(evOrigem), sorted(destino(c, "SELECT p.setor_id || '/' || v.tipo, count(*)::int "
                + "FROM atendimento.evento v JOIN atendimento.paciente p ON p.id = v.paciente_id GROUP BY 1")));

        Map<Integer, Integer> setorDoTrat = new HashMap<>();
        for (JsonNode t : d.get("tratamento")) {
            setorDoTrat.put(inteiro(t, "id"), setorDoEnc.get(inteiro(t, "encaminhamento_id")));
        }
        Map<String, Integer> agOrigem = new LinkedHashMap<>();
        for (JsonNode a : d.get("atendimento")) {
            agOrigem.merge(setorDoTrat.get(inteiro(a, "tratamento_id")) + "/" + texto(a, "resultado"), 1, Integer::sum);
        }
        igual("agenda por setor e resultado", sorted(agOrigem), sorted(destino(c, "SELECT p.setor_id || '/' || a.resultado, "
                + "count(*)::int FROM atendimento.atendimento a JOIN atendimento.tratamento t ON t.id = a.tratamento_id "
                + "JOIN atendimento.encaminhamento e ON e.id = t.encaminhamento_id JOIN atendimento.paciente p ON p.id = e.paciente_id "
                + "GROUP BY 1")));

        igual("retratos da fila", d.get("retrato_fila").size(), c.sql("SELECT count(*)::int FROM atendimento.retrato_fila")
                .query(Integer.class).single());
        relatorio.add("Conferência: pacientes, encaminhamentos, tratamentos (por situação), eventos (por tipo), agenda (por "
                + "resultado) e retratos batem entre origem e destino, setor por setor.");
        relatorio.add("Por setor (id do destino): pacientes " + sorted(pacOrigem) + "; tratamentos " + sorted(sitOrigem));
    }

    private static Map<String, Integer> sorted(Map<String, Integer> m) {
        return new java.util.TreeMap<>(m);
    }

    // ------------------------------------------------------------------ leitura do JSON

    private static String texto(JsonNode n, String campo) {
        JsonNode v = n.get(campo);
        return v == null || v.isNull() ? null : v.asString();
    }

    private static String nulo(String s) {
        return s == null ? "" : s;
    }

    private static int inteiro(JsonNode n, String campo) {
        return n.get(campo).asInt();
    }

    private static Integer inteiroOuNulo(JsonNode n, String campo) {
        JsonNode v = n.get(campo);
        return v == null || v.isNull() ? null : v.asInt();
    }

    private static boolean booleano(JsonNode n, String campo) {
        JsonNode v = n.get(campo);
        return v != null && !v.isNull() && (v.isBoolean() ? v.asBoolean() : v.asInt() != 0);
    }

    private static Date data(JsonNode n, String campo) {
        String t = texto(n, campo);
        return t == null || t.isBlank() ? null : Date.valueOf(LocalDate.parse(t.substring(0, 10)));
    }

    private static Timestamp hora(JsonNode n, String campo) {
        String t = texto(n, campo);
        return t == null || t.isBlank() ? null : Timestamp.valueOf(LocalDateTime.parse(t));
    }
}
