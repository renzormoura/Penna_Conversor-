package br.com.penna.nucleo.xlsx;

/** O que o pandas lê de uma célula de erro do Excel ({@code #DIV/0!} e afins): {@code NaN}, que a planilha troca por vazio. */
public enum CelulaErro {
    ERRO
}
