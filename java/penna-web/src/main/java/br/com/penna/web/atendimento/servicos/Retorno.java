package br.com.penna.web.atendimento.servicos;

import java.util.Map;

/**
 * O resultado de um pedido de gravação: o id criado (se deu certo) ou os erros por campo (a chave {@code "_"} é o erro
 * geral, que não é de um campo só).
 */
public record Retorno(Integer id, Map<String, String> erros) {

    public static Retorno deu(int id) {
        return new Retorno(id, Map.of());
    }

    public static Retorno falhou(Map<String, String> erros) {
        return new Retorno(null, erros);
    }

    public static Retorno falhou(String mensagem) {
        return new Retorno(null, Map.of("_", mensagem));
    }

    public boolean ok() {
        return erros.isEmpty();
    }
}
