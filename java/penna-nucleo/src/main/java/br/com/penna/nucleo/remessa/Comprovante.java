package br.com.penna.nucleo.remessa;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Texto;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Comprovante de remessa no formato do RELEXP.prn do programa original ({@code receipt.py}). */
public final class Comprovante {

    static final String ESTRELAS = " " + "*".repeat(78);
    public static final Map<String, String> TIPOS_REMESSA = Map.of("1", "1-NORMAL", "2", "2-CORRECAO",
            "3", "3-SUBSTITUICAO");
    private static final DateTimeFormatter DATA = DateTimeFormatter.ofPattern("dd/MM/uuuu");

    private Comprovante() {
    }

    /** {@code montar_comprovante}: as linhas do comprovante. */
    public static List<String> linhas(Remessa remessa, Estabelecimento est, String hoje) {
        String competencia = remessa.resumo().competencia();
        boolean completa = Texto.tamanho(competencia) == 6;
        String mes = completa ? ComoPython.fatia(competencia, 4, 6) : "";
        String ano = completa ? ComoPython.fatia(competencia, 0, 4) : "";
        String tipo = remessa.tipo();
        List<String> linhas = new ArrayList<>(List.of(
                ESTRELAS,
                " MS/SAS/DATASUS/0301 SISTEMA DE INFORMACOES AMBULATORIAIS            DATA COMP.",
                " " + hoje + "            COMPROVANTE DE REMESSA APAC-MAG               " + mes + "/" + ano,
                ESTRELAS,
                "                                Tabela : " + competencia + "                               ",
                "",
                "  ORGAO RESPONSVEL PELA INFORMACAO ",
                "",
                "  NOME   : " + est.nome(),
                "",
                "  SIGLA  : " + ComoPython.ljust(est.sigla(), 6),
                "",
                "  C.G.C. : " + Formatacao.cgc(est.cgc()),
                "",
                "",
                "  Carimbo e",
                "  Assinatura : ___________________",
                "",
                "",
                "  SECRETARIA DE SAUDE DESTINO DOS A.P.A.C.(s) ",
                "",
                "  NOME  : " + est.destino() + " ",
                "",
                "  ORGAO (M)UNICIPAL OU (E)STADUAL : " + est.indicador(),
                "",
                "",
                "  Setor de                                       Carimbo e",
                "  Recebimento : __________ Data : ___/___/_____  Assinatura : ________________",
                "",
                "",
                "  ARQUIVO DE APAC(s) GERADO",
                "",
                "                  NOME : " + remessa.arquivo(),
                "",
                "    REGISTROS GRAVADOS : " + String.format("%05d", remessa.resumo().registros()),
                "",
                "                PAC(s) : " + String.format("%06d", remessa.resumo().qtdeApacs()),
                "",
                "  IDENT. PROCESSAMENTO : " + TIPOS_REMESSA.getOrDefault(tipo, "1-NORMAL")));
        if ("3".equals(tipo)) {
            String substituida = remessa.substituida().isEmpty() ? "______" : remessa.substituida();
            linhas.add("                           CAMPO CONTROLE DA REMESSA A SUBSTITUIR: " + substituida);
        }
        linhas.addAll(List.of("", "", ""));
        return linhas;
    }

    /** O arquivo do comprovante: as linhas separadas por CRLF, em cp1252 ({@code ?} no que não couber). */
    public static byte[] bytes(Remessa remessa, Estabelecimento est, String hoje) {
        return Formatacao.cp1252Tolerante(String.join("\r\n", linhas(remessa, est, hoje)));
    }

    /** {@code Comprovante_<nome do TXT sem extensão>.PRN}. */
    public static String nomePadrao(Remessa remessa) {
        return "Comprovante_" + raiz(remessa.arquivo()) + ".PRN";
    }

    /**
     * {@code gerar_comprovante}: grava o comprovante e devolve o caminho.
     *
     * @param destino o arquivo; {@code null} para {@link #nomePadrao} na pasta da remessa (ou em {@code pastaReserva}
     *     se a remessa não tem pasta)
     */
    public static Path gravar(Remessa remessa, Estabelecimento est, LocalDate hoje, Path destino, Path pastaReserva)
            throws IOException {
        if (destino == null) {
            Path pasta = remessa.pasta().isEmpty() ? pastaReserva : Path.of(remessa.pasta());
            destino = pasta.resolve(nomePadrao(remessa));
        }
        Path pai = destino.toAbsolutePath().getParent();
        if (pai != null) {
            Files.createDirectories(pai);
        }
        Files.write(destino, bytes(remessa, est, DATA.format(hoje)));
        return destino;
    }

    /** O {@code Path(nome).stem} do Python. */
    static String raiz(String caminho) {
        String nome = caminho.substring(Math.max(caminho.lastIndexOf('/'), caminho.lastIndexOf('\\')) + 1);
        int ponto = nome.lastIndexOf('.');
        return ponto > 0 && ponto < nome.length() - 1 ? nome.substring(0, ponto) : nome;
    }
}
