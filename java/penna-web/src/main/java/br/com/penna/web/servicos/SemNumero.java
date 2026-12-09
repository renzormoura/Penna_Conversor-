package br.com.penna.web.servicos;

/** Não há número livre do tipo pedido no mês da ficha. */
public class SemNumero extends ErroEstoque {

    private static final long serialVersionUID = 1L;

    public SemNumero(String mensagem) {
        super(mensagem);
    }
}
