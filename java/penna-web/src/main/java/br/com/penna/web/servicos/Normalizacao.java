package br.com.penna.web.servicos;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Identificadores;
import br.com.penna.nucleo.core.Texto;
import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Normalização e validação de identificadores e nomes, sem banco ({@code ficha/servicos/normalizacao.py}). CPF e CNS
 * são os do núcleo ({@link Identificadores}), que já têm paridade com o Python.
 */
public final class Normalizacao {

    private static final Set<String> PREPOSICOES = Set.of("DE", "DA", "DO", "DAS", "DOS", "E");

    private Normalizacao() {
    }

    /** {@code so_digitos}. */
    public static String soDigitos(Object valor) {
        return Texto.digitos(valor);
    }

    /** {@code sem_acento}: decompõe e tira as marcas de acento (categoria Mn). */
    public static String semAcento(String texto) {
        StringBuilder sb = new StringBuilder();
        Normalizer.normalize(texto, Normalizer.Form.NFD).codePoints()
                .filter(c -> Character.getType(c) != Character.NON_SPACING_MARK).forEach(sb::appendCodePoint);
        return sb.toString();
    }

    /** {@code normalizar_nome}: maiúsculas, sem acento, espaços únicos: a chave de busca do nome. */
    public static String normalizarNome(Object valor) {
        String texto = semAcento(valor == null ? "" : valor.toString()).toUpperCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        boolean espaco = true;
        for (char c : texto.toCharArray()) {
            boolean ok = (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
            if (ok) {
                sb.append(c);
                espaco = false;
            } else if (!espaco) {
                sb.append(' ');
                espaco = true;
            }
        }
        return sb.toString().strip();
    }

    /** {@code palavras_do_nome}: sem “de/da/do/e”, para buscar por pedaços do nome em qualquer ordem. */
    public static List<String> palavrasDoNome(Object valor) {
        List<String> r = new ArrayList<>();
        String nome = normalizarNome(valor);
        if (nome.isEmpty()) {
            return r;
        }
        for (String p : nome.split(" ")) {
            if (!PREPOSICOES.contains(p)) {
                r.add(p);
            }
        }
        return r;
    }

    /** {@code normalizar_cpf}. */
    public static String normalizarCpf(Object valor) {
        return Identificadores.normalizarCpf(valor);
    }

    /** {@code cpf_valido}. */
    public static boolean cpfValido(Object valor) {
        return Identificadores.cpfValido(valor);
    }

    /** {@code normalizar_cns}. */
    public static String normalizarCns(Object valor) {
        return Identificadores.normalizarCns(valor);
    }

    /** {@code cns_valido}. */
    public static boolean cnsValido(Object valor) {
        return Identificadores.cnsValido(valor);
    }

    /** {@code normalizar_cep}: só completa com zero o de 7 dígitos; menos que isso é erro. */
    public static String normalizarCep(Object valor) {
        String d = Texto.digitos(valor);
        return d.codePointCount(0, d.length()) == 7 ? "0" + d : d;
    }

    /** {@code cep_valido}. */
    public static boolean cepValido(Object valor) {
        String d = normalizarCep(valor);
        return d.codePointCount(0, d.length()) == 8 && !d.equals("00000000");
    }

    /**
     * {@code normalizar_data}: {@code AAAAMMDD} (aceita {@code DD/MM/AAAA}, {@code AAAA-MM-DD}, {@code DDMMAAAA} e
     * datas do Excel); vazio se não reconhecer.
     */
    public static String normalizarData(Object valor) {
        if (valor instanceof LocalDate d) {
            return String.format("%04d%02d%02d", d.getYear(), d.getMonthValue(), d.getDayOfMonth());
        }
        if (valor instanceof LocalDateTime d) {
            return normalizarData(d.toLocalDate());
        }
        String texto = valor == null ? "" : ComoPython.strip(valor.toString());
        if (texto.isEmpty()) {
            return "";
        }
        int[] d = texto.codePoints().filter(Character::isDigit).toArray();
        List<String[]> candidatos = new ArrayList<>();
        if (d.length == 8) {
            candidatos.add(new String[] {parte(d, 0, 4), parte(d, 4, 6), parte(d, 6, 8)});
            candidatos.add(new String[] {parte(d, 4, 8), parte(d, 2, 4), parte(d, 0, 2)});
        } else if (texto.split("-", -1)[0].codePointCount(0, texto.split("-", -1)[0].length()) == 4 && d.length >= 8) {
            candidatos.add(new String[] {parte(d, 0, 4), parte(d, 4, 6), parte(d, 6, 8)});
        }
        for (String[] c : candidatos) {
            int ano = numero(c[0]);
            if (ano < 1900 || ano > 2100) {
                continue;
            }
            try {
                LocalDate.of(ano, numero(c[1]), numero(c[2]));
            } catch (DateTimeException e) {
                continue;
            }
            return c[0] + c[1] + c[2];
        }
        return "";
    }

    private static String parte(int[] d, int de, int ate) {
        StringBuilder sb = new StringBuilder();
        for (int i = de; i < ate && i < d.length; i++) {
            sb.appendCodePoint(d[i]);
        }
        return sb.toString();
    }

    private static int numero(String digitos) {
        int n = 0;
        for (int c : digitos.codePoints().toArray()) {
            n = n * 10 + Character.digit(c, 10);
        }
        return n;
    }

    /** {@code data_br}: {@code 20260610} vira {@code 10/06/2026}; vazio se não for data. */
    public static String dataBr(String aaaammdd) {
        if (aaaammdd.codePointCount(0, aaaammdd.length()) == 8 && aaaammdd.codePoints().allMatch(Character::isDigit)) {
            return aaaammdd.substring(6) + "/" + aaaammdd.substring(4, 6) + "/" + aaaammdd.substring(0, 4);
        }
        return "";
    }
}
