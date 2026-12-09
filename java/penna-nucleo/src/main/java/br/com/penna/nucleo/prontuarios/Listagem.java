package br.com.penna.nucleo.prontuarios;

import java.util.List;
import java.util.Map;

/**
 * Pacientes visíveis da LISTAGEM, na ordem em que aparecem, e o tamanho da lista inteira (ocultos ou não).
 *
 * @param pacientes cada um com as colunas de {@link Leitura#COLUNAS}, em texto
 * @param total pacientes da aba, ocultos ou não
 */
public record Listagem(List<Map<String, String>> pacientes, int total) {

    public Listagem {
        pacientes = List.copyOf(pacientes);
    }

    /** Os pacientes que o filtro do Excel escondeu. */
    public int ocultos() {
        return total - pacientes.size();
    }
}
