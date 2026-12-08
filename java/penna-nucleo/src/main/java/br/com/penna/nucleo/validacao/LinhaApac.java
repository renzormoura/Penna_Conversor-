package br.com.penna.nucleo.validacao;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Competencia;
import br.com.penna.nucleo.core.Datas;
import br.com.penna.nucleo.core.Linhas;
import br.com.penna.nucleo.core.Texto;
import br.com.penna.nucleo.layout.Constantes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Uma APAC da planilha, com os valores que mais de uma regra consulta, calculados uma vez por linha
 * ({@code penna/validation/linha.py}).
 *
 * @param cmpt competência {@code AAAAMM} ({@code ""} se não identificável)
 * @param numApac só os dígitos do nº da APAC
 * @param textoApac o nº da APAC como digitado
 * @param nascimento {@code AAAAMMDD} (pode ser inválido: veja {@code nascimentoValido})
 * @param sexo primeira letra, maiúscula ({@code ""} se ausente)
 * @param itens o principal e os secundários preenchidos
 */
public record LinhaApac(Map<String, ?> row, String cmpt, String numApac, String textoApac, String nascimento,
        boolean nascimentoValido, String sexo, List<Item> itens) {

    /** Um procedimento da linha: código com 10 dígitos (ou mais, se digitado assim) e quantidade (só dígitos). */
    public record Item(String codigo, String quantidade) {
    }

    /** {@code LinhaApac.de}. */
    public static LinhaApac de(Map<String, ?> row) {
        String nascimento = Datas.nascimentoParaTxt(Linhas.valor(row, "Data_Nascimento"));
        return new LinhaApac(
                row,
                Competencia.doFormulario(row),
                Texto.digitos(Linhas.valor(row, "Numero_Apac")),
                Texto.texto(Linhas.valor(row, "Numero_Apac")),
                nascimento,
                Datas.dataReal(nascimento),
                ComoPython.fatia(Texto.maiusculas(Linhas.valor(row, "Sexo")), 0, 1),
                procedimentos(row));
    }

    /** {@code procedimentos_da_linha}: principal e secundários preenchidos, com o código completado até 10 dígitos. */
    static List<Item> procedimentos(Map<String, ?> row) {
        List<Item> itens = new ArrayList<>();
        adicionar(itens, row, "Cod_Procedimento", "Quantidade");
        for (int i = 1; i <= Constantes.MAX_PROCEDIMENTOS_SECUNDARIOS; i++) {
            adicionar(itens, row, "Sec" + i + "_Cod_Procedimento", "Sec" + i + "_Quantidade");
        }
        return List.copyOf(itens);
    }

    private static void adicionar(List<Item> itens, Map<String, ?> row, String colunaCodigo, String colunaQuantidade) {
        String codigo = Texto.digitos(Linhas.valor(row, colunaCodigo));
        if (!codigo.isEmpty()) {
            String quantidade = Texto.digitos(Linhas.valor(row, colunaQuantidade));
            itens.add(new Item(ComoPython.zfill(codigo, 10), quantidade.isEmpty() ? "0" : quantidade));
        }
    }

    /** Há nº de APAC e ele não é só zeros. */
    public boolean numeroValido() {
        return !numApac.isEmpty() && !numApac.chars().allMatch(c -> c == '0');
    }

    /** {@code resolve_row_value} nesta linha. */
    public String valor(String... campos) {
        return Linhas.valor(row, campos);
    }

    Emissor emissor(Coletor coletor) {
        return new Emissor(coletor, cmpt, numApac);
    }
}
