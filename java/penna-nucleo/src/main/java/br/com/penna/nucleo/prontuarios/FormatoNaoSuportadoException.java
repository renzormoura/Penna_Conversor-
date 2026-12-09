package br.com.penna.nucleo.prontuarios;

import java.io.IOException;

/** Arquivo com extensão que o leitor de Excel não abre ({@code .xls}, {@code .csv}...): o {@code InvalidFileException}. */
public final class FormatoNaoSuportadoException extends IOException {

    private static final long serialVersionUID = 1L;

    FormatoNaoSuportadoException(String mensagem) {
        super(mensagem);
    }
}
