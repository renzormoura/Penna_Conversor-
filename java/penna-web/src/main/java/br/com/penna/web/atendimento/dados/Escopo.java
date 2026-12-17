package br.com.penna.web.atendimento.dados;

import org.springframework.jdbc.core.simple.JdbcClient.StatementSpec;

/**
 * Quais setores uma operação do Atendimento pode enxergar. É um parâmetro explícito de todo repositório: nada de variável
 * escondida na requisição (foi assim, no FisioViewer, que dados vazaram entre setores).
 *
 * <ul>
 *   <li>{@link #setor(int)}: só aquele setor (coordenação e funcionário; o administrador que escolheu um setor).</li>
 *   <li>{@link #todos()}: o administrador vendo tudo. Só para ler; para criar é preciso um setor ({@link #exigirSetor()}).</li>
 *   <li>{@link #nenhum()}: não vê nada (usuário sem perfil de atendimento).</li>
 * </ul>
 */
public final class Escopo {

    private static final Escopo TODOS = new Escopo(Tipo.TODOS, null);
    private static final Escopo NENHUM = new Escopo(Tipo.NENHUM, null);

    private enum Tipo { SETOR, TODOS, NENHUM }

    private final Tipo tipo;
    private final Integer setorId;

    private Escopo(Tipo tipo, Integer setorId) {
        this.tipo = tipo;
        this.setorId = setorId;
    }

    public static Escopo setor(int setorId) {
        return new Escopo(Tipo.SETOR, setorId);
    }

    public static Escopo todos() {
        return TODOS;
    }

    public static Escopo nenhum() {
        return NENHUM;
    }

    /** O pedaço de SQL que limita {@code coluna} ao escopo: {@code coluna = :setor}, {@code TRUE} ou {@code FALSE}. */
    public String condicao(String coluna) {
        return switch (tipo) {
            case SETOR -> coluna + " = :setor";
            case TODOS -> "TRUE";
            case NENHUM -> "FALSE";
        };
    }

    /** Liga o parâmetro {@code :setor} da {@link #condicao(String)} (sempre ligado; sem uso, o banco o ignora). */
    public StatementSpec aplicar(StatementSpec consulta) {
        return consulta.param("setor", setorId);
    }

    /** O setor onde um registro novo nasce; falha se o escopo não for de um setor só. */
    public int exigirSetor() {
        if (tipo != Tipo.SETOR) {
            throw new SetorIndefinido();
        }
        return setorId;
    }

    /** O setor, se o escopo for de um só. */
    public java.util.OptionalInt setorId() {
        return tipo == Tipo.SETOR ? java.util.OptionalInt.of(setorId) : java.util.OptionalInt.empty();
    }

    public boolean veTudo() {
        return tipo == Tipo.TODOS;
    }

    @Override
    public String toString() {
        return tipo == Tipo.SETOR ? "Escopo[setor=" + setorId + "]" : "Escopo[" + tipo + "]";
    }
}
