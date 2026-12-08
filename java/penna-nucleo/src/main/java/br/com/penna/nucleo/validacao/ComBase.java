package br.com.penna.nucleo.validacao;

import java.util.function.Predicate;

/** O que as regras de linha e as de item têm em comum: a base que exigem. */
interface ComBase {

    Predicate<Contexto> baseAusente();

    String desativada();

    boolean sigtap();

    /** {@code esta_desativada}: a base falta (e, se é regra do SIGTAP, o SIGTAP está ligado). */
    default boolean estaDesativada(Contexto ctx, boolean sigtapAtivo) {
        if (baseAusente() == null || sigtap() && !sigtapAtivo) {
            return false;
        }
        return baseAusente().test(ctx);
    }
}
