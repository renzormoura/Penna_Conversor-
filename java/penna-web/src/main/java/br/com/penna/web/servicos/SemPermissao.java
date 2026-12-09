package br.com.penna.web.servicos;

/** O usuário não pode fazer isto com esta ficha. */
public class SemPermissao extends ErroFicha {

    private static final long serialVersionUID = 1L;

    public SemPermissao(String mensagem) {
        super(mensagem);
    }
}
