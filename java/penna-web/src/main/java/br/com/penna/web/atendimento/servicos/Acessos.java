package br.com.penna.web.atendimento.servicos;

import br.com.penna.web.atendimento.dados.PerfisRepo;
import br.com.penna.web.atendimento.dados.PerfisRepo.Perfil;
import br.com.penna.web.servicos.Usuario;
import java.util.Optional;

/** Descobre o acesso de quem entrou no Penna: pelo perfil de atendimento, ou (administrador do Penna) como administrador. */
public final class Acessos {

    private final PerfisRepo perfis;

    public Acessos(PerfisRepo perfis) {
        this.perfis = perfis;
    }

    /** Vazio: o usuário não tem acesso ao Atendimento. */
    public Optional<Acesso> de(Usuario usuario) {
        Optional<PerfisRepo.PerfilDeUsuario> perfil = perfis.obter(usuario.id());
        if (perfil.isPresent()) {
            return Optional.of(new Acesso(usuario.id(), usuario.nome(), perfil.get().perfil(), perfil.get().setorId(),
                    perfil.get().deveTrocarSenha()));
        }
        if (usuario.administra()) {
            return Optional.of(new Acesso(usuario.id(), usuario.nome(), Perfil.ADMINISTRADOR, null, false));
        }
        return Optional.empty();
    }
}
