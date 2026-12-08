package br.com.penna.nucleo.numeracao;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Texto;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Números de APAC recebidos da Secretaria, na ordem em que foram lidos, e o que não deu para aproveitar
 * ({@code ListaNumeros} de {@code lista.py}).
 *
 * <p>O arquivo da Secretaria tem um cabeçalho ({@code Distribuição de APAC OCI (Competência: 02/2026 - Quantidade: 420)},
 * {@code Município: ...}) e depois os números de 13 dígitos, vários por linha, separados por {@code |} e com o dígito
 * verificador depois de um hífen ({@code 332670058192-0}). Também lê o formato simples de um número por linha.
 *
 * <p>As expressões regulares seguem as do Python: {@code \w}, {@code \d} e {@code \s} valem para qualquer alfabeto.
 */
public final class ListaNumeros {

    /** O {@code \s} do Python (o que o {@code str.isspace()} aceita). */
    private static final String S = "[\\t\\n\\x0B\\f\\r\\x1C-\\x20\\x85\\xA0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F"
            + "\\u205F\\u3000]";
    /** O {@code \w} do Python: letras, números e {@code _}. */
    private static final String W = "[\\p{L}\\p{N}_]";
    private static final String D = "\\p{Nd}";
    private static final Pattern CABECALHO = Pattern.compile(
            "Distribui" + W + "+" + S + "+de" + S + "+(?<titulo>.+?)" + S + "*\\(" + S + "*Compet" + W + "+:" + S
                    + "*(?<mes>" + D + "{2})/(?<ano>" + D + "{4})" + S + "*-" + S + "*Quantidade:" + S + "*(?<qtd>" + D
                    + "+)" + S + "*\\)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNIX_LINES);
    private static final Pattern LETRA = Pattern.compile("[A-Za-z\\u00C0-\\u00FF]");
    private static final Pattern ESPACOS = Pattern.compile(S + "+");
    private static final Map<String, String> QUINTOS_DO_TITULO = Map.of(
            "APAC COMUM", "2", "APAC ELETIVA", "6", "APAC OCI", "7", "AIH COMUM", "1", "AIH ELETIVA", "5");
    private static final Charset CP1252 = Charset.forName("windows-1252");

    private final List<String> numeros;
    private final Set<String> jaUtilizados;
    private final List<ArquivoNumeros> arquivos;
    private final int repetidos;
    private final int invalidas;
    private final int dvErrado;
    private final List<String> avisos;

    private ListaNumeros(List<String> numeros, Set<String> jaUtilizados, List<ArquivoNumeros> arquivos, int repetidos,
            int invalidas, int dvErrado, List<String> avisos) {
        this.numeros = List.copyOf(numeros);
        this.jaUtilizados = Collections.unmodifiableSet(new LinkedHashSet<>(jaUtilizados));
        this.arquivos = List.copyOf(arquivos);
        this.repetidos = repetidos;
        this.invalidas = invalidas;
        this.dvErrado = dvErrado;
        this.avisos = List.copyOf(avisos);
    }

    /** Uma lista sem números. */
    public static ListaNumeros vazia() {
        return new ListaNumeros(List.of(), Set.of(), List.of(), 0, 0, 0, List.of());
    }

    public List<String> numeros() {
        return numeros;
    }

    /** Os números de arquivos marcados como já utilizados: ocupados, nunca distribuídos. */
    public Set<String> jaUtilizados() {
        return jaUtilizados;
    }

    public List<ArquivoNumeros> arquivos() {
        return arquivos;
    }

    public int repetidos() {
        return repetidos;
    }

    public int invalidas() {
        return invalidas;
    }

    public int dvErrado() {
        return dvErrado;
    }

    public List<String> avisos() {
        return avisos;
    }

    /** {@code len(lista)}. */
    public int tamanho() {
        return numeros.size();
    }

    /** Os números agrupados por tipo, na ordem em que cada tipo aparece. */
    public Map<String, List<String>> porTipo() {
        Map<String, List<String>> saida = new LinkedHashMap<>();
        for (String n : numeros) {
            saida.computeIfAbsent(Tipos.daNumeracao(n), k -> new ArrayList<>()).add(n);
        }
        return saida;
    }

    /** Números ainda disponíveis por tipo (os de arquivos já utilizados não contam). */
    public Map<String, Integer> contagem() {
        Map<String, Integer> saida = new LinkedHashMap<>();
        for (String n : numeros) {
            if (!jaUtilizados.contains(n)) {
                saida.merge(Tipos.daNumeracao(n), 1, Integer::sum);
            }
        }
        return saida;
    }

    /** As competências dos cabeçalhos, sem repetir, em ordem. */
    public List<String> competencias() {
        Set<String> c = new TreeSet<>(ComoPython::comparar);
        for (ArquivoNumeros a : arquivos) {
            if (!a.competencia().isEmpty()) {
                c.add(a.competencia());
            }
        }
        return List.copyOf(c);
    }

    /** {@code juntar}: nova lista com os dois conjuntos; número que já estava na primeira não entra de novo. */
    public ListaNumeros juntar(ListaNumeros outra) {
        List<String> nums = new ArrayList<>(numeros);
        Set<String> usados = new HashSet<>(jaUtilizados);
        List<ArquivoNumeros> arqs = new ArrayList<>(arquivos);
        int rep = repetidos;
        List<String> avs = new ArrayList<>(avisos.stream()
                .filter(a -> !a.contains("repetido") && !a.contains("competências diferentes")).toList());
        Set<String> existentes = new HashSet<>(nums);
        for (String n : outra.numeros) {
            if (existentes.contains(n)) {
                rep++;
                continue;
            }
            existentes.add(n);
            nums.add(n);
        }
        for (String n : outra.jaUtilizados) {
            if (existentes.contains(n)) {
                usados.add(n);
            }
        }
        arqs.addAll(outra.arquivos);
        for (String a : outra.avisos) {
            if (!avs.contains(a) && !a.contains("repetido")) {
                avs.add(a);
            }
        }
        if (rep > 0) {
            avs.add(rep + " número(s) repetido(s); cada um vale uma vez só.");
        }
        ListaNumeros junta = new ListaNumeros(nums, usados, arqs, rep, invalidas + outra.invalidas,
                dvErrado + outra.dvErrado, avs);
        List<String> comps = junta.competencias();
        if (comps.size() > 1) {
            List<String> l = new ArrayList<>(avs);
            l.add("Os arquivos são de competências diferentes (" + String.join(", ", comps.stream()
                    .map(c -> ComoPython.fatia(c, 4) + "/" + ComoPython.fatia(c, 0, 4)).toList()) + ").");
            junta = new ListaNumeros(nums, usados, arqs, rep, junta.invalidas, junta.dvErrado, l);
        }
        return junta;
    }

    /**
     * {@code dv_confere}: os 12 primeiros dígitos lidos como um número, módulo 11 (10 vira 0). Conferido contra 721
     * numerações reais entregues pela Secretaria.
     *
     * @throws NumberFormatException onde o Python quebra (o {@code isdigit} aceita {@code ²}, o {@code int()} não)
     */
    public static boolean dvConfere(String numero) {
        return Numeros.dvConfere(numero);
    }

    /** {@code ler_texto} sem nome de arquivo. */
    public static ListaNumeros lerTexto(String texto) {
        return lerTexto(texto, "", false);
    }

    /**
     * {@code ler_texto}: lê o conteúdo de um TXT. Linhas só de texto (cabeçalho, município) não são números e são
     * ignoradas.
     *
     * @param jaUtilizado os números já foram usados (vão para {@link #jaUtilizados()})
     */
    public static ListaNumeros lerTexto(String texto, String nome, boolean jaUtilizado) {
        List<String> nums = new ArrayList<>();
        int invalidas = 0;
        int dvErrado = 0;
        int repetidos = 0;
        String titulo = "";
        String competencia = "";
        BigInteger declarada = null;
        Set<String> vistos = new HashSet<>();
        for (String bruta : ComoPython.linhas(texto == null ? "" : texto)) {
            String linha = ComoPython.strip(ComoPython.tirar(ComoPython.tirarEsquerda(ComoPython.strip(bruta),
                    '﻿'), '"'));
            if (linha.isEmpty() || linha.startsWith("#")) {
                continue;
            }
            Matcher cab = CABECALHO.matcher(linha);
            if (cab.find()) {
                titulo = ComoPython.strip(cab.group("titulo"));
                competencia = cab.group("ano") + cab.group("mes");
                declarada = ComoPython.paraInt(cab.group("qtd"));
                continue;
            }
            if (LETRA.matcher(linha).find()) {
                continue;  // município e outras linhas de texto
            }
            for (String pedaco : linha.split("\\|", -1)) {
                String digitos = ComoPython.digitos(pedaco);
                if (digitos.isEmpty()) {
                    continue;
                }
                if (Texto.tamanho(digitos) != 13) {
                    invalidas++;
                } else if (!Numeros.dvConfere(digitos)) {
                    dvErrado++;
                } else if (vistos.contains(digitos)) {
                    repetidos++;
                } else {
                    vistos.add(digitos);
                    nums.add(digitos);
                }
            }
        }
        List<String> avisos = new ArrayList<>();
        if (invalidas > 0) {
            avisos.add(invalidas + " trecho(s) não são um número de 13 dígitos e foram ignorados.");
        }
        if (dvErrado > 0) {
            avisos.add(dvErrado + " número(s) com dígito verificador que não confere foram ignorados.");
        }
        if (repetidos > 0) {
            avisos.add(repetidos + " número(s) repetido(s) no arquivo; cada um vale uma vez só.");
        }
        if (declarada != null && !declarada.equals(BigInteger.valueOf(nums.size()))) {
            avisos.add("O cabeçalho diz " + declarada + " números, mas li " + nums.size() + ".");
        }
        String esperado = QUINTOS_DO_TITULO.get(ComoPython.upper(ESPACOS.matcher(titulo).replaceAll(" ")));
        if (esperado != null && nums.stream().anyMatch(n -> !ComoPython.fatia(n, 4, 5).equals(esperado))) {
            avisos.add("Há números que não são de " + titulo + " (o quinto dígito deveria ser " + esperado + ").");
        }
        Set<String> anos = new TreeSet<>(ComoPython::comparar);
        Set<String> estados = new TreeSet<>(ComoPython::comparar);
        for (String n : nums) {
            anos.add(ComoPython.fatia(n, 2, 4));
            estados.add(ComoPython.fatia(n, 0, 2));
        }
        if (anos.size() > 1) {
            avisos.add("Há números de anos diferentes no arquivo (" + String.join(", ", anos) + ").");
        }
        if (estados.size() > 1) {
            avisos.add("Há números de mais de um estado no arquivo (" + String.join(", ", estados) + ").");
        }
        long desconhecidos = nums.stream().filter(n -> Tipos.daNumeracao(n).equals(Tipos.DESCONHECIDO)).count();
        if (desconhecidos > 0) {
            avisos.add(desconhecidos + " número(s) com quinto dígito desconhecido não serão usados.");
        }
        ArquivoNumeros info = new ArquivoNumeros(nome == null ? "" : nome, titulo, competencia, declarada, nums.size(),
                jaUtilizado);
        return new ListaNumeros(nums, jaUtilizado ? new HashSet<>(nums) : Set.of(), List.of(info), repetidos, invalidas,
                dvErrado, avisos);
    }

    /**
     * {@code ler_arquivo}: lê o TXT (UTF-8, com ou sem BOM; senão cp1252; senão Latin-1). O arquivo cujo nome diz
     * "utilizad(a/o)" (sem olhar acento nem maiúscula) tem os números marcados como já utilizados.
     */
    public static ListaNumeros lerArquivo(Path caminho) throws IOException {
        byte[] bruto = Files.readAllBytes(caminho);
        String texto;
        try {
            texto = estrito(bruto, StandardCharsets.UTF_8);
            if (texto.startsWith("﻿")) {
                texto = texto.substring(1);
            }
        } catch (CharacterCodingException e) {
            try {
                texto = estrito(bruto, CP1252);
            } catch (CharacterCodingException e2) {
                texto = new String(bruto, StandardCharsets.ISO_8859_1);
            }
        }
        String nome = caminho.getFileName() == null ? "" : caminho.getFileName().toString();
        return lerTexto(texto, nome, semAcento(raiz(nome)).contains("utilizad"));
    }

    private static String estrito(byte[] bytes, Charset cs) throws CharacterCodingException {
        return cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
    }

    /** {@code _sem_acento}: decompõe, tira os acentos (marcas que não ocupam espaço) e passa para minúsculas. */
    static String semAcento(String texto) {
        StringBuilder sb = new StringBuilder();
        Normalizer.normalize(texto, Normalizer.Form.NFD).codePoints()
                .filter(c -> Character.getType(c) != Character.NON_SPACING_MARK).forEach(sb::appendCodePoint);
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    /** O {@code Path(nome).stem} do Python. */
    static String raiz(String nome) {
        int ponto = nome.lastIndexOf('.');
        return ponto > 0 && ponto < nome.length() - 1 ? nome.substring(0, ponto) : nome;
    }
}
