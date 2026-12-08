package br.com.penna.nucleo.caminhos;

import java.nio.file.Path;

/**
 * Pastas que vêm de fora do programa ({@code penna/paths.py} e {@code reference.legacy_install_dir}).
 *
 * <p>Nenhuma pasta fixa no código: o padrão pode ser trocado por variável de ambiente, como no Python.
 */
public final class Caminhos {

    /** Variável que aponta a instalação do programa antigo APAC-MAG. */
    public static final String VARIAVEL_INSTALACAO = "PENNA_APAC_DIR";

    private Caminhos() {
    }

    /**
     * {@code legacy_install_dir}: a instalação do programa original ({@code PENNA_APAC_DIR}, padrão {@code C:/APAC}).
     *
     * <p>Pode conter dado real: só é lida, nunca copiada para o projeto.
     */
    public static Path instalacaoAntiga() {
        String valor = System.getenv(VARIAVEL_INSTALACAO);
        return Path.of(valor != null ? valor : "C:/APAC");
    }
}
