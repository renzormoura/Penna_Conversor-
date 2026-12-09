package br.com.penna.web.web;

/**
 * O banco está respondendo? É o {@code provedor.saudavel()} que o {@code GET /healthz} de {@code ficha/web/servidor.py}
 * consulta. Uma exceção conta como "não saudável".
 */
@FunctionalInterface
public interface Saude {

    boolean saudavel();
}
