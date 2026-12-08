package br.com.penna.nucleo.remessa;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * O registro de uma remessa exportada: o {@code remessa.json} de {@code registrar_remessa} e o que o comprovante usa.
 *
 * @param resumo as contagens do TXT
 * @param arquivo o nome do TXT
 * @param copia onde ficou a cópia do TXT ({@code ""} se não deu para copiar)
 * @param pasta a pasta da remessa
 * @param datahora quando foi registrada ({@code aaaa-mm-ddThh:mm:ss})
 * @param tipo {@code 1} normal, {@code 2} correção, {@code 3} substituição
 * @param substituida o controle da remessa substituída (tipo 3)
 * @param origem quem gerou ({@code Penna})
 */
public record Remessa(Resumo resumo, String arquivo, String copia, String pasta, String datahora, String tipo,
        String substituida, String origem) {

    public static final String ORIGEM = "Penna";

    /** Só o que o comprovante precisa (sem cópia, pasta nem data). */
    public static Remessa paraComprovante(Resumo resumo, String arquivo, String tipo, String substituida) {
        return new Remessa(resumo, arquivo, "", "", "", tipo, substituida, ORIGEM);
    }

    /** As chaves do {@code remessa.json}, na ordem do Python. */
    public Map<String, Object> comoMapa() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("competencia", resumo.competencia());
        m.put("qtde_apacs", resumo.qtdeApacs());
        m.put("registros", resumo.registros());
        m.put("checksum", resumo.checksum());
        m.put("arquivo", arquivo);
        m.put("copia", copia);
        m.put("pasta", pasta);
        m.put("datahora", datahora);
        m.put("tipo", tipo);
        m.put("substituida", substituida);
        m.put("origem", origem);
        return m;
    }

    /** O {@code json.dumps(registro, ensure_ascii=False, indent=2)} do Python, caractere a caractere. */
    public String json() {
        StringBuilder sb = new StringBuilder("{");
        String sep = "\n";
        for (Map.Entry<String, Object> e : comoMapa().entrySet()) {
            sb.append(sep).append("  ").append(texto(e.getKey())).append(": ");
            sb.append(e.getValue() instanceof Integer i ? i.toString() : texto((String) e.getValue()));
            sep = ",\n";
        }
        return sb.append("\n}").toString();
    }

    /** Uma string JSON como o Python escreve com {@code ensure_ascii=False}. */
    static String texto(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }
}
