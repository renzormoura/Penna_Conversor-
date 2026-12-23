package br.com.penna.web.atendimento.servicos;

import br.com.penna.web.atendimento.dados.DadosProfissionaisRepo;
import br.com.penna.web.atendimento.dados.DadosProfissionaisRepo.Dados;
import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.servicos.ErroUsuario;
import br.com.penna.web.servicos.Usuarios;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * Os dados de faturamento de quem atende. Todo campo pode ficar vazio (completa-se depois), mas o que for informado tem de
 * ser válido: um CNS ou CBO errado só apareceria na crítica do BPA, no fim do mês.
 */
public final class DadosProfissionaisServico {

    /** Seis posições; a quinta pode ser letra (há ocupações do SUS assim). */
    private static final Pattern CBO = Pattern.compile("\\d{4}[0-9A-Z]\\d");
    private static final Pattern UF = Pattern.compile("[A-Z]{2}");

    private final Escrita escrita;
    private final DadosProfissionaisRepo repo;
    private final Usuarios usuarios;
    private final Supplier<LocalDateTime> relogio;

    public DadosProfissionaisServico(Escrita escrita, DadosProfissionaisRepo repo, Usuarios usuarios,
            Supplier<LocalDateTime> relogio) {
        this.escrita = escrita;
        this.repo = repo;
        this.usuarios = usuarios;
        this.relogio = relogio;
    }

    private static String limpo(String valor) {
        return valor == null ? "" : valor.strip().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
    }

    /** Lê e confere os campos do formulário ({@code campo} devolve nulo quando não veio). */
    public static Dados ler(UnaryOperator<String> campo) {
        String cns = limpo(campo.apply("cns")).replaceAll("[ .-]", "");
        String cpf = limpo(campo.apply("cpf")).replaceAll("[ .-]", "");
        String cbo = limpo(campo.apply("cbo")).replaceAll("[ .-]", "");
        String conselho = limpo(campo.apply("conselho"));
        String registro = limpo(campo.apply("registro"));
        String uf = limpo(campo.apply("registroUf"));
        if (!cns.isEmpty() && !(cns.matches("\\d{15}") && Documentos.cnsValido(cns))) {
            throw new ErroUsuario("Cartão SUS (CNS) do profissional inválido: confira os 15 números.");
        }
        if (!cpf.isEmpty() && !(cpf.matches("\\d{11}") && Documentos.cpfValido(cpf))) {
            throw new ErroUsuario("CPF do profissional inválido.");
        }
        if (!cbo.isEmpty() && !CBO.matcher(cbo).matches()) {
            throw new ErroUsuario("O CBO tem 6 posições (exemplo: 223605).");
        }
        if (conselho.length() > 20 || registro.length() > 20) {
            throw new ErroUsuario("Conselho e registro têm até 20 letras cada.");
        }
        if (!uf.isEmpty() && !UF.matcher(uf).matches()) {
            throw new ErroUsuario("A UF do conselho tem 2 letras.");
        }
        return new Dados(cns, cpf, cbo, conselho, registro, uf);
    }

    public Dados obter(int usuarioId) {
        return repo.obter(usuarioId).orElse(Dados.VAZIO);
    }

    public Set<Integer> prontos() {
        return repo.prontos();
    }

    /** Grava, se algo mudou. A auditoria guarda só quais campos mudaram, nunca os documentos. */
    public void gravar(int usuarioId, Dados novos, int porId) {
        escrita.rodar(jdbc -> {
            Map<String, String> antes = obter(usuarioId).campos();
            List<String> mudou = novos.campos().entrySet().stream().filter(e -> !e.getValue().equals(antes.get(e.getKey())))
                    .map(Map.Entry::getKey).toList();
            if (mudou.isEmpty()) {
                return;
            }
            repo.gravar(usuarioId, novos, porId);
            Auditoria.registrar(jdbc, relogio.get(), usuarios.loginDe(porId), "usuario", usuarioId, "dados_profissionais",
                    null, String.join(", ", mudou));
        });
    }
}
