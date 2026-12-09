package br.com.penna.nucleo.servicos;

import java.nio.file.Path;

/**
 * O que foi gerado. A remessa nunca bloqueia: a falha dela vira {@code avisoRemessa}.
 *
 * @param fichas o PDF único com todas as fichas
 */
public record ResultadoExportacao(Path txt, Path comprovante, Path demonstrativo, String avisoRemessa, Path fichas,
        int totalFichas) {

    public ResultadoExportacao() {
        this(null, null, null, "", null, 0);
    }

    public ResultadoExportacao {
        avisoRemessa = avisoRemessa == null ? "" : avisoRemessa;
    }
}
