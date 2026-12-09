package br.com.penna.web.web;

import java.util.Set;

/**
 * Os métodos da ponte que a página pode chamar por {@code POST /api/{metodo}} (o {@code METODOS} de
 * {@code ficha/web/servidor.py}). Na montagem vem de {@code PonteWeb.METODOS}; nos testes, de um conjunto fixo.
 */
@FunctionalInterface
public interface ListaBranca {

    Set<String> metodos();
}
