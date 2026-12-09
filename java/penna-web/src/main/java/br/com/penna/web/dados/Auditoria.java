package br.com.penna.web.dados;

import br.com.penna.nucleo.core.JsonPython;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * A trilha de auditoria ({@code ficha/servicos/auditoria.py}): quem fez o quê e quando. Só recebe acréscimos (o banco
 * impede alterar e apagar).
 */
public final class Auditoria {

    private static final DateTimeFormatter AGORA = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");

    private Auditoria() {
    }

    /** {@code agora()}: o carimbo de texto que o Python grava. */
    public static String carimbo(LocalDateTime agora) {
        return AGORA.format(agora);
    }

    /** {@code _texto}: vazio fica vazio, texto fica, o resto vira JSON com as chaves em ordem. */
    static String texto(Object valor) {
        if (valor == null || "".equals(valor)) {
            return "";
        }
        return valor instanceof String s ? s : JsonPython.linha(valor, true);
    }

    /** {@code registrar}: grava um fato; {@code antes} e {@code depois} aceitam texto ou mapa (guardado como JSON). */
    public static void registrar(JdbcClient jdbc, LocalDateTime agora, String usuario, String entidade,
            Object entidadeId, String acao, Object antes, Object depois) {
        jdbc.sql("INSERT INTO auditoria (quando, usuario, entidade, entidade_id, acao, antes, depois) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)")
                .params(carimbo(agora), usuario == null ? "" : usuario, entidade, String.valueOf(entidadeId), acao,
                        texto(antes), texto(depois))
                .update();
    }

    /** {@code historico}: os fatos de uma entidade, do mais novo para o mais antigo. */
    public static List<Map<String, Object>> historico(JdbcClient jdbc, String entidade, Object entidadeId,
            int limite) {
        return jdbc.sql("SELECT quando, usuario, acao, antes, depois FROM auditoria WHERE entidade = ? "
                + "AND entidade_id = ? ORDER BY id DESC LIMIT ?")
                .params(entidade, String.valueOf(entidadeId), limite).query().listOfRows();
    }

    /** {@code ultimos}: os últimos fatos, de uma entidade ou de todas. */
    public static List<Map<String, Object>> ultimos(JdbcClient jdbc, int limite, String entidade) {
        if (entidade != null && !entidade.isEmpty()) {
            return jdbc.sql("SELECT * FROM auditoria WHERE entidade = ? ORDER BY id DESC LIMIT ?")
                    .params(entidade, limite).query().listOfRows();
        }
        return jdbc.sql("SELECT * FROM auditoria ORDER BY id DESC LIMIT ?").params(limite).query().listOfRows();
    }
}
