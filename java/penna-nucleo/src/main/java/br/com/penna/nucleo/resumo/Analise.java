package br.com.penna.nucleo.resumo;

import br.com.penna.nucleo.core.ComoPython;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A leitura analítica dos resumos agregados ({@code penna/resumo/analise.py}): totais por procedimento, faixa
 * etária, sexo e município.
 *
 * <p>Funções puras sobre as {@code linhas} do resumo como vêm do JSON (mapas, listas, textos, números). Os valores
 * {@code *} (agrupado por privacidade) e {@code ND} (não informado) viram "Não detalhado". Os erros do Python sobre
 * dados estranhos têm equivalente aqui: {@code AttributeError} (linha que não é dicionário) é
 * {@link ClassCastException}, {@code TypeError} (iterar o que não é lista) é {@link UnsupportedOperationException} e
 * {@code OverflowError} (infinito num número) é {@link ArithmeticException}.
 */
public final class Analise {

    public static final String NAO_DETALHADO = "Não detalhado";
    public static final List<String> ORDEM_FAIXAS = List.of("0-4", "5-14", "15-19", "20-39", "40-59", "60+");
    public static final Map<String, String> ROTULO_SEXO = Map.of("F", "Feminino", "M", "Masculino");
    private static final Set<String> SEM_DETALHE = Set.of("*", "ND", "");

    private Analise() {
    }

    /** {@code (código, apacs, qtde)} de um procedimento. */
    public record Procedimento(String codigo, BigInteger apacs, BigInteger qtde) {
    }

    /** {@code (rótulo, apacs)} de uma distribuição. */
    public record Contagem(String rotulo, BigInteger apacs) {
    }

    /** {@code (apacs, qtde)} declarados no resumo. */
    public record Totais(BigInteger apacs, BigInteger qtde) {
    }

    /**
     * {@code _inteiro}: o {@code int(valor)} do Python, 0 no {@code TypeError}/{@code ValueError}.
     *
     * @throws ArithmeticException com infinito ({@code OverflowError})
     */
    static BigInteger inteiro(Object valor) {
        return switch (valor) {
            case Boolean b -> b ? BigInteger.ONE : BigInteger.ZERO;
            case BigInteger bi -> bi;
            case Integer i -> BigInteger.valueOf(i);
            case Long l -> BigInteger.valueOf(l);
            case Double d -> {
                if (d.isNaN()) {
                    yield BigInteger.ZERO;
                }
                if (d.isInfinite()) {
                    throw new ArithmeticException("cannot convert float infinity to integer");
                }
                yield new BigDecimal(d).toBigInteger();
            }
            case String s -> {
                try {
                    yield ComoPython.paraInt(s);
                } catch (NumberFormatException e) {
                    yield BigInteger.ZERO;
                }
            }
            case null, default -> BigInteger.ZERO;
        };
    }

    /** {@code linha.get(...)}: a linha tem de ser um dicionário ({@code AttributeError} se não for). */
    private static Map<?, ?> mapa(Object linha) {
        if (linha instanceof Map<?, ?> m) {
            return m;
        }
        throw new ClassCastException("'" + tipo(linha) + "' object has no attribute 'get'");
    }

    /** {@code linha.get(campo, "")}: com a chave presente e {@code None}, vem {@code None}. */
    private static Object campo(Map<?, ?> linha, String campo) {
        return linha.containsKey(campo) ? linha.get(campo) : "";
    }

    private static String tipo(Object v) {
        return switch (v) {
            case null -> "NoneType";
            case String s -> "str";
            case Boolean b -> "bool";
            case Double d -> "float";
            case Number n -> "int";
            case Collection<?> c -> "list";
            case Map<?, ?> m -> "dict";
            default -> v.getClass().getSimpleName();
        };
    }

    /** O {@code for x in valor} do Python sobre um valor do JSON. */
    private static List<Object> itens(Object valor) {
        return switch (valor) {
            case Collection<?> c -> new ArrayList<>(c);
            case Map<?, ?> m -> new ArrayList<>(m.keySet());
            case String s -> new ArrayList<>(s.codePoints().mapToObj(Character::toString).toList());
            case null, default -> throw new UnsupportedOperationException("'" + tipo(valor) + "' object is not iterable");
        };
    }

    /** {@code bool(valor)} do Python. */
    private static boolean verdadeiro(Object v) {
        return switch (v) {
            case null -> false;
            case Boolean b -> b;
            case BigInteger bi -> bi.signum() != 0;
            case Double d -> d != 0.0;
            case Number n -> n.longValue() != 0;
            case String s -> !s.isEmpty();
            case Collection<?> c -> !c.isEmpty();
            case Map<?, ?> m -> !m.isEmpty();
            default -> true;
        };
    }

    /** {@code por_procedimento}: do que mais teve quantidade para o que menos teve. */
    public static List<Procedimento> porProcedimento(Iterable<?> linhas) {
        Map<String, BigInteger[]> somas = new LinkedHashMap<>();
        for (Object linha : linhas) {
            Map<?, ?> m = mapa(linha);
            BigInteger[] acumulado = somas.computeIfAbsent(ComoPython.str(campo(m, "proc")),
                    k -> new BigInteger[] {BigInteger.ZERO, BigInteger.ZERO});
            acumulado[0] = acumulado[0].add(inteiro(m.get("apacs")));
            acumulado[1] = acumulado[1].add(inteiro(m.get("qtde")));
        }
        Comparator<Map.Entry<String, BigInteger[]>> ordem = Comparator
                .<Map.Entry<String, BigInteger[]>, BigInteger>comparing(e -> e.getValue()[1]).reversed()
                .thenComparing(Comparator.<Map.Entry<String, BigInteger[]>, BigInteger>comparing(e -> e.getValue()[0])
                        .reversed())
                .thenComparing((a, b) -> ComoPython.comparar(a.getKey(), b.getKey()));
        return somas.entrySet().stream().sorted(ordem).filter(e -> !e.getKey().isEmpty())
                .map(e -> new Procedimento(e.getKey(), e.getValue()[0], e.getValue()[1])).toList();
    }

    private static Map<String, BigInteger> distribuicao(Iterable<?> linhas, String campo, Map<String, String> rotulo) {
        Map<String, BigInteger> somas = new LinkedHashMap<>();
        for (Object linha : linhas) {
            Map<?, ?> m = mapa(linha);
            String valor = ComoPython.str(campo(m, campo));
            String chave = SEM_DETALHE.contains(valor) ? NAO_DETALHADO : rotulo.getOrDefault(valor, valor);
            somas.merge(chave, inteiro(m.get("apacs")), BigInteger::add);
        }
        return somas;
    }

    private static boolean temValor(BigInteger v) {
        return v != null && v.signum() != 0;
    }

    /** {@code por_faixa}: faixas na ordem natural; "Não detalhado" por último e só se houver. */
    public static List<Contagem> porFaixa(Iterable<?> linhas) {
        Map<String, BigInteger> somas = distribuicao(linhas, "faixa", Map.of());
        List<Contagem> r = new ArrayList<>();
        for (String f : ORDEM_FAIXAS) {
            if (temValor(somas.get(f))) {
                r.add(new Contagem(f, somas.get(f)));
            }
        }
        somas.forEach((k, v) -> {
            if (!ORDEM_FAIXAS.contains(k) && !k.equals(NAO_DETALHADO) && temValor(v)) {
                r.add(new Contagem(k, v));
            }
        });
        if (temValor(somas.get(NAO_DETALHADO))) {
            r.add(new Contagem(NAO_DETALHADO, somas.get(NAO_DETALHADO)));
        }
        return r;
    }

    /** {@code por_sexo}: Feminino, Masculino e "Não detalhado", sem os zeros. */
    public static List<Contagem> porSexo(Iterable<?> linhas) {
        Map<String, BigInteger> somas = distribuicao(linhas, "sexo", ROTULO_SEXO);
        List<Contagem> r = new ArrayList<>();
        for (String k : List.of(ROTULO_SEXO.get("F"), ROTULO_SEXO.get("M"), NAO_DETALHADO)) {
            if (temValor(somas.get(k))) {
                r.add(new Contagem(k, somas.get(k)));
            }
        }
        return r;
    }

    /** {@code por_municipio} com o limite de sempre (6). */
    public static List<Contagem> porMunicipio(Iterable<?> linhas) {
        return porMunicipio(linhas, 6);
    }

    /** {@code por_municipio}: os maiores; o resto e o não informado somam em "Outros"/"Não detalhado". */
    public static List<Contagem> porMunicipio(Iterable<?> linhas, int limite) {
        Map<String, BigInteger> somas = distribuicao(linhas, "municipio", Map.of());
        BigInteger naoDetalhado = somas.containsKey(NAO_DETALHADO) ? somas.remove(NAO_DETALHADO) : BigInteger.ZERO;
        List<Contagem> ordenado = somas.entrySet().stream()
                .sorted(Comparator.<Map.Entry<String, BigInteger>, BigInteger>comparing(Map.Entry::getValue).reversed()
                        .thenComparing((a, b) -> ComoPython.comparar(a.getKey(), b.getKey())))
                .map(e -> new Contagem(e.getKey(), e.getValue())).toList();
        int n = ordenado.size();
        int corte = limite < 0 ? Math.max(0, n + limite) : Math.min(limite, n);
        List<Contagem> r = new ArrayList<>(ordenado.subList(0, corte));
        BigInteger outros = ordenado.subList(corte, n).stream().map(Contagem::apacs).reduce(BigInteger.ZERO,
                BigInteger::add);
        if (outros.signum() != 0) {
            r.add(new Contagem("Outros", outros));
        }
        if (naoDetalhado.signum() != 0) {
            r.add(new Contagem(NAO_DETALHADO, naoDetalhado));
        }
        return r;
    }

    /** {@code variacao_percentual} de números de ponto flutuante; {@code null} sem base de comparação. */
    public static Double variacaoPercentual(double atual, double anterior) {
        if (anterior == 0.0) {
            return null;
        }
        return (atual - anterior) / anterior * 100.0;
    }

    /**
     * {@code variacao_percentual} de inteiros: a diferença é exata e a divisão, arredondada uma vez só, como a
     * {@code /} do Python entre {@code int}.
     */
    public static Double variacaoPercentual(BigInteger atual, BigInteger anterior) {
        if (anterior.signum() == 0) {
            return null;
        }
        return divisaoVerdadeira(atual.subtract(anterior), anterior) * 100.0;
    }

    /** {@code a / b} entre inteiros do Python: o quociente exato arredondado para o double mais próximo. */
    static double divisaoVerdadeira(BigInteger a, BigInteger b) {
        if (a.bitLength() <= 53 && b.bitLength() <= 53) {
            return a.doubleValue() / b.doubleValue();  // os dois são exatos em double: uma divisão, um arredondamento
        }
        boolean negativo = a.signum() * b.signum() < 0;
        BigInteger x = a.abs();
        BigInteger y = b.abs();
        // desloca para o quociente ter ao menos 55 bits; o resto vira o bit "pegajoso" do arredondamento
        int deslocamento = Math.max(0, 55 - (x.bitLength() - y.bitLength()));
        BigInteger[] qr = x.shiftLeft(deslocamento).divideAndRemainder(y);
        BigInteger q = qr[1].signum() == 0 ? qr[0] : qr[0].shiftLeft(1).or(BigInteger.ONE);
        int extra = qr[1].signum() == 0 ? 0 : 1;
        double d = Math.scalb(q.doubleValue(), -(deslocamento + extra));
        if (Double.isInfinite(d)) {
            throw new ArithmeticException("integer division result too large for a float");
        }
        return negativo ? -d : d;
    }

    /** {@code totais_do_resumo}: {@code (apacs, qtde)} declarados; sem a quantidade, soma das linhas. */
    public static Totais totaisDoResumo(Map<String, ?> resumo) {
        Object t = resumo.get("totais");
        Map<?, ?> totais = verdadeiro(t) ? mapa(t) : Map.of();
        BigInteger apacs = inteiro(totais.get("apacs"));
        BigInteger qtde = inteiro(totais.get("qtde"));
        if (qtde.signum() == 0) {
            Object linhas = resumo.containsKey("linhas") ? resumo.get("linhas") : List.of();
            for (Object linha : itens(linhas)) {
                qtde = qtde.add(inteiro(mapa(linha).get("qtde")));
            }
        }
        return new Totais(apacs, qtde);
    }
}
