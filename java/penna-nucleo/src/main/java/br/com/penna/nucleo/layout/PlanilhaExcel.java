package br.com.penna.nucleo.layout;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.xlsx.CelulaErro;
import br.com.penna.nucleo.xlsx.XlsxSomenteLeitura;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code carregar_planilha}: o {@code pd.read_excel(dtype=str, engine="openpyxl", keep_default_na=False)} da primeira
 * aba, com todas as colunas esperadas e sem as linhas em branco.
 *
 * <p>O que o pandas faz e que aparece aqui: a célula de erro vira vazio; o número inteiro (ou de valor inteiro) vira
 * inteiro e o outro, {@code float}; tudo vira o {@code str()} do Python; cabeçalhos vazios viram {@code Unnamed: n} e
 * os repetidos ganham {@code .1}, {@code .2}; as linhas são completadas até a largura da maior. A linha do Excel de
 * cada linha da planilha é a posição + 2 (o índice original é mantido ao descartar as em branco).
 */
public final class PlanilhaExcel {

    private PlanilhaExcel() {
    }

    /**
     * A planilha lida.
     *
     * @param colunas os nomes, na ordem (as da planilha, depois as esperadas que faltavam)
     * @param linhas uma por linha preenchida, coluna → texto
     * @param linhasExcel a linha do Excel de cada uma ({@code df.index + 2})
     */
    public record Carregada(List<String> colunas, List<Map<String, String>> linhas, List<Integer> linhasExcel) {
    }

    /**
     * Lê o Excel.
     *
     * @throws java.nio.file.NoSuchFileException arquivo que não existe ({@code FileNotFoundError})
     * @throws java.util.zip.ZipException não é um {@code .xlsx} ({@code BadZipFile})
     * @throws NumberFormatException número que o Python recusa ({@code ValueError}; o {@code NaN} já falha na leitura da
     *     célula, antes do {@code int()} do pandas)
     * @throws ArithmeticException número infinito ({@code OverflowError})
     * @throws IllegalArgumentException pasta de trabalho sem aba ({@code ValueError})
     * @throws IOException XML quebrado ou parte que falta
     */
    public static Carregada carregar(Path caminho) throws IOException {
        List<List<Object>> dados = new ArrayList<>();
        try (XlsxSomenteLeitura x = XlsxSomenteLeitura.abrirSemConferirExtensao(caminho)) {
            if (x.abas().isEmpty()) {
                throw new IllegalArgumentException("A pasta de trabalho não tem nenhuma aba.");
            }
            int[] ultimaComDados = {-1};
            x.linhas(x.abas().get(0), null, true, linha -> {
                List<Object> convertida = new ArrayList<>();
                for (Object celula : linha) {
                    convertida.add(converter(celula));
                }
                while (!convertida.isEmpty() && "".equals(convertida.get(convertida.size() - 1))) {
                    convertida.remove(convertida.size() - 1);
                }
                if (!convertida.isEmpty()) {
                    ultimaComDados[0] = dados.size();
                }
                dados.add(convertida);
                return true;
            });
            while (dados.size() > ultimaComDados[0] + 1) {
                dados.remove(dados.size() - 1);
            }
        }
        return montar(dados);
    }

    /** {@code _convert_cell}: vazio vira {@code ""}, erro vira {@code NaN}, o número de valor inteiro vira inteiro. */
    private static Object converter(Object celula) {
        if (celula == null) {
            return "";
        }
        if (celula == CelulaErro.ERRO) {
            return Double.NaN;
        }
        if (celula instanceof Double d) {
            if (d.isInfinite()) {
                throw new ArithmeticException("cannot convert float infinity to integer");
            }
            return d == Math.rint(d) ? new BigDecimal(d).toBigInteger() : d;
        }
        return celula;
    }

    private static Carregada montar(List<List<Object>> dados) {
        List<String> colunas = new ArrayList<>();
        List<Map<String, String>> linhas = new ArrayList<>();
        List<Integer> excel = new ArrayList<>();
        if (!dados.isEmpty()) {
            int largura = dados.stream().mapToInt(List::size).max().orElse(0);
            for (List<Object> linha : dados) {
                while (linha.size() < largura) {
                    linha.add("");
                }
            }
            colunas.addAll(nomes(semBom(dados.get(0))));
            // com dtype=str o pandas reaproveita, em cada coluna, o primeiro valor que o Python vê como igual
            // (True == 1, False == 0) antes de virar texto
            List<Map<String, Object>> primeiros = new ArrayList<>();
            for (int c = 0; c < colunas.size(); c++) {
                primeiros.add(new HashMap<>());
            }
            for (int i = 1; i < dados.size(); i++) {
                Map<String, String> linha = new LinkedHashMap<>();
                for (int c = 0; c < colunas.size(); c++) {
                    Object v = dados.get(i).get(c);
                    if (v instanceof Double d && d.isNaN()) {
                        linha.put(colunas.get(c), "");
                        continue;
                    }
                    Object primeiro = primeiros.get(c).putIfAbsent(chave(v), v);
                    linha.put(colunas.get(c), ComoPython.str(primeiro == null ? v : primeiro));
                }
                if (!emBranco(linha)) {
                    linhas.add(linha);
                    excel.add(i - 1 + 2);
                }
            }
        }
        for (String coluna : Colunas.PLANILHA) {
            if (!colunas.contains(coluna)) {
                colunas.add(coluna);
                for (Map<String, String> linha : linhas) {
                    linha.put(coluna, "");
                }
            }
        }
        return new Carregada(colunas, linhas, excel);
    }

    /**
     * {@code _check_for_bom}: o analisador do pandas tira o BOM do começo do primeiro cabeçalho e, se vem aspas logo
     * depois, tira também as aspas (o que está entre elas e o que vem depois da segunda).
     *
     * @throws NumberFormatException aspas que não fecham ({@code ValueError} do {@code index})
     */
    private static List<Object> semBom(List<Object> cabecalho) {
        if (cabecalho.isEmpty() || !(cabecalho.get(0) instanceof String s) || s.isEmpty() || s.charAt(0) != '﻿') {
            return cabecalho;
        }
        String novo;
        if (s.length() > 1 && s.charAt(1) == '"') {
            int fim = s.indexOf('"', 2);
            if (fim < 0) {
                throw new NumberFormatException("substring not found");
            }
            novo = s.substring(2, fim) + (s.length() > fim + 1 ? s.substring(fim + 1) : "");
        } else {
            novo = s.substring(1);
        }
        List<Object> nova = new ArrayList<>(cabecalho);
        nova.set(0, novo);
        return nova;
    }

    private static boolean emBranco(Map<String, String> linha) {
        return linha.values().stream().allMatch(v -> ComoPython.strip(v).isEmpty());
    }

    /**
     * O cabeçalho do analisador do pandas ({@code _infer_columns}): vazio vira {@code Unnamed: i} e os repetidos
     * ganham o sufixo, dando preferência aos nomes dados sobre os {@code Unnamed}.
     */
    private static List<String> nomes(List<Object> cabecalho) {
        List<Object> colunas = new ArrayList<>();
        List<Integer> semNome = new ArrayList<>();
        for (int i = 0; i < cabecalho.size(); i++) {
            Object c = cabecalho.get(i);
            if ("".equals(c)) {
                semNome.add(i);
                colunas.add("Unnamed: " + i);
            } else {
                colunas.add(c);
            }
        }
        List<Integer> ordem = new ArrayList<>();
        for (int i = 0; i < colunas.size(); i++) {
            if (!semNome.contains(i)) {
                ordem.add(i);
            }
        }
        ordem.addAll(semNome);
        Map<String, Integer> contagem = new HashMap<>();
        for (int i : ordem) {
            Object col = colunas.get(i);
            Object antiga = col;
            int atual = contagem.getOrDefault(chave(col), 0);
            if (atual > 0) {
                while (atual > 0) {
                    contagem.put(chave(antiga), atual + 1);
                    col = ComoPython.str(antiga) + "." + atual;
                    if (contem(colunas, col)) {
                        atual++;
                    } else {
                        atual = contagem.getOrDefault(chave(col), 0);
                    }
                }
            }
            colunas.set(i, col);
            contagem.put(chave(col), atual + 1);
        }
        return colunas.stream().map(ComoPython::str).toList();
    }

    private static boolean contem(List<Object> colunas, Object col) {
        String chave = chave(col);
        return colunas.stream().anyMatch(c -> chave(c).equals(chave));
    }

    /** A igualdade do Python entre nomes: {@code True == 1}, {@code 1 == 1.0}, o {@code NaN} é um só. */
    private static String chave(Object nome) {
        return switch (nome) {
            case Boolean b -> "n:" + (b ? "1" : "0");
            case BigInteger n -> "n:" + n;
            case Double d -> d.isNaN() ? "nan" : "d:" + d;
            case String s -> "s:" + s;
            default -> "o:" + nome;
        };
    }
}
