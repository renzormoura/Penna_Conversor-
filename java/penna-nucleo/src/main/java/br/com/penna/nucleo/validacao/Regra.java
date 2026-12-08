package br.com.penna.nucleo.validacao;

import br.com.penna.nucleo.core.ComoPython;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Uma regra de consistência aplicada a cada linha ({@code penna/validation/regra.py}).
 *
 * @param codigos códigos de ocorrência que ela pode emitir (documentação e testes)
 * @param baseAusente diz se a base que a regra exige falta no contexto; nesse caso a regra não dispara (nunca falso
 *     positivo) e é listada como desativada com o texto {@code desativada}. Regras sem base exigida têm {@code null}
 * @param sigtap a regra depende das tabelas SIGTAP e só é listada como desativada quando essas regras estão ligadas
 */
public record Regra(String nome, Verificar verificar, List<String> codigos, Predicate<Contexto> baseAusente,
        String desativada, boolean sigtap) implements ComBase {

    /** Inspeciona a linha e emite ocorrências; devolver {@code true} interrompe as demais regras da linha (fatal). */
    @FunctionalInterface
    interface Verificar {
        boolean verificar(LinhaApac linha, Contexto ctx, Emissor emit);
    }

    /** Regra sem base exigida e que nunca interrompe. */
    static Regra simples(String nome, VerificarSemParar verificar, String... codigos) {
        return new Regra(nome, (l, c, e) -> {
            verificar.verificar(l, c, e);
            return false;
        }, List.of(codigos), null, "", false);
    }

    /** Como {@link Verificar}, para as regras que nunca interrompem. */
    @FunctionalInterface
    interface VerificarSemParar {
        void verificar(LinhaApac linha, Contexto ctx, Emissor emit);
    }

    /**
     * Um procedimento da APAC (principal ou secundário) sob verificação.
     *
     * @param posicao 0 = principal
     * @param pa o registro da S_PA, se a base existe e o código consta
     */
    public record ItemProcedimento(int posicao, String codigo, String quantidade, Map<String, String> pa) {

        /** O código sem o DV (9 dígitos), a chave das tabelas SIGTAP. */
        public String chave() {
            return ComoPython.fatia(codigo, 0, 9);
        }
    }

    /** Regra aplicada a cada procedimento da APAC, na ordem dos procedimentos; não interrompe. */
    public record Item(String nome, VerificarItem verificar, List<String> codigos, Predicate<Contexto> baseAusente,
            String desativada, boolean sigtap) implements ComBase {
    }

    /** Inspeciona um procedimento da linha. */
    @FunctionalInterface
    interface VerificarItem {
        void verificar(ItemProcedimento item, LinhaApac linha, Contexto ctx, Emissor emit);
    }
}
