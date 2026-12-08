package br.com.penna.web;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Ponto de entrada do Penna Web em Java (substitui {@code python -m ficha.web} na fase F7).
 *
 * <p>{@code @SpringBootApplication} liga três coisas: procura componentes ({@code @Component}, {@code @RestController}
 * etc.) a partir deste pacote, aplica a configuração automática das bibliotecas que estão no pom e lê o
 * {@code application.properties}.
 */
@SpringBootApplication
public class PennaWebAplicacao {

    public static void main(String[] args) {
        SpringApplication.run(PennaWebAplicacao.class, args);
    }
}
