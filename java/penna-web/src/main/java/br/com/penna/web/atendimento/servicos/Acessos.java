package br.com.penna.web.atendimento.servicos;

import br.com.penna.web.atendimento.dados.PerfisRepo;
import br.com.penna.web.atendimento.dados.PerfisRepo.Perfil;
import br.com.penna.web.servicos.Usuario;
import java.util.Optional;

/**
 * Descobre o tipo de quem entrou. Na ordem: conta escondida (administrador); master; perfil de setor (coordenação ou
 * funcionário); analista ou administrador do Penna (faturamento); quem só digita no Penna (funcionário do CEOF).
 */
public final class Acessos {

    private final PerfisRepo perfis;

    public Acessos(PerfisRepo perfis) {
        this.perfis = perfis;
    }

    /** Vazio: o usuário não tem acesso ao Atendimento. */
    public Optional<Acesso> de(Usuario usuario) {
        if (usuario.administra() && perfis.oculto(usuario.id())) {
            return semSetor(usuario, Perfil.ADMINISTRADOR);
        }
        if (usuario.somenteTotais()) {
            return semSetor(usuario, Perfil.MASTER);
        }
        Optional<PerfisRepo.PerfilDeUsuario> perfil = perfis.obter(usuario.id());
        if (perfil.filter(p -> p.perfil() != Perfil.ADMINISTRADOR).isPresent()) {
            return doSetor(usuario, perfil.get());
        }
        if (perfil.isPresent() || usuario.veTodosOsSetores()) {
            return semSetor(usuario, Perfil.FATURAMENTO);
        }
        perfis.funcionarioDoCeof(usuario.id());
        return perfis.obter(usuario.id()).flatMap(p -> doSetor(usuario, p));
    }

    private static Optional<Acesso> semSetor(Usuario usuario, Perfil perfil) {
        return Optional.of(new Acesso(usuario.id(), usuario.nome(), perfil, null, false));
    }

    private static Optional<Acesso> doSetor(Usuario usuario, PerfisRepo.PerfilDeUsuario p) {
        return Optional.of(new Acesso(usuario.id(), usuario.nome(), p.perfil(), p.setorId(), p.deveTrocarSenha()));
    }
}
