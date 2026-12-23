package br.com.penna.web.atendimento.servicos;

import br.com.penna.web.atendimento.dados.BairrosRepo;
import br.com.penna.web.atendimento.dados.EquipeRepo;
import br.com.penna.web.atendimento.dados.EquipeRepo.Membro;
import br.com.penna.web.atendimento.dados.Escopo;
import br.com.penna.web.atendimento.dados.ListasRepo;
import br.com.penna.web.atendimento.dados.ListasRepo.Lista;
import br.com.penna.web.atendimento.dados.NaoEncontrado;
import br.com.penna.web.atendimento.dados.PerfisRepo.Perfil;
import br.com.penna.web.atendimento.dados.TiposTratamentoRepo;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.servicos.ErroUsuario;
import br.com.penna.web.servicos.Estoque;
import br.com.penna.web.servicos.Usuario;
import br.com.penna.web.servicos.Usuarios;
import br.com.penna.web.web.ErroHttp;
import java.util.HashSet;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;

/**
 * As configurações de cada setor: listas, tratamentos e equipe. A coordenação só mexe no próprio setor; o administrador, no
 * setor que escolheu; o faturamento, nas listas e nos tratamentos do setor que escolheu. Todas as operações exigem um setor só (o escopo "todos" não configura nada).
 */
public final class ConfiguracoesServico {

    /** O "setor" do Penna que as contas do Atendimento recebem: não casa com nenhum setor de ficha do faturamento. */

    private static final Pattern COR = Pattern.compile("#[0-9a-fA-F]{6}");
    private static final Pattern LOGIN = Pattern.compile("[a-z0-9._-]{3,40}");

    private final Escrita escrita;
    private final ListasRepo listas;
    private final TiposTratamentoRepo tipos;
    private final EquipeRepo equipe;
    private final Usuarios usuarios;
    private final BairrosRepo bairros;
    private final DadosProfissionaisServico dados;

    public ConfiguracoesServico(Escrita escrita, ListasRepo listas, TiposTratamentoRepo tipos, EquipeRepo equipe,
            Usuarios usuarios, BairrosRepo bairros, DadosProfissionaisServico dados) {
        this.dados = dados;
        this.bairros = bairros;
        this.escrita = escrita;
        this.listas = listas;
        this.tipos = tipos;
        this.equipe = equipe;
        this.usuarios = usuarios;
    }

    private static void exigirCoordenacao(Acesso acesso) {
        if (!acesso.coordena()) {
            throw new ErroHttp(403, "Só a coordenação mexe nas configurações.");
        }
    }

    private static void exigirConfiguracao(Acesso acesso) {
        if (!acesso.configura()) {
            throw new ErroHttp(403, "Só a coordenação e o faturamento mexem nos tratamentos e nas listas.");
        }
    }

    private static String nome(String valor) {
        return valor == null ? "" : valor.strip().replaceAll("\\s+", " ");
    }

    // ------------------------------------------------------------------ listas

    public Retorno adicionarItem(Acesso acesso, Escopo escopo, Lista lista, String nome) {
        exigirConfiguracao(acesso);
        String n = nome(nome);
        if (n.isEmpty() || n.length() > 120) {
            return Retorno.falhou("Informe um nome (até 120 letras).");
        }
        try {
            return Retorno.deu(listas.criar(escopo, lista, n));
        } catch (DuplicateKeyException e) {
            return Retorno.falhou("Já existe um item com esse nome.");
        }
    }

    public Retorno renomearItem(Acesso acesso, Escopo escopo, Lista lista, int id, String nome) {
        exigirConfiguracao(acesso);
        String n = nome(nome);
        if (n.isEmpty() || n.length() > 120) {
            return Retorno.falhou("Informe um nome (até 120 letras).");
        }
        try {
            if (!listas.renomear(escopo, lista, id, n)) {
                throw new NaoEncontrado("Item");
            }
            return Retorno.deu(id);
        } catch (DuplicateKeyException e) {
            return Retorno.falhou("Já existe um item com esse nome.");
        }
    }

    public void ativarItem(Acesso acesso, Escopo escopo, Lista lista, int id, boolean ativo) {
        exigirConfiguracao(acesso);
        if (!listas.definirAtivo(escopo, lista, id, ativo)) {
            throw new NaoEncontrado("Item");
        }
    }

    // ------------------------------------------------------------------ bairros (da cidade: valem para todos os setores)

    private static String erroBairro(String n) {
        return n.isEmpty() || n.length() > 120 ? "Informe o nome do bairro (até 120 letras)." : null;
    }

    public Retorno adicionarBairro(Acesso acesso, String nome) {
        exigirConfiguracao(acesso);
        String n = nome(nome);
        if (erroBairro(n) != null) {
            return Retorno.falhou(erroBairro(n));
        }
        return bairros.criar(n) ? Retorno.deu(0) : Retorno.falhou("Já existe um bairro com esse nome.");
    }

    public Retorno renomearBairro(Acesso acesso, int id, String nome) {
        exigirConfiguracao(acesso);
        String n = nome(nome);
        if (erroBairro(n) != null) {
            return Retorno.falhou(erroBairro(n));
        }
        return bairros.renomear(id, n) ? Retorno.deu(id) : Retorno.falhou("Já existe um bairro com esse nome.");
    }

    public void ativarBairro(Acesso acesso, int id, boolean ativo) {
        exigirConfiguracao(acesso);
        bairros.definirAtivo(id, ativo);
    }

    // ------------------------------------------------------------------ tratamentos

    private static Retorno validarTipo(String nome, String cor) {
        if (nome.isEmpty() || nome.length() > 60) {
            return Retorno.falhou("Informe o nome do tratamento (até 60 letras).");
        }
        if (!COR.matcher(cor).matches()) {
            return Retorno.falhou("Escolha uma cor.");
        }
        return null;
    }

    public Retorno adicionarTratamento(Acesso acesso, Escopo escopo, String nome, String cor) {
        exigirConfiguracao(acesso);
        String n = nome(nome);
        Retorno erro = validarTipo(n, cor == null ? "" : cor.strip());
        if (erro != null) {
            return erro;
        }
        int ordem = tipos.listar(escopo, false).stream().mapToInt(t -> t.ordem()).max().orElse(0) + 1;
        try {
            return Retorno.deu(tipos.criar(escopo, n, cor.strip().toLowerCase(), ordem));
        } catch (DuplicateKeyException e) {
            return Retorno.falhou("Já existe um tratamento com esse nome.");
        }
    }

    /** Só o CEOF usa APAC. */
    public Retorno definirApac(Acesso acesso, Escopo escopo, int id, String numeroApac) {
        exigirConfiguracao(acesso);
        if (!equipe.doCeof(escopo) || !(numeroApac.isEmpty() || Estoque.ENTREGAVEIS.contains(numeroApac))) {
            return Retorno.falhou("Este setor não usa APAC ou o tipo de número não existe.");
        }
        if (!tipos.definirApac(escopo, id, numeroApac)) {
            throw new NaoEncontrado("Tratamento");
        }
        return Retorno.deu(id);
    }

    public Retorno editarTratamento(Acesso acesso, Escopo escopo, int id, String nome, String cor, String ordem) {
        exigirConfiguracao(acesso);
        String n = nome(nome);
        Retorno erro = validarTipo(n, cor == null ? "" : cor.strip());
        if (erro != null) {
            return erro;
        }
        int o;
        try {
            o = Integer.parseInt(ordem == null ? "" : ordem.strip());
        } catch (NumberFormatException e) {
            return Retorno.falhou("A ordem é um número.");
        }
        try {
            if (!tipos.atualizar(escopo, id, n, cor.strip().toLowerCase(), o)) {
                throw new NaoEncontrado("Tratamento");
            }
            return Retorno.deu(id);
        } catch (DuplicateKeyException e) {
            return Retorno.falhou("Já existe um tratamento com esse nome.");
        }
    }

    public void ativarTratamento(Acesso acesso, Escopo escopo, int id, boolean ativo) {
        exigirConfiguracao(acesso);
        if (!tipos.definirAtivo(escopo, id, ativo)) {
            throw new NaoEncontrado("Tratamento");
        }
    }

    // ------------------------------------------------------------------ equipe

    /**
     * Cria a conta de uma pessoa da equipe. A coordenação cria funcionários; o administrador, também coordenadores. A senha é
     * provisória: a pessoa troca no primeiro acesso. {@code profissional} devolve os campos do formulário (CNS, CBO…).
     */
    public Retorno criarMembro(Acesso acesso, Escopo escopo, String login, String nome, String senha, String perfil,
            UnaryOperator<String> profissional) {
        exigirCoordenacao(acesso);
        escopo.exigirSetor();
        Perfil p = "COORDENACAO".equals(perfil) ? Perfil.COORDENACAO : Perfil.FUNCIONARIO;
        if (p == Perfil.COORDENACAO && !acesso.administrador()) {
            return Retorno.falhou("Só o administrador cria uma coordenação.");
        }
        String l = login == null ? "" : login.strip().toLowerCase();
        if (!LOGIN.matcher(l).matches()) {
            return Retorno.falhou(java.util.Map.of("login", "Use de 3 a 40 letras minúsculas, números, ponto, hífen ou _."));
        }
        if (nome(nome).isEmpty()) {
            return Retorno.falhou(java.util.Map.of("nome", "Informe o nome."));
        }
        try {
            var doProfissional = DadosProfissionaisServico.ler(profissional);
            return escrita.executar(c -> {
                var criado = usuarios.criar(l, nome(nome), senha, "digitador", setorNoPenna(escopo), usuarios.loginDe(acesso.usuarioId()));
                equipe.criarPerfil(escopo, criado.id(), p, true);
                dados.gravar(criado.id(), doProfissional, acesso.usuarioId());
                return Retorno.deu(criado.id());
            });
        } catch (ErroUsuario e) {
            return Retorno.falhou(e.getMessage());
        }
    }

    /** A equipe do CEOF digita fichas no Penna; a dos outros setores não. */
    private String setorNoPenna(Escopo escopo) {
        return equipe.doCeof(escopo) ? "CEOF" : Usuario.SO_ATENDIMENTO;
    }

    private Membro membro(Escopo escopo, int usuarioId) {
        return equipe.obter(escopo, usuarioId).orElseThrow(() -> new NaoEncontrado("Pessoa da equipe"));
    }

    /** Define uma senha provisória nova (a pessoa troca ao entrar). */
    public Retorno redefinirSenha(Acesso acesso, Escopo escopo, int usuarioId, String senha) {
        exigirCoordenacao(acesso);
        Membro m = membro(escopo, usuarioId);
        if (m.perfil() == Perfil.COORDENACAO && !acesso.administrador() && m.usuarioId() != acesso.usuarioId()) {
            return Retorno.falhou("Só o administrador redefine a senha de uma coordenação.");
        }
        try {
            return escrita.executar(c -> {
                usuarios.redefinirSenha(m.login(), senha, usuarios.loginDe(acesso.usuarioId()));
                equipe.deveTrocarSenha(escopo, usuarioId, true);
                return Retorno.deu(usuarioId);
            });
        } catch (ErroUsuario e) {
            return Retorno.falhou(e.getMessage());
        }
    }

    /** Revoga ou devolve o acesso; ninguém revoga o próprio. */
    public Retorno definirAtivo(Acesso acesso, Escopo escopo, int usuarioId, boolean ativo) {
        exigirCoordenacao(acesso);
        Membro m = membro(escopo, usuarioId);
        if (m.usuarioId() == acesso.usuarioId()) {
            return Retorno.falhou("Você não pode revogar o seu próprio acesso.");
        }
        if (m.perfil() == Perfil.COORDENACAO && !acesso.administrador()) {
            return Retorno.falhou("Só o administrador mexe no acesso de uma coordenação.");
        }
        try {
            usuarios.definirAtivo(m.login(), ativo, usuarios.loginDe(acesso.usuarioId()));
            return Retorno.deu(usuarioId);
        } catch (ErroUsuario e) {
            return Retorno.falhou(e.getMessage());
        }
    }

    /** As agendas que a pessoa enxerga: {@code visiveis} são os ids marcados; o resto do setor fica oculto. */
    public void definirAgendas(Acesso acesso, Escopo escopo, int usuarioId, Set<Integer> visiveis) {
        exigirCoordenacao(acesso);
        Membro m = membro(escopo, usuarioId);
        Set<Integer> ocultos = new HashSet<>();
        for (Membro outro : equipe.listar(escopo)) {
            if (outro.usuarioId() != m.usuarioId() && !visiveis.contains(outro.usuarioId())) {
                ocultos.add(outro.usuarioId());
            }
        }
        equipe.definirOcultas(escopo, usuarioId, ocultos);
    }
}
