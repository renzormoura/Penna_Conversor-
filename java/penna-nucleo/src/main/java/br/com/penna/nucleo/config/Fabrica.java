package br.com.penna.nucleo.config;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Valores de fábrica da configuração do estabelecimento ({@code penna/config/factory.py}).
 *
 * <p>A identidade do estabelecimento (órgão, CGC, destino, CNES, município) é um valor <b>inválido de propósito</b>,
 * nunca um prestador real. Enquanto o {@code penna_config.json} não for preenchido, a geração do TXT fica bloqueada
 * ({@link Configuracao#verificar()}).
 */
public final class Fabrica {

    public static final String NAO_CONFIGURADO = "NAO CONFIGURADO";

    /**
     * Versão do cabeçalho por competência ({@code AAAAMM}), conferida nos TXT do programa original. Também está no
     * {@code penna_config.example.json} e vale mesmo sem configuração.
     */
    public static final Map<String, String> VERSAO_POR_MES = Collections.unmodifiableMap(Fabrica.<String>mapa(
            "202510", "Versao 03.18",
            "202511", "Versao 03.18",
            "202512", "Versao 03.18",
            "202601", "Versao 03.19",
            "202602", "Versao 03.21",
            "202603", "Versao 03.21",
            "202605", "Versao 04.01",
            "202606", "Versao 04.01"));

    /** Campo de uma seção do config ({@code header} ou {@code defaults}). */
    public record Campo(String secao, String nome) {
    }

    /** Os campos que identificam o estabelecimento: com o valor de fábrica, o TXT sairia com identidade inválida. */
    public static final List<Campo> CAMPOS_IDENTIDADE = List.of(
            new Campo("header", "orgao_responsavel"),
            new Campo("header", "cgc"),
            new Campo("header", "destino"),
            new Campo("defaults", "Cnes_Executante"),
            new Campo("defaults", "Cod_Orgao_Emiss"),
            new Campo("defaults", "Codigo_Municipio"));

    private Fabrica() {
    }

    /** {@code FALLBACK}: a configuração de fábrica inteira. Cada chamada devolve uma cópia nova, que pode ser alterada. */
    public static Map<String, Object> configuracao() {
        Map<String, Object> header = mapa(
                "orgao_responsavel", NAO_CONFIGURADO,
                "cgc", "00000000000000",
                "destino", NAO_CONFIGURADO,
                "destino_indicador", "M",
                "versao", "Versao 04.01");
        header.put("versao_por_mes", new LinkedHashMap<>(VERSAO_POR_MES));
        // escolhas do usuário pela interface (prevalecem sobre o histórico)
        header.put("versao_escolhas", new LinkedHashMap<>());

        Map<String, Object> defaults = mapa(
                "Codigo_Municipio", "0000000",
                "Cns_Executante", "000000000000000",
                "Numero_Apac_Anterior", "000000000000/0",
                "Cnes_Solicitante", "0000000",
                "Cnes_Executante", "0000000",
                "Tipo_Apac", "003",
                "Nacionalidade", "10",
                "No_Prontuario", "",
                "Cns_Paciente", "",
                "Situacao_De_Rua", "N",
                "Complemento", "",
                "Motivo_Saida", "11",
                "Carater_Atend", "01",
                "Cod_Orgao_Emiss", NAO_CONFIGURADO);

        Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("header", header);
        cfg.put("defaults", defaults);
        return cfg;
    }

    @SuppressWarnings("unchecked")
    private static <V> Map<String, V> mapa(Object... pares) {
        Map<String, V> m = new LinkedHashMap<>();
        for (int i = 0; i < pares.length; i += 2) {
            m.put((String) pares[i], (V) pares[i + 1]);
        }
        return m;
    }
}
