package br.com.penna.nucleo.layout;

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

    /** Largura dos campos de texto do bloco 14 (coluna da planilha → largura). Acima disso o gerador corta. */
    public static final Map<String, Integer> LARGURA_TEXTO = Map.ofEntries(
            Map.entry("Nome_Paciente", 30), Map.entry("Nome_Da_Mae", 30), Map.entry("Nome_Do_Responsavel", 30),
            Map.entry("Rua", 30), Map.entry("Numero_Endereco", 5), Map.entry("Complemento", 10),
            Map.entry("Bairro", 30), Map.entry("Email", 40), Map.entry("Nome_Profissional", 30),
            Map.entry("Autorizador_Nome", 30), Map.entry("Cid_Causas_Assoc", 4), Map.entry("No_Prontuario", 10),
            Map.entry("Cod_Orgao_Emiss", 10), Map.entry("INE", 10), Map.entry("Etnia", 4));

    private Constantes() {
    }
}
