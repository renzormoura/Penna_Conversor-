package br.com.penna.nucleo.core;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Acesso tolerante às colunas de uma linha da planilha, um mapa por linha ({@code penna/core/rows.py}). */
public final class Linhas {

    private static final Set<String> VAZIOS = Set.of("", "nan", "none");

    // As mesmas dezenas de nomes de coluna são normalizadas centenas de milhares de vezes numa validação.
    private static final Map<String, String> CHAVES_NORMALIZADAS = new ConcurrentHashMap<>();

    private Linhas() {
    }

    /** Nome de coluna comparável: minúsculo, sem espaços, hífens ou barras (todos viram um só {@code _}). */
    static String normalizarChave(String chave) {
        return CHAVES_NORMALIZADAS.computeIfAbsent(chave, k -> Texto.tirarEspacos(k).toLowerCase(Locale.ROOT)
                .replace(' ', '_').replace('-', '_').replace('/', '_').replaceAll("_+", "_"));
    }

    /**
     * {@code resolve_row_value}: o primeiro valor não vazio entre as colunas candidatas.
     *
     * <p>Tenta o nome exato e, se preciso, compara os nomes normalizados, tolerando variações de digitação no cabeçalho
     * da planilha. {@code nan}, {@code None} e {@code ""} contam como vazio. As colunas são percorridas na ordem do mapa
     * (use um {@code LinkedHashMap}, como o dicionário do Python).
     */
    public static String valor(Map<String, ?> linha, String... candidatas) {
        for (String candidata : candidatas) {
            String v = Texto.texto(linha.get(candidata));
            if (!vazio(v)) {
                return v;
            }
            String norm = normalizarChave(candidata);
            for (Map.Entry<String, ?> e : linha.entrySet()) {
                if (normalizarChave(String.valueOf(e.getKey())).equals(norm)) {
                    v = Texto.texto(e.getValue());
                    if (!vazio(v)) {
                        return v;
                    }
                }
            }
        }
        return "";
    }

    /** {@code resolve_block_value}: {@link #valor} de uma coluna, com valor padrão. */
    public static String valorOuPadrao(Map<String, ?> linha, String campo, String padrao) {
        String v = valor(linha, campo);
        return v.isEmpty() ? padrao : v;
    }

    private static boolean vazio(String v) {
        return VAZIOS.contains(v.toLowerCase(Locale.ROOT));
    }
}
