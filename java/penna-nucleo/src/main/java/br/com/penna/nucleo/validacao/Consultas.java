package br.com.penna.nucleo.validacao;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.referencia.Tabelas;
import br.com.penna.nucleo.referencia.Vigencia;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Índices em memória derivados das tabelas SIA/SIGTAP, na vigência da competência ({@code penna/validation/lookups.py}).
 *
 * <p>Toda consulta devolve {@code null} quando a base não existe: a regra correspondente fica desativada, nunca gera
 * falso positivo. Os mapas guardam a ordem da tabela, como o dicionário do Python.
 */
public final class Consultas {

    private Consultas() {
    }

    private static List<Map<String, String>> tabela(Tabelas tabelas, String nome, String sigtapCompetencia) {
        List<Map<String, String>> r = tabelas.carregar(nome, sigtapCompetencia).orElse(null);
        return r == null || r.isEmpty() ? null : r;
    }

    /** {@code r.get(campo) or ""}. */
    private static String campo(Map<String, String> r, String campo) {
        String v = r.get(campo);
        return v == null ? "" : v;
    }

    /** {@code (r.get(campo) or "").strip()}. */
    private static String limpo(Map<String, String> r, String campo) {
        return ComoPython.strip(campo(r, campo));
    }

    /** {@code carregar_base_ceps}: os CEPs da S_CEP; {@code null} se ausente. */
    public static Set<String> baseCeps(Tabelas tabelas) {
        List<Map<String, String>> registros = tabela(tabelas, "S_CEP", null);
        if (registros == null) {
            return null;
        }
        Set<String> ceps = new LinkedHashSet<>();
        for (Map<String, String> r : registros) {
            if (!campo(r, "CEP").isEmpty()) {
                ceps.add(r.get("CEP"));
            }
        }
        return ceps;
    }

    /**
     * {@code carregar_catalogo_procedimentos}: a S_PA indexada por código, na versão vigente na competência (a mais
     * alta {@code <= competencia}, nunca uma futura); sem competência, a mais recente da tabela. {@code null} desativa
     * as regras (tabela ausente ou sem versão vigente para o mês).
     */
    public static Map<String, Map<String, String>> catalogoProcedimentos(Tabelas tabelas, String competencia,
            String sigtapCompetencia) {
        List<Map<String, String>> registros = tabela(tabelas, "S_PA", sigtapCompetencia);
        if (registros == null) {
            return null;
        }
        if (!competencia.isEmpty()) {
            registros = Vigencia.porCompetencia(registros, "PA_CMP", competencia);
        } else {
            String maisRecente = "";
            for (Map<String, String> r : registros) {
                if (ComoPython.comparar(campo(r, "PA_CMP"), maisRecente) > 0) {
                    maisRecente = campo(r, "PA_CMP");
                }
            }
            String escolhida = maisRecente;
            registros = registros.stream().filter(r -> campo(r, "PA_CMP").equals(escolhida)).toList();
        }
        Map<String, Map<String, String>> catalogo = new LinkedHashMap<>();
        for (Map<String, String> r : registros) {
            if (!campo(r, "PA_ID").isEmpty()) {
                catalogo.put(r.get("PA_ID"), r);
            }
        }
        return catalogo.isEmpty() ? null : catalogo;
    }

    /** {@code pares_secundarios}: a S_PAPA da competência, {@code {principal: {secundário: qtmax}}}. */
    public static Map<String, Map<String, String>> paresSecundarios(Tabelas tabelas, String competencia,
            String sigtapCompetencia) {
        List<Map<String, String>> registros = tabela(tabelas, "S_PAPA", sigtapCompetencia);
        if (registros == null) {
            return null;
        }
        Map<String, Map<String, String>> pares = new LinkedHashMap<>();
        for (Map<String, String> r : Vigencia.porCompetencia(registros, "PAPA_CMP", competencia)) {
            String principal = limpo(r, "PAPA_PRINC");
            String secundario = limpo(r, "PAPA_SECUN");
            if (!principal.isEmpty() && !secundario.isEmpty()) {
                pares.computeIfAbsent(principal, k -> new LinkedHashMap<>()).put(secundario, limpo(r, "PAPA_QTMAX"));
            }
        }
        return pares;
    }

    /** {@code habilitacoes_exigidas}: a S_PAHA da competência, {@code {procedimento: {habilitações}}}. */
    public static Map<String, Set<String>> habilitacoesExigidas(Tabelas tabelas, String competencia,
            String sigtapCompetencia) {
        return agrupar(tabela(tabelas, "S_PAHA", sigtapCompetencia), "PAHA_CMP", "PAHA_PA", "PAHA_HA", competencia);
    }

    /** {@code regras_condicionadas}: a S_PAREGR da competência, {@code {procedimento: {regras}}}; vazio se ausente. */
    public static Map<String, Set<String>> regrasCondicionadas(Tabelas tabelas, String competencia,
            String sigtapCompetencia) {
        Map<String, Set<String>> r = agrupar(tabela(tabelas, "S_PAREGR", sigtapCompetencia), "REG_CMP", "REG_PA",
                "REG_REGRA", competencia);
        return r == null ? new LinkedHashMap<>() : r;
    }

    private static Map<String, Set<String>> agrupar(List<Map<String, String>> registros, String campoCompetencia,
            String campoChave, String campoValor, String competencia) {
        if (registros == null) {
            return null;
        }
        Map<String, Set<String>> grupos = new LinkedHashMap<>();
        for (Map<String, String> r : Vigencia.porCompetencia(registros, campoCompetencia, competencia)) {
            String chave = limpo(r, campoChave);
            String valor = limpo(r, campoValor);
            if (!chave.isEmpty() && !valor.isEmpty()) {
                grupos.computeIfAbsent(chave, k -> new LinkedHashSet<>()).add(valor);
            }
        }
        return grupos;
    }

    /** {@code cids_validos_de}: os códigos de CID vigentes na competência; {@code null} sem registros. */
    public static Set<String> cidsValidosDe(List<Map<String, String>> registros, String competencia) {
        if (registros == null || registros.isEmpty()) {
            return null;
        }
        Set<String> validos = new LinkedHashSet<>();
        for (Map<String, String> r : Vigencia.porFaixa(registros, "CMP_INI", "CMP_FIM", competencia)) {
            if (!campo(r, "CD_COD").isEmpty()) {
                validos.add(ComoPython.upper(limpo(r, "CD_COD")));
            }
        }
        return validos;
    }

    /** {@code indice_restricoes_sexo}: {@code {CD_COD: RESTRSEXO}}; a primeira ocorrência de cada código vence. */
    public static Map<String, String> indiceRestricoesSexo(List<Map<String, String>> registros) {
        if (registros == null || registros.isEmpty()) {
            return null;
        }
        Map<String, String> indice = new LinkedHashMap<>();
        for (Map<String, String> r : registros) {
            String cod = ComoPython.upper(limpo(r, "CD_COD"));
            if (!cod.isEmpty()) {
                indice.putIfAbsent(cod, limpo(r, "RESTRSEXO"));
            }
        }
        return indice;
    }

    /**
     * {@code restricao_sexo_cid}: o {@code RESTRSEXO} do CID (1 = só masculino, 2 = só feminino), pelo índice ou, sem
     * ele, percorrendo os registros; {@code null} se o CID não consta ou não há base.
     */
    static String restricaoSexoCid(String cod, Map<String, String> indice, List<Map<String, String>> registros) {
        if (indice != null) {
            return indice.containsKey(cod) ? ComoPython.strip(indice.get(cod)) : null;
        }
        if (registros == null) {
            return null;
        }
        for (Map<String, String> r : registros) {
            if (ComoPython.upper(limpo(r, "CD_COD")).equals(cod)) {
                return limpo(r, "RESTRSEXO");
            }
        }
        return null;
    }
}
