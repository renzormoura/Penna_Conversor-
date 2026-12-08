package br.com.penna.nucleo.remessa;

import br.com.penna.nucleo.core.JsonPython;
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
        return JsonPython.dumps(comoMapa(), 2);
    }
}
