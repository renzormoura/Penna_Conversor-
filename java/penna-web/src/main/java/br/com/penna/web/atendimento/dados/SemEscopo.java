package br.com.penna.web.atendimento.dados;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marca um repositório cujos dados são de todos os setores (a lista de setores, os bairros). Todo outro repositório do
 * pacote {@code atendimento.dados} é obrigado, pelo ArchUnit, a receber um {@link Escopo} como primeiro parâmetro de
 * cada método público.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface SemEscopo {
    /** Por que estes dados não são de um setor só. */
    String value();
}
