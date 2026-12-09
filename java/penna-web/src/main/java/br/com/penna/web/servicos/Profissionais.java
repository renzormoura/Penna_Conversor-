package br.com.penna.web.servicos;

import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/** Profissionais que executam e solicitam os procedimentos ({@code ficha/servicos/profissionais.py}). */
public final class Profissionais {

    public static final List<String> CAMPOS = List.of("nome", "cns", "cpf", "cbo", "cnes", "equipe", "area");

    private final Escrita escrita;
    private final Supplier<LocalDateTime> relogio;

    public Profissionais(Escrita escrita, Supplier<LocalDateTime> relogio) {
        this.escrita = escrita;
        this.relogio = relogio;
    }

    /** O {@code str(valor or "")} do Python: nulo, vazio, zero e falso viram vazio. */
    static String texto(Object v) {
        if (v == null || Boolean.FALSE.equals(v) || "".equals(v)) {
            return "";
        }
        if (v instanceof Number n && n.doubleValue() == 0) {
            return "";
        }
        return v.toString();
    }

    /** {@code salvar}: cria (sem {@code id}) ou altera; devolve o id. */
    public int salvar(Map<String, Object> dados, String por, Integer profissionalId) {
        Map<String, String> d = new LinkedHashMap<>();
        for (String c : CAMPOS) {
            d.put(c, texto(dados.get(c)).strip());
        }
        d.put("nome", String.join(" ", d.get("nome").strip().split("(?U)\\s+")).strip().toUpperCase(Locale.ROOT));
        d.put("cns", Normalizacao.normalizarCns(d.get("cns")));
        d.put("cpf", Normalizacao.normalizarCpf(d.get("cpf")));
        d.put("cbo", Normalizacao.soDigitos(d.get("cbo")));
        d.put("cnes", Normalizacao.soDigitos(d.get("cnes")));
        if (d.get("nome").isEmpty()) {
            throw new ErroProfissional("Informe o nome do profissional.");
        }
        if (!d.get("cns").isEmpty() && !Normalizacao.cnsValido(d.get("cns"))) {
            throw new ErroProfissional("CNS do profissional inválido.");
        }
        if (!d.get("cpf").isEmpty() && !Normalizacao.cpfValido(d.get("cpf"))) {
            throw new ErroProfissional("CPF do profissional inválido.");
        }
        if (d.get("cbo").codePointCount(0, d.get("cbo").length()) != 6) {
            throw new ErroProfissional("O CBO tem 6 dígitos.");
        }
        Object[] valores = CAMPOS.stream().map(d::get).toArray();
        Map<String, Object> depois = new LinkedHashMap<>();
        depois.put("nome", d.get("nome"));
        depois.put("cbo", d.get("cbo"));
        return escrita.executar(jdbc -> {
            if (profissionalId != null && profissionalId != 0) {
                String sets = String.join(", ", CAMPOS.stream().map(c -> c + " = ?").toList());
                Object[] com = java.util.Arrays.copyOf(valores, valores.length + 1);
                com[valores.length] = profissionalId;
                jdbc.sql("UPDATE profissional SET " + sets + " WHERE id = ?").params(com).update();
                Auditoria.registrar(jdbc, relogio.get(), por, "profissional", profissionalId, "alterar", null, depois);
                return profissionalId;
            }
            String marcas = String.join(", ", CAMPOS.stream().map(c -> "?").toList());
            int novo = jdbc.sql("INSERT INTO profissional (" + String.join(", ", CAMPOS) + ") VALUES (" + marcas
                    + ") RETURNING id").params(valores).query(Integer.class).single();
            Auditoria.registrar(jdbc, relogio.get(), por, "profissional", novo, "criar", null, depois);
            return novo;
        });
    }

    /** {@code definir_ativo}. */
    public void definirAtivo(int profissionalId, boolean ativo, String por) {
        escrita.rodar(jdbc -> {
            jdbc.sql("UPDATE profissional SET ativo = ? WHERE id = ?").params(ativo ? 1 : 0, profissionalId).update();
            Auditoria.registrar(jdbc, relogio.get(), por, "profissional", profissionalId,
                    ativo ? "ativar" : "desativar", null, null);
        });
    }

    /** {@code obter}. */
    public Optional<Map<String, Object>> obter(int profissionalId) {
        return escrita.jdbc().sql("SELECT * FROM profissional WHERE id = ?").param(profissionalId).query()
                .listOfRows().stream().findFirst();
    }

    /** {@code listar}: ordenado pelo nome. */
    public List<Map<String, Object>> listar(boolean soAtivos) {
        return escrita.jdbc().sql("SELECT * FROM profissional " + (soAtivos ? "WHERE ativo = 1 " : "")
                + "ORDER BY nome").query().listOfRows();
    }
}
