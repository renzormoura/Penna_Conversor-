package br.com.penna.nucleo.fichas;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Identificadores;
import br.com.penna.nucleo.core.Texto;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Texto e formatação dos valores da linha para a ficha ({@code cards/text.py}). */
public final class TextoFicha {

    private static final String D = Constantes.D;
    private static final Pattern DATA_ISO = Pattern.compile(
            "^(" + D + "{4})-(" + D + "{1,2})-(" + D + "{1,2})(?:[ T].*)?$", Pattern.UNIX_LINES);
    private static final Pattern DATA_BR = Pattern.compile(
            "^(" + D + "{1,2})[/-](" + D + "{1,2})[/-](" + D + "{4})$", Pattern.UNIX_LINES);
    private static final Pattern OITO_DIGITOS = Pattern.compile("^" + D + "{8}$", Pattern.UNIX_LINES);
    private static final Pattern SEIS_DIGITOS = Pattern.compile("^" + D + "{6}$", Pattern.UNIX_LINES);
    private static final BigInteger ANO_MIN = BigInteger.valueOf(1900);
    private static final BigInteger ANO_MAX = BigInteger.valueOf(2100);

    private TextoFicha() {
    }

    /**
     * {@code valor_texto}: valor de célula ou planilha -> texto limpo. Número inteiro sem {@code .0}; texto sem espaços
     * nas pontas.
     *
     * @throws IllegalArgumentException com {@code NaN} (o {@code int()} do Python dá {@code ValueError})
     * @throws ArithmeticException com infinito (o {@code OverflowError} do Python)
     */
    public static String valorTexto(Object valor) {
        if (valor == null) {
            return "";
        }
        if (valor instanceof Double d) {
            if (d.isNaN()) {
                throw new IllegalArgumentException("cannot convert float NaN to integer");
            }
            if (d.isInfinite()) {
                throw new ArithmeticException("cannot convert float infinity to integer");
            }
            if (d == Math.rint(d)) {
                return new BigDecimal(d).toBigInteger().toString();
            }
        }
        return ComoPython.strip(str(valor));
    }

    /** O {@code str()} do Python, inclusive de listas e dicionários (com o {@code repr} de cada item). */
    public static String str(Object valor) {
        return valor instanceof Collection<?> || valor instanceof Map<?, ?> ? repr(valor) : Texto.comoPython(valor);
    }

    private static String repr(Object valor) {
        return switch (valor) {
            case null -> "None";
            case CharSequence cs -> reprTexto(cs.toString());
            case Collection<?> c -> {
                StringBuilder sb = new StringBuilder("[");
                String sep = "";
                for (Object item : c) {
                    sb.append(sep).append(repr(item));
                    sep = ", ";
                }
                yield sb.append(']').toString();
            }
            case Map<?, ?> m -> {
                StringBuilder sb = new StringBuilder("{");
                String sep = "";
                for (Map.Entry<?, ?> e : m.entrySet()) {
                    sb.append(sep).append(repr(e.getKey())).append(": ").append(repr(e.getValue()));
                    sep = ", ";
                }
                yield sb.append('}').toString();
            }
            default -> Texto.comoPython(valor);
        };
    }

    private static String reprTexto(String s) {
        char aspa = s.indexOf('\'') >= 0 && s.indexOf('"') < 0 ? '"' : '\'';
        StringBuilder sb = new StringBuilder().append(aspa);
        s.codePoints().forEach(c -> {
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c == aspa) {
                        sb.append('\\').append((char) c);
                    } else if (c < 0x20 || c == 0x7F) {
                        sb.append(String.format("\\x%02x", c));
                    } else {
                        sb.appendCodePoint(c);
                    }
                }
            }
        });
        return sb.append(aspa).toString();
    }

    /** {@code formatar_procedimento}: {@code 0905010035} -> {@code 09.05.01.003-5}; 9 dígitos -> {@code 09.05.01.003}. */
    public static String formatarProcedimento(Object codigo) {
        String bruto = valorTexto(codigo);
        String d = ComoPython.digitos(bruto);
        int n = Texto.tamanho(d);
        if (n == 10) {
            return f(d, 0, 2) + "." + f(d, 2, 4) + "." + f(d, 4, 6) + "." + f(d, 6, 9) + "-" + f(d, 9, 10);
        }
        if (n == 9) {
            return f(d, 0, 2) + "." + f(d, 2, 4) + "." + f(d, 4, 6) + "." + f(d, 6, 9);
        }
        return bruto;
    }

    /** {@code formatar_data}: qualquer data conhecida -> {@code d/m/aaaa} (sem zeros, como o modelo do Excel). */
    public static String formatarData(Object valor) {
        String s = valorTexto(valor);
        if (s.isEmpty()) {
            return "";
        }
        Matcher m = DATA_ISO.matcher(s);
        if (m.find()) {
            return ComoPython.paraInt(m.group(3)) + "/" + ComoPython.paraInt(m.group(2)) + "/" + m.group(1);
        }
        m = DATA_BR.matcher(s);
        if (m.find()) {
            return ComoPython.paraInt(m.group(1)) + "/" + ComoPython.paraInt(m.group(2)) + "/" + m.group(3);
        }
        if (OITO_DIGITOS.matcher(s).find()) {
            if (entre(ComoPython.paraInt(f(s, 0, 4)))) {      // AAAAMMDD (canônico do APAC)
                return f(s, 6, 8) + "/" + f(s, 4, 6) + "/" + f(s, 0, 4);
            }
            if (entre(ComoPython.paraInt(ComoPython.fatia(s, 4)))) {  // DDMMAAAA (Excel)
                return f(s, 0, 2) + "/" + f(s, 2, 4) + "/" + ComoPython.fatia(s, 4);
            }
        }
        return s;
    }

    private static boolean entre(BigInteger ano) {
        return ano.compareTo(ANO_MIN) >= 0 && ano.compareTo(ANO_MAX) <= 0;
    }

    private static String formatarCompetencia(Object valor) {
        String s = valorTexto(valor);
        return SEIS_DIGITOS.matcher(s).find() ? f(s, 0, 4) + "/" + ComoPython.fatia(s, 4) : s;
    }

    /** {@code formatar_cep}: 8 dígitos -> {@code NNNNN-NNN}. */
    public static String formatarCep(Object valor) {
        String digitos = ComoPython.digitos(valorTexto(valor));
        return Texto.tamanho(digitos) == 8 ? f(digitos, 0, 5) + "-" + ComoPython.fatia(digitos, 5) : valorTexto(valor);
    }

    /** {@code formatar}: o valor da coluna como a ficha mostra (data, procedimento, CPF, competência, CEP). */
    public static String formatar(String coluna, Object valor) {
        String v = valorTexto(valor);
        if (v.isEmpty()) {
            return "";
        }
        if (coluna.startsWith("Data") || coluna.equals("Inicio_Validade") || coluna.equals("Fim_Validade")) {
            return formatarData(v);
        }
        if (coluna.endsWith("Cod_Procedimento")) {
            return formatarProcedimento(v);
        }
        if (coluna.equals("Cpf_Paciente") || coluna.equals("Medico_Cpf") || coluna.equals("Autorizador_Cpf")) {
            return Identificadores.formatarCpf(v);
        }
        if (coluna.equals("Competencia")) {
            return formatarCompetencia(v);
        }
        if (coluna.equals("Cep")) {
            return formatarCep(v);
        }
        return v;
    }

    /** {@code rotulo_coluna}: {@code Cid_Causas_Assoc} -> {@code CID CAUSAS ASSOC}. */
    public static String rotuloColuna(Object coluna) {
        return ComoPython.upper(ComoPython.strip(str(coluna).replaceAll("_+", " ")));
    }

    /**
     * {@code procedimento_completo}: {@code 09.05.01.003-5} -> {@code 09.05.01.003-5 - OCI AVALIAÇÃO ...}. Prefere o
     * texto do modelo (com acentos) quando ele traz o código; senão a descrição da S_PA.
     *
     * @param descricoes {@code {9 dígitos: descrição}} da S_PA ({@link #descricoes})
     */
    public static String procedimentoCompleto(String display, String modeloProc, Map<String, String> descricoes) {
        if (display.isEmpty()) {
            return "";
        }
        String d = ComoPython.digitos(display);
        int n = Texto.tamanho(d);
        if (modeloProc != null && !modeloProc.isEmpty() && n >= 9) {
            Pattern p = Pattern.compile("(?<!" + Constantes.W + ")" + Pattern.quote(f(d, 0, 2)) + "\\."
                    + Pattern.quote(f(d, 2, 4)) + "\\." + Pattern.quote(f(d, 4, 6)) + "\\." + Pattern.quote(f(d, 6, 9))
                    + "(?:-[A-Za-z0-9])?");
            if (p.matcher(modeloProc).find()) {
                return modeloProc;
            }
        }
        String desc = n >= 9 ? descricoes.getOrDefault(f(d, 0, 9), "") : "";
        return desc.isEmpty() ? display : display + " - " + desc;
    }

    /** {@code _desc_procedimentos}: {@code {PA_ID: PA_DC}} da S_PA (o primeiro de cada código vale). */
    public static Map<String, String> descricoes(List<Map<String, String>> spa) {
        Map<String, String> desc = new LinkedHashMap<>();
        for (Map<String, String> r : spa) {
            String pid = valorTexto(r.get("PA_ID"));
            if (!pid.isEmpty() && !desc.containsKey(pid)) {
                desc.put(pid, valorTexto(r.get("PA_DC")));
            }
        }
        return desc;
    }

    /** {@code nome_estabelecimento}: o {@code header.orgao_responsavel} do config. */
    public static String nomeEstabelecimento(Configuracao config) {
        return valorTexto(config.cabecalho().get("orgao_responsavel"));
    }

    private static String f(String s, int ini, int fim) {
        return ComoPython.fatia(s, ini, fim);
    }
}
