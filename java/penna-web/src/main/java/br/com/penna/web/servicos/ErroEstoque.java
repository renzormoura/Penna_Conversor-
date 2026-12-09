package br.com.penna.web.servicos;

/** Problema com a importação ou com o estoque (mensagem própria para a tela). */
public class ErroEstoque extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ErroEstoque(String mensagem) {
        super(mensagem);
    }
}
