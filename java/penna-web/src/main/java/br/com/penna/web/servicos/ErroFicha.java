package br.com.penna.web.servicos;

import java.util.List;

/** A ficha não pôde ser salva ou mudada ({@link #problemas()} traz as mensagens para a tela). */
public class ErroFicha extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient List<String> problemas;

    public ErroFicha(List<String> problemas) {
        super(String.join("; ", problemas));
        this.problemas = List.copyOf(problemas);
    }

    public ErroFicha(String problema) {
        this(List.of(problema));
    }

    public List<String> problemas() {
        return problemas;
    }
}
