package br.com.penna.nucleo.layout;

import br.com.penna.nucleo.core.Competencia;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * As partes de {@code penna/layout/workbook.py} que não dependem do Excel. Uma planilha é uma lista de linhas, cada
 * linha um mapa coluna → valor na ordem das colunas. A leitura do arquivo {@code .xlsx} em si é do passo 2.12.
 */
public final class Planilha {

    private Planilha() {
    }

    /** {@code competencia_da_planilha}: o mês dos formulários, a primeira competência identificada nas linhas. */
    public static String competencia(List<? extends Map<String, ?>> planilha) {
        for (Map<String, ?> linha : planilha) {
            String c = Competencia.doFormulario(linha);
            if (!c.isEmpty()) {
                return c;
            }
        }
        return "";
    }

    /**
     * {@code aplicar_competencia}: cópia da planilha com todas as linhas na competência escolhida pelo usuário. A coluna
     * {@code Competencia} é a primeira que a competência do formulário consulta, então valida, gera o TXT e nomeia o
     * arquivo com o mês escolhido, mesmo que a planilha traga outro.
     */
    public static List<Map<String, Object>> aplicarCompetencia(List<? extends Map<String, ?>> planilha,
            String competencia) {
        return planilha.stream().map(linha -> {
            Map<String, Object> copia = new LinkedHashMap<>(linha);
            copia.put("Competencia", competencia);
            return copia;
        }).toList();
    }
}
