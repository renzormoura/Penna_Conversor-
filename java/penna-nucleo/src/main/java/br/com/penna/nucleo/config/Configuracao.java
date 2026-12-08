package br.com.penna.nucleo.config;

import br.com.penna.nucleo.core.Competencia;
import br.com.penna.nucleo.core.Texto;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import tools.jackson.core.JacksonException;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * A configuração do estabelecimento ({@code penna_config.json}), já mesclada com a de fábrica
 * ({@code penna/config/settings.py}).
 *
 * <p>Diferenças de propósito em relação ao Python:
 * <ul>
 *   <li>Não há cache global: cada {@code Configuracao} é imutável e lida de um arquivo. Quem usa (o servidor) guarda a
 *       instância e lê de novo quando quiser.</li>
 *   <li>Quem diz onde está o arquivo é quem chama. A busca ao lado do {@code .exe} e em {@code %LOCALAPPDATA%} era do
 *       programa de mesa, que é aposentado (Q-03).</li>
 *   <li>Não há {@code set_versao_mes}: só a tela Tk gravava a versão escolhida.</li>
 * </ul>
 *
 * <p>O resto é igual: ler nunca falha (arquivo ausente ou ruim vira valores de fábrica e um motivo em
 * {@link #problemas()}), a mescla é chave a chave e o portão {@link #verificar()} barra os valores de fábrica.
 */
public final class Configuracao {

    public static final String ARQUIVO = "penna_config.json";

    // O mesmo que o json.loads do Python aceita: NaN e Infinity, chave repetida (vale a última) e nada depois do objeto.
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    private final Map<String, Object> dados;
    private final String erroLeitura;

    private Configuracao(Map<String, Object> dados, String erroLeitura) {
        this.dados = dados;
        this.erroLeitura = erroLeitura;
    }

    /** Só os valores de fábrica, como se o arquivo não existisse (sem o motivo "não encontrado"). */
    public static Configuracao deFabrica() {
        return new Configuracao(Fabrica.configuracao(), "");
    }

    /** Lê o arquivo e mescla com a fábrica. Nunca lança: o problema de leitura vai para {@link #problemas()}. */
    public static Configuracao ler(Path arquivo) {
        Map<String, Object> usuario = Map.of();
        String erro = "";
        if (!Files.exists(arquivo)) {
            erro = ARQUIVO + " não encontrado (buscado em " + arquivo + ").";
        } else {
            try {
                Object lido = JSON.readValue(utf8Estrito(Files.readAllBytes(arquivo)), Object.class);
                if (!(lido instanceof Map<?, ?> m)) {
                    throw new IllegalArgumentException("o conteúdo não é um objeto JSON");
                }
                usuario = comoMapa(m);
            } catch (CharacterCodingException e) {
                erro = ARQUIVO + " em " + arquivo + " não pôde ser lido (o arquivo não está em UTF-8).";
            } catch (IOException | JacksonException | IllegalArgumentException e) {
                // só a primeira linha: o Jackson acrescenta a posição numa segunda linha
                String motivo = String.valueOf(e.getMessage()).lines().findFirst().orElse("");
                erro = ARQUIVO + " em " + arquivo + " não pôde ser lido (" + motivo + ").";
            }
        }
        if (!erro.isEmpty()) {
            System.getLogger(Configuracao.class.getName()).log(System.Logger.Level.WARNING,
                    erro + " Usando valores de fábrica.");
        }
        Map<String, Object> cfg = mesclar(Fabrica.configuracao(), usuario);
        // header e defaults sempre completos, mesmo com seção de tipo errado
        Map<String, Object> fabrica = Fabrica.configuracao();
        for (String secao : List.of("header", "defaults")) {
            if (!(cfg.get(secao) instanceof Map)) {
                cfg.put(secao, fabrica.get(secao));
            }
        }
        return new Configuracao(cfg, erro);
    }

    /** O UTF-8 do Python: byte inválido é erro, não vira {@code ?}. */
    private static String utf8Estrito(byte[] bytes) throws CharacterCodingException {
        return StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString();
    }

    /** {@code _mesclar}: o que o usuário definiu vence a fábrica, chave a chave (mapas dentro de mapas também). */
    static Map<String, Object> mesclar(Map<String, Object> fabrica, Map<String, Object> usuario) {
        Map<String, Object> resultado = new LinkedHashMap<>(fabrica);
        usuario.forEach((chave, valor) -> {
            if (valor instanceof Map<?, ?> v && resultado.get(chave) instanceof Map<?, ?> f) {
                resultado.put(chave, mesclar(comoMapa(f), comoMapa(v)));
            } else {
                resultado.put(chave, valor);
            }
        });
        return resultado;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> comoMapa(Map<?, ?> m) {
        return (Map<String, Object>) m;
    }

    /** {@code get_config}: a configuração completa, já mesclada. */
    public Map<String, Object> tudo() {
        return Collections.unmodifiableMap(dados);
    }

    /** {@code get_header}: órgão, CGC, destino, versão... */
    public Map<String, Object> cabecalho() {
        return Collections.unmodifiableMap(comoMapa((Map<?, ?>) dados.get("header")));
    }

    /** {@code get_defaults}: CNES, tipo de APAC, município... Os valores podem não ser texto (o JSON aceita número). */
    public Map<String, Object> padroes() {
        return Collections.unmodifiableMap(comoMapa((Map<?, ?>) dados.get("defaults")));
    }

    /** Um valor de {@code defaults} como texto limpo ({@code ""} se faltar). */
    public String padrao(String campo) {
        return Texto.texto(padroes().get(campo));
    }

    // ------------------------------------------------------------------ portão do TXT

    /** {@code problemas_configuracao}: por que o config não serve para gerar o TXT (lista vazia = pode gerar). */
    public List<String> problemas() {
        List<String> problemas = new ArrayList<>();
        if (!erroLeitura.isEmpty()) {
            problemas.add(erroLeitura);
        }
        Map<String, Object> fabrica = Fabrica.configuracao();
        for (Fabrica.Campo c : Fabrica.CAMPOS_IDENTIDADE) {
            String valor = strPython(comoMapa((Map<?, ?>) dados.get(c.secao())).get(c.nome()));
            String padrao = strPython(comoMapa((Map<?, ?>) fabrica.get(c.secao())).get(c.nome()));
            String digitos = valor.replace(".", "").replace("/", "").replace("-", "");
            boolean soZeros = !digitos.isEmpty() && digitos.chars().allMatch(ch -> ch == '0');
            if (valor.isEmpty() || valor.equals(padrao) || soZeros) {
                problemas.add(c.secao() + "." + c.nome() + " não foi preenchido (valor: "
                        + (valor.isEmpty() ? "vazio" : valor) + ").");
            }
        }
        return problemas;
    }

    /** {@code verificar_configuracao}: lança {@link ConfigInvalidaException} se o config não está pronto para o TXT. */
    public void verificar() {
        List<String> problemas = problemas();
        if (!problemas.isEmpty()) {
            throw new ConfigInvalidaException(problemas);
        }
    }

    /** O motivo de o arquivo não ter sido lido ({@code ""} se leu bem). */
    public String erroLeitura() {
        return erroLeitura;
    }

    // ------------------------------------------------------------------ versão do cabeçalho "01#APAC..."

    /**
     * {@code get_versao}: a versão do cabeçalho para a competência.
     *
     * <p>Ordem: {@code header.versao_escolhas[AAAAMM]} (escolha do usuário), depois {@code header.versao_por_mes[AAAAMM]}
     * (histórico), depois {@code header.versao} (padrão). Sem competência identificada, vale o padrão.
     *
     * @throws IllegalStateException se {@code versao_escolhas} ou {@code versao_por_mes} existe e não é um mapa (o
     *     Python também quebra nesse caso)
     */
    public String versao(Object competencia) {
        Map<String, Object> h = cabecalho();
        String comp = Competencia.normalizar(competencia);
        if (!comp.isEmpty()) {
            for (String chave : List.of("versao_escolhas", "versao_por_mes")) {
                Object mapa = h.get(chave);
                if (!verdadeiro(mapa)) {
                    continue;
                }
                if (!(mapa instanceof Map<?, ?> m)) {
                    throw new IllegalStateException("header." + chave + " do " + ARQUIVO + " não é um mapa");
                }
                String valor = strPython(m.get(comp));
                if (!valor.isEmpty()) {
                    return valor;
                }
            }
        }
        String padrao = strPython(h.get("versao"));
        return padrao.isEmpty() ? (String) comoMapa((Map<?, ?>) Fabrica.configuracao().get("header")).get("versao")
                : padrao;
    }

    /**
     * {@code normalizar_versao}: {@code '04.01'} vira {@code 'Versao 04.01'}, {@code 'versao 03.21'} vira
     * {@code 'Versao 03.21'}, vazio fica vazio. Só acerta a grafia do campo de 12 caracteres; não valida o formato.
     */
    public static String normalizarVersao(Object texto) {
        String t = strPython(texto);
        if (t.isEmpty()) {
            return "";
        }
        if (t.toLowerCase(Locale.ROOT).startsWith("versao")) {
            return "Versao" + (Texto.tamanho(t) > 6 ? t.substring(t.offsetByCodePoints(0, 6)) : "");
        }
        return "Versao " + t;
    }

    // ------------------------------------------------------------------ regras do Python

    /** {@code str(valor or "").strip()}: o que o Python faz com os valores do config. */
    private static String strPython(Object valor) {
        return verdadeiro(valor) ? Texto.tirarEspacos(Texto.comoPython(valor)) : "";
    }

    /** O "verdadeiro" do Python: nulo, falso, zero, texto vazio e coleção vazia são falsos. */
    static boolean verdadeiro(Object v) {
        return switch (v) {
            case null -> false;
            case Boolean b -> b;
            case CharSequence s -> !s.isEmpty();
            case Map<?, ?> m -> !m.isEmpty();
            case Collection<?> c -> !c.isEmpty();
            case BigInteger bi -> bi.signum() != 0;
            case BigDecimal bd -> bd.signum() != 0;
            case Number n -> n.doubleValue() != 0;
            default -> true;
        };
    }
}
