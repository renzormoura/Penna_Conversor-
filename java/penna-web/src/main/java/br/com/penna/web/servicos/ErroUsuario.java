package br.com.penna.web.servicos;

/** Dado de usuário inválido (mensagem própria para a tela). */
public class ErroUsuario extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ErroUsuario(String mensagem) {
        super(mensagem);
    }
}
