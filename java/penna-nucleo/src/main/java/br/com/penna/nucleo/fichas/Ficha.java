package br.com.penna.nucleo.fichas;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Uma ficha montada ({@code montar_ficha} do Python): o que se escreve sobre o modelo e o que sobra da linha.
 *
 * @param sobrescritas {@code {célula: texto}} aplicado sobre o modelo, na ordem em que foi definido
 * @param cobertos colunas da linha refletidas no formulário
 * @param extras colunas que não couberam (página "OUTROS DADOS DA LINHA")
 * @param blocos seções do formulário e o que cada uma imprime
 * @param ocultar linhas do modelo que saem da ficha
 * @param suprimir células ({linha, coluna}) que não se desenham
 */
public record Ficha(Map<String, String> sobrescritas, Set<String> cobertos, List<Item> extras, List<Bloco> blocos,
        Set<Integer> ocultar, Set<List<Integer>> suprimir) {

    /** Um item de bloco: rótulo, valor e tipo ({@code texto} ou {@code curto}). */
    public record Item(String rotulo, String valor, String tipo) {
    }

    /** Uma seção: título e itens. */
    public record Bloco(String titulo, List<Item> itens) {
    }
}
