package br.com.penna.nucleo.remessa;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Texto;
import br.com.penna.nucleo.referencia.Tabelas;
import java.util.List;
import java.util.Map;

/**
 * Órgão responsável e destino da remessa ({@code dados_estabelecimento} de {@code establishment.py}).
 *
 * @param nome órgão responsável pela informação
 * @param sigla sigla do órgão
 * @param cgc CGC, só dígitos
 * @param destino secretaria de saúde destino
 * @param indicador {@code M} (municipal) ou {@code E} (estadual)
 * @param cnes CNES da unidade, só dígitos (pode ser vazio)
 */
public record Estabelecimento(String nome, String sigla, String cgc, String destino, String indicador, String cnes) {

    /** Lê a S_SS das tabelas e monta os dados (ver {@link #dados(Configuracao, List)}). */
    public static Estabelecimento dados(Configuracao config, Tabelas tabelas) {
        return dados(config, tabelas.carregar("S_SS").orElse(null));
    }

    /**
     * A S_SS do programa original (o primeiro registro), com o {@code header} do {@code penna_config.json} no lugar do
     * que faltar.
     *
     * @param registrosSs os registros da S_SS, ou {@code null} se a tabela não existe
     */
    public static Estabelecimento dados(Configuracao config, List<Map<String, String>> registrosSs) {
        Map<String, Object> h = config.cabecalho();
        String nome = Texto.maiusculas(h.getOrDefault("orgao_responsavel", ""));
        String cgc = Formatacao.digitos(h.getOrDefault("cgc", ""), "");
        String destino = Texto.maiusculas(h.getOrDefault("destino", ""));
        String indicador = h.containsKey("destino_indicador") ? primeiro(h.get("destino_indicador")) : "M";
        if (registrosSs == null || registrosSs.isEmpty()) {
            return new Estabelecimento(nome, "", cgc, destino, indicador, "");
        }
        Map<String, String> ss = registrosSs.get(0);
        return new Estabelecimento(
                ComoPython.upper(ComoPython.strip(ou(ss.get("SS_UFNOME"), nome))),
                ComoPython.upper(ComoPython.strip(ou(ss.get("SS_SIGL"), ""))),
                Formatacao.digitos(ou(ss.get("SS_CGC"), cgc), ""),
                ComoPython.upper(ComoPython.strip(ou(ss.get("SS_NM"), destino))),
                ComoPython.upper(ComoPython.fatia(ComoPython.strip(ou(ss.get("SS_IN"), indicador)), 0, 1)),
                Formatacao.digitos(ou(ss.get("SS_UPS"), ""), ""));
    }

    /** {@code valor[:1]}: só texto tem fatia (o {@code TypeError} do Python para o resto). */
    private static String primeiro(Object valor) {
        if (valor instanceof String s) {
            return ComoPython.fatia(s, 0, 1);
        }
        throw new IllegalStateException("destino_indicador não é texto: " + valor);
    }

    private static String ou(String valor, String padrao) {
        return valor == null || valor.isEmpty() ? padrao : valor;
    }
}
