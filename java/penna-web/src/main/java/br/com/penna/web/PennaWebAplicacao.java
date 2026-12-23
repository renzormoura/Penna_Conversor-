package br.com.penna.web;

import br.com.penna.web.atendimento.migracao.MigrarFisioViewer;
import br.com.penna.web.web.ConfiguracaoWeb;
import br.com.penna.web.web.CriarAdmin;
import java.util.Arrays;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Ponto de entrada do Penna Web em Java (substitui {@code python -m ficha.web} na fase F7).
 *
 * <p>{@code @SpringBootApplication} liga três coisas: procura componentes ({@code @Component}, {@code @RestController}
 * etc.) a partir deste pacote, aplica a configuração automática das bibliotecas que estão no pom e lê o
 * {@code application.properties}.
 *
 * <p>Com o argumento {@code --criar-admin} não sobe o servidor: cria o primeiro administrador
 * ({@code python -m ficha.web.criar_admin}). Sem {@code PENNA_DATABASE_URL} recusa a partida com a mensagem do Python.
 */
@SpringBootApplication
public class PennaWebAplicacao {

    public static void main(String[] args) {
        if (Arrays.asList(args).contains(CriarAdmin.ARGUMENTO)) {
            System.exit(CriarAdmin.rodar(false));
        }
        if (Arrays.asList(args).contains(CriarAdmin.ARGUMENTO_OCULTO)) {
            System.exit(CriarAdmin.rodar(true));
        }
        if (Arrays.asList(args).contains(MigrarFisioViewer.ARGUMENTO)) {
            System.exit(MigrarFisioViewer.rodar(args));
        }
        if (ConfiguracaoWeb.doAmbiente(ConfiguracaoWeb.ambienteDoProcesso()).banco().isEmpty()) {
            System.err.println(ConfiguracaoWeb.SEM_BANCO);
            System.exit(1);
        }
        SpringApplication.run(PennaWebAplicacao.class, args);
    }
}
