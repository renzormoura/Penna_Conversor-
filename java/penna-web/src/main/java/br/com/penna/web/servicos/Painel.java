package br.com.penna.web.servicos;

import br.com.penna.web.dados.Escrita;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Números da tela inicial: fichas do mês, comparação com o mês anterior, série dos últimos meses, mais usados e
 * atividade ({@code ficha/servicos/painel.py}).
 */
public final class Painel {

    static final List<String> MESES = List.of("jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out",
            "nov", "dez");
    static final List<String[]> ROTULOS_ESTADO = List.of(new String[] {"rascunho", "Rascunhos"},
            new String[] {"pronta", "Prontas"}, new String[] {"enviada", "Enviadas"},
            new String[] {"em_conferencia", "Em conferência"}, new String[] {"fechada", "Fechadas"});

    /** (entidade, ação) → o texto da atividade; a ordem é a do dicionário do Python. */
    private static final Map<String, String> TEXTO_DA_ACAO = textos();

    private final Escrita escrita;
    private final Estoque estoque;
    private final Fichas fichas;
    private final Pacientes pacientes;
    private final Profissionais profissionais;
    private final Usuarios usuarios;

    public Painel(Escrita escrita, Estoque estoque, Fichas fichas, Pacientes pacientes, Profissionais profissionais,
            Usuarios usuarios) {
        this.escrita = escrita;
        this.estoque = estoque;
        this.fichas = fichas;
        this.pacientes = pacientes;
        this.profissionais = profissionais;
        this.usuarios = usuarios;
    }

    private static Map<String, String> textos() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("ficha|criar", "criou uma ficha");
        m.put("ficha|alterar", "alterou uma ficha");
        m.put("ficha|descartar", "descartou uma ficha");
        m.put("ficha|reabrir", "reabriu uma ficha");
        m.put("lote|gerar", "gerou os arquivos");
        m.put("paciente|criar", "cadastrou um paciente");
        m.put("usuario|entrar", "entrou no sistema");
        m.put("numeros|importar", "importou numerações de APAC");
        m.put("importacao|importar", "importou o histórico de pacientes");
        m.put("banco|backup", "fez a cópia de segurança");
        return m;
    }

    /** {@code rotulo_do_mes}: {@code AAAAMM} → {@code jun/26}. */
    public static String rotuloDoMes(String competencia) {
        return MESES.get(Integer.parseInt(competencia.substring(4, 6)) - 1) + "/" + competencia.substring(2, 4);
    }

    /** {@code mes_anterior}: {@code passos} meses antes. */
    public static String mesAnterior(String competencia, int passos) {
        int total = Integer.parseInt(competencia.substring(0, 4)) * 12 + Integer.parseInt(competencia.substring(4, 6))
                - 1 - passos;
        return String.format("%04d%02d", Math.floorDiv(total, 12), Math.floorMod(total, 12) + 1);
    }

    private static String filtro(Usuario usuario) {
        return usuario.veTodosOsSetores() ? "" : " AND setor = ?";
    }

    private static List<Object> com(Usuario usuario, Object... antes) {
        List<Object> p = new ArrayList<>(List.of(antes));
        if (!usuario.veTodosOsSetores()) {
            p.add(usuario.setor());
        }
        return p;
    }

    /** {@code _serie}: o total de fichas dos últimos {@code meses} meses, do mais antigo ao mais novo. */
    List<Map<String, Object>> serie(Usuario usuario, String competencia, int meses) {
        Map<String, Long> contados = new LinkedHashMap<>();
        escrita.jdbc().sql("SELECT competencia, COUNT(*) n FROM ficha WHERE estado != 'descartada'" + filtro(usuario)
                + " GROUP BY competencia").params(com(usuario)).query().listOfRows()
                .forEach(r -> contados.put((String) r.get("competencia"), (Long) r.get("n")));
        List<Map<String, Object>> saida = new ArrayList<>();
        for (int k = meses - 1; k >= 0; k--) {
            String c = mesAnterior(competencia, k);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("competencia", c);
            m.put("rotulo", rotuloDoMes(c));
            m.put("total", contados.getOrDefault(c, 0L));
            saida.add(m);
        }
        return saida;
    }

    private List<Map<String, Object>> maisUsados(Usuario usuario, String competencia, Map<String, String> nomes,
            int limite) {
        List<Object> params = com(usuario, competencia);
        params.add(limite);
        return escrita.jdbc().sql("SELECT codigo, COUNT(*) AS n FROM (SELECT (dados::json->'entrada'->>'procedimento') "
                + "AS codigo FROM ficha WHERE competencia = ? AND estado != 'descartada'" + filtro(usuario)
                + ") AS f GROUP BY codigo HAVING codigo IS NOT NULL AND codigo != '' ORDER BY n DESC, codigo LIMIT ?")
                .params(params).query().listOfRows().stream().map(r -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("codigo", r.get("codigo"));
                    m.put("nome", nomes.getOrDefault((String) r.get("codigo"), ""));
                    m.put("total", r.get("n"));
                    return m;
                }).toList();
    }

    private List<Map<String, Object>> atividade(Usuario usuario, int limite) {
        Map<String, String> nomes = new LinkedHashMap<>();
        usuarios.listar().forEach(u -> nomes.put((String) u.get("login"), (String) u.get("nome")));
        List<Object> params = new ArrayList<>();
        List<String> condicoes = new ArrayList<>();
        for (String chave : TEXTO_DA_ACAO.keySet()) {
            condicoes.add("(entidade = ? AND acao = ?)");
            params.addAll(List.of(chave.split("\\|")));
        }
        String restricao = "";
        if (!usuario.veTodosOsSetores()) {
            restricao = " AND usuario = ?";
            params.add(usuario.login());
        }
        params.add(limite);
        return escrita.jdbc().sql("SELECT quando, usuario, entidade, acao FROM auditoria WHERE ("
                + String.join(" OR ", condicoes) + ") AND NOT (entidade = 'usuario' AND acao = 'entrar')" + restricao
                + " ORDER BY id DESC LIMIT ?").params(params).query().listOfRows().stream().map(r -> {
                    String q = (String) r.get("quando");
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("quando", q.substring(8, 10) + "/" + q.substring(5, 7) + " " + q.substring(11, 16));
                    m.put("quem", nomes.getOrDefault((String) r.get("usuario"), (String) r.get("usuario")));
                    m.put("texto", TEXTO_DA_ACAO.get(r.get("entidade") + "|" + r.get("acao")));
                    return m;
                }).toList();
    }

    private static Map<String, Object> item(String id, String rotulo, String detalhe, boolean feito) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("rotulo", rotulo);
        m.put("detalhe", detalhe);
        m.put("feito", feito);
        m.put("tela", id);
        return m;
    }

    /** {@code _para_fazer}: o que falta para a ficha funcionar de ponta a ponta (só o administrador vê). */
    private List<Map<String, Object>> paraFazer(String competencia) {
        return List.of(
                item("numeros", "Importar as numerações de APAC do mês", "Os TXT que a Secretaria entregou.",
                        estoque.resumoDoMes(competencia).get("livres") > 0),
                item("profissionais", "Cadastrar os profissionais", "Quem executa e solicita os procedimentos.",
                        !profissionais.listar(false).isEmpty()),
                item("pacientes", "Importar o histórico de pacientes", "Do Excel, para ninguém digitar de novo.",
                        pacientes.total() > 0),
                item("usuarios", "Criar os usuários dos digitadores", "Cada um com o seu setor.",
                        usuarios.listar().stream().anyMatch(u -> "digitador".equals(u.get("perfil"))
                                && Boolean.TRUE.equals(u.get("ativo")))));
    }

    static List<Map<String, Object>> estados(Map<String, Long> contagem) {
        List<Map<String, Object>> r = new ArrayList<>();
        for (String[] e : ROTULOS_ESTADO) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("estado", e[0]);
            m.put("rotulo", e[1]);
            m.put("valor", contagem.getOrDefault(e[0], 0L));
            r.add(m);
        }
        return r;
    }

    /** {@code montar}: tudo o que a tela inicial mostra, já filtrado pelo que o usuário pode ver. */
    public Map<String, Object> montar(Usuario usuario, String competencia, Map<String, String> nomesProcedimentos) {
        Map<String, Long> contagem = fichas.contagemPorEstado(usuario, competencia);
        Map<String, Object> linha = escrita.jdbc().sql("SELECT COUNT(*) n, AVG(NULLIF(segundos_digitacao, 0)) media "
                + "FROM ficha WHERE competencia = ? AND estado != 'descartada'" + filtro(usuario))
                .params(com(usuario, competencia)).query().singleRow();
        long anterior = escrita.jdbc().sql("SELECT COUNT(*) n FROM ficha WHERE competencia = ? AND estado != "
                + "'descartada'" + filtro(usuario)).params(com(usuario, mesAnterior(competencia, 1)))
                .query(Long.class).single();
        Map<String, Long> numeros = estoque.resumoDoMes(competencia);
        Object media = linha.get("media");
        long mediaSegundos = media == null ? 0 : Math.round(Math.rint(((BigDecimal) media).doubleValue()));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("competencia", competencia);
        r.put("rotulo", rotuloDoMes(competencia));
        r.put("contagem", contagem);
        r.put("total", linha.get("n"));
        r.put("anterior", anterior);
        r.put("media_segundos", mediaSegundos);
        r.put("numeros_restantes", numeros.get("livres"));
        r.put("numeros_total", numeros.get("total"));
        r.put("avisos_numeracao", usuario.reabreFichas() ? estoque.mensagens(competencia, null) : List.of());
        r.put("pacientes", pacientes.total());
        r.put("serie", serie(usuario, competencia, 6));
        r.put("estados", estados(contagem));
        r.put("procedimentos", maisUsados(usuario, competencia,
                nomesProcedimentos == null ? Map.of() : nomesProcedimentos, 5));
        r.put("atividade", atividade(usuario, 8));
        r.put("para_fazer", usuario.administra() ? paraFazer(competencia) : List.of());
        return r;
    }
}
