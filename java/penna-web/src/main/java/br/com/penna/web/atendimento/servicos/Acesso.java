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

    /** Administrador, faturamento e master enxergam todos os setores. */
    public boolean veTudo() {
        return perfil == Perfil.ADMINISTRADOR || perfil == Perfil.FATURAMENTO || perfil == Perfil.MASTER;
    }

    /** Faturamento e master não mexem na agenda nem nos pacientes. */
    public boolean somenteLeitura() {
        return perfil == Perfil.FATURAMENTO || perfil == Perfil.MASTER;
    }

    /** Quem cria e desativa contas de outros tipos (a coordenação cria funcionários em Configurações). */
    public boolean gereUsuarios() {
        return perfil == Perfil.ADMINISTRADOR || perfil == Perfil.FATURAMENTO;
    }

    /** A coordenação, e o administrador, que também a exerce. */
    public boolean coordena() {
        return perfil == Perfil.ADMINISTRADOR || perfil == Perfil.COORDENACAO;
    }

    /** Quem mexe em tratamentos e listas: a coordenação no próprio setor; o faturamento, em qualquer um. */
    public boolean configura() {
        return coordena() || gereUsuarios();
    }

    /**
     * O escopo desta pessoa. Coordenação e funcionário ficam sempre no próprio setor, seja qual for o pedido; só quem
     * {@link #veTudo()} escolhe ({@code escolha} nulo = todos os setores).
     */
    public Escopo escopo(Integer escolha) {
        if (!veTudo()) {
            return setorId == null ? Escopo.nenhum() : Escopo.setor(setorId);
        }
        return escolha == null ? Escopo.todos() : Escopo.setor(escolha);
    }
}
