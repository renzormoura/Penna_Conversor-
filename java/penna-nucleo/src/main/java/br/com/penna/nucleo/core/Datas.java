package br.com.penna.nucleo.core;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Year;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Datas do layout: tudo é normalizado para {@code AAAAMMDD} ({@code penna/core/dates.py}). */
public final class Datas {

    /** {@code DATA_VAZIA}: o que vai no TXT quando a data falta. */
    public static final String DATA_VAZIA = "00000000";

    // UNICODE_CHARACTER_CLASS: \d aceita dígitos de qualquer alfabeto, como no Python.
    // UNIX_LINES: o ponto só não casa com \n, como no Python (no Java ele também pararia em \r e outros).
    private static final int COMO_PYTHON = Pattern.UNICODE_CHARACTER_CLASS | Pattern.UNIX_LINES;
    private static final Pattern ISO = Pattern.compile("^(\\d{4})-(\\d{1,2})-(\\d{1,2})(?:[ T].*)?$", COMO_PYTHON);
    private static final Pattern DIA_MES_ANO = Pattern.compile("^(\\d{1,2})[/.\\-](\\d{1,2})[/.\\-](\\d{4})$", COMO_PYTHON);
    private static final List<String> SECULOS_AAAAMMDD = List.of("19", "20");
    private static final List<String> SECULOS_DDMMAAAA = List.of("18", "19", "20", "21");

    private Datas() {
    }

    /** {@code is_real_date}: {@code aaaammdd} é uma data que existe no calendário (ano de 1 a 9999). */
    public static boolean dataReal(String aaaammdd) {
        if (Texto.tamanho(aaaammdd) != 8 || !Texto.soDigitos(aaaammdd)) {
            return false;
        }
        int ano = Texto.inteiro(Texto.pedaco(aaaammdd, 0, 4));
        int mes = Texto.inteiro(Texto.pedaco(aaaammdd, 4, 6));
        int dia = Texto.inteiro(Texto.pedaco(aaaammdd, 6, 8));
        return ano >= 1 && mes >= 1 && mes <= 12 && dia >= 1 && dia <= diasNoMes(ano, mes);
    }

    private static int diasNoMes(int ano, int mes) {
        return switch (mes) {
            case 2 -> Year.isLeap(ano) ? 29 : 28;
            case 4, 6, 9, 11 -> 30;
            default -> 31;
        };
    }

    private static String conferida(String aaaammdd) {
        return dataReal(aaaammdd) ? aaaammdd : "";
    }

    /**
     * {@code normalize_date}: data em {@code AAAAMMDD}; vazio se ausente ou inexistente.
     *
     * <p>Aceita ISO com ou sem hora ({@code 2026-06-15}, {@code 2026-06-15 00:00:00}, {@code ...T10:30}),
     * {@code DD/MM/AAAA} (com {@code /}, {@code -} ou {@code .}), 8 dígitos em {@code AAAAMMDD} (preferido) ou
     * {@code DDMMAAAA}, e {@code AAAAMM} (dia 01).
     */
    public static String normalizarData(Object valor) {
        if (valor instanceof LocalDate d) {
            return String.format("%04d%02d%02d", d.getYear(), d.getMonthValue(), d.getDayOfMonth());
        }
        if (valor instanceof LocalDateTime dh) {
            return normalizarData(dh.toLocalDate());
        }
        String bruto = Texto.texto(valor);

        Matcher m = ISO.matcher(bruto);
        if (m.find()) {
            return conferida(m.group(1) + dois(m.group(2)) + dois(m.group(3)));
        }
        m = DIA_MES_ANO.matcher(bruto);
        if (m.find()) {
            return conferida(m.group(3) + dois(m.group(2)) + dois(m.group(1)));
        }

        String raw = Texto.digitos(bruto);
        int n = Texto.tamanho(raw);
        if (n == 8) {
            if (SECULOS_AAAAMMDD.contains(Texto.cortar(raw, 2)) && dataReal(raw)) {
                return raw;
            }
            String ddmmaaaa = Texto.pedaco(raw, 4, 8) + Texto.pedaco(raw, 2, 4) + Texto.pedaco(raw, 0, 2);
            if (SECULOS_DDMMAAAA.contains(Texto.cortar(ddmmaaaa, 2)) && dataReal(ddmmaaaa)) {
                return ddmmaaaa;
            }
            return "";
        }
        if (n == 6 && SECULOS_AAAAMMDD.contains(Texto.cortar(raw, 2))) {
            int mes = Texto.inteiro(Texto.pedaco(raw, 4, 6));
            if (mes >= 1 && mes <= 12) {
                return raw + "01";
            }
        }
        return "";
    }

    /** {@code f"{int(x):02d}"}: o número com pelo menos dois algarismos ASCII. */
    private static String dois(String digitos) {
        return String.format("%02d", Texto.inteiro(digitos));
    }

    /**
     * {@code date_to_txt}: data para um campo {@code AAAAMMDD} do TXT; {@code 00000000} se vazia ou inválida.
     *
     * <p>Data inválida é barrada antes pelo validador; aqui é só o último recurso.
     */
    public static String dataParaTxt(Object valor) {
        String d = normalizarData(valor);
        return d.isEmpty() ? DATA_VAZIA : d;
    }

    /**
     * {@code birth_date_to_txt}: data de nascimento para {@code AAAAMMDD}.
     *
     * <p>A planilha costuma gravar {@code DDMMAAAA} ({@code 24011958}). Com 8 dígitos, se os 4 últimos formam um ano
     * plausível e dia e mês estão na faixa, converte; senão mantém os dígitos para o validador acusar. Os outros formatos
     * seguem {@link #dataParaTxt}.
     */
    public static String nascimentoParaTxt(Object valor) {
        String raw = Texto.digitos(valor);
        if (Texto.tamanho(raw) != 8) {
            return dataParaTxt(valor);
        }
        String dia = Texto.pedaco(raw, 0, 2);
        String mes = Texto.pedaco(raw, 2, 4);
        String ano = Texto.pedaco(raw, 4, 8);
        int d = Texto.inteiro(dia);
        int m = Texto.inteiro(mes);
        if (SECULOS_DDMMAAAA.contains(Texto.cortar(ano, 2)) && d >= 1 && d <= 31 && m >= 1 && m <= 12) {
            return ano + mes + dia;
        }
        return raw;
    }
}
