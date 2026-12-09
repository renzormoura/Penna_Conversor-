package br.com.penna.nucleo.xlsx;

import br.com.penna.nucleo.core.ComoPython;
import java.math.BigInteger;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * As datas das células como o openpyxl as converte ({@code from_excel} e {@code from_ISO8601}). Hora e duração saem
 * já como o {@code str()} do Python ({@code "10:20:00"}, {@code "-2 days, 12:00:00"}).
 */
public final class DatasExcel {

    /** O texto que o openpyxl põe na célula marcada como data cujo número não cabe numa data. */
    static final String ERRO_DE_VALOR = "#VALUE!";
    private static final long US_POR_DIA = 86_400_000_000L;
    private static final long MAX_DIAS = 999_999_999L;
    private static final Pattern ISO = Pattern.compile(
            "((\\d{4})-(\\d{2})-(\\d{2}))?T?((\\d{2}):(\\d{2})(:(\\d{2})(\\.\\d{1,3})?)?)?Z?",
            Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern DURACAO_ISO = Pattern.compile(
            "PT((\\d+)H)?((\\d+)M)?((\\d+(\\.\\d{1,3})?)S)?", Pattern.UNICODE_CHARACTER_CLASS);

    private DatasExcel() {
    }

    /**
     * {@code from_excel}: o número de série vira data e hora, só hora ({@code 0 <= n < 1}) ou duração; fora dos
     * limites, {@link #ERRO_DE_VALOR} (o openpyxl avisa e marca a célula como erro).
     *
     * @param windows época de 1899 (com o dia 29/02/1900 que não existiu)
     */
    public static Object deExcel(Object numero, LocalDateTime epoca, boolean duracao, boolean windows) {
        try {
            if (duracao) {
                return textoDuracao(arredondarMs(microsDeDias(numero)));
            }
            if (numero instanceof BigInteger n) {
                if (n.signum() == 0) {
                    return "00:00:00";
                }
                if (n.abs().compareTo(BigInteger.valueOf(MAX_DIAS)) > 0) {
                    return ERRO_DE_VALOR;
                }
                long dia = n.longValue();
                if (windows && dia > 0 && dia < 60) {
                    dia += 1;
                }
                return somar(epoca, dia, 0);
            }
            double v = (Double) numero;
            if (Double.isNaN(v) || Double.isInfinite(v)) {
                return ERRO_DE_VALOR;
            }
            double resto = v % 1.0;
            if (resto != 0 && resto < 0) {
                resto += 1.0;
            }
            double dia = Math.floor(v);
            long ms = (long) Math.rint(resto * 86400 * 1000);
            if (v >= 0 && v < 1 && ms < 86_400_000L) {
                return textoHora(ms * 1000);
            }
            if (windows && v > 0 && v < 60) {
                dia += 1;
            }
            if (Math.abs(dia) > MAX_DIAS) {
                return ERRO_DE_VALOR;
            }
            return somar(epoca, (long) dia, ms);
        } catch (ArithmeticException e) {
            return ERRO_DE_VALOR;
        }
    }

    private static Object somar(LocalDateTime epoca, long dias, long ms) {
        LocalDateTime r = epoca.plusDays(dias).plusNanos(ms * 1_000_000L);
        if (r.getYear() < 1 || r.getYear() > 9999 || epoca.plusDays(dias).getYear() < 1
                || epoca.plusDays(dias).getYear() > 9999) {
            return ERRO_DE_VALOR;
        }
        return r;
    }

    /** {@code timedelta(days=n)}: microssegundos, com o arredondamento do construtor do Python. */
    private static long microsDeDias(Object numero) {
        if (numero instanceof BigInteger n) {
            if (n.abs().compareTo(BigInteger.valueOf(MAX_DIAS)) > 0) {
                throw new ArithmeticException("days=" + n + "; must have magnitude <= 999999999");
            }
            return n.longValue() * US_POR_DIA;
        }
        double dias = (Double) numero;
        if (Double.isNaN(dias) || Double.isInfinite(dias) || Math.abs(dias) > MAX_DIAS + 1) {
            throw new ArithmeticException("cannot convert float to timedelta");
        }
        double inteiro = dias < 0 ? Math.ceil(dias) : Math.floor(dias);  // math.modf
        double fracao = dias - inteiro;
        double segundos = fracao * (24.0 * 3600.0);
        double segInteiro = segundos < 0 ? Math.ceil(segundos) : Math.floor(segundos);
        double segFracao = segundos - segInteiro;
        long us = (long) Math.rint(segFracao * 1e6);
        long total = (long) inteiro * US_POR_DIA + (long) segInteiro * 1_000_000L + us;
        if (Math.abs(Math.floorDiv(total, US_POR_DIA)) > MAX_DIAS) {
            throw new ArithmeticException("days must have magnitude <= 999999999");
        }
        return total;
    }

    /** O "arredonda para milissegundos" do {@code from_excel} para durações. */
    private static long arredondarMs(long total) {
        long micro = Math.floorMod(total, 1_000_000L);
        if (micro == 0) {
            return total;
        }
        long segundos = Math.floorDiv(total, 1_000_000L);
        long mil = Math.floorDiv(micro, 1000L);
        long sobra = micro - mil * 1000L;
        if (sobra > 500 || sobra == 500 && mil % 2 == 1) {
            mil++;
        }
        return segundos * 1_000_000L + mil * 1000L;
    }

    /** {@code str(datetime.time)}. */
    static String textoHora(long micros) {
        long s = micros / 1_000_000L;
        long us = micros % 1_000_000L;
        String t = String.format("%02d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60);
        return us == 0 ? t : t + String.format(".%06d", us);
    }

    /** {@code str(datetime.timedelta)}. */
    static String textoDuracao(long micros) {
        long dias = Math.floorDiv(micros, US_POR_DIA);
        long resto = micros - dias * US_POR_DIA;
        long s = resto / 1_000_000L;
        long us = resto % 1_000_000L;
        String t = String.format("%d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60);
        if (us != 0) {
            t += String.format(".%06d", us);
        }
        if (dias != 0) {
            t = dias + (Math.abs(dias) != 1 ? " days, " : " day, ") + t;
        }
        return t;
    }

    /**
     * {@code from_ISO8601}: data, hora, data e hora, ou duração ({@code PT1H2M3S}).
     *
     * @throws IllegalArgumentException texto que não é data, ou data impossível (o {@code ValueError} do Python)
     */
    static Object deIso(String texto) {
        Matcher m = XlsxSomenteLeitura.casar(ISO, texto);
        if (m != null && algum(m)) {
            int ano = m.group(2) == null ? 0 : inteiro(m.group(2));
            int mes = m.group(3) == null ? 0 : inteiro(m.group(3));
            int diaDoMes = m.group(4) == null ? 0 : inteiro(m.group(4));
            int hora = m.group(6) == null ? 0 : inteiro(m.group(6));
            int minuto = m.group(7) == null ? 0 : inteiro(m.group(7));
            int segundo = m.group(9) == null ? 0 : inteiro(m.group(9));
            int micro = m.group(10) == null ? 0 : (int) (Numeros.flutuante(m.group(10)) * 1_000_000);
            try {
                if (hora > 23 || minuto > 59 || segundo > 59) {
                    throw new DateTimeException("hora fora do intervalo");
                }
                if (m.group(1) == null) {
                    return textoHora(((hora * 60L + minuto) * 60 + segundo) * 1_000_000L + micro);
                }
                if (ano < 1) {
                    throw new DateTimeException("year 0 is out of range");
                }
                if (m.group(5) == null) {
                    return LocalDate.of(ano, mes, diaDoMes);
                }
                return LocalDateTime.of(ano, mes, diaDoMes, hora, minuto, segundo, micro * 1000);
            } catch (DateTimeException e) {
                throw new IllegalArgumentException(e.getMessage(), e);
            }
        }
        Matcher d = XlsxSomenteLeitura.casar(DURACAO_ISO, texto);
        if (d != null && algum(d)) {
            double h = d.group(2) == null ? 0 : Numeros.flutuante(d.group(2));
            double min = d.group(4) == null ? 0 : Numeros.flutuante(d.group(4));
            double s = d.group(6) == null ? 0 : Numeros.flutuante(d.group(6));
            return textoDuracao((long) Math.rint((h * 3600 + min * 60 + s) * 1e6));
        }
        throw new IllegalArgumentException("Invalid datetime value " + texto);
    }

    private static boolean algum(Matcher m) {
        for (int i = 1; i <= m.groupCount(); i++) {
            if (m.group(i) != null && !m.group(i).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private static int inteiro(String s) {
        return ComoPython.paraInt(s).intValueExact();
    }
}
