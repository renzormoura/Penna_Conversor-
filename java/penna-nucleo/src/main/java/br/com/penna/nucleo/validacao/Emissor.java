package br.com.penna.nucleo.validacao;

/** Ponto de emissão de uma linha da planilha: já conhece a competência e o nº da APAC. */
final class Emissor {

    private final Coletor coletor;
    private final String cmpt;
    private final String numApac;

    Emissor(Coletor coletor, String cmpt, String numApac) {
        this.coletor = coletor;
        this.cmpt = cmpt;
        this.numApac = numApac;
    }

    /** Ocorrência que consome o próximo {@code SEQ} numérico. */
    void emitir(String tipo, String cod, String descricao) {
        emitir(tipo, cod, descricao, "");
    }

    /** Ocorrência com rótulo ({@code CORPO}, {@code HABILI}, {@code CNES}); rótulo vazio consome o próximo {@code SEQ}. */
    void emitir(String tipo, String cod, String descricao, String rotulo) {
        coletor.adicionar(cmpt, numApac, tipo, rotulo, cod, descricao);
    }

    /** Como {@link #emitir(String, String, String, String)}, mas com outro nº de APAC na ocorrência. */
    void emitirComApac(String tipo, String cod, String descricao, String rotulo, String outroNumApac) {
        coletor.adicionar(cmpt, outroNumApac, tipo, rotulo, cod, descricao);
    }
}
