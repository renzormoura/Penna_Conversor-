package br.com.penna.web.ponte;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tira de uma resposta da ponte tudo o que é da conta escondida: as linhas em que ela é a autora somem, e os campos
 * "criado por" (e parecidos) ficam vazios. Um lugar só, para nenhuma tela nova esquecer.
 */
final class SemOcultos {

    private static final Set<String> AUTOR_DA_LINHA = Set.of("usuario", "quem", "login");
    private static final Set<String> CAMPO_DE_AUTOR = Set.of("por", "criado_por", "atualizado_por", "enviado_por");

    private SemOcultos() {
    }

    static Map<String, Object> limpar(Map<?, ?> mapa, Set<String> ocultos) {
        Map<String, Object> r = new LinkedHashMap<>();
        mapa.forEach((k, v) -> r.put((String) k,
                CAMPO_DE_AUTOR.contains(k) && v != null && ocultos.contains(v) ? "" : valor(v, ocultos)));
        return r;
    }

    private static Object valor(Object v, Set<String> ocultos) {
        if (v instanceof Map<?, ?> m) {
            return limpar(m, ocultos);
        }
        if (v instanceof List<?> lista) {
            return lista.stream().filter(i -> !daContaOculta(i, ocultos)).map(i -> valor(i, ocultos)).toList();
        }
        return v;
    }

    private static boolean daContaOculta(Object item, Set<String> ocultos) {
        return item instanceof Map<?, ?> m && AUTOR_DA_LINHA.stream()
                .anyMatch(chave -> m.get(chave) instanceof String s && ocultos.contains(s));
    }
}
