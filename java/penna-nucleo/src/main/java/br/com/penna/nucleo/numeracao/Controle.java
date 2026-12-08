package br.com.penna.nucleo.numeracao;

import br.com.penna.nucleo.core.JsonPython;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import tools.jackson.core.JacksonException;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Controle dos números já usados ({@code numeracao_usada.json}), para nunca entregar o mesmo número duas vezes
 * ({@code controle.py}).
 *
 * <p>Guarda só o número, o código da linha (uma impressão digital, sem nome nem documento) e a data. Um número só entra
 * aqui quando o TXT do APAC é gerado, nunca na conferência. O arquivo é lido e gravado <b>no mesmo formato</b> do Python
 * (o do servidor é compartilhado no corte): JSON com {@code indent=0}, UTF-8, o fim de linha do sistema.
 *
 * <p>Ler nunca falha por arquivo ausente, quebrado ou de formato errado (fica vazio), exceto onde o Python também quebra:
 * um item que não é objeto nem lista de pares ({@code 5}, {@code null}) lança {@link IllegalStateException}.
 */
public final class Controle {

    public static final String ARQUIVO = "numeracao_usada.json";

    // o json.loads do Python: NaN e Infinity, chave repetida (vale a última) e nada depois do objeto
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    private static final DateTimeFormatter QUANDO = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

    private final Path caminho;
    private final Map<String, Map<Object, Object>> usados;

    private Controle(Path caminho, Map<String, Map<Object, Object>> usados) {
        this.caminho = caminho;
        this.usados = usados;
    }

    /** Lê o arquivo (ausente ou ruim = nenhum número usado). */
    public static Controle ler(Path caminho) {
        return new Controle(caminho, lerUsados(caminho));
    }

    public Path caminho() {
        return caminho;
    }

    /** {@code {número: {"chave": ..., "quando": ...}}}, na ordem do arquivo. */
    public Map<String, Map<Object, Object>> usados() {
        return Collections.unmodifiableMap(usados);
    }

    private static Map<String, Map<Object, Object>> lerUsados(Path caminho) {
        Object dados;
        try {
            String texto = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(Files.readAllBytes(caminho)))
                    .toString();
            dados = JSON.readValue(texto, Object.class);
        } catch (IOException | JacksonException e) {
            return new LinkedHashMap<>();  // ausente, ilegível, não é UTF-8, JSON quebrado (o BOM também quebra)
        }
        if (!(dados instanceof Map<?, ?> m)) {
            return new LinkedHashMap<>();  // dados.get: AttributeError
        }
        Object lidos = m.containsKey("usados") ? m.get("usados") : Map.of();
        if (!(lidos instanceof Map<?, ?> u)) {
            return new LinkedHashMap<>();  // .items(): AttributeError
        }
        Map<String, Map<Object, Object>> saida = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : u.entrySet()) {
            Map<Object, Object> info;
            try {
                info = comoDict(e.getValue());
            } catch (IllegalArgumentException ex) {
                return new LinkedHashMap<>();  // ValueError do dict(): tudo vazio
            }
            saida.put(String.valueOf(e.getKey()), info);
        }
        return saida;
    }

    /**
     * O {@code dict(v)} do Python: objeto copia; lista vira dicionário de pares (cada par: lista de 2, texto de 2
     * caracteres ou objeto de 2 chaves).
     *
     * @throws IllegalArgumentException o {@code ValueError} do Python (par de tamanho errado)
     * @throws IllegalStateException o {@code TypeError} do Python (não é sequência, chave não hashable)
     */
    private static Map<Object, Object> comoDict(Object v) {
        if (v instanceof Map<?, ?> m) {
            return new LinkedHashMap<>(m);
        }
        if (v instanceof CharSequence cs) {
            if (cs.isEmpty()) {
                return new LinkedHashMap<>();
            }
            throw new IllegalArgumentException("dictionary update sequence element #0 has length 1; 2 is required");
        }
        if (!(v instanceof List<?> l)) {
            throw new IllegalStateException("'" + tipo(v) + "' object is not iterable");
        }
        Map<Object, Object> d = new LinkedHashMap<>();
        for (Object par : l) {
            List<?> itens = switch (par) {
                case List<?> p -> p;
                case CharSequence cs -> cs.toString().codePoints().mapToObj(Character::toString).toList();
                case Map<?, ?> pm -> List.copyOf(pm.keySet());
                case null, default -> throw new IllegalStateException(
                        "cannot convert dictionary update sequence element to a sequence");
            };
            if (itens.size() != 2) {
                throw new IllegalArgumentException("dictionary update sequence element has length " + itens.size()
                        + "; 2 is required");
            }
            Object k = itens.get(0);
            if (k instanceof Collection<?> || k instanceof Map<?, ?>) {
                throw new IllegalStateException("unhashable type: '" + tipo(k) + "'");
            }
            d.put(k, itens.get(1));
        }
        return d;
    }

    private static String tipo(Object v) {
        return v == null ? "NoneType" : v.getClass().getSimpleName();
    }

    /** {@code numero_da_chave}: o número já dado à linha com esta chave, ou {@code null}. */
    public String numeroDaChave(String chave) {
        for (Map.Entry<String, Map<Object, Object>> e : usados.entrySet()) {
            if (Objects.equals(e.getValue().get("chave"), chave)) {
                return e.getKey();
            }
        }
        return null;
    }

    /**
     * {@code registrar}: {@code {número: chave da linha}}; número já registrado fica como estava. Grava de uma vez
     * (arquivo temporário e troca, para não deixar meio escrito).
     */
    public void registrar(Map<String, String> atribuicoes, LocalDateTime agora) throws IOException {
        String quando = QUANDO.format(agora);
        atribuicoes.forEach((numero, chave) -> {
            if (!usados.containsKey(numero)) {
                Map<Object, Object> info = new LinkedHashMap<>();
                info.put("chave", chave);
                info.put("quando", quando);
                usados.put(numero, info);
            }
        });
        Path pasta = caminho.toAbsolutePath().getParent();
        Files.createDirectories(pasta);
        Path temporario = Files.createTempFile(pasta, "tmp", ".tmp");
        try {
            Files.write(temporario, conteudo().getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(temporario, caminho, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporario, caminho, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            Files.deleteIfExists(temporario);
            throw e;
        }
    }

    /** O texto do arquivo: {@code json.dump({"usados": ...}, ensure_ascii=False, indent=0)} em modo texto. */
    String conteudo() {
        return JsonPython.dumps(Map.of("usados", usados), 0).replace("\n", System.lineSeparator());
    }

    /** O mesmo JSON, sempre com {@code \n} (para comparar com o Python em qualquer sistema). */
    public String json() {
        return JsonPython.dumps(Map.of("usados", usados), 0);
    }
}
