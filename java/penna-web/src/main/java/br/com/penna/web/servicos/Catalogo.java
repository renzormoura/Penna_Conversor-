package br.com.penna.web.servicos;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.referencia.Tabelas;
import br.com.penna.nucleo.validacao.Consultas;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Catálogo de procedimentos e pacotes de OCI, a partir do SIGTAP que o Conversor já carrega (somente leitura;
 * {@code ficha/servicos/catalogo.py}).
 *
 * <p>Um <b>pacote</b> é o procedimento principal (por exemplo, uma OCI) com os secundários compatíveis
 * ({@code S_PAPA}). Quem digita escolhe o pacote e desmarca o que não foi feito (D-38). A memorização por competência
 * do Python fica com quem chama (o catálogo é imutável depois de montado).
 */
public final class Catalogo {

    /** A tabela de procedimentos (SIGTAP) não está disponível neste computador. */
    public static class CatalogoIndisponivel extends RuntimeException {

        private static final long serialVersionUID = 1L;

        public CatalogoIndisponivel(String mensagem) {
            super(mensagem);
        }
    }

    /**
     * Um procedimento do SIGTAP.
     *
     * @param codigo 10 dígitos (9 + dígito verificador), como vai no TXT
     * @param principal pode ser procedimento principal de APAC
     * @param sexo {@code M}, {@code F} ou {@code A} (ambos)
     * @param idadeMin em anos (999 = sem limite)
     */
    public record Procedimento(String codigo, String id9, String nome, boolean principal, boolean secundario,
            boolean exigeSecundario, boolean exigeCbo, int qtdMax, boolean oci, String sexo, int idadeMin,
            int idadeMax) {

        /** {@code como_dict}. */
        public Map<String, Object> comoMapa() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("codigo", codigo);
            m.put("nome", nome);
            m.put("oci", oci);
            m.put("exige_secundario", exigeSecundario);
            m.put("exige_cbo", exigeCbo);
            m.put("qtd_max", qtdMax);
            return m;
        }
    }

    private final Map<String, Procedimento> porCodigo;
    private final Map<String, Procedimento> porId9 = new LinkedHashMap<>();
    private final Map<String, Map<String, String>> pares;
    private final String competencia;

    public Catalogo(Map<String, Procedimento> procedimentos, Map<String, Map<String, String>> pares,
            String competencia) {
        this.porCodigo = procedimentos;
        procedimentos.values().forEach(p -> porId9.put(p.id9(), p));
        this.pares = pares;
        this.competencia = competencia;
    }

    private static int numero(String texto, int padrao) {
        String t = texto == null ? "" : texto.strip();
        if (t.isEmpty()) {
            return padrao;
        }
        try {
            return Integer.parseInt(t);
        } catch (NumberFormatException e) {
            return padrao;
        }
    }

    private static String campo(Map<String, String> r, String chave) {
        String v = r.get(chave);
        return v == null ? "" : v.strip();
    }

    private static boolean sim(Map<String, String> r, String chave) {
        return campo(r, chave).toUpperCase(Locale.ROOT).equals("S");
    }

    /** {@code _de_registro}. */
    static Procedimento deRegistro(Map<String, String> r) {
        String id9 = campo(r, "PA_ID");
        String nome = campo(r, "PA_DC");
        String sexo = campo(r, "PA_SEXO").toUpperCase(Locale.ROOT);
        return new Procedimento(id9 + campo(r, "PA_DV"), id9, nome, sim(r, "PA_PRINC"), sim(r, "PA_SECUN"),
                sim(r, "PA_SECOBRI"), sim(r, "PA_EXIGCBO"), numero(r.get("PA_QTDMAX"), 9999),
                Normalizacao.normalizarNome(nome).startsWith("OCI"), sexo.isEmpty() ? "A" : sexo,
                numero(r.get("PA_IDADEMN"), 999), numero(r.get("PA_IDADEMX"), 999));
    }

    /**
     * {@code carregar}: o catálogo da competência, lido das tabelas SIGTAP.
     *
     * @param sigtapCompetencia a competência SIGTAP escolhida ({@code null} = a do mês)
     * @throws CatalogoIndisponivel não há tabela de procedimentos
     */
    public static Catalogo carregar(Tabelas tabelas, String competencia, String sigtapCompetencia) {
        Map<String, Map<String, String>> bruto = Consultas.catalogoProcedimentos(tabelas, competencia,
                sigtapCompetencia);
        if (bruto == null || bruto.isEmpty()) {
            throw new CatalogoIndisponivel("A tabela de procedimentos (SIGTAP) não foi encontrada neste computador.");
        }
        String mes = competencia;
        if (mes.isEmpty()) {
            mes = bruto.values().stream().map(r -> r.getOrDefault("PA_CMP", "")).max(ComoPython::comparar)
                    .orElse("");
        }
        return deRegistros(bruto, Consultas.paresSecundarios(tabelas, mes, sigtapCompetencia), competencia);
    }

    /** O mesmo, a partir dos registros já lidos ({@code S_PA} por código e {@code S_PAPA}). */
    public static Catalogo deRegistros(Map<String, Map<String, String>> bruto,
            Map<String, Map<String, String>> pares, String competencia) {
        Map<String, Procedimento> procedimentos = new LinkedHashMap<>();
        for (Map<String, String> registro : bruto.values()) {
            Procedimento p = deRegistro(registro);
            if (!p.id9().isEmpty()) {
                procedimentos.put(p.codigo(), p);
            }
        }
        return new Catalogo(procedimentos, pares == null ? Map.of() : pares, competencia);
    }

    public int tamanho() {
        return porCodigo.size();
    }

    /** {@code obter}: por 10 dígitos ou, sem o dígito verificador, por 9. */
    public java.util.Optional<Procedimento> obter(String codigo) {
        String d = Normalizacao.soDigitos(codigo);
        return java.util.Optional.ofNullable(d.codePointCount(0, d.length()) >= 10
                ? porCodigo.get(ComoPython.zfill(d, 10)) : porId9.get(ComoPython.zfill(d, 9)));
    }

    /** {@code nomes}: {@code {código de 10 dígitos: nome}} de todos os procedimentos. */
    public Map<String, String> nomes() {
        Map<String, String> m = new LinkedHashMap<>();
        porCodigo.forEach((c, p) -> m.put(c, p.nome()));
        return m;
    }

    /** {@code ocis}: as OCIs que podem ser principal, pelo nome. */
    public List<Procedimento> ocis() {
        return porCodigo.values().stream().filter(p -> p.oci() && p.principal())
                .sorted((a, b) -> ComoPython.comparar(a.nome(), b.nome())).toList();
    }

    /** {@code buscar}: por código (pedaço) ou por nome (palavras em qualquer ordem); as OCIs vêm primeiro. */
    public List<Procedimento> buscar(String termo, boolean somentePrincipais, int limite) {
        String texto = termo == null ? "" : ComoPython.strip(termo);
        if (texto.isEmpty()) {
            List<Procedimento> o = ocis();
            return o.subList(0, Math.min(limite, o.size()));
        }
        String numeros = Normalizacao.soDigitos(texto);
        Stream<Procedimento> achados;
        String semMarcas = texto.replace(".", "").replace("-", "").replace(" ", "");
        if (!numeros.isEmpty() && numeros.codePointCount(0, numeros.length()) == semMarcas.codePointCount(0,
                semMarcas.length())) {
            achados = porCodigo.values().stream().filter(p -> p.codigo().startsWith(numeros)
                    || p.id9().startsWith(numeros));
        } else {
            List<String> palavras = List.of(Normalizacao.normalizarNome(texto).split("(?U)\\s+"));
            achados = porCodigo.values().stream().filter(p -> {
                String nome = Normalizacao.normalizarNome(p.nome());
                return palavras.stream().allMatch(w -> w.isEmpty() || nome.contains(w));
            });
        }
        if (somentePrincipais) {
            achados = achados.filter(Procedimento::principal);
        }
        Comparator<Procedimento> ordem = Comparator.comparing((Procedimento p) -> !p.oci())
                .thenComparing((a, b) -> ComoPython.comparar(a.nome(), b.nome()));
        return achados.sorted(ordem).limit(limite).toList();
    }

    /**
     * {@code pacote}: o principal e os secundários compatíveis (todos marcados por padrão; quem digita desmarca).
     *
     * @throws IllegalArgumentException o procedimento não existe na competência (o {@code KeyError} do Python)
     */
    public Map<String, Object> pacote(String codigo) {
        Procedimento principal = obter(codigo).orElseThrow(() -> new IllegalArgumentException("Procedimento " + codigo
                + " não encontrado no SIGTAP da competência " + competencia + "."));
        List<Map<String, Object>> secundarios = new ArrayList<>();
        List<Map.Entry<String, String>> ordenados = new ArrayList<>(
                pares.getOrDefault(principal.id9(), Map.of()).entrySet());
        ordenados.sort((a, b) -> ComoPython.comparar(a.getKey(), b.getKey()));
        for (Map.Entry<String, String> par : ordenados) {
            Procedimento sec = porId9.get(par.getKey());
            if (sec == null) {
                continue;
            }
            Map<String, Object> m = sec.comoMapa();
            m.put("qtd_max", numero(par.getValue(), 9999));
            m.put("quantidade", 1);
            m.put("marcado", true);
            secundarios.add(m);
        }
        Map<String, Object> p = principal.comoMapa();
        p.put("quantidade", 1);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("principal", p);
        r.put("secundarios", secundarios);
        return r;
    }
}
