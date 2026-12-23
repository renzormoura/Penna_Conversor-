package br.com.penna.web.atendimento.servicos;

import br.com.penna.web.atendimento.dados.NaoEncontrado;
import br.com.penna.web.atendimento.dados.SetoresRepo;
import br.com.penna.web.atendimento.dados.SetoresRepo.Setor;
import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.servicos.Usuarios;
import br.com.penna.web.web.ErroHttp;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.function.Supplier;

/** Criar, renomear e desativar setores: é do faturamento e do administrador. Nada é apagado. */
public final class SetoresServico {

    /** O setor das fichas de APAC: o Penna conta com ele. */
    public static final String CEOF = "ceof";
    private static final int NOME_MAXIMO = 60;

    private final Escrita escrita;
    private final SetoresRepo repo;
    private final Usuarios usuarios;
    private final Supplier<LocalDateTime> relogio;

    public SetoresServico(Escrita escrita, SetoresRepo repo, Usuarios usuarios, Supplier<LocalDateTime> relogio) {
        this.escrita = escrita;
        this.repo = repo;
        this.usuarios = usuarios;
        this.relogio = relogio;
    }

    private static void exigir(Acesso acesso) {
        if (!acesso.gereUsuarios()) {
            throw new ErroHttp(403, "Os setores são do faturamento.");
        }
    }

    private static String nome(String valor) {
        return valor == null ? "" : valor.strip().replaceAll("\\s+", " ");
    }

    private static String cnes(String valor) {
        return valor == null ? "" : valor.replaceAll("[ ./-]", "");
    }

    private Retorno validar(String nome, String cnes, int id) {
        if (nome.isEmpty() || nome.length() > NOME_MAXIMO) {
            return Retorno.falhou("Informe o nome do setor (até " + NOME_MAXIMO + " letras).");
        }
        if (!cnes.isEmpty() && !cnes.matches("\\d{7}")) {
            return Retorno.falhou("CNES do setor: são 7 números.");
        }
        return repo.nomeUsado(nome, id) ? Retorno.falhou("Já existe um setor com esse nome.") : null;
    }

    /** O identificador interno, que não muda quando o setor é renomeado. */
    private String identificador(String nome) {
        String base = Normalizer.normalize(nome, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        base = base.isEmpty() ? "setor" : base;
        String s = base;
        for (int n = 2; repo.porSlug(s).isPresent(); n++) {
            s = base + "-" + n;
        }
        return s;
    }

    private void auditar(Acesso acesso, int id, String acao, String antes, String depois) {
        Auditoria.registrar(escrita.jdbc(), relogio.get(), usuarios.loginDe(acesso.usuarioId()), "setor", id, acao, antes, depois);
    }

    /** @param copiarDe o setor de onde vêm indicações, unidades e motivos de saída (nulo = começa sem listas) */
    public Retorno criar(Acesso acesso, String nome, String cnes, Integer copiarDe) {
        exigir(acesso);
        String n = nome(nome);
        String c = cnes(cnes);
        return escrita.executar(jdbc -> {
            Retorno erro = validar(n, c, 0);
            if (erro != null) {
                return erro;
            }
            int id = repo.criar(n, identificador(n), c);
            if (copiarDe != null) {
                repo.copiarListas(copiarDe, id);
            }
            auditar(acesso, id, "criar", null, n);
            return Retorno.deu(id);
        });
    }

    public Retorno editar(Acesso acesso, int id, String nome, String cnes) {
        exigir(acesso);
        String n = nome(nome);
        String c = cnes(cnes);
        return escrita.executar(jdbc -> {
            Setor antes = repo.porId(id).orElseThrow(() -> new NaoEncontrado("Setor"));
            Retorno erro = validar(n, c, id);
            if (erro != null) {
                return erro;
            }
            repo.atualizar(id, n, c);
            auditar(acesso, id, "editar", antes.nome(), n);
            return Retorno.deu(id);
        });
    }

    /** Desativado, some das escolhas; o histórico fica. */
    public Retorno definirAtivo(Acesso acesso, int id, boolean ativo) {
        exigir(acesso);
        return escrita.executar(jdbc -> {
            Setor s = repo.porId(id).orElseThrow(() -> new NaoEncontrado("Setor"));
            if (!ativo && CEOF.equals(s.slug())) {
                return Retorno.falhou("O CEOF não pode ser desativado: as fichas de APAC dependem dele.");
            }
            int pessoas = ativo ? 0 : repo.pessoasAtivas(id);
            if (pessoas > 0) {
                return Retorno.falhou(pessoas + " pessoa(s) ainda entram por este setor. Desative essas contas em Usuários antes.");
            }
            repo.definirAtivo(id, ativo);
            auditar(acesso, id, ativo ? "ativar" : "desativar", null, s.nome());
            return Retorno.deu(id);
        });
    }
}
