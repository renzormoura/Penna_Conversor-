package br.com.penna.nucleo.servicos;

import java.nio.file.Path;

/**
 * O que exportar e para onde (escolhido pelo usuário antes de começar).
 *
 * @param destinoTxt {@code null}: o nome sugerido, ao lado da planilha
 * @param pastaFichas a pasta do PDF das fichas
 */
public record PlanoExportacao(boolean txt, boolean fichas, Path destinoTxt, Path pastaFichas) {

    public PlanoExportacao(boolean txt, boolean fichas) {
        this(txt, fichas, null, null);
    }

    public boolean algoAExportar() {
        return txt || fichas;
    }
}
