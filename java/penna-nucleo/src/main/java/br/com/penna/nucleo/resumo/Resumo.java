package br.com.penna.nucleo.resumo;

import br.com.penna.nucleo.core.JsonPython;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * O resumo agregado da competência (contrato, seção 3.1): só contagens por procedimento, faixa etária, sexo e
 * município. Nenhum dado de pessoa.
 *
 * @param cmpt a competência {@code AAAAMM}
 * @param geradoEm o momento, no formato do {@code isoformat(timespec="seconds")} do Python
 * @param app quem gerou ({@code penna-conversor 1.2.3})
 * @param responsavel nome de quem gerou, até 60 caracteres
 * @param apacs APACs com algum procedimento
 * @param qtde soma das quantidades
 * @param linhas as células, já agrupadas e em ordem
 */
public record Resumo(String cmpt, String geradoEm, String app, String responsavel, int apacs, BigInteger qtde,
        List<Celula> linhas) {

    /** Uma célula do resumo: {@code *} = agrupado por privacidade, {@code ND} = não informado. */
    public record Celula(String proc, String faixa, String sexo, String municipio, int apacs, BigInteger qtde) {
    }

    public Resumo {
        linhas = List.copyOf(linhas);
    }

    /** O dicionário do Python, com as chaves na mesma ordem. */
    public Map<String, Object> comoMapa() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("esquema", Agregacao.ESQUEMA);
        m.put("cmpt", cmpt);
        m.put("gerado_em", geradoEm);
        m.put("app", app);
        m.put("responsavel", responsavel);
        Map<String, Object> totais = new LinkedHashMap<>();
        totais.put("apacs", apacs);
        totais.put("qtde", qtde);
        m.put("totais", totais);
        List<Map<String, Object>> l = new ArrayList<>();
        for (Celula c : linhas) {
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("proc", c.proc());
            x.put("faixa", c.faixa());
            x.put("sexo", c.sexo());
            x.put("municipio", c.municipio());
            x.put("apacs", c.apacs());
            x.put("qtde", c.qtde());
            l.add(x);
        }
        m.put("linhas", l);
        return m;
    }

    /**
     * {@code para_bytes}: JSON compacto em UTF-8.
     *
     * @throws IllegalArgumentException com um texto que não vira UTF-8 (surrogate solto), como o
     *     {@code UnicodeEncodeError} do Python
     */
    public byte[] paraBytes() {
        try {
            ByteBuffer b = StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(JsonPython.compacto(comoMapa())));
            byte[] bytes = new byte[b.remaining()];
            b.get(bytes);
            return bytes;
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("UnicodeEncodeError", e);
        }
    }
}
