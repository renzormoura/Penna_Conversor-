package br.com.penna.web.servicos;

/** Dado de profissional inválido (mensagem própria para a tela). */
public class ErroProfissional extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ErroProfissional(String mensagem) {
        super(mensagem);
    }
}
