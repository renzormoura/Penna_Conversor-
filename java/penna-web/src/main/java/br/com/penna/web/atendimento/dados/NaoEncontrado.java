package br.com.penna.web.atendimento.dados;

/** O registro não existe, ou existe em outro setor (de fora do escopo, para quem pergunta é a mesma coisa). */
public final class NaoEncontrado extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public NaoEncontrado(String o_que) {
        super(o_que + " não encontrado.");
    }
}
