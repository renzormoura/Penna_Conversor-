package br.com.penna.web.atendimento.servicos;

import br.com.penna.web.atendimento.dados.Escopo;
import br.com.penna.web.atendimento.dados.PerfisRepo.Perfil;

/**
 * O que um usuário pode fazer no Atendimento: o perfil e (exceto o administrador) o setor onde trabalha.
 *
 * @param setorId nulo para o administrador
 */
public record Acesso(int usuarioId, String nome, Perfil perfil, Integer setorId, boolean deveTrocarSenha) {

    public boolean administrador() {
        return perfil == Perfil.ADMINISTRADOR;
    }

    /** A coordenação, e o administrador, que também a exerce. */
    public boolean coordena() {
        return perfil == Perfil.ADMINISTRADOR || perfil == Perfil.COORDENACAO;
    }

    /**
     * O escopo desta pessoa. Coordenação e funcionário ficam sempre no próprio setor, seja qual for o pedido; só o
     * administrador escolhe ({@code escolha} nulo = todos os setores).
     */
    public Escopo escopo(Integer escolha) {
        if (!administrador()) {
            return setorId == null ? Escopo.nenhum() : Escopo.setor(setorId);
        }
        return escolha == null ? Escopo.todos() : Escopo.setor(escolha);
    }
}
