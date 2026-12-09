package br.com.penna.web.servicos;

import br.com.penna.nucleo.numeracao.Indefinidos;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Programa de pagamento da APAC: a série (quinto dígito) que o SIGTAP não decide sozinho ({@code programas.py}). */
public final class Programas {

    public static final Map<String, String> TIPO_DA_SERIE = Map.of("2", "comum", "6", "cirurgia", "7", "oci", "9",
            "creditos");
    public static final Map<String, String> ROTULOS = Map.of(
            "2", "Comum (2)", "6", "Cirurgia eletiva (6)", "7", "Mais Acesso a Especialistas (7)",
            "9", "Agora Tem Especialistas, Créditos Financeiros (9)");
    public static final Map<String, String> FONTES = fontes0();
    public static final String RACA_INDIGENA = "05";

    private Programas() {
    }

    private static Map<String, String> fontes0() {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("01", "Serviço de saúde da atenção especializada");
        f.put("02", "Equipes volantes da atenção especializada");
        f.put("03", "Crédito financeiro: parcelas vencidas e vincendas");
        f.put("04", "Crédito financeiro: transação tributária");
        return f;
    }

    /** {@code opcoes}: as séries entre as quais o digitador escolhe (vazio: o programa decide sozinho). */
    public static List<Map<String, String>> opcoes(String codigo) {
        String d = Normalizacao.soDigitos(codigo);
        String base = d.substring(0, d.offsetByCodePoints(0, Math.min(9, d.codePointCount(0, d.length()))));
        String[] series;
        if (Indefinidos.IMAGEM_E_PMAE.contains(base)) {
            series = new String[] {"7", "9"};
        } else if (Indefinidos.CIRURGIA_AMBULATORIAL.contains(base)) {
            series = new String[] {"6", "9"};
        } else if (Indefinidos.RADIOTERAPIA.contains(base)) {
            series = new String[] {"2", "9"};
        } else {
            return List.of();
        }
        List<Map<String, String>> r = new ArrayList<>();
        for (String s : series) {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("serie", s);
            m.put("rotulo", ROTULOS.get(s));
            r.add(m);
        }
        return r;
    }

    /** {@code fontes}. */
    public static List<Map<String, String>> fontes() {
        List<Map<String, String>> r = new ArrayList<>();
        FONTES.forEach((c, t) -> {
            Map<String, String> m = new LinkedHashMap<>();
            m.put("codigo", c);
            m.put("rotulo", t);
            r.add(m);
        });
        return r;
    }

    /** {@code problemas_da_serie}: o que falta para a série 9 receber número (as outras séries não pedem mais nada). */
    public static List<String> problemasDaSerie(String serie, String fonte, Map<String, Object> paciente) {
        List<String> p = new ArrayList<>();
        if (!"9".equals(serie)) {
            return p;
        }
        if (!FONTES.containsKey(fonte)) {
            p.add("A série 9 exige a fonte orçamentária.");
        }
        Object cpf = paciente.get("cpf");
        boolean semCpf = cpf == null || "".equals(cpf);
        if (semCpf && !RACA_INDIGENA.equals(paciente.get("raca"))) {
            p.add("A série 9 exige o CPF do paciente (só indígena pode usar o CNS).");
        }
        return p;
    }
}
