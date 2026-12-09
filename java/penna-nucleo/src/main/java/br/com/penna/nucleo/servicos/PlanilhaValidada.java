package br.com.penna.nucleo.servicos;

import br.com.penna.nucleo.numeracao.Distribuicao;
import br.com.penna.nucleo.validacao.ResultadoValidacao;
import java.util.List;
import java.util.Map;

/**
 * A planilha lida, a competência que vale e o relatório de consistência.
 *
 * @param planilha as linhas (com a numeração distribuída e a competência escolhida aplicadas)
 * @param linhasExcel a linha do Excel de cada linha da planilha
 * @param competencia a escolhida pelo usuário ou, em Automático, a da planilha
 * @param competenciaPlanilha a que a planilha traz
 * @param distribuicao a numeração distribuída pelo programa ({@code null} sem lista de números)
 */
public record PlanilhaValidada(List<Map<String, Object>> planilha, List<Integer> linhasExcel, String competencia,
        ResultadoValidacao ocorrencias, String competenciaPlanilha, Distribuicao distribuicao) {
}
