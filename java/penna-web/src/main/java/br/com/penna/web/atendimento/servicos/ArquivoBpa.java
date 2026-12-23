package br.com.penna.web.atendimento.servicos;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

/**
 * O arquivo texto do BPA, no layout oficial do DATASUS (Layout_Exportacao_BPA, julho de 2026): um cabeçalho de 130
 * posições, linhas {@code 02} de 48 (consolidado) e {@code 03} de 351 (individualizado), com CR LF. Só monta: quem confere os dados é o
 * {@link BpaServico}. Um valor maior que o campo numérico é erro, nunca é cortado em silêncio.
 */
public final class ArquivoBpa {

    public static final int LINHAS_POR_FOLHA = 99;
    /** O consolidado continua com 20 linhas por folha no layout. */
    public static final int LINHAS_POR_FOLHA_CONSOLIDADO = 20;
    public static final int FOLHA_MAXIMA = 999;
    static final int TAMANHO_CABECALHO = 130;
    static final int TAMANHO_LINHA = 351;
    static final int TAMANHO_CONSOLIDADO = 48;

    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("yyyyMMdd");
    /** Dados digitados no próprio BPA: é a origem que o BPA-Mag aceita em arquivo de estabelecimento. */
    private static final String ORIGEM = "BPA";

    /** Quem envia, para quem, e a competência de apresentação (AAAAMM). */
    public record Cabecalho(String apresentacao, String orgao, String sigla, String cnpj, String destino, String indicador) {
    }

    /** Um procedimento feito num paciente. CPF ou CNS do paciente: um dos dois, o outro vazio. */
    public record Linha(String cnes, String competencia, String cnsProfissional, String cbo, LocalDate dia, int folha,
            int sequencia, String procedimento, String cnsPaciente, String cpfPaciente, String sexo, String ibge, String cid,
            int idade, int quantidade, String nome, LocalDate nascimento, String raca, String etnia, String nacionalidade,
            String servico, String classificacao, String cep, String codLogradouro, String logradouro, String complemento,
            String numero, String bairro, String telefone, String situacaoRua, String semCpf, String carater,
            String autorizacao, String cnpj, String ine, String email) {
    }

    /** O total de um procedimento por CBO e, quando a tabela do SUS exige, idade (senão zero). */
    public record Consolidada(String cnes, String competencia, String cbo, int folha, int sequencia, String procedimento,
            int idade, long quantidade) {
    }

    private ArquivoBpa() {
    }

    /** Maiúsculas sem acento, só ASCII imprimível. */
    static String texto(String valor) {
        String v = valor == null ? "" : valor;
        return Normalizer.normalize(v, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toUpperCase(Locale.ROOT)
                .replaceAll("[^\\x20-\\x7E]", " ").replaceAll("\\s+", " ").strip();
    }

    private static String alfa(String valor, int tamanho) {
        String v = texto(valor);
        return v.length() >= tamanho ? v.substring(0, tamanho) : v + " ".repeat(tamanho - v.length());
    }

    /** Número com zeros à esquerda; vazio vira espaços. */
    private static String num(String valor, int tamanho) {
        String v = valor == null ? "" : valor.strip();
        if (v.isEmpty()) {
            return " ".repeat(tamanho);
        }
        if (!v.matches("\\d+") || v.length() > tamanho) {
            throw new IllegalArgumentException("Campo numérico do BPA inválido (tamanho " + tamanho + ").");
        }
        return "0".repeat(tamanho - v.length()) + v;
    }

    private static String num(long valor, int tamanho) {
        return num(String.valueOf(valor), tamanho);
    }

    /** O campo de controle: ((soma de procedimento + quantidade) resto 1111) + 1111. */
    public static int controle(List<Consolidada> consolidadas, List<Linha> linhas) {
        long soma = 0;
        for (Consolidada l : consolidadas) {
            soma += Long.parseLong(l.procedimento()) + l.quantidade();
        }
        for (Linha l : linhas) {
            soma += Long.parseLong(l.procedimento()) + l.quantidade();
        }
        return (int) (soma % 1111) + 1111;
    }

    static String linha(Linha l) {
        String r = "03" + num(l.cnes(), 7) + num(l.competencia(), 6) + num(l.cnsProfissional(), 15) + alfa(l.cbo(), 6)
                + l.dia().format(DIA) + num(l.folha(), 3) + num(l.sequencia(), 2) + num(l.procedimento(), 10)
                + num(l.cnsPaciente(), 15) + alfa(l.sexo(), 1) + num(l.ibge(), 6) + alfa(l.cid(), 4) + num(l.idade(), 3)
                + num(l.quantidade(), 6) + num(l.carater(), 2) + num(l.autorizacao(), 13) + ORIGEM + alfa(l.nome(), 30)
                + l.nascimento().format(DIA) + num(l.raca(), 2) + alfa(l.etnia(), 4) + num(l.nacionalidade(), 3)
                + num(l.servico(), 3) + num(l.classificacao(), 3) + " ".repeat(8 + 4) + num(l.cnpj(), 14) + num(l.cep(), 8)
                + num(l.codLogradouro(), 3) + alfa(l.logradouro(), 30) + alfa(l.complemento(), 10) + alfa(l.numero(), 5)
                + alfa(l.bairro(), 30) + alfa(l.telefone(), 11) + alfa(l.email(), 40) + num(l.ine(), 10) + num(l.cpfPaciente(), 11)
                + alfa(l.situacaoRua(), 1) + alfa(l.semCpf(), 1);
        return conferir(r, TAMANHO_LINHA);
    }

    static String linha(Consolidada l) {
        return conferir("02" + num(l.cnes(), 7) + num(l.competencia(), 6) + alfa(l.cbo(), 6) + num(l.folha(), 3)
                + num(l.sequencia(), 2) + num(l.procedimento(), 10) + num(l.idade(), 3) + num(l.quantidade(), 6) + ORIGEM,
                TAMANHO_CONSOLIDADO);
    }

    private static String conferir(String linha, int tamanho) {
        if (linha.length() != tamanho) {
            throw new IllegalStateException("Linha do BPA com " + linha.length() + " posições; o layout pede " + tamanho + ".");
        }
        return linha + "\r\n";
    }

    /** O arquivo inteiro. */
    public static byte[] gerar(Cabecalho c, List<Consolidada> consolidadas, List<Linha> linhas) {
        if (linhas.isEmpty() && consolidadas.isEmpty()) {
            throw new IllegalArgumentException("Um BPA precisa de pelo menos uma linha.");
        }
        long folhas = IntStream.concat(consolidadas.stream().mapToInt(Consolidada::folha), linhas.stream().mapToInt(Linha::folha))
                .distinct().count();
        StringBuilder b = new StringBuilder(conferir("01#BPA#" + num(c.apresentacao(), 6) + num(consolidadas.size() + linhas.size(), 6)
                + num(folhas, 6) + num(controle(consolidadas, linhas), 4) + alfa(c.orgao(), 30) + alfa(c.sigla(), 6) + num(c.cnpj(), 14)
                + alfa(c.destino(), 40) + alfa(c.indicador(), 1) + alfa("PENNA", 10), TAMANHO_CABECALHO));
        consolidadas.forEach(l -> b.append(linha(l)));
        linhas.forEach(l -> b.append(linha(l)));
        return b.toString().getBytes(StandardCharsets.US_ASCII);
    }
}
