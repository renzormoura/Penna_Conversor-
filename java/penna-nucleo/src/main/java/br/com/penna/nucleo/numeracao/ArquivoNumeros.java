package br.com.penna.nucleo.numeracao;

import java.math.BigInteger;

/**
 * O que se sabe de um TXT de numerações recebido, para mostrar na tela ({@code ArquivoNumeros} de {@code lista.py}).
 *
 * @param nome o nome do arquivo
 * @param titulo {@code APAC OCI}, {@code APAC Comum}... (vazio se não houve cabeçalho)
 * @param competencia AAAAMM, se o cabeçalho trouxe
 * @param declarada a quantidade que o cabeçalho declara, ou {@code null}
 * @param lidos quantos números válidos foram lidos
 * @param jaUtilizado o nome do arquivo diz "JA UTILIZADA": os números não são distribuídos
 */
public record ArquivoNumeros(String nome, String titulo, String competencia, BigInteger declarada, int lidos,
        boolean jaUtilizado) {
}
