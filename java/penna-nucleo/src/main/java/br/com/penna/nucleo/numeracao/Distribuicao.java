package br.com.penna.nucleo.numeracao;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Texto;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Distribuição dos números da lista pelas linhas da planilha que ainda não têm {@code Numero_Apac}
 * ({@code distribuir.py}).
 *
 * <p>As linhas são identificadas pelo número da linha no Excel (o cabeçalho é a linha 1). Os mapas guardam a ordem em
 * que as decisões foram tomadas, como o dicionário do Python.
 */
public final class Distribuicao {

    public static final String COLUNA = "Numero_Apac";

    private final List<Map<String, Object>> linhas;
    private final Map<Integer, String> novos = new LinkedHashMap<>();
    private final List<Integer> reaproveitados = new ArrayList<>();
    private final List<Integer> digitados = new ArrayList<>();
    private final List<Integer> semTipo = new ArrayList<>();
    private final Map<String, List<Integer>> faltaram = new LinkedHashMap<>();
    private final List<String> avisos = new ArrayList<>();
    private final Map<String, String> chaves = new LinkedHashMap<>();
    private final Map<Integer, String> tiposDasLinhas = new LinkedHashMap<>();
    private List<String> sobras = List.of();
    private List<String> usados = List.of();

    private Distribuicao(List<Map<String, Object>> linhas) {
        this.linhas = linhas;
    }

    /** As linhas (cópias) com {@code Numero_Apac} preenchido; o original nunca muda. */
    public List<Map<String, Object>> linhas() {
        return Collections.unmodifiableList(linhas);
    }

    /** Linha do Excel -> número que o programa colocou. */
    public Map<Integer, String> novos() {
        return Collections.unmodifiableMap(novos);
    }

    /** Linhas que já tinham recebido número antes (mesma chave no controle). */
    public List<Integer> reaproveitados() {
        return Collections.unmodifiableList(reaproveitados);
    }

    /** Linhas que já vinham com número. */
    public List<Integer> digitados() {
        return Collections.unmodifiableList(digitados);
    }

    /** Procedimento sem tipo definido: o faturamento digita o número. */
    public List<Integer> semTipo() {
        return Collections.unmodifiableList(semTipo);
    }

    /** Tipo -> linhas sem número disponível. */
    public Map<String, List<Integer>> faltaram() {
        return Collections.unmodifiableMap(faltaram);
    }

    public List<String> avisos() {
        return Collections.unmodifiableList(avisos);
    }

    /** Número -> chave da linha (para {@link Controle#registrar}). */
    public Map<String, String> chaves() {
        return Collections.unmodifiableMap(chaves);
    }

    public Map<Integer, String> tiposDasLinhas() {
        return Collections.unmodifiableMap(tiposDasLinhas);
    }

    /** Números da lista que sobraram (sem os de tipo desconhecido). */
    public List<String> sobras() {
        return sobras;
    }

    /** Números da lista já usados (antes ou agora). */
    public List<String> usados() {
        return usados;
    }

    public boolean completa() {
        return semTipo.isEmpty() && faltaram.isEmpty();
    }

    public int distribuidos() {
        return novos.size();
    }

    /** O resumo como frase (primeira letra maiúscula, ponto final). */
    public String frase() {
        String texto = resumo();
        return ComoPython.upper(ComoPython.fatia(texto, 0, 1)) + ComoPython.fatia(texto, 1) + ".";
    }

    public String resumo() {
        List<String> partes = new ArrayList<>();
        if (!novos.isEmpty()) {
            Map<String, Integer> porTipo = new TreeMap<>(ComoPython::comparar);
            for (Integer linha : novos.keySet()) {
                porTipo.merge(tiposDasLinhas.getOrDefault(linha, ""), 1, Integer::sum);
            }
            List<String> detalhe = new ArrayList<>();
            porTipo.forEach((t, n) -> detalhe.add(n + " " + Tipos.rotulo(t)));
            partes.add(novos.size() + " número(s) distribuído(s) (" + String.join(", ", detalhe) + ")");
        }
        if (!digitados.isEmpty()) {
            partes.add(digitados.size() + " já vinham com número");
        }
        faltaram.forEach((tipo, l) -> partes.add("faltam números de " + Tipos.rotulo(tipo) + " para " + l.size()
                + " linha(s)"));
        if (!semTipo.isEmpty()) {
            partes.add(semTipo.size() + " linha(s) com procedimento sem tipo definido: digite o número");
        }
        return partes.isEmpty() ? "nenhuma linha precisa de número" : String.join("; ", partes);
    }

    // ------------------------------------------------------------------ distribuir

    private static String numeroDaLinha(Object valor) {
        String d = Numeros.digitos(valor);
        return d.isEmpty() || d.chars().allMatch(c -> c == '0') ? "" : d;
    }

    /**
     * {@code chave_da_linha}: impressão digital da APAC (documento do paciente, procedimento, início da validade e a
     * ordem entre iguais). A mesma linha recebe o mesmo número se a planilha for gerada de novo; não guarda nada legível.
     */
    static String chaveDaLinha(Map<String, ?> linha, int ocorrencia) {
        String texto = String.join("|", Numeros.digitos(linha.get("Cpf_Paciente")),
                Numeros.digitos(linha.get("Cns_Paciente")),
                ComoPython.fatia(Numeros.digitos(linha.get("Cod_Procedimento")), 0, 9),
                Numeros.digitos(linha.get("Inicio_Validade")), Integer.toString(ocorrencia));
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(texto.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(h).substring(0, 20);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** {@link #distribuir(List, List, ListaNumeros, Controle, String)} com as linhas do Excel a partir da 2. */
    public static Distribuicao distribuir(List<? extends Map<String, ?>> planilha, ListaNumeros lista,
            Controle controle, String competencia) {
        return distribuir(planilha, null, lista, controle, competencia);
    }

    /**
     * {@code distribuir}: preenche {@code Numero_Apac} (numa cópia) das linhas sem número, pelo tipo do procedimento
     * principal. Primeiro separa os números da lista por tipo; depois percorre as linhas na ordem da planilha. Não grava
     * nada: o controle só muda quando o chamador usa {@link Controle#registrar} com {@link #chaves()} (ao gerar o TXT).
     *
     * @param linhasExcel o número da linha no Excel de cada linha (as linhas em branco somem da planilha), ou
     *     {@code null} para 2, 3, 4...
     * @param competencia AAAAMM da planilha: só avisa quando os números são de outro mês, não bloqueia nada
     */
    public static Distribuicao distribuir(List<? extends Map<String, ?>> planilha, List<Integer> linhasExcel,
            ListaNumeros lista, Controle controle, String competencia) {
        List<Map<String, Object>> copia = new ArrayList<>();
        for (Map<String, ?> l : planilha) {
            Map<String, Object> m = new LinkedHashMap<>(l);
            Object v = m.get(COLUNA);
            m.put(COLUNA, v == null || v instanceof Double d && d.isNaN() ? "" : Texto.comoPython(v));
            copia.add(m);
        }
        Distribuicao r = new Distribuicao(copia);
        List<Integer> excel = new ArrayList<>();
        for (int i = 0; i < copia.size(); i++) {
            excel.add(linhasExcel == null ? i + 2 : linhasExcel.get(i));
        }

        Map<Integer, String> digitados = new LinkedHashMap<>();
        for (int i = 0; i < copia.size(); i++) {
            String numero = numeroDaLinha(copia.get(i).get(COLUNA));
            if (!numero.isEmpty()) {
                digitados.put(excel.get(i), numero);
            }
        }

        Set<String> ocupadosAntes = new HashSet<>(controle.usados().keySet());
        ocupadosAntes.addAll(lista.jaUtilizados());
        Set<String> ocupados = new HashSet<>(ocupadosAntes);
        ocupados.addAll(digitados.values());
        Set<String> naLista = new HashSet<>(lista.numeros());
        Map<String, Deque<String>> piscina = new HashMap<>();
        for (String n : lista.numeros()) {
            if (!ocupados.contains(n)) {
                piscina.computeIfAbsent(Tipos.daNumeracao(n), k -> new ArrayDeque<>()).add(n);
            }
        }

        Map<String, Integer> vezes = new HashMap<>();
        digitados.values().forEach(n -> vezes.merge(n, 1, Integer::sum));
        long repetidos = vezes.values().stream().filter(x -> x > 1).count();
        if (repetidos > 0) {
            r.avisos.add(repetidos + " número(s) digitado(s) aparecem em mais de uma linha.");
        }
        List<Integer> fora = digitados.entrySet().stream().filter(e -> !naLista.contains(e.getValue()))
                .map(Map.Entry::getKey).toList();
        if (!fora.isEmpty() && !lista.numeros().isEmpty()) {
            r.avisos.add(fora.size() + " número(s) digitado(s) não estão na lista de numerações (linhas "
                    + amostra(fora) + ").");
        }

        for (ArquivoNumeros a : lista.arquivos()) {
            if (!competencia.isEmpty() && !a.competencia().isEmpty() && !a.competencia().equals(competencia)
                    && !a.jaUtilizado() && !ComoPython.upper(a.titulo()).startsWith("AIH")) {
                r.avisos.add("Os números de " + (a.titulo().isEmpty() ? a.nome() : a.titulo()) + " são de "
                        + ComoPython.fatia(a.competencia(), 4) + "/" + ComoPython.fatia(a.competencia(), 0, 4)
                        + " e a planilha é de " + ComoPython.fatia(competencia, 4) + "/"
                        + ComoPython.fatia(competencia, 0, 4) + ".");
            }
        }

        Map<String, Integer> vistos = new HashMap<>();
        for (int i = 0; i < copia.size(); i++) {
            Map<String, Object> linha = copia.get(i);
            int e = excel.get(i);
            String base = chaveDaLinha(linha, 0);
            int vez = vistos.merge(base, 1, Integer::sum);
            String chave = chaveDaLinha(linha, vez);
            if (digitados.containsKey(e)) {
                String numero = digitados.get(e);
                r.digitados.add(e);
                Map<Object, Object> info = controle.usados().get(numero);
                Object usadoPor = info == null ? null : info.get("chave");
                if (Numeros.verdadeiro(usadoPor) && !Objects.equals(usadoPor, chave)) {
                    r.avisos.add("Linha " + e + ": o número digitado já foi usado antes por outra APAC.");
                }
                r.chaves.putIfAbsent(numero, chave);
                continue;
            }
            String tipo = Tipos.doProcedimento(linha.get("Cod_Procedimento"));
            if (tipo == null) {
                r.semTipo.add(e);
                continue;
            }
            r.tiposDasLinhas.put(e, tipo);
            String anterior = controle.numeroDaChave(chave);
            String numero;
            Deque<String> disponiveis = piscina.getOrDefault(tipo, new ArrayDeque<>());
            if (anterior != null && !anterior.isEmpty() && Tipos.daNumeracao(anterior).equals(tipo)
                    && !r.chaves.containsKey(anterior) && !digitados.containsValue(anterior)) {
                numero = anterior;
                r.reaproveitados.add(e);
            } else if (!disponiveis.isEmpty()) {
                numero = disponiveis.removeFirst();
            } else {
                r.faltaram.computeIfAbsent(tipo, k -> new ArrayList<>()).add(e);
                continue;
            }
            ocupados.add(numero);
            r.novos.put(e, numero);
            r.chaves.put(numero, chave);
        }

        Map<Integer, Integer> posicao = new HashMap<>();
        for (int i = 0; i < excel.size(); i++) {
            posicao.put(excel.get(i), i);
        }
        r.novos.forEach((e, numero) -> copia.get(posicao.get(e)).put(COLUNA, numero));
        Set<String> reservados = r.chaves.keySet();
        r.sobras = lista.numeros().stream().filter(n -> !ocupadosAntes.contains(n) && !reservados.contains(n)
                && !Tipos.daNumeracao(n).equals(Tipos.DESCONHECIDO)).toList();
        r.usados = lista.numeros().stream().filter(n -> ocupadosAntes.contains(n) || reservados.contains(n)).toList();
        return r;
    }

    private static String amostra(List<Integer> linhas) {
        List<Integer> ordenadas = linhas.stream().sorted().toList();
        String texto = String.join(", ", ordenadas.stream().limit(5).map(String::valueOf).toList());
        return texto + (linhas.size() > 5 ? " …" : "");
    }
}
