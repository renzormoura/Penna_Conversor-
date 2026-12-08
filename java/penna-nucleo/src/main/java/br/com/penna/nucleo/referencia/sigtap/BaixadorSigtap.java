package br.com.penna.nucleo.referencia.sigtap;

import br.com.penna.nucleo.core.ComoPython;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Quem busca o ZIP do SIGTAP no FTP público do DATASUS ({@code sigtap/ftp.py}).
 *
 * <pre>
 *     ftp://ftp2.datasus.gov.br/pub/sistemas/tup/downloads/
 *     TabelaUnificada_AAAAMM_vAAMMDDHHMM.zip  (~2 MB cada)
 * </pre>
 *
 * <p>O núcleo não acessa rede: a conexão FTP é implementada no {@code penna-web}. Aqui fica só o contrato e o que é
 * regra (reconhecer os nomes dos arquivos e escolher o da competência), para ser igual ao Python e testável sem rede.
 * Falha de rede nunca derruba quem chamou: os métodos padrão devolvem lista vazia ou vazio.
 */
public interface BaixadorSigtap {

    String FTP_HOST = "ftp2.datasus.gov.br";
    String FTP_DIR = "/pub/sistemas/tup/downloads";

    /** Progresso do download: bytes recebidos e total (0 quando o servidor não informa). */
    @FunctionalInterface
    interface Progresso {
        void atualizar(long recebidos, long total);
    }

    /** As linhas do {@code LIST} do diretório do FTP. */
    List<String> listar() throws IOException;

    /** O conteúdo do arquivo {@code nome} (ZIP inteiro; nunca um pedaço). */
    byte[] baixar(String nome, Progresso progresso) throws IOException;

    /** {@code listar_competencias_ftp}: competências no FTP, da mais recente para a mais antiga ({@code []} se falhar). */
    default List<String> competenciasDisponiveis() {
        try {
            return competencias(nomesDaListagem(listar()));
        } catch (IOException e) {
            return List.of();
        }
    }

    /** {@code nome_arquivo_ftp}: o nome exato do ZIP da competência no FTP. */
    default Optional<String> nomeArquivo(String competencia) {
        try {
            return nomeDaCompetencia(nomesDaListagem(listar()), competencia);
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    // ------------------------------------------------------------------ regras (iguais às do Python)

    /** {@code TabelaUnificada_(\d{6})_v\d+\.zip}, sem diferenciar maiúsculas, a partir do começo do nome. */
    Pattern NOME = Pattern.compile("TabelaUnificada_(\\d{6})_v\\d+\\.zip",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);

    /** O nome de cada linha do {@code LIST}: a última palavra; linha em branco fica de fora. */
    static List<String> nomesDaListagem(List<String> linhas) {
        List<String> nomes = new ArrayList<>();
        for (String linha : linhas) {
            String[] partes = ComoPython.strip(linha).split("[\\s\\u001c-\\u001f\\u0085\\u00a0\\u1680\\u2000-\\u200a"
                    + "\\u2028\\u2029\\u202f\\u205f\\u3000]+");
            if (partes.length > 0 && !partes[partes.length - 1].isEmpty()) {
                nomes.add(partes[partes.length - 1]);
            }
        }
        return nomes;
    }

    /** As competências dos nomes reconhecidos, sem repetição, da mais recente para a mais antiga. */
    static List<String> competencias(List<String> nomes) {
        TreeSet<String> comps = new TreeSet<>(ComoPython::comparar);
        for (String nome : nomes) {
            Matcher m = NOME.matcher(nome);
            if (m.lookingAt()) {
                comps.add(m.group(1));
            }
        }
        return List.copyOf(comps.descendingSet());
    }

    /** O primeiro nome reconhecido que é da competência pedida. */
    static Optional<String> nomeDaCompetencia(List<String> nomes, String competencia) {
        for (String nome : nomes) {
            Matcher m = NOME.matcher(nome);
            if (m.lookingAt() && m.group(1).equals(competencia)) {
                return Optional.of(nome);
            }
        }
        return Optional.empty();
    }
}
