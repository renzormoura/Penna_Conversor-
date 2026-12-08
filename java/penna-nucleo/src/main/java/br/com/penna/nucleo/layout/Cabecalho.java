package br.com.penna.nucleo.layout;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Texto;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/** Cabeçalho {@code 01#APAC} (134 caracteres) e o seu checksum ({@code penna/layout/header.py}). */
public final class Cabecalho {

    private static final BigInteger MIL_CENTO_E_ONZE = BigInteger.valueOf(1111);
    private static final DateTimeFormatter AAAAMMDD = DateTimeFormatter.ofPattern("uuuuMMdd");

    private Cabecalho() {
    }

    /** {@code header_competence}: a competência do primeiro bloco 14 que traz um mês real. */
    public static String competencia(List<String> linhas) {
        for (String linha : linhas) {
            if (linha.startsWith("14")) {
                String c = ComoPython.fatia(linha, 2, 8);
                if (!c.isEmpty() && !c.equals(Constantes.COMPETENCIA_INDEFINIDA)) {
                    return c;
                }
            }
        }
        return Constantes.COMPETENCIA_INDEFINIDA;
    }

    /**
     * {@code compute_checksum} (validado no arquivo real: {@code 1155}): (soma dos nºs de APAC + soma dos procedimentos
     * + soma das quantidades) mod 1111 + 1111.
     *
     * @throws NumberFormatException onde o Python quebra: nº da APAC ou procedimento que não é número
     */
    public static String checksum(List<String> linhas) {
        BigInteger total = BigInteger.ZERO;
        for (String linha : linhas) {
            String tipo = ComoPython.fatia(linha, 0, 2);
            if (tipo.equals("14")) {
                total = total.add(ComoPython.paraInt(ComoPython.fatia(linha, 8, 21)));
            } else if (tipo.equals("13")) {
                total = total.add(ComoPython.paraInt(ComoPython.fatia(linha, 21, 31)));
                String quantidade = ComoPython.digitos(ComoPython.fatia(linha, 37, 44));
                total = total.add(ComoPython.paraInt(quantidade.isEmpty() ? "0" : quantidade));
            }
        }
        return total.mod(MIL_CENTO_E_ONZE).add(MIL_CENTO_E_ONZE).toString();
    }

    /**
     * {@code build_header}: o cabeçalho {@code 01#APAC} das linhas do arquivo, idêntico ao do programa original.
     *
     * <p>Campos: competência, nº de APACs (6), checksum (4), órgão (36), CGC (14), destino (40), indicador M/E, data de
     * geração e versão (12, escolhida pelo mês).
     *
     * @param dataGeracao a data gravada no cabeçalho (o Python usa a de hoje)
     */
    public static String montar(List<String> linhas, Configuracao config, LocalDate dataGeracao) {
        Map<String, Object> h = config.cabecalho();
        String competencia = competencia(linhas);
        long apacs = linhas.stream().filter(l -> l.startsWith("14")).count();
        return "01#APAC"
                + competencia
                + ComoPython.zfill(Long.toString(apacs), 6)
                + checksum(linhas)
                + Texto.alinharEsquerda(Texto.maiusculas(item(h, "orgao_responsavel")),
                        Constantes.LARGURA_ORGAO_CABECALHO)
                + ComoPython.zfill(Texto.digitos(item(h, "cgc")), 14)
                + Texto.alinharEsquerda(Texto.maiusculas(item(h, "destino")), Constantes.LARGURA_DESTINO_CABECALHO)
                + indicador(item(h, "destino_indicador"))
                + AAAAMMDD.format(dataGeracao)
                + Texto.alinharEsquerda(config.versao(competencia), Constantes.LARGURA_VERSAO_CABECALHO);
    }

    /** O {@code h["campo"]} do Python: quebra se faltar. */
    private static Object item(Map<String, Object> h, String campo) {
        if (!h.containsKey(campo)) {
            throw new IllegalStateException("campo ausente no cabeçalho do config: " + campo);
        }
        return h.get(campo);
    }

    /** {@code h["destino_indicador"][:1]}: o primeiro caractere, sem limpar; o Python quebra se não for texto. */
    private static String indicador(Object valor) {
        if (!(valor instanceof String s)) {
            throw new IllegalStateException("destino_indicador do config não é texto: " + valor);
        }
        return ComoPython.fatia(s, 0, 1);
    }
}
