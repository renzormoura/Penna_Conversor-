package br.com.penna.web.atendimento.dados;

/** Tentaram criar um registro sem dizer em que setor (o administrador vendo "todos" precisa escolher um). */
public final class SetorIndefinido extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    public SetorIndefinido() {
        super("Escolha um setor para criar este registro.");
    }
}
