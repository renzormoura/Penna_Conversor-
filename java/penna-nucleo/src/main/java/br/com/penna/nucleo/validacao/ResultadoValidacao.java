package br.com.penna.nucleo.validacao;

import java.util.ArrayList;
import java.util.List;

/**
 * O relatório de uma validação ({@code ResultadoValidacao} do Python, que era uma lista com um atributo a mais).
 *
 * @param ocorrencias na ordem em que as regras as emitiram
 * @param regrasDesativadas regras que não rodaram por falta da base (ex.: {@code CEP inexistente (S_CEP)}), para a tela
 *     avisar que a validação foi parcial
 */
public record ResultadoValidacao(List<Ocorrencia> ocorrencias, List<String> regrasDesativadas) {

    public ResultadoValidacao {
        ocorrencias = List.copyOf(ocorrencias);
        regrasDesativadas = List.copyOf(regrasDesativadas);
    }

    /** {@code tem_erros}: há ao menos um {@code ERR}, e o TXT não pode ser gerado. */
    public boolean temErros() {
        return ocorrencias.stream().anyMatch(Ocorrencia::bloqueia);
    }

    /** {@code resumo}: quantos {@code ERR} e quantos avisos. */
    public Resumo resumo() {
        int erros = (int) ocorrencias.stream().filter(Ocorrencia::bloqueia).count();
        return new Resumo(erros, ocorrencias.size() - erros);
    }

    /** O relatório em texto: uma ocorrência por linha no formato do RCONSIST e, no fim, as regras desativadas. */
    public String relatorio() {
        List<String> linhas = new ArrayList<>();
        ocorrencias.forEach(o -> linhas.add(o.linhaRconsist()));
        regrasDesativadas.forEach(r -> linhas.add("REGRA DESATIVADA: " + r));
        return String.join("\n", linhas) + "\n";
    }

    /** Quantidade de erros ({@code ERR}) e de avisos. */
    public record Resumo(int erros, int avisos) {
    }
}
