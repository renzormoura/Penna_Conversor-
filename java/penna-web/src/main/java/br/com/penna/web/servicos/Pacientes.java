package br.com.penna.web.servicos;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;

/** Cadastro e busca de pacientes ({@code ficha/servicos/pacientes.py}): CPF, CNS, nome ou nome da mãe. */
public final class Pacientes {

    public static final List<String> CAMPOS = List.of("cpf", "cns", "nome", "mae", "nascimento", "sexo", "raca", "etnia",
            "nacionalidade", "situacao_rua", "cep", "logradouro", "cod_logradouro", "numero", "complemento", "bairro",
            "municipio_ibge", "municipio_nome", "telefone", "email", "prontuario", "responsavel");
    /** D-25: sem CPF não existe paciente nesta rede. */
    public static final List<String> OBRIGATORIOS = List.of("cpf", "nome", "mae", "nascimento", "sexo");
    public static final int LIMITE_PADRAO = 20;

    private static final Map<String, String> ROTULOS = Map.of("cpf", "CPF", "nome", "Nome", "mae", "Nome da mãe",
            "nascimento", "Data de nascimento", "sexo", "Sexo");

    /** O resultado de {@link #salvar}: o id e se o paciente foi criado agora. */
    public record Salvo(int id, boolean criado) {
    }

    private final Escrita escrita;
    private final Supplier<LocalDateTime> relogio;

    public Pacientes(Escrita escrita, Supplier<LocalDateTime> relogio) {
        this.escrita = escrita;
        this.relogio = relogio;
    }

    private static String texto(Object v) {
        return v == null ? "" : ComoPython.str(v).strip();
    }

    private static String primeiro(String s) {
        return s.isEmpty() ? s : s.substring(0, s.offsetByCodePoints(0, 1));
    }

    private static String espacosUnicos(String s) {
        String t = s.strip();
        return t.isEmpty() ? "" : String.join(" ", t.split("(?U)\\s+"));
    }

    /** {@code limpar}: só os campos conhecidos, normalizados e como texto. */
    public static Map<String, String> limpar(Map<String, ?> dados) {
        Map<String, String> s = new LinkedHashMap<>();
        for (String c : CAMPOS) {
            s.put(c, texto(dados.get(c)));
        }
        s.put("cpf", Normalizacao.normalizarCpf(s.get("cpf")));
        s.put("cns", Normalizacao.normalizarCns(s.get("cns")));
        String nasc = Normalizacao.normalizarData(s.get("nascimento"));
        s.put("nascimento", nasc.isEmpty() ? s.get("nascimento") : nasc);
        s.put("cep", Normalizacao.normalizarCep(s.get("cep")));
        s.put("sexo", primeiro(s.get("sexo").toUpperCase(Locale.ROOT)));
        s.put("telefone", Normalizacao.soDigitos(s.get("telefone")));
        s.put("municipio_ibge", Normalizacao.soDigitos(s.get("municipio_ibge")));
        String rua = primeiro(s.get("situacao_rua").toUpperCase(Locale.ROOT));
        s.put("situacao_rua", rua.isEmpty() ? "N" : rua);
        String cod = Normalizacao.soDigitos(s.get("cod_logradouro"));
        s.put("cod_logradouro", cod.isEmpty() ? "081" : cod);
        for (String c : List.of("nome", "mae", "responsavel", "logradouro", "bairro", "municipio_nome", "complemento")) {
            s.put(c, espacosUnicos(s.get(c)));
        }
        return s;
    }

    /** {@code validar}: os problemas que impedem salvar (vazio = pode salvar). */
    public static List<String> validar(Map<String, ?> dados, LocalDate hoje) {
        Map<String, String> d = limpar(dados);
        List<String> p = new ArrayList<>();
        for (String c : OBRIGATORIOS) {
            if (d.get(c).isEmpty()) {
                p.add("Informe " + (c.equals("cpf") ? "o CPF" : ROTULOS.get(c).toLowerCase(Locale.ROOT)) + ".");
            }
        }
        if (!d.get("cpf").isEmpty() && !Normalizacao.cpfValido(d.get("cpf"))) {
            p.add("CPF inválido (confira os números).");
        }
        if (!d.get("cns").isEmpty() && !Normalizacao.cnsValido(d.get("cns"))) {
            p.add("CNS inválido (confira os 15 números).");
        }
        String nasc = d.get("nascimento");
        if (!nasc.isEmpty()) {
            if (nasc.codePointCount(0, nasc.length()) != 8 || Normalizacao.normalizarData(nasc).isEmpty()) {
                p.add("Data de nascimento inválida.");
            } else if (ComoPython.comparar(nasc, Normalizacao.normalizarData(hoje)) > 0) {
                p.add("A data de nascimento está no futuro.");
            }
        }
        if (!d.get("sexo").isEmpty() && !d.get("sexo").equals("M") && !d.get("sexo").equals("F")) {
            p.add("Sexo deve ser M ou F.");
        }
        if (!d.get("cep").isEmpty() && !Normalizacao.cepValido(d.get("cep"))) {
            p.add("CEP inválido.");
        }
        return p;
    }

    private static Map<String, Object> paraMapa(Map<String, Object> linha) {
        Map<String, Object> r = new LinkedHashMap<>(linha);
        r.remove("nome_norm");
        r.remove("mae_norm");
        return r;
    }

    private Optional<Map<String, Object>> um(String sql, Object... params) {
        return escrita.jdbc().sql(sql).params(params).query().listOfRows().stream().findFirst()
                .map(Pacientes::paraMapa);
    }

    /** {@code obter}. */
    public Optional<Map<String, Object>> obter(int pacienteId) {
        return um("SELECT * FROM paciente WHERE id = ?", pacienteId);
    }

    /** {@code por_cpf}. */
    public Optional<Map<String, Object>> porCpf(String cpf) {
        return um("SELECT * FROM paciente WHERE cpf = ?", Normalizacao.normalizarCpf(cpf));
    }

    /** {@code por_cns}: o atualizado mais recentemente. */
    public Optional<Map<String, Object>> porCns(String cns) {
        return um("SELECT * FROM paciente WHERE cns = ? ORDER BY atualizado_em DESC LIMIT 1",
                Normalizacao.normalizarCns(cns));
    }

    /** {@code auditoria.diferencas}: só os campos que mudaram, com {@code de} e {@code para}. */
    static Map<String, Object> diferencas(Map<String, String> antes, Map<String, String> depois) {
        Map<String, Object> r = new LinkedHashMap<>();
        Set<String> chaves = new TreeSet<>(ComoPython::comparar);
        chaves.addAll(antes.keySet());
        chaves.addAll(depois.keySet());
        for (String c : chaves) {
            String de = antes.getOrDefault(c, "");
            String para = depois.getOrDefault(c, "");
            if (!de.equals(para)) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("de", de);
                m.put("para", para);
                r.put(c, m);
            }
        }
        return r;
    }

    /**
     * {@code salvar}: cria ou atualiza pelo CPF (ou pelo {@code pacienteId}, quando já se sabe quem é) e audita o que
     * mudou.
     */
    public Salvo salvar(Map<String, ?> dados, String usuario, String origem, boolean validarAntes, boolean auditar,
            Integer pacienteId) {
        Map<String, String> d = limpar(dados);
        LocalDateTime agora = relogio.get();
        if (validarAntes) {
            List<String> problemas = validar(d, agora.toLocalDate());
            if (!problemas.isEmpty()) {
                throw new ErroPaciente(problemas);
            }
        }
        String carimbo = Auditoria.carimbo(agora);
        String nomeNorm = Normalizacao.normalizarNome(d.get("nome"));
        String maeNorm = Normalizacao.normalizarNome(d.get("mae"));
        Object[] valores = CAMPOS.stream().map(c -> c.equals("cpf") && d.get(c).isEmpty() ? null : d.get(c)).toArray();
        return escrita.executar(jdbc -> {
            Optional<Map<String, Object>> existente;
            if (pacienteId != null) {
                existente = jdbc.sql("SELECT * FROM paciente WHERE id = ?").param(pacienteId).query().listOfRows()
                        .stream().findFirst();
            } else if (!d.get("cpf").isEmpty()) {
                existente = jdbc.sql("SELECT * FROM paciente WHERE cpf = ?").param(d.get("cpf")).query().listOfRows()
                        .stream().findFirst();
            } else {
                existente = Optional.empty();
            }
            if (existente.isPresent()) {
                Map<String, Object> linha = existente.get();
                int id = (Integer) linha.get("id");
                Map<String, String> antes = new LinkedHashMap<>();
                for (String c : CAMPOS) {
                    Object v = linha.get(c);
                    antes.put(c, v == null ? "" : v.toString());
                }
                Map<String, Object> mudancas = diferencas(antes, d);
                if (!mudancas.isEmpty()) {
                    Object[] com = new Object[valores.length + 5];
                    System.arraycopy(valores, 0, com, 0, valores.length);
                    com[valores.length] = nomeNorm;
                    com[valores.length + 1] = maeNorm;
                    com[valores.length + 2] = carimbo;
                    com[valores.length + 3] = usuario;
                    com[valores.length + 4] = id;
                    jdbc.sql("UPDATE paciente SET " + String.join(", ", CAMPOS.stream().map(c -> c + " = ?").toList())
                            + ", nome_norm = ?, mae_norm = ?, atualizado_em = ?, atualizado_por = ? WHERE id = ?")
                            .params(com).update();
                    if (auditar) {
                        Auditoria.registrar(jdbc, agora, usuario, "paciente", id, "alterar", null, mudancas);
                    }
                }
                return new Salvo(id, false);
            }
            Object[] com = new Object[valores.length + 6];
            System.arraycopy(valores, 0, com, 0, valores.length);
            com[valores.length] = nomeNorm;
            com[valores.length + 1] = maeNorm;
            com[valores.length + 2] = origem;
            com[valores.length + 3] = carimbo;
            com[valores.length + 4] = carimbo;
            com[valores.length + 5] = usuario;
            int novo = jdbc.sql("INSERT INTO paciente (" + String.join(", ", CAMPOS)
                    + ", nome_norm, mae_norm, origem, criado_em, atualizado_em, atualizado_por) VALUES ("
                    + String.join(", ", CAMPOS.stream().map(c -> "?").toList()) + ", ?, ?, ?, ?, ?, ?) RETURNING id")
                    .params(com).query(Integer.class).single();
            if (auditar) {
                String cpf = d.get("cpf");
                Map<String, Object> depois = new LinkedHashMap<>();
                depois.put("cpf_final", ComoPython.fatia(cpf, -4));
                depois.put("origem", origem);
                Auditoria.registrar(jdbc, agora, usuario, "paciente", novo, "criar", null, depois);
            }
            return new Salvo(novo, true);
        });
    }

    /** {@code salvar} com os padrões: origem {@code ficha}, validando e auditando. */
    public Salvo salvar(Map<String, ?> dados, String usuario) {
        return salvar(dados, usuario, "ficha", true, true, null);
    }

    /** {@code confirmar}: “está tudo certo”, marca os dados como conferidos agora. */
    public void confirmar(int pacienteId, String usuario) {
        escrita.rodar(jdbc -> {
            LocalDateTime agora = relogio.get();
            jdbc.sql("UPDATE paciente SET atualizado_em = ?, atualizado_por = ? WHERE id = ?")
                    .params(Auditoria.carimbo(agora), usuario, pacienteId).update();
            Auditoria.registrar(jdbc, agora, usuario, "paciente", pacienteId, "confirmar", null, null);
        });
    }

    /**
     * {@code buscar}: acha por CPF (11 dígitos), CNS (15), nome ou nome da mãe (pedaços, em qualquer ordem, sem
     * acento). Cada resultado traz {@code achado_por}; o mais parecido vem primeiro.
     */
    public List<Map<String, Object>> buscar(String termo, int limite) {
        String texto = (termo == null ? "" : termo).strip();
        if (texto.isEmpty()) {
            return List.of();
        }
        String numeros = Normalizacao.soDigitos(texto);
        String semPontuacao = texto.replace(".", "").replace("-", "").replace(" ", "");
        if (!numeros.isEmpty() && numeros.codePointCount(0, numeros.length()) == semPontuacao.codePointCount(0,
                semPontuacao.length())) {
            int n = numeros.codePointCount(0, numeros.length());
            if (n <= 11) {
                return (n >= 9 ? porCpf(numeros) : Optional.<Map<String, Object>>empty()).map(a -> marcar(a, "cpf"))
                        .map(List::of).orElse(List.of());
            }
            if (n == 15) {
                return porCns(numeros).map(a -> marcar(a, "cns")).map(List::of).orElse(List.of());
            }
            return List.of();
        }
        List<String> palavras = Normalizacao.palavrasDoNome(texto);
        if (palavras.isEmpty()) {
            return List.of();
        }
        String chave = Normalizacao.normalizarNome(texto);
        List<Map<String, Object>> resultados = new ArrayList<>();
        Set<Object> vistos = new HashSet<>();
        for (String[] par : new String[][] {{"nome_norm", "nome"}, {"mae_norm", "mae"}}) {
            String coluna = par[0];
            String clausula = String.join(" AND ", palavras.stream().map(p -> coluna + " ILIKE ?").toList());
            List<Object> params = new ArrayList<>(palavras.stream().map(p -> (Object) ("%" + p + "%")).toList());
            params.add(chave);
            params.add(chave + "%");
            params.add(limite);
            List<Map<String, Object>> linhas = escrita.jdbc().sql("SELECT * FROM paciente WHERE " + clausula
                    + " ORDER BY (" + coluna + " = ?) DESC, (" + coluna + " ILIKE ?) DESC, " + coluna + " LIMIT ?")
                    .params(params).query().listOfRows();
            for (Map<String, Object> linha : linhas) {
                if (vistos.add(linha.get("id"))) {
                    resultados.add(marcar(paraMapa(linha), par[1]));
                }
            }
        }
        return resultados.size() > limite ? resultados.subList(0, limite) : resultados;
    }

    private static Map<String, Object> marcar(Map<String, Object> m, String por) {
        Map<String, Object> r = new LinkedHashMap<>(m);
        r.put("achado_por", por);
        return r;
    }

    /** {@code endereco_do_cep}: o endereço mais comum entre os pacientes que já moram nesse CEP. */
    public Optional<Map<String, Object>> enderecoDoCep(String cep) {
        String d = Normalizacao.normalizarCep(cep);
        if (d.codePointCount(0, d.length()) != 8) {
            return Optional.empty();
        }
        return escrita.jdbc().sql("SELECT logradouro, cod_logradouro, bairro, municipio_ibge, municipio_nome, "
                + "COUNT(*) n FROM paciente WHERE cep = ? AND logradouro != '' GROUP BY logradouro, cod_logradouro, "
                + "bairro, municipio_ibge, municipio_nome ORDER BY n DESC LIMIT 1").param(d).query().listOfRows()
                .stream().findFirst().map(l -> {
                    Map<String, Object> r = new LinkedHashMap<>(l);
                    r.remove("n");
                    return r;
                });
    }

    /** {@code total}. */
    public long total() {
        return escrita.jdbc().sql("SELECT COUNT(*) FROM paciente").query(Long.class).single();
    }
}
