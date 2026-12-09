package br.com.penna.nucleo.resumo;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Datas;
import br.com.penna.nucleo.core.Identificadores;
import br.com.penna.nucleo.core.Linhas;
import br.com.penna.nucleo.core.Texto;
import java.math.BigInteger;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A agregação da planilha num resumo SEM dados de pessoas ({@code penna/resumo/agregacao.py}).
 *
 * <p>Entra a planilha (uma linha por APAC); sai só contagem por procedimento, faixa etária, sexo e município. CPF,
 * CNS, nomes, endereço, número da APAC e datas exatas nunca chegam ao resultado. Células pequenas identificam pessoas
 * ("1 mulher de 92 anos naquele bairro"), então são agrupadas em duas etapas até atingirem o mínimo: primeiro some a
 * faixa etária e o sexo, depois o município.
 */
public final class Agregacao {

    public static final int ESQUEMA = 1;
    public static final int MINIMO_POR_CELULA = 5;
    public static final int MAX_SECUNDARIOS = 9;
    public static final String NAO_INFORMADO = "ND";
    public static final String AGRUPADO = "*";
    public static final String APP = "penna-conversor";

    private static final int[] LIMITES = {4, 14, 19, 39, 59};
    private static final String[] FAIXAS = {"0-4", "5-14", "15-19", "20-39", "40-59"};
    private static final String FAIXA_IDOSO = "60+";

    /** Ordem do {@code sorted} do Python sobre a chave (procedimento, faixa, sexo, município). */
    private static final Comparator<List<String>> ORDEM = (a, b) -> {
        for (int i = 0; i < a.size(); i++) {
            int c = ComoPython.comparar(a.get(i), b.get(i));
            if (c != 0) {
                return c;
            }
        }
        return 0;
    };

    private Agregacao() {
    }

    /** O acumulado de uma célula: APACs e quantidade. */
    private static final class Acumulado {
        int apacs;
        BigInteger qtde = BigInteger.ZERO;
    }

    /**
     * {@code faixa_etaria}: a faixa na competência (mês a mês, como o validador); {@code ND} se a data ou a idade não
     * servirem.
     *
     * @throws NumberFormatException com uma competência de "dígitos" que o {@code int()} do Python recusa
     *     ({@code 2026²6}), como o {@code ValueError} dele
     */
    public static String faixaEtaria(Object nascimento, String competencia) {
        String data = Datas.normalizarData(nascimento);
        if (Texto.tamanho(data) != 8 || Texto.tamanho(competencia) < 6
                || !ComoPython.eDigito(ComoPython.fatia(competencia, 0, 6))) {
            return NAO_INFORMADO;
        }
        int anoRef = ComoPython.paraInt(ComoPython.fatia(competencia, 0, 4)).intValueExact();
        int mesRef = ComoPython.paraInt(ComoPython.fatia(competencia, 4, 6)).intValueExact();
        int ano = ComoPython.paraInt(ComoPython.fatia(data, 0, 4)).intValueExact();
        int mes = ComoPython.paraInt(ComoPython.fatia(data, 4, 6)).intValueExact();
        int idade = anoRef - ano - (mesRef < mes ? 1 : 0);
        if (idade < 0 || idade > 130) {
            return NAO_INFORMADO;
        }
        for (int i = 0; i < LIMITES.length; i++) {
            if (idade <= LIMITES[i]) {
                return FAIXAS[i];
            }
        }
        return FAIXA_IDOSO;
    }

    static String sexo(Map<String, ?> linha) {
        String v = ComoPython.fatia(ComoPython.upper(Linhas.valor(linha, "Sexo")), 0, 1);
        return v.equals("M") || v.equals("F") ? v : NAO_INFORMADO;
    }

    static String municipio(Map<String, ?> linha) {
        String codigo = Texto.digitos(Linhas.valor(linha, "IBGE", "Codigo_Municipio"));
        return Texto.tamanho(codigo) >= 6 ? ComoPython.fatia(codigo, 0, 6) : NAO_INFORMADO;
    }

    /** Código (10 dígitos) -> quantidade somada, do principal e dos secundários da linha. */
    static Map<String, BigInteger> procedimentos(Map<String, ?> linha) {
        List<String[]> pares = new ArrayList<>();
        pares.add(new String[] {"Cod_Procedimento", "Quantidade"});
        for (int i = 1; i <= MAX_SECUNDARIOS; i++) {
            pares.add(new String[] {"Sec" + i + "_Cod_Procedimento", "Sec" + i + "_Quantidade"});
        }
        Map<String, BigInteger> somas = new LinkedHashMap<>();
        for (String[] par : pares) {
            String codigo = Identificadores.normalizarCodigo(Linhas.valor(linha, par[0]), 10);
            if (Texto.tamanho(codigo) != 10) {
                continue;
            }
            String qtde = Texto.digitos(Linhas.valor(linha, par[1]));
            somas.merge(codigo, qtde.isEmpty() ? BigInteger.ZERO : ComoPython.inteiro(qtde), BigInteger::add);
        }
        return somas;
    }

    private static void somar(Map<List<String>, Acumulado> destino, List<String> chave, int apacs, BigInteger qtde) {
        Acumulado a = destino.computeIfAbsent(chave, k -> new Acumulado());
        a.apacs += apacs;
        a.qtde = a.qtde.add(qtde);
    }

    /** Mantém as células com {@code apacs >= minimo} e funde as demais, primeiro sem faixa/sexo e depois sem município. */
    static Map<List<String>, Acumulado> agruparCelulasPequenas(Map<List<String>, Acumulado> celulas, int minimo) {
        Map<List<String>, Acumulado> fim = new LinkedHashMap<>();
        Map<List<String>, Acumulado> semDemografia = new LinkedHashMap<>();
        celulas.forEach((k, a) -> {
            if (a.apacs >= minimo) {
                somar(fim, k, a.apacs, a.qtde);
            } else {
                somar(semDemografia, List.of(k.get(0), AGRUPADO, AGRUPADO, k.get(3)), a.apacs, a.qtde);
            }
        });
        semDemografia.forEach((k, a) -> {
            if (a.apacs >= minimo) {
                somar(fim, k, a.apacs, a.qtde);
            } else {
                somar(fim, List.of(k.get(0), AGRUPADO, AGRUPADO, AGRUPADO), a.apacs, a.qtde);
            }
        });
        return fim;
    }

    /** {@code agregar} com o app, o mínimo e o relógio de sempre. */
    public static Resumo agregar(Iterable<? extends Map<String, ?>> linhas, String competencia, String responsavel) {
        return agregar(linhas, competencia, APP, responsavel, MINIMO_POR_CELULA, OffsetDateTime.now());
    }

    /**
     * {@code agregar}: o resumo agregado da competência.
     *
     * @param agora o momento gravado em {@code gerado_em} (no Python, {@code datetime.now().astimezone()})
     */
    public static Resumo agregar(Iterable<? extends Map<String, ?>> linhas, String competencia, String app,
            String responsavel, int minimo, OffsetDateTime agora) {
        Map<List<String>, Acumulado> celulas = new LinkedHashMap<>();
        int totalApacs = 0;
        BigInteger totalQtde = BigInteger.ZERO;
        for (Map<String, ?> linha : linhas) {
            Map<String, BigInteger> procedimentos = procedimentos(linha);
            if (procedimentos.isEmpty()) {
                continue;
            }
            String faixa = faixaEtaria(Linhas.valor(linha, "Data_Nascimento"), competencia);
            String sexo = sexo(linha);
            String municipio = municipio(linha);
            totalApacs++;
            for (Map.Entry<String, BigInteger> e : procedimentos.entrySet()) {
                somar(celulas, List.of(e.getKey(), faixa, sexo, municipio), 1, e.getValue());
                totalQtde = totalQtde.add(e.getValue());
            }
        }
        List<Resumo.Celula> saida = new ArrayList<>();
        agruparCelulasPequenas(celulas, minimo).entrySet().stream().sorted(Map.Entry.comparingByKey(ORDEM))
                .forEach(e -> saida.add(new Resumo.Celula(e.getKey().get(0), e.getKey().get(1), e.getKey().get(2),
                        e.getKey().get(3), e.getValue().apacs, e.getValue().qtde)));
        return new Resumo(ComoPython.fatia(competencia, 0, 6), isoformat(agora), app,
                ComoPython.fatia(responsavel, 0, 60), totalApacs, totalQtde, saida);
    }

    /** {@code datetime.isoformat(timespec="seconds")}: {@code 2026-07-03T12:00:00-03:00}. */
    static String isoformat(OffsetDateTime t) {
        ZoneOffset o = t.getOffset();
        return String.format("%04d-%02d-%02dT%02d:%02d:%02d", t.getYear(), t.getMonthValue(), t.getDayOfMonth(),
                t.getHour(), t.getMinute(), t.getSecond()) + (o.getTotalSeconds() == 0 ? "+00:00" : o.getId());
    }
}
