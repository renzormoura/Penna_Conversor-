package br.com.penna.nucleo.numeracao;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Arquivos que o usuário baixa ({@code arquivos.py}): as listas de números que sobraram e que foram usados.
 *
 * <p>A planilha com a numeração preenchida ({@code salvar_planilha_numerada}) depende do Excel e fica para o 2.12, com o
 * leitor de planilha.
 */
public final class Arquivos {

    private Arquivos() {
    }

    /** {@code salvar_lista}: um número por linha (o formato que o programa lê), em UTF-8; devolve quantos gravou. */
    public static int salvarLista(List<String> numeros, Path destino) throws IOException {
        StringBuilder sb = new StringBuilder();
        numeros.forEach(n -> sb.append(n).append(System.lineSeparator()));
        Files.write(destino, sb.toString().getBytes(StandardCharsets.UTF_8));
        return numeros.size();
    }
}
