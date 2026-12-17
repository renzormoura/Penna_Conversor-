package br.com.penna.web.atendimento.migracao;

import br.com.penna.web.Montagem;
import br.com.penna.web.Pastas;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.servicos.Usuarios;
import br.com.penna.web.web.ConfiguracaoWeb;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Linha de comando da migração do FisioViewer (Fase 9). No servidor ou numa cópia do banco, nunca sem ensaio antes:
 *
 * <pre>
 *   java -jar penna-web.jar --migrar-fisioviewer fisioviewer.json --ensaio
 *   java -jar penna-web.jar --migrar-fisioviewer fisioviewer.json --senhas senhas.txt [--media pasta-media-do-fisioviewer]
 * </pre>
 *
 * <p>Sem {@code --ensaio} grava de verdade (só em banco sem pacientes do Atendimento). As senhas provisórias vão para o
 * arquivo de {@code --senhas}; sem ele a migração real recusa, para ninguém ficar sem a lista.
 */
public final class MigrarFisioViewer {

    /** O argumento que liga este modo. */
    public static final String ARGUMENTO = "--migrar-fisioviewer";

    private MigrarFisioViewer() {
    }

    private static String depois(List<String> args, String chave) {
        int i = args.indexOf(chave);
        return i >= 0 && i + 1 < args.size() ? args.get(i + 1) : null;
    }

    /** Devolve o código de saída: 0 deu certo, 1 recusou, 2 uso errado. */
    public static int rodar(String[] argumentos) {
        List<String> args = Arrays.asList(argumentos);
        String arquivo = depois(args, ARGUMENTO);
        String senhas = depois(args, "--senhas");
        boolean ensaio = args.contains("--ensaio");
        if (arquivo == null || (!ensaio && senhas == null)) {
            System.err.println("Uso: --migrar-fisioviewer <arquivo.json> --ensaio  |  --migrar-fisioviewer <arquivo.json> --senhas <saida.txt>");
            return 2;
        }
        ConfiguracaoWeb configuracao = ConfiguracaoWeb.doAmbiente(ConfiguracaoWeb.ambienteDoProcesso());
        if (configuracao.banco().isEmpty()) {
            System.err.println(ConfiguracaoWeb.SEM_BANCO);
            return 1;
        }
        try (HikariDataSource dados = Montagem.abrirBanco(configuracao)) {
            Escrita escrita = new Escrita(dados);
            MigracaoFisioViewer migracao = new MigracaoFisioViewer(escrita, new Usuarios(escrita, LocalDateTime::now));
            String media = depois(args, "--media");
            if (media != null) {
                migracao.comAnexos(Path.of(media), Pastas.doAmbiente(System::getenv, Path.of("").toAbsolutePath(),
                        Path.of(System.getProperty("user.home"))).dadosDoUsuario().resolve("atendimento").resolve("encaminhamentos"));
            }
            MigracaoFisioViewer.Resultado r = migracao.migrar(Path.of(arquivo), ensaio);
            r.relatorio().forEach(System.out::println);
            if (r.gravou()) {
                guardarSenhas(Path.of(senhas), r.senhas());
                System.out.println("GRAVADO. Senhas provisórias em " + senhas + " (entregue e apague).");
            } else {
                System.out.println("ENSAIO: nada foi gravado. " + r.senhas().size() + " contas seriam criadas.");
            }
            return 0;
        } catch (MigracaoFisioViewer.Recusa | IOException e) {
            System.err.println("RECUSADO: " + e.getMessage());
            return 1;
        }
    }

    private static void guardarSenhas(Path saida, Map<String, String> senhas) throws IOException {
        StringBuilder s = new StringBuilder("login;senha provisória (a pessoa troca no primeiro acesso)\n");
        senhas.forEach((login, senha) -> s.append(login).append(';').append(senha).append('\n'));
        Files.writeString(saida, s.toString(), StandardCharsets.UTF_8);
    }
}
