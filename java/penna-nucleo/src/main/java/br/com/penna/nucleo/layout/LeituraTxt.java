package br.com.penna.nucleo.layout;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Texto;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Leitura do TXT APAC-MAG já gerado: devolve linhas no formato da planilha, só com o necessário para o resumo
 * ({@code penna/layout/leitura.py}).
 *
 * <p>É o caminho inverso de {@link CorpoApac}: as posições vêm da própria ordem de {@link CorpoApac#CAMPOS}, então uma
 * mudança de layout vale para a escrita e para a leitura. Só saem procedimentos, quantidades, nascimento, sexo e
 * município; nome, CPF, CNS e endereço não são lidos.
 */
public final class LeituraTxt {

    /** Início e fim de cada campo do bloco 14 (o {@code 14} do começo ocupa as duas primeiras posições). */
    private static final Map<String, int[]> POSICOES = posicoes();

    private LeituraTxt() {
    }

    private static Map<String, int[]> posicoes() {
        CorpoApac exemplo = CorpoApac.deLinha(Map.of(), Configuracao.deFabrica());
        Map<String, int[]> p = new HashMap<>();
        int inicio = 2;
        for (String campo : CorpoApac.CAMPOS) {
            int fim = inicio + Texto.tamanho(exemplo.valor(campo));
            p.put(campo, new int[] {inicio, fim});
            inicio = fim;
        }
        return Collections.unmodifiableMap(p);
    }

    private static String campo(String linha, String nome) {
        int[] pos = POSICOES.get(nome);
        return ComoPython.strip(ComoPython.fatia(linha, pos[0], pos[1]));
    }

    /** O resultado da leitura: a competência ({@code AAAAMM}, ou vazia) e uma linha por APAC, na ordem do arquivo. */
    public record Resultado(String competencia, List<Map<String, String>> apacs) {
    }

    /**
     * {@code ler_txt_apac}: a competência e uma linha por APAC.
     *
     * @throws TxtInvalidoException se não houver nenhuma APAC
     */
    public static Resultado ler(String texto) {
        List<Map<String, String>> apacs = new ArrayList<>();
        Map<String, Map<String, String>> porNumero = new HashMap<>();
        String competencia = "";
        for (String linha : ComoPython.linhas(texto)) {
            String tipo = ComoPython.fatia(linha, 0, 2);
            int tamanho = Texto.tamanho(linha);
            if (tipo.equals("14") && tamanho >= 100) {
                String numero = campo(linha, "numero_apac");
                String comp = campo(linha, "competencia");
                if (competencia.isEmpty() && !comp.isEmpty() && !comp.equals(Constantes.COMPETENCIA_INDEFINIDA)) {
                    competencia = comp;
                }
                Map<String, String> registro = new LinkedHashMap<>();
                registro.put("Numero_Apac", numero);
                registro.put("Data_Nascimento", campo(linha, "data_nascimento"));
                registro.put("Sexo", campo(linha, "sexo"));
                registro.put("IBGE", campo(linha, "ibge"));
                registro.put("Cod_Procedimento", campo(linha, "procedimento_principal"));
                registro.put("Quantidade", "");
                apacs.add(registro);
                porNumero.put(numero, registro);
            } else if (tipo.equals("13") && tamanho >= 44) {
                Map<String, String> registro = porNumero.get(ComoPython.strip(ComoPython.fatia(linha, 8, 21)));
                if (registro == null) {
                    continue;
                }
                String codigo = ComoPython.strip(ComoPython.fatia(linha, 21, 31));
                String quantidade = ComoPython.strip(ComoPython.fatia(linha, 37, 44));
                if (registro.get("Quantidade").isEmpty() && codigo.equals(registro.get("Cod_Procedimento"))) {
                    registro.put("Quantidade", quantidade);
                    continue;
                }
                long usados = registro.keySet().stream()
                        .filter(k -> k.startsWith("Sec") && k.endsWith("_Cod_Procedimento")).count();
                if (usados < Constantes.MAX_PROCEDIMENTOS_SECUNDARIOS) {
                    registro.put("Sec" + (usados + 1) + "_Cod_Procedimento", codigo);
                    registro.put("Sec" + (usados + 1) + "_Quantidade", quantidade);
                }
            }
        }
        if (apacs.isEmpty()) {
            throw new TxtInvalidoException("O arquivo não tem nenhuma APAC no formato do TXT APAC-MAG.");
        }
        return new Resultado(competencia, apacs.stream().map(Collections::unmodifiableMap).toList());
    }

    /** O arquivo não tem a estrutura de um TXT APAC-MAG. */
    public static final class TxtInvalidoException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        TxtInvalidoException(String mensagem) {
            super(mensagem);
        }
    }
}
