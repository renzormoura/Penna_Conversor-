package br.com.penna.nucleo.config;

import java.util.List;

/** {@code ConfigInvalidaError}: config ausente, corrompido ou ainda com valores de fábrica. O TXT não pode sair. */
public class ConfigInvalidaException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final List<String> problemas;

    public ConfigInvalidaException(List<String> problemas) {
        super(String.join("\n", problemas));
        this.problemas = List.copyOf(problemas);
    }

    /** Um motivo por item, para mostrar ao usuário. */
    public List<String> problemas() {
        return problemas;
    }
}
