package br.com.penna.web.ponte;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A ponte da ficha para o navegador: uma por sessão (login) ({@code ficha/web/ponte_web.py}). É a fronteira entre a
 * camada HTTP ({@code br.com.penna.web.web}) e os serviços: a camada HTTP só conhece esta interface.
 */
public interface PonteDaSessao {

    /**
     * Roda um método da lista branca com os argumentos que a página mandou. Uma chamada por sessão de cada vez.
     * Número de argumentos errado devolve {@code {"ok": false, "erro": "Pedido inválido."}}.
     */
    Map<String, Object> chamar(String metodo, List<Object> argumentos);

    /** Já fez login nesta sessão? */
    boolean entrou();

    /** Quem entrou (para o módulo Atendimento descobrir o perfil dele); vazio sem login. */
    default Optional<br.com.penna.web.servicos.Usuario> usuarioLogado() {
        return Optional.empty();
    }

    /** A própria pessoa trocou a senha nesta sessão: ela continua, as outras sessões dela caem. */
    default void senhaTrocada() {
    }

    /**
     * Guarda um arquivo enviado pela página; devolve {@code {codigo, nome, tamanho}} como o Python.
     *
     * @param limite bytes; acima disso, apaga o que gravou e levanta {@code ErroUsuario} com a mensagem do Python
     * @throws br.com.penna.web.servicos.AcessoRecusado sem login
     */
    Map<String, Object> receber(String nome, InputStream origem, long limite) throws IOException;

    /** O arquivo que o programa gerou nesta sessão, pelo código do download (nunca um caminho vindo da página). */
    Optional<Path> arquivoGerado(String codigo);

    /** Apaga os arquivos temporários da sessão. */
    void encerrar();
}
