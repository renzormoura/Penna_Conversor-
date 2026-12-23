package br.com.penna.web.servicos;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.JsonPython;
import br.com.penna.nucleo.layout.Constantes;
import br.com.penna.nucleo.numeracao.Tipos;
import br.com.penna.nucleo.validacao.Ocorrencia;
import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.ObjectMapper;

/**
 * A ficha: guardar, editar, conferir e mudar de estado ({@code ficha/servicos/fichas.py}).
 *
 * <p>Estados: {@code rascunho} → {@code pronta} → {@code enviada} → {@code em_conferencia} → {@code fechada} (e
 * {@code descartada}). Só rascunho e pronta se editam; depois de enviada, só o analista reabre (D-32). A ficha guarda
 * uma <b>cópia</b> dos dados do paciente no instante em que ficou pronta.
 */
public final class Fichas {

    public static final List<String> ESTADOS = List.of("rascunho", "pronta", "enviada", "em_conferencia", "fechada",
            "descartada");
    public static final List<String> EDITAVEIS = List.of("rascunho", "pronta");
    public static final Map<String, String> ROTULOS = rotulos();
    /** Só para conferir a ficha antes de reservar o número de verdade. */
    public static final String NUMERO_PROVISORIO = "0000000000001";

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> PERMITIDOS = Set.of("enviada>em_conferencia", "em_conferencia>fechada");

    private final Escrita escrita;
    private final Supplier<LocalDateTime> relogio;
    private final Pacientes pacientes;
    private final Profissionais profissionais;
    private final Configuracao configuracao;
    private final Estoque estoque;
    private final Validacao validacao;

    public Fichas(Escrita escrita, Supplier<LocalDateTime> relogio, Pacientes pacientes, Profissionais profissionais,
            Configuracao configuracao, Estoque estoque, Validacao validacao) {
        this.escrita = escrita;
        this.relogio = relogio;
        this.pacientes = pacientes;
        this.profissionais = profissionais;
        this.configuracao = configuracao;
        this.estoque = estoque;
        this.validacao = validacao;
    }

    private static Map<String, String> rotulos() {
        Map<String, String> r = new LinkedHashMap<>();
        r.put("rascunho", "Rascunho");
        r.put("pronta", "Pronta");
        r.put("enviada", "Enviada");
        r.put("em_conferencia", "Em conferência");
        r.put("fechada", "Fechada");
        r.put("descartada", "Descartada");
        return r;
    }

    // ---- montagem da linha do Conversor ----

    /** {@code datas_de_validade}: (início, fim) em {@code AAAAMMDD}: do dia 1 ao último dia da {@code meses}-ésima. */
    public static String[] datasDeValidade(String competencia, int meses) {
        int ano = Integer.parseInt(ComoPython.fatia(competencia, 0, 4).strip());
        int mes = Integer.parseInt(ComoPython.fatia(competencia, 4, 6).strip());
        int total = ano * 12 + (mes - 1) + Math.max(1, meses) - 1;
        int anoFim = Math.floorDiv(total, 12);
        int mesFim = Math.floorMod(total, 12) + 1;
        int ultimo = java.time.YearMonth.of(anoFim, mesFim).lengthOfMonth();
        return new String[] {competencia + "01", String.format("%04d%02d%02d", anoFim, mesFim, ultimo)};
    }

    private static String t(Object v) {
        return v == null ? "" : v.toString();
    }

    private static boolean verdade(Object v) {
        if (v == null || Boolean.FALSE.equals(v) || "".equals(v)) {
            return false;
        }
        return !(v instanceof Number n && n.doubleValue() == 0);
    }

    /** O {@code int(x or padrao)} do Python para o que chega da tela. */
    static int inteiro(Object v, int padrao) {
        if (!verdade(v)) {
            return padrao;
        }
        if (v instanceof Number n) {
            return n.intValue();
        }
        if (v instanceof Boolean) {
            return 1;
        }
        return Integer.parseInt(ComoPython.strip(v.toString()));
    }

    /** {@code montar_linha}: a ficha como uma linha da planilha do Conversor (as mesmas colunas). */
    @SuppressWarnings("unchecked")
    public static Map<String, String> montarLinha(Map<String, Object> paciente, Map<String, Object> entrada,
            Map<String, Object> profissional, Map<String, String> cfg, String competencia, String numero) {
        String cbo = profissional != null ? t(profissional.get("cbo")) : "";
        String data = verdade(entrada.get("data")) ? t(entrada.get("data")) : "";
        String[] validade = datasDeValidade(competencia, inteiro(cfg.get("validade_meses"), 3));
        String cpf = t(paciente.get("cpf"));
        Map<String, String> l = new LinkedHashMap<>();
        l.put("Competencia", competencia);
        l.put("Numero_Apac", numero);
        l.put("Cpf_Paciente", cpf);
        l.put("Cns_Paciente", cpf.isEmpty() ? t(paciente.get("cns")) : "");
        l.put("Nome_Paciente", t(paciente.get("nome")));
        l.put("Nome_Da_Mae", t(paciente.get("mae")));
        l.put("Data_Nascimento", t(paciente.get("nascimento")));
        l.put("Sexo", t(paciente.get("sexo")));
        l.put("Raca", t(paciente.get("raca")));
        l.put("Etnia", t(paciente.get("etnia")));
        l.put("Nacionalidade", t(paciente.get("nacionalidade")));
        l.put("Situacao_De_Rua", t(paciente.get("situacao_rua")));
        l.put("Cep", t(paciente.get("cep")));
        l.put("Logradouro", t(paciente.get("cod_logradouro")));
        l.put("Rua", t(paciente.get("logradouro")));
        l.put("Numero_Endereco", t(paciente.get("numero")));
        l.put("Complemento", t(paciente.get("complemento")));
        l.put("Bairro", t(paciente.get("bairro")));
        l.put("Telefone", t(paciente.get("telefone")));
        l.put("Email", t(paciente.get("email")));
        l.put("Codigo_Municipio", t(paciente.get("municipio_ibge")));
        l.put("Nome_Municipio", t(paciente.get("municipio_nome")));
        l.put("No_Prontuario", t(paciente.get("prontuario")));
        l.put("Nome_Do_Responsavel", t(paciente.get("responsavel")));
        l.put("Cod_Procedimento", Normalizacao.soDigitos(entrada.get("procedimento")));
        l.put("Cbo", cbo);
        l.put("Quantidade", String.valueOf(inteiro(entrada.get("quantidade"), 1)));
        l.put("Cid_Princ", ComoPython.strip(verdade(entrada.get("cid")) ? t(entrada.get("cid")) : "")
                .toUpperCase(Locale.ROOT));
        l.put("Inicio_Validade", validade[0]);
        l.put("Fim_Validade", validade[1]);
        l.put("Data_Solicitacao", data);
        l.put("Data_Autorizacao", data);
        l.put("Autorizador_Nome", cfg.getOrDefault("autorizador_nome", ""));
        l.put("Autorizador_Cns", cfg.getOrDefault("autorizador_cns", ""));
        l.put("Autorizador_Cpf", cfg.getOrDefault("autorizador_cpf", ""));
        l.put("Tipo_Apac", cfg.getOrDefault("tipo_apac", ""));
        if (profissional != null) {
            l.put("Nome_Profissional", t(profissional.get("nome")));
            l.put("Cns_Executante", t(profissional.get("cns")));
            l.put("Medico_Cns", t(profissional.get("cns")));
            l.put("Medico_Cpf", t(profissional.get("cpf")));
            l.put("Medico_Nome", t(profissional.get("nome")));
            l.put("Cnes_Executante", t(profissional.get("cnes")));
            l.put("Equipe", t(profissional.get("equipe")));
            l.put("Equipe_Area", t(profissional.get("area")));
        }
        if ("9".equals(entrada.get("serie")) && verdade(entrada.get("fonte_orcamentaria"))) {
            l.put("Fonte_Orcamentaria", t(entrada.get("fonte_orcamentaria")));
        }
        int indice = 0;
        if (entrada.get("secundarios") instanceof List<?> lista) {
            for (Object o : lista) {
                Map<String, Object> s = (Map<String, Object>) o;
                boolean marcado = !s.containsKey("marcado") || verdade(s.get("marcado"));
                if (!marcado || Normalizacao.soDigitos(s.get("codigo")).isEmpty()) {
                    continue;
                }
                indice++;
                String cb = Normalizacao.soDigitos(s.get("cbo"));
                l.put("Sec" + indice + "_Cod_Procedimento", Normalizacao.soDigitos(s.get("codigo")));
                l.put("Sec" + indice + "_Cbo", cb.isEmpty() ? cbo : cb);
                l.put("Sec" + indice + "_Quantidade", String.valueOf(inteiro(s.get("quantidade"), 1)));
            }
        }
        l.values().removeIf(String::isEmpty);
        return l;
    }

    // ---- permissões ----

    private static String setorDaFicha(Usuario usuario, Map<String, Object> entrada) {
        if (usuario.perfil().equals("digitador")) {
            return usuario.setor();
        }
        String base = verdade(entrada.get("setor")) ? t(entrada.get("setor")) : usuario.setor();
        String setor = ComoPython.strip(base).toUpperCase(Locale.ROOT);
        if (setor.isEmpty()) {
            throw new ErroFicha("Escolha o setor da ficha.");
        }
        return setor;
    }

    private static void exigirAcesso(Usuario usuario, String setor) {
        if (!usuario.veTodosOsSetores() && !usuario.setor().equals(setor)) {
            throw new SemPermissao("Você só pode mexer nas fichas do seu setor.");
        }
    }

    // ---- leitura ----

    @SuppressWarnings("unchecked")
    private static Map<String, Object> json(Object dados) {
        String texto = dados == null || dados.toString().isEmpty() ? "{}" : dados.toString();
        return JSON.readValue(texto, Map.class);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> sub(Map<String, Object> m, String chave) {
        return m.get(chave) instanceof Map<?, ?> s ? (Map<String, Object>) s : Map.of();
    }

    private static Object ou(Object v, Object padrao) {
        return v == null ? padrao : v;
    }

    private static Map<String, Object> paraDict(Map<String, Object> linha, boolean completo) {
        Map<String, Object> dados = json(linha.get("dados"));
        Map<String, Object> entrada = sub(dados, "entrada");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", linha.get("id"));
        m.put("paciente_id", linha.get("paciente_id"));
        m.put("setor", linha.get("setor"));
        m.put("estado", linha.get("estado"));
        m.put("estado_rotulo", ROTULOS.getOrDefault((String) linha.get("estado"), (String) linha.get("estado")));
        m.put("numero_apac", linha.get("numero_apac"));
        m.put("competencia", linha.get("competencia"));
        m.put("criado_em", linha.get("criado_em"));
        m.put("criado_por", linha.get("criado_por"));
        m.put("atualizado_em", linha.get("atualizado_em"));
        m.put("atualizado_por", linha.get("atualizado_por"));
        m.put("paciente_nome", ou(sub(dados, "linha").get("Nome_Paciente"), ""));
        m.put("procedimento", ou(entrada.get("procedimento"), ""));
        m.put("data", ou(entrada.get("data"), ""));
        m.put("segundos", linha.get("segundos_digitacao"));
        if (completo) {
            m.put("entrada", entrada);
            m.put("linha", sub(dados, "linha"));
        }
        return m;
    }

    private static Optional<Map<String, Object>> fichaPorId(JdbcClient jdbc, int id) {
        return jdbc.sql("SELECT * FROM ficha WHERE id = ?").param(id).query().listOfRows().stream().findFirst();
    }

    /** {@code obter}. */
    public Map<String, Object> obter(Usuario usuario, int fichaId) {
        Map<String, Object> linha = fichaPorId(escrita.jdbc(), fichaId)
                .orElseThrow(() -> new ErroFicha("Ficha não encontrada."));
        exigirAcesso(usuario, (String) linha.get("setor"));
        return paraDict(linha, true);
    }

    /** {@code listar}: fichas visíveis ao usuário (o digitador vê só o próprio setor), as mais novas primeiro. */
    public List<Map<String, Object>> listar(Usuario usuario, String estado, String competencia, String setor,
            String busca, int limite) {
        List<String> condicoes = new ArrayList<>();
        List<Object> params = new ArrayList<>();
        if (!"descartada".equals(estado)) {
            condicoes.add("estado != 'descartada'");
        }
        if (!usuario.veTodosOsSetores()) {
            condicoes.add("setor = ?");
            params.add(usuario.setor());
        } else if (!setor.isEmpty()) {
            condicoes.add("setor = ?");
            params.add(ComoPython.strip(setor).toUpperCase(Locale.ROOT));
        }
        if (!estado.isEmpty()) {
            condicoes.add("estado = ?");
            params.add(estado);
        }
        if (!competencia.isEmpty()) {
            condicoes.add("competencia = ?");
            params.add(competencia);
        }
        String b = ComoPython.strip(busca);
        if (!b.isEmpty()) {
            condicoes.add("(dados ILIKE ? OR numero_apac ILIKE ?)");
            String d = Normalizacao.soDigitos(busca);
            params.add("%" + b + "%");
            params.add("%" + (d.isEmpty() ? b : d) + "%");
        }
        params.add(limite);
        String onde = condicoes.isEmpty() ? "" : "WHERE " + String.join(" AND ", condicoes);
        return escrita.jdbc().sql("SELECT * FROM ficha " + onde + " ORDER BY id DESC LIMIT ?").params(params).query()
                .listOfRows().stream().map(l -> paraDict(l, false)).toList();
    }

    /** {@code procedimentos_recentes}: os procedimentos que o setor mais usa. */
    public List<String> procedimentosRecentes(Usuario usuario, int limite) {
        String filtro = usuario.veTodosOsSetores() ? "" : "AND setor = ?";
        List<Object> params = new ArrayList<>();
        if (!usuario.veTodosOsSetores()) {
            params.add(usuario.setor());
        }
        params.add(limite);
        return escrita.jdbc().sql("SELECT codigo, COUNT(*) AS n, MAX(atualizado_em) AS ultimo FROM ("
                + "SELECT (dados::json->'entrada'->>'procedimento') AS codigo, atualizado_em FROM ficha "
                + "WHERE estado != 'descartada' " + filtro + ") AS f GROUP BY codigo "
                + "HAVING codigo IS NOT NULL AND codigo != '' ORDER BY n DESC, ultimo DESC LIMIT ?").params(params)
                .query((rs, i) -> rs.getString("codigo")).list();
    }

    /** {@code contagem_por_estado}. */
    public Map<String, Long> contagemPorEstado(Usuario usuario, String competencia) {
        List<String> condicoes = new ArrayList<>(List.of("estado != 'descartada'"));
        List<Object> params = new ArrayList<>();
        if (!usuario.veTodosOsSetores()) {
            condicoes.add("setor = ?");
            params.add(usuario.setor());
        }
        if (!competencia.isEmpty()) {
            condicoes.add("competencia = ?");
            params.add(competencia);
        }
        Map<String, Long> contagens = new LinkedHashMap<>();
        ESTADOS.stream().filter(e -> !e.equals("descartada")).forEach(e -> contagens.put(e, 0L));
        escrita.jdbc().sql("SELECT estado, COUNT(*) n FROM ficha WHERE " + String.join(" AND ", condicoes)
                + " GROUP BY estado").params(params).query().listOfRows()
                .forEach(l -> contagens.put((String) l.get("estado"), (Long) l.get("n")));
        return contagens;
    }

    // ---- gravação ----

    /** {@code _entrada_valida}: confere o que a pessoa preencheu (antes das regras da APAC) e normaliza. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> entradaValida(Map<String, Object> entrada) {
        List<String> problemas = new ArrayList<>();
        Map<String, Object> saida = new LinkedHashMap<>(entrada);
        String proc = Normalizacao.soDigitos(entrada.get("procedimento"));
        saida.put("procedimento", proc);
        if (proc.codePointCount(0, proc.length()) != 10) {
            problemas.add("Escolha o procedimento (código de 10 dígitos).");
        }
        String data = Normalizacao.normalizarData(entrada.get("data"));
        saida.put("data", data);
        if (data.isEmpty()) {
            problemas.add("Informe a data do atendimento.");
        }
        List<Map<String, Object>> secundarios = new ArrayList<>();
        Object lista = entrada.get("secundarios");
        if (verdade(lista)) {
            for (Object o : (List<Object>) lista) {
                Map<String, Object> s = (Map<String, Object>) o;
                Map<String, Object> n = new LinkedHashMap<>();
                n.put("codigo", Normalizacao.soDigitos(s.get("codigo")));
                n.put("quantidade", inteiro(s.get("quantidade"), 1));
                n.put("marcado", !s.containsKey("marcado") || verdade(s.get("marcado")));
                n.put("cbo", Normalizacao.soDigitos(s.get("cbo")));
                secundarios.add(n);
            }
        }
        int max = Constantes.MAX_PROCEDIMENTOS_SECUNDARIOS;
        if (secundarios.stream().filter(s -> (Boolean) s.get("marcado")).count() > max) {
            problemas.add("Uma APAC aceita no máximo " + max + " procedimentos secundários.");
        }
        saida.put("secundarios", secundarios);
        saida.put("quantidade", inteiro(entrada.get("quantidade"), 1));
        saida.put("cid", ComoPython.strip(verdade(entrada.get("cid")) ? t(entrada.get("cid")) : "")
                .toUpperCase(Locale.ROOT));
        saida.put("serie", ComoPython.fatia(Normalizacao.soDigitos(entrada.get("serie")), 0, 1));
        String fonte = Normalizacao.soDigitos(entrada.get("fonte_orcamentaria"));
        saida.put("fonte_orcamentaria", fonte.isEmpty() ? "" : ComoPython.zfill(fonte, 2));
        if (!verdade(entrada.get("profissional_id"))) {
            problemas.add("Escolha o profissional.");
        }
        if (!problemas.isEmpty()) {
            throw new ErroFicha(problemas);
        }
        return saida;
    }

    private record TipoEProblemas(String tipo, List<String> problemas) {
    }

    private static TipoEProblemas tipoEProblemas(Map<String, Object> paciente, Map<String, Object> dados) {
        String proc = (String) dados.get("procedimento");
        List<Map<String, String>> opcoes = Programas.opcoes(proc);
        String serie = verdade(dados.get("serie")) ? (String) dados.get("serie") : "";
        if (opcoes.isEmpty()) {
            return new TipoEProblemas(Tipos.doProcedimento(proc), List.of());
        }
        if (!serie.isEmpty() && opcoes.stream().noneMatch(o -> o.get("serie").equals(serie))) {
            throw new ErroFicha("O programa de pagamento escolhido não vale para este procedimento.");
        }
        if (serie.isEmpty()) {
            return new TipoEProblemas(null, List.of("Escolha o programa de pagamento (a série do número da APAC)."));
        }
        String fonte = verdade(dados.get("fonte_orcamentaria")) ? (String) dados.get("fonte_orcamentaria") : "";
        return new TipoEProblemas(Programas.TIPO_DA_SERIE.get(serie),
                Programas.problemasDaSerie(serie, fonte, paciente));
    }

    private static int idInteiro(Object v) {
        return inteiro(v, 0);
    }

    /**
     * {@code salvar}: cria ou atualiza a ficha. Com {@code pronta}, confere com as regras do Conversor e, se não houver
     * erro, reserva o número. Com erro bloqueante a ficha fica <b>rascunho</b> (nada se perde) e o número não é
     * reservado. Devolve {@code ficha}, {@code ocorrencias}, {@code contagem} e {@code aviso_numeracao}.
     */
    public Map<String, Object> salvar(Usuario usuario, Map<String, Object> entrada, Integer fichaId, boolean pronta) {
        Map<String, Object> anterior = fichaId != null && fichaId != 0
                ? fichaPorId(escrita.jdbc(), fichaId).orElseThrow(() -> new ErroFicha("Ficha não encontrada."))
                : null;
        if (anterior != null) {
            exigirAcesso(usuario, (String) anterior.get("setor"));
            if (!EDITAVEIS.contains((String) anterior.get("estado"))) {
                throw new ErroFicha("Esta ficha já foi enviada. Só o analista pode reabri-la para editar.");
            }
        }
        String setor = anterior != null ? (String) anterior.get("setor") : setorDaFicha(usuario, entrada);
        exigirAcesso(usuario, setor);

        Map<String, Object> dadosEntrada = entradaValida(entrada);
        Map<String, Object> paciente = pacientes.obter(idInteiro(entrada.get("paciente_id")))
                .orElseThrow(() -> new ErroFicha("Escolha o paciente."));
        LocalDate hoje = relogio.get().toLocalDate();
        List<String> problemasPaciente = Pacientes.validar(paciente, hoje);
        if (!problemasPaciente.isEmpty()) {
            throw new ErroFicha(problemasPaciente.stream().map(p -> "Paciente: " + p).toList());
        }
        Map<String, Object> profissional = profissionais.obter(idInteiro(dadosEntrada.get("profissional_id")))
                .orElseThrow(() -> new ErroFicha("Profissional não encontrado."));
        Map<String, String> cfg = configuracao.todas();
        String competencia = verdade(entrada.get("competencia")) ? t(entrada.get("competencia"))
                : anterior != null && !t(anterior.get("competencia")).isEmpty() ? t(anterior.get("competencia"))
                        : configuracao.competenciaDeTrabalho(hoje);

        String[] numero = {anterior != null ? t(anterior.get("numero_apac")) : ""};
        List<Ocorrencia> ocorrencias = List.of();
        String[] estado = {"rascunho"};
        String[] aviso = {""};
        if (pronta) {
            Map<String, String> provisoria = montarLinha(paciente, dadosEntrada, profissional, cfg, competencia,
                    numero[0].isEmpty() ? NUMERO_PROVISORIO : numero[0]);
            ocorrencias = validacao.validar(List.of(provisoria), competencia).ocorrencias();
            if (ocorrencias.stream().noneMatch(Ocorrencia::bloqueia)) {
                estado[0] = "pronta";
            }
        }
        TipoEProblemas tp = tipoEProblemas(paciente, dadosEntrada);
        if (estado[0].equals("pronta") && !tp.problemas().isEmpty()) {
            estado[0] = "rascunho";
            aviso[0] = String.join(" ", tp.problemas());
        }
        boolean trocarNumero = estado[0].equals("pronta") && !numero[0].isEmpty()
                && (!estoque.confere(numero[0], competencia, tp.tipo())
                        || estoque.noAtendimentoDeOutro(numero[0], idInteiro(paciente.get("id"))));
        int segundos = inteiro(entrada.get("segundos"), 0);
        int novoId = escrita.executar(jdbc -> {
            LocalDateTime agora = relogio.get();
            String carimbo = Auditoria.carimbo(agora);
            int id;
            String acao;
            if (anterior == null) {
                id = jdbc.sql("INSERT INTO ficha (paciente_id, setor, estado, competencia, dados, criado_em, "
                        + "criado_por, atualizado_em, atualizado_por, segundos_digitacao) VALUES (?, ?, 'rascunho', "
                        + "?, '{}', ?, ?, ?, ?, ?) RETURNING id").params(paciente.get("id"), setor, competencia,
                        carimbo, usuario.login(), carimbo, usuario.login(), segundos).query(Integer.class).single();
                acao = "criar";
            } else {
                id = (Integer) anterior.get("id");
                acao = "alterar";
            }
            if (trocarNumero) {
                estoque.liberarCom(jdbc, numero[0], usuario.login());
                numero[0] = "";
            }
            if (estado[0].equals("pronta") && numero[0].isEmpty()) {
                try {
                    // O "Atendido" do CEOF pode já ter reservado o número deste paciente: a ficha usa o mesmo.
                    numero[0] = estoque.doAtendimentoCom(jdbc, id, idInteiro(paciente.get("id")), setor, competencia,
                            tp.tipo(), usuario.login()).orElseGet(() -> estoque.reservarCom(jdbc, id, setor,
                                    competencia, tp.tipo(), usuario.login()));
                } catch (SemNumero erro) {
                    estado[0] = "rascunho";
                    aviso[0] = erro.getMessage();
                }
            }
            Map<String, String> linha = montarLinha(paciente, dadosEntrada, profissional, cfg, competencia,
                    numero[0].isEmpty() ? NUMERO_PROVISORIO : numero[0]);
            if (numero[0].isEmpty()) {
                linha.remove("Numero_Apac");
            }
            Map<String, Object> dados = new LinkedHashMap<>();
            dados.put("entrada", dadosEntrada);
            dados.put("linha", linha);
            jdbc.sql("UPDATE ficha SET paciente_id = ?, estado = ?, numero_apac = ?, competencia = ?, dados = ?, "
                    + "atualizado_em = ?, atualizado_por = ?, segundos_digitacao = segundos_digitacao + ? "
                    + "WHERE id = ?").params(paciente.get("id"), estado[0], numero[0], competencia,
                    JsonPython.linha(dados, true), carimbo, usuario.login(), anterior != null ? segundos : 0, id)
                    .update();
            Map<String, Object> depois = new LinkedHashMap<>();
            depois.put("estado", estado[0]);
            depois.put("numero", numero[0]);
            depois.put("setor", setor);
            Auditoria.registrar(jdbc, agora, usuario.login(), "ficha", id, acao, null, depois);
            return id;
        });
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ficha", paraDict(fichaPorId(escrita.jdbc(), novoId).orElseThrow(), true));
        r.put("ocorrencias", Validacao.comoDicts(ocorrencias));
        r.put("contagem", Validacao.contagem(ocorrencias));
        r.put("aviso_numeracao", aviso[0]);
        return r;
    }

    private static Map<String, Object> incompleta(List<String> faltam) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("incompleta", true);
        r.put("faltam", faltam);
        r.put("ocorrencias", List.of());
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("erros", 0);
        c.put("avisos", 0);
        r.put("contagem", c);
        return r;
    }

    /** {@code conferir_entrada}: confere o que está sendo digitado com as regras do Conversor, sem gravar nada. */
    public Map<String, Object> conferirEntrada(Usuario usuario, Map<String, Object> entrada, Integer fichaId) {
        Map<String, Object> dadosEntrada;
        try {
            dadosEntrada = entradaValida(entrada);
        } catch (ErroFicha erro) {
            return incompleta(erro.problemas());
        }
        Optional<Map<String, Object>> paciente = pacientes.obter(idInteiro(entrada.get("paciente_id")));
        Optional<Map<String, Object>> profissional = profissionais
                .obter(idInteiro(dadosEntrada.get("profissional_id")));
        if (paciente.isEmpty() || profissional.isEmpty()) {
            return incompleta(List.of("Escolha o paciente e o profissional."));
        }
        LocalDate hoje = relogio.get().toLocalDate();
        List<String> problemas = Pacientes.validar(paciente.get(), hoje);
        if (!problemas.isEmpty()) {
            return incompleta(problemas.stream().map(p -> "Paciente: " + p).toList());
        }
        Optional<Map<String, Object>> anterior = fichaId != null && fichaId != 0
                ? fichaPorId(escrita.jdbc(), fichaId) : Optional.empty();
        String competencia = verdade(entrada.get("competencia")) ? t(entrada.get("competencia"))
                : anterior.isPresent() && !t(anterior.get().get("competencia")).isEmpty()
                        ? t(anterior.get().get("competencia")) : configuracao.competenciaDeTrabalho(hoje);
        String numero = anterior.isPresent() && !t(anterior.get().get("numero_apac")).isEmpty()
                ? t(anterior.get().get("numero_apac")) : NUMERO_PROVISORIO;
        Map<String, String> linha = montarLinha(paciente.get(), dadosEntrada, profissional.get(),
                configuracao.todas(), competencia, numero);
        List<Ocorrencia> ocorrencias = validacao.validar(List.of(linha), competencia).ocorrencias();
        List<String> avisos;
        try {
            avisos = tipoEProblemas(paciente.get(), dadosEntrada).problemas();
        } catch (ErroFicha erro) {
            avisos = erro.problemas();
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("incompleta", false);
        r.put("faltam", List.of());
        r.put("ocorrencias", Validacao.comoDicts(ocorrencias));
        r.put("contagem", Validacao.contagem(ocorrencias));
        r.put("avisos_numeracao", avisos);
        return r;
    }

    /** {@code descartar}: rascunho ou ficha pronta; o número reservado volta para o estoque (D-42). */
    public void descartar(Usuario usuario, int fichaId) {
        Map<String, Object> linha = fichaPorId(escrita.jdbc(), fichaId)
                .orElseThrow(() -> new ErroFicha("Ficha não encontrada."));
        exigirAcesso(usuario, (String) linha.get("setor"));
        if (!EDITAVEIS.contains((String) linha.get("estado"))) {
            throw new ErroFicha("Só rascunho e ficha pronta podem ser descartados.");
        }
        escrita.rodar(jdbc -> {
            LocalDateTime agora = relogio.get();
            String numero = t(linha.get("numero_apac"));
            if (!numero.isEmpty()) {
                estoque.liberarCom(jdbc, numero, usuario.login());
            }
            jdbc.sql("UPDATE ficha SET estado = 'descartada', numero_apac = '', atualizado_em = ?, "
                    + "atualizado_por = ? WHERE id = ?").params(Auditoria.carimbo(agora), usuario.login(), fichaId)
                    .update();
            Map<String, Object> antes = new LinkedHashMap<>();
            antes.put("numero", numero);
            Auditoria.registrar(jdbc, agora, usuario.login(), "ficha", fichaId, "descartar", antes, null);
        });
    }

    /** {@code reabrir}: o analista devolve uma ficha enviada para edição (D-32). O número continua dela e travado. */
    public void reabrir(Usuario usuario, int fichaId) {
        if (!usuario.reabreFichas()) {
            throw new SemPermissao("Só o analista pode reabrir uma ficha enviada.");
        }
        Map<String, Object> linha = fichaPorId(escrita.jdbc(), fichaId)
                .orElseThrow(() -> new ErroFicha("Ficha não encontrada."));
        String estado = (String) linha.get("estado");
        if (EDITAVEIS.contains(estado) || estado.equals("descartada")) {
            throw new ErroFicha("Esta ficha não está enviada.");
        }
        escrita.rodar(jdbc -> {
            LocalDateTime agora = relogio.get();
            jdbc.sql("UPDATE ficha SET estado = 'pronta', lote_id = NULL, atualizado_em = ?, atualizado_por = ? "
                    + "WHERE id = ?").params(Auditoria.carimbo(agora), usuario.login(), fichaId).update();
            Auditoria.registrar(jdbc, agora, usuario.login(), "ficha", fichaId, "reabrir",
                    Map.of("estado", estado), Map.of("estado", "pronta"));
        });
    }

    /** {@code mudar_estado}: passos do analista depois do envio: enviada → em_conferencia → fechada. */
    public void mudarEstado(Usuario usuario, int fichaId, String novo) {
        if (!usuario.reabreFichas()) {
            throw new SemPermissao("Só o analista conduz a conferência.");
        }
        Map<String, Object> linha = fichaPorId(escrita.jdbc(), fichaId)
                .orElseThrow(() -> new ErroFicha("Ficha não encontrada."));
        String estado = (String) linha.get("estado");
        if (!PERMITIDOS.contains(estado + ">" + novo)) {
            throw new ErroFicha("Não dá para ir de “" + ROTULOS.get(estado) + "” para “"
                    + ROTULOS.getOrDefault(novo, novo) + "”.");
        }
        escrita.rodar(jdbc -> {
            LocalDateTime agora = relogio.get();
            jdbc.sql("UPDATE ficha SET estado = ?, atualizado_em = ?, atualizado_por = ? WHERE id = ?")
                    .params(novo, Auditoria.carimbo(agora), usuario.login(), fichaId).update();
            Auditoria.registrar(jdbc, agora, usuario.login(), "ficha", fichaId, "estado", estado, novo);
        });
    }
}
