package br.com.penna.nucleo.referencia.sigtap;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Texto;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * TXT do SIGTAP para registros no MESMO esquema das tabelas DBF do APAC-MAG ({@code sigtap/parser.py}).
 *
 * <p>O que o validador espera das tabelas:
 * <ul>
 *   <li>procedimentos com 9 dígitos, sem o verificador (o ZIP traz 10);</li>
 *   <li>S_PA: {@code PA_IDADEMN}/{@code PA_IDADEMX} em ANOS (999 = sem limite; o SIGTAP traz meses), {@code PA_SEXO}
 *       M/F/A, {@code PA_QTDMAX}, {@code PA_SECOBRI}, {@code PA_DC};</li>
 *   <li>S_CID: {@code RESTRSEXO} 1 (só masculino), 2 (só feminino) ou 5 (sem restrição), com as categorias de 3
 *       caracteres (o SIGTAP só lista as de 4).</li>
 * </ul>
 * Do ZIP para o DBF: rl_procedimento_regra_cond → S_PAREGR, rl_procedimento_compativel → S_PAPA,
 * rl_procedimento_habilitacao → S_PAHA, tb_procedimento → S_PA, tb_cid → S_CID.
 */
public final class ParserSigtap {

    private ParserSigtap() {
    }

    /** {@code parsear_regras_condicionadas}: rl_procedimento_regra_cond → S_PAREGR. */
    public static List<Map<String, String>> regrasCondicionadas(List<String> linhas, String competencia,
            Map<String, int[]> layout) {
        Map<String, int[]> lay = layout != null ? layout : LayoutSigtap.padrao("rl_procedimento_regra_cond");
        List<Map<String, String>> r = new ArrayList<>();
        for (String linha : linhas) {
            if (Texto.tamanho(linha) >= 14) {
                r.add(registro(
                        "REG_PA", LayoutSigtap.cod9(LayoutSigtap.campo(linha, lay, "CO_PROCEDIMENTO")),
                        "REG_REGRA", LayoutSigtap.campo(linha, lay, "CO_REGRA_CONDICIONADA"),
                        "REG_CMP", competencia,
                        "REG_CHKSM", ""));
            }
        }
        return Collections.unmodifiableList(r);
    }

    /**
     * {@code parsear_pares_compativeis}: rl_procedimento_compativel → S_PAPA. Aceita todos os tipos de
     * compatibilidade: o S_PAPA do APAC-MAG guarda todos os pares.
     */
    public static List<Map<String, String>> paresCompativeis(List<String> linhas, String competencia,
            Map<String, int[]> layout) {
        Map<String, int[]> lay = layout != null ? layout : LayoutSigtap.padrao("rl_procedimento_compativel");
        List<Map<String, String>> r = new ArrayList<>();
        for (String linha : linhas) {
            if (Texto.tamanho(linha) >= 35) {
                r.add(registro(
                        "PAPA_PRINC", LayoutSigtap.cod9(LayoutSigtap.campo(linha, lay, "CO_PROCEDIMENTO_PRINCIPAL")),
                        "PAPA_SECUN", LayoutSigtap.cod9(LayoutSigtap.campo(linha, lay, "CO_PROCEDIMENTO_COMPATIVEL")),
                        "PAPA_QTMAX", LayoutSigtap.campo(linha, lay, "QT_PERMITIDA"),
                        "PAPA_CMP", ou(LayoutSigtap.campo(linha, lay, "DT_COMPETENCIA"), competencia)));
            }
        }
        return Collections.unmodifiableList(r);
    }

    /** {@code parsear_habilitacoes}: rl_procedimento_habilitacao → S_PAHA. */
    public static List<Map<String, String>> habilitacoes(List<String> linhas, String competencia,
            Map<String, int[]> layout) {
        Map<String, int[]> lay = layout != null ? layout : LayoutSigtap.padrao("rl_procedimento_habilitacao");
        List<Map<String, String>> r = new ArrayList<>();
        for (String linha : linhas) {
            if (Texto.tamanho(linha) >= 14) {
                r.add(registro(
                        "PAHA_PA", LayoutSigtap.cod9(LayoutSigtap.campo(linha, lay, "CO_PROCEDIMENTO")),
                        "PAHA_HA", LayoutSigtap.campo(linha, lay, "CO_HABILITACAO"),
                        "PAHA_CMP", ou(LayoutSigtap.campo(linha, lay, "DT_COMPETENCIA"), competencia)));
            }
        }
        return Collections.unmodifiableList(r);
    }

    /**
     * {@code parsear_procedimentos}: tb_procedimento → S_PA. {@code PA_SECOBRI} vem vazio: o SIGTAP não traz o
     * indicador "secundário obrigatório", e vazio mantém essa regra desativada (nunca falso positivo).
     */
    public static List<Map<String, String>> procedimentos(List<String> linhas, String competencia,
            Map<String, int[]> layout) {
        Map<String, int[]> lay = layout != null ? layout : LayoutSigtap.padrao("tb_procedimento");
        int minimo = lay.values().stream().mapToInt(p -> p[1]).max().orElse(0);
        List<Map<String, String>> r = new ArrayList<>();
        for (String linha : linhas) {
            if (Texto.tamanho(linha) < minimo) {
                continue;
            }
            String codigo = ComoPython.digitos(LayoutSigtap.campo(linha, lay, "CO_PROCEDIMENTO"));
            r.add(registro(
                    "PA_ID", LayoutSigtap.cod9(codigo),
                    "PA_DV", ComoPython.fatia(codigo, 9, 10),
                    "PA_DC", LayoutSigtap.campo(linha, lay, "NO_PROCEDIMENTO"),
                    "PA_SEXO", LayoutSigtap.sexoProcedimento(LayoutSigtap.campo(linha, lay, "TP_SEXO")),
                    "PA_QTDMAX", ou(LayoutSigtap.campo(linha, lay, "QT_MAXIMA_EXECUCAO"), "9999"),
                    "PA_IDADEMN", LayoutSigtap.idadeEmAnos(LayoutSigtap.campo(linha, lay, "VL_IDADE_MINIMA")),
                    "PA_IDADEMX", LayoutSigtap.idadeEmAnos(LayoutSigtap.campo(linha, lay, "VL_IDADE_MAXIMA")),
                    "PA_SECOBRI", "",
                    "PA_CMP", ou(LayoutSigtap.campo(linha, lay, "DT_COMPETENCIA"), competencia)));
        }
        return Collections.unmodifiableList(r);
    }

    /**
     * {@code parsear_cids}: tb_cid → S_CID. A categoria de 3 caracteres (A00) é criada sem restrição de sexo, para que
     * o CID de 3 caracteres da planilha não vire "não encontrado".
     */
    public static List<Map<String, String>> cids(List<String> linhas, String competencia, Map<String, int[]> layout) {
        Map<String, int[]> lay = layout != null ? layout : LayoutSigtap.padrao("tb_cid");
        List<Map<String, String>> r = new ArrayList<>();
        Set<String> vistos = new LinkedHashSet<>();
        for (String linha : linhas) {
            if (Texto.tamanho(linha) < 106) {
                continue;
            }
            String codigo = LayoutSigtap.campo(linha, lay, "CO_CID").toUpperCase(Locale.ROOT);
            if (codigo.isEmpty()) {
                continue;
            }
            r.add(cid(codigo, LayoutSigtap.sexoCid(LayoutSigtap.campo(linha, lay, "TP_SEXO"))));
            vistos.add(codigo);
        }
        Set<String> categorias = new TreeSet<>(ComoPython::comparar);
        for (String c : vistos) {
            if (Texto.tamanho(c) == 4) {
                categorias.add(ComoPython.fatia(c, 0, 3));
            }
        }
        categorias.removeAll(vistos);
        for (String categoria : categorias) {
            r.add(cid(categoria, "5"));
        }
        return Collections.unmodifiableList(r);
    }

    private static Map<String, String> cid(String codigo, String restricao) {
        return registro("CD_COD", codigo, "RESTRSEXO", restricao, "CMP_INI", "000000", "CMP_FIM", "999999");
    }

    /** O {@code a or b} do Python para textos. */
    private static String ou(String a, String b) {
        return a.isEmpty() ? b : a;
    }

    private static Map<String, String> registro(String... pares) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < pares.length; i += 2) {
            m.put(pares[i], pares[i + 1]);
        }
        return Collections.unmodifiableMap(m);
    }
}
