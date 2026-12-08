package br.com.penna.nucleo.validacao;

import java.util.ArrayList;
import java.util.List;

/** Acumula as ocorrências com a numeração {@code SEQ} do original: recomeça quando muda a competência ou a APAC. */
final class Coletor {

    private final List<Ocorrencia> itens = new ArrayList<>();
    private String cmptAtual;
    private String apacAtual;
    private int contador;

    void adicionar(String cmpt, String numApac, String tipo, String rotuloSeq, String cod, String descricao) {
        if (!cmpt.equals(cmptAtual) || !numApac.equals(apacAtual)) {
            cmptAtual = cmpt;
            apacAtual = numApac;
            contador = 0;
        }
        String seq;
        if (rotuloSeq.isEmpty()) {
            contador++;
            seq = String.format("%06d", contador);
        } else {
            seq = rotuloSeq;
        }
        itens.add(new Ocorrencia(cmpt, numApac, tipo, seq, cod, descricao));
    }

    List<Ocorrencia> itens() {
        return itens;
    }
}
