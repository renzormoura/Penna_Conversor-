package br.com.penna.web.servicos;

import java.util.List;

/** Dados do paciente inválidos ({@link #problemas()} traz a lista para a tela). */
public class ErroPaciente extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final transient List<String> problemas;

    public ErroPaciente(List<String> problemas) {
        super(String.join("; ", problemas));
        this.problemas = List.copyOf(problemas);
    }

    public List<String> problemas() {
        return problemas;
    }
}
