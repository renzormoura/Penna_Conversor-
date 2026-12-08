package br.com.penna.nucleo.validacao;

import br.com.penna.nucleo.core.ComoPython;

/**
 * Uma linha do relatório de consistência, no formato RCONSIST do programa original ({@code penna/validation/model.py}).
 *
 * <pre>
 *     CMPT.  NUM.APAC      TIPO SEQ.   COD.   DESCRICAO
 *     202511 3325700000066 ERR  000001 000024 PROC.(0905010035) DE APAC PMAE...
 * </pre>
 *
 * <p>Numeração herdada do original: o {@code SEQ} numérico ({@code 000001}, {@code 000002}...) recomeça a cada APAC; as
 * ocorrências de corpo usam o rótulo {@code CORPO}, as de habilitação {@code HABILI} e as de CNES {@code CNES}, e o
 * rótulo não consome número. {@code ERR} bloqueia a exportação; {@code AVS} é listado e permite gerar.
 *
 * @param seq {@code 000001}... ou um rótulo ({@code CORPO}, {@code HABILI}, {@code CNES})
 */
public record Ocorrencia(String cmpt, String numApac, String tipo, String seq, String cod, String descricao) {

    public static final String ERR = "ERR";
    public static final String AVS = "AVS";

    public static final String ROTULO_CORPO = "CORPO";
    public static final String ROTULO_HABILITACAO = "HABILI";
    public static final String ROTULO_CNES = "CNES";

    /** Bloqueia a geração do TXT. */
    public boolean bloqueia() {
        return ERR.equals(tipo);
    }

    /** {@code formatar_linha_rconsist}: a ocorrência exatamente como a linha do RCONSIST do original. */
    public String linhaRconsist() {
        return " " + cmpt + " " + numApac + " " + ComoPython.ljust(tipo, 4) + " " + ComoPython.ljust(seq, 6) + " " + cod
                + " " + descricao;
    }
}
