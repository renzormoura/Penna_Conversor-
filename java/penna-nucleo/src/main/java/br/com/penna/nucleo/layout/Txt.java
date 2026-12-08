package br.com.penna.nucleo.layout;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Texto;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CodingErrorAction;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Map;

/** Montagem do arquivo TXT fiscal APAC-MAG ({@code penna/layout/writer.py}). */
public final class Txt {

    /** A codificação do arquivo. */
    public static final Charset CODIFICACAO = Charset.forName("windows-1252");

    private Txt() {
    }

    /**
     * {@code render_txt}: o texto do arquivo a partir das linhas das APACs (sem cabeçalho).
     *
     * <p>Formato do programa original: toda linha termina em CRLF, a última {@code 13} fica sem os espaços (44) e o
     * arquivo termina com CRLF duplo. Sem linhas, só o CRLF final.
     */
    public static String renderizar(List<String> linhas, Configuracao config, LocalDate dataGeracao) {
        List<String> l = new ArrayList<>(linhas);
        l.removeIf(x -> ComoPython.strip(x).isEmpty());
        if (!l.isEmpty()) {
            String ultima = l.getLast();
            if (ultima.startsWith("13") && Texto.tamanho(ultima) == Constantes.LARGURA_PROCEDIMENTO) {
                l.set(l.size() - 1, Texto.cortar(ultima, Constantes.LARGURA_CONTEUDO_PROCEDIMENTO));
            }
            l.addFirst(Cabecalho.montar(l, config, dataGeracao));
        }
        StringBuilder sb = new StringBuilder();
        for (String x : l) {
            sb.append(x).append("\r\n");
        }
        return sb.append("\r\n").toString();
    }

    /**
     * {@code exportar_txt}: os bytes do TXT fiscal (cp1252) das linhas da planilha.
     *
     * <p>Diferença de propósito: o Python grava o arquivo; aqui volta o conteúdo e quem chama decide onde gravar.
     *
     * @throws br.com.penna.nucleo.config.ConfigInvalidaException se o config está ausente, estragado ou de fábrica
     * @throws ForaDoCp1252Exception se algum texto não cabe no cp1252 (o validador barra antes; aqui falha alto em vez
     *     de trocar o dado por {@code ?})
     * @throws NumberFormatException se o checksum não fecha (nº da APAC que não é número), como no Python
     */
    public static byte[] exportar(List<? extends Map<String, ?>> planilha, Configuracao config, LocalDate dataGeracao) {
        config.verificar();
        List<String> linhas = new ArrayList<>();
        for (Map<String, ?> linha : planilha) {
            linhas.addAll(Blocos.daApac(linha, config));
        }
        return codificar(renderizar(linhas, config, dataGeracao));
    }

    /** O texto em cp1252, estrito (o {@code encode("cp1252")} do Python). */
    public static byte[] codificar(String texto) {
        CharsetEncoder enc = CODIFICACAO.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            ByteBuffer b = enc.encode(CharBuffer.wrap(texto));
            byte[] bytes = new byte[b.remaining()];
            b.get(bytes);
            return bytes;
        } catch (CharacterCodingException e) {
            throw new ForaDoCp1252Exception(e);
        }
    }

    /** {@code chr(c).encode("cp1252")} funciona? */
    public static boolean cabeNoCp1252(int c) {
        return c >= 0 && c <= Character.MAX_VALUE && CABE_NO_CP1252.get(c);
    }

    /** Os caracteres que o cp1252 tem (todos no plano básico), calculados uma vez. */
    private static final BitSet CABE_NO_CP1252 = new BitSet(Character.MAX_VALUE + 1);

    static {
        CharsetEncoder enc = CODIFICACAO.newEncoder();
        for (char c = 0; c < Character.MAX_VALUE; c++) {
            if (!Character.isSurrogate(c) && enc.canEncode(c)) {
                CABE_NO_CP1252.set(c);
            }
        }
    }

    /** Um texto do TXT não cabe no cp1252 (o {@code UnicodeEncodeError} do Python). */
    public static final class ForaDoCp1252Exception extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;

        ForaDoCp1252Exception(CharacterCodingException causa) {
            super("o TXT tem caractere que não existe no cp1252", causa);
        }
    }
}
