package br.com.penna.nucleo.layout;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Larguras e constantes do layout fixo do TXT APAC-MAG, conferidas no arquivo real ({@code penna/layout/constants.py}).
 *
 * <p>Estrutura do arquivo:
 * <ul>
 *   <li>{@code 01#APAC}: cabeçalho (134 caracteres);</li>
 *   <li>{@code 14}: corpo da APAC, 537 caracteres (o último é o indicador "sem CPF", sempre {@code N});</li>
 *   <li>{@code 06}: CID principal: tipo + competência + nº da APAC (13) + CID (sem completar);</li>
 *   <li>{@code 13}: procedimento, 44 caracteres de conteúdo + espaços até 97;</li>
 *   <li>toda linha termina em CRLF; a última {@code 13} fica sem os espaços (44) e o arquivo termina com CRLF duplo.</li>
 * </ul>
 */
public final class Constantes {

    /** Bloco 14. */
    public static final int LARGURA_CORPO = 537;
    /** Pessoa sem CPF/Registro Civil (posição 537, layout 07/2026): sempre {@code N} nesta rede. */
    public static final String SEM_CPF_PADRAO = "N";
    /** Bloco 13 completo. */
    public static final int LARGURA_PROCEDIMENTO = 97;
    /** Bloco 13 sem os espaços do fim. */
    public static final int LARGURA_CONTEUDO_PROCEDIMENTO = 44;
    public static final int LARGURA_ORGAO_CABECALHO = 36;
    public static final int LARGURA_DESTINO_CABECALHO = 40;
    public static final int LARGURA_VERSAO_CABECALHO = 12;

    /** Preserva a largura quando o mês não é identificável. */
    public static final String COMPETENCIA_INDEFINIDA = "000000";
    public static final int MAX_PROCEDIMENTOS_SECUNDARIOS = 9;

    /**
     * Largura dos campos de texto do bloco 14 (coluna da planilha → largura). Acima disso o gerador corta. A ordem é a do
     * Python: a validação percorre os campos nela, e ela decide a ordem das ocorrências no relatório.
     */
    public static final Map<String, Integer> LARGURA_TEXTO = emOrdem(
            "Nome_Paciente", 30, "Nome_Da_Mae", 30, "Nome_Do_Responsavel", 30, "Rua", 30, "Numero_Endereco", 5,
            "Complemento", 10, "Bairro", 30, "Email", 40, "Nome_Profissional", 30, "Autorizador_Nome", 30,
            "Cid_Causas_Assoc", 4, "No_Prontuario", 10, "Cod_Orgao_Emiss", 10, "INE", 10, "Etnia", 4);

    private Constantes() {
    }

    private static Map<String, Integer> emOrdem(Object... paresChaveValor) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (int i = 0; i < paresChaveValor.length; i += 2) {
            m.put((String) paresChaveValor[i], (Integer) paresChaveValor[i + 1]);
        }
        return Collections.unmodifiableMap(m);
    }
}
