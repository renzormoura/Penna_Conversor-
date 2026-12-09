package br.com.penna.web.servicos;

/** Login ou senha incorretos, ou usuário desativado. */
public class AcessoRecusado extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public AcessoRecusado(String mensagem) {
        super(mensagem);
    }
}
