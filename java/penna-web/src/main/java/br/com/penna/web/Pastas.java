package br.com.penna.web;

import br.com.penna.nucleo.caminhos.Caminhos;
import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.fichas.Constantes;
import br.com.penna.nucleo.numeracao.Controle;
import br.com.penna.nucleo.prontuarios.Prontuarios;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * As pastas do servidor: o que {@code penna/paths.py}, {@code penna/config/settings.py},
 * {@code penna/remittance/locations.py}, {@code penna/reference/sigtap/store.py} e {@code penna/cards/template.py}
 * calculam no Python rodando do código-fonte (o modo do Docker: {@code /app} é a raiz do projeto e {@code /config} a
 * pasta de trabalho).
 *
 * <p>Variáveis de ambiente (lidas como as do {@code ConfiguracaoWeb}: valor com {@code strip()}; vazio = não definida):
 * <ul>
 *   <li>{@code PENNA_APP_DIR}: a pasta do programa, a que tem {@code dados/} (bases SIA, modelos, remessas, cache do
 *       SIGTAP). Padrão: a pasta de trabalho ou a primeira pasta acima dela que tem {@code dados/bases_sia}; sem
 *       nenhuma, a pasta de trabalho. No Docker, {@code /app};</li>
 *   <li>{@code PENNA_CONFIG_DIR}: onde está o {@code penna_config.json}. Padrão: a pasta de trabalho (no Docker,
 *       {@code /config}, como o Python, que acha o arquivo no {@code Path.cwd()});</li>
 *   <li>{@code PENNA_DADOS}: a pasta gravável do usuário ({@code user_data_dir}), onde fica o
 *       {@code numeracao_usada.json} do Conversor Excel. Padrão: {@code LOCALAPPDATA/PennaConversor} se
 *       {@code LOCALAPPDATA} existir (no Docker, {@code /var/penna/PennaConversor}), senão {@code ~/PennaConversor};</li>
 *   <li>{@code PENNA_APAC_DIR}: a instalação do APAC-MAG antigo ({@code legacy_install_dir}, padrão {@code C:/APAC}),
 *       lida antes das bases do projeto. Aqui é lida pelo mesmo caminho das outras (o núcleo lê do processo).</li>
 * </ul>
 *
 * @param app a pasta do programa (a que tem {@code dados/})
 * @param configuracao a pasta do {@code penna_config.json}
 * @param dadosDoUsuario a pasta gravável do usuário
 * @param instalacaoAntiga a instalação do APAC-MAG
 * @param trabalho a pasta de trabalho (o {@code Path.cwd()} do Python)
 * @param casa a pasta do usuário do sistema ({@code Path.home()})
 */
public record Pastas(Path app, Path configuracao, Path dadosDoUsuario, Path instalacaoAntiga, Path trabalho,
        Path casa) {

    public static final String VARIAVEL_APP = "PENNA_APP_DIR";
    public static final String VARIAVEL_CONFIG = "PENNA_CONFIG_DIR";
    public static final String VARIAVEL_DADOS = "PENNA_DADOS";
    /** {@code paths.APP_DIRNAME}. */
    public static final String PASTA_DO_APP = "PennaConversor";
    /** {@code cards.constants.PREFIXO_ORIGINAL}: o modelo completo da ficha (com amostra e acentos). */
    static final String PREFIXO_ORIGINAL = "MODELO_FATURAMENTO_OCI";

    /**
     * Lê as variáveis.
     *
     * @param ambiente devolve o valor da variável, ou {@code null}
     * @param trabalho a pasta de trabalho do processo
     * @param casa a pasta do usuário do sistema
     */
    public static Pastas doAmbiente(Function<String, String> ambiente, Path trabalho, Path casa) {
        Path cwd = trabalho.toAbsolutePath().normalize();
        Path app = valor(ambiente, VARIAVEL_APP).map(Path::of).orElseGet(() -> procurarApp(cwd));
        Path config = valor(ambiente, VARIAVEL_CONFIG).map(Path::of).orElse(cwd);
        Path dados = valor(ambiente, VARIAVEL_DADOS).map(Path::of).orElseGet(() -> valor(ambiente, "LOCALAPPDATA")
                .map(Path::of).orElse(casa).resolve(PASTA_DO_APP));
        String apac = ambiente.apply(Caminhos.VARIAVEL_INSTALACAO);
        return new Pastas(app.toAbsolutePath().normalize(), config.toAbsolutePath().normalize(),
                dados.toAbsolutePath().normalize(), Path.of(apac != null ? apac : "C:/APAC"), cwd, casa);
    }

    private static Optional<String> valor(Function<String, String> ambiente, String nome) {
        String v = ambiente.apply(nome);
        return v == null || ComoPython.strip(v).isEmpty() ? Optional.empty() : Optional.of(ComoPython.strip(v));
    }

    /** A pasta de trabalho ou a primeira acima dela com {@code dados/bases_sia}; sem nenhuma, a de trabalho. */
    static Path procurarApp(Path trabalho) {
        for (Path p = trabalho; p != null; p = p.getParent()) {
            if (Files.isDirectory(p.resolve("dados").resolve("bases_sia"))) {
                return p;
            }
        }
        return trabalho;
    }

    /** {@code paths.data_dir()}. */
    public Path dados() {
        return app.resolve("dados");
    }

    /** {@code paths.reference_tables_dir()}: as bases SIA/SIGTAP versionadas com o programa. */
    public Path basesSia() {
        return dados().resolve("bases_sia");
    }

    /** {@code sigtap/store.py}: {@code executable_dir()/dados/sigtap_cache}. */
    public Path sigtapCache() {
        return dados().resolve("sigtap_cache");
    }

    /** O {@code penna_config.json}. */
    public Path arquivoConfig() {
        return configuracao.resolve(Configuracao.ARQUIVO);
    }

    /** O controle da numeração das APACs do Conversor Excel ({@code numeracao/controle.py}). */
    public Path controle() {
        return dadosDoUsuario.resolve(Controle.ARQUIVO);
    }

    /** O modelo do prontuário em PDF. */
    public Path modeloProntuario() {
        return dados().resolve(Prontuarios.NOME_MODELO);
    }

    /**
     * {@code default_remittances_dir} rodando do código-fonte: {@code dados/remessas} do programa e, se não dá para
     * criá-la, {@code ~/Penna/remessas}; se nenhuma, a do programa.
     */
    public Path remessas() {
        Path projeto = dados().resolve("remessas");
        for (Path pasta : List.of(projeto, casa.resolve("Penna").resolve("remessas"))) {
            try {
                Files.createDirectories(pasta);
                return pasta;
            } catch (IOException e) {
                // sem permissão: tenta a próxima
            }
        }
        return projeto;
    }

    /** {@code bases_template()} do código-fonte: a raiz do programa e a pasta de trabalho. */
    private List<Path> basesDoModelo() {
        return app.equals(trabalho) ? List.of(app) : List.of(app, trabalho);
    }

    /**
     * {@code achar_template}: {@code dados/modelo_ficha_oci_oftalmologia.xlsx} em cada base e, por fim, o modelo
     * completo ({@code MODELO_FATURAMENTO_OCI*.xlsx}).
     *
     * @throws IOException nenhum modelo encontrado (a mensagem do Python)
     */
    public Path modeloFicha() throws IOException {
        List<Path> candidatos = new ArrayList<>();
        for (Path base : basesDoModelo()) {
            candidatos.add(base.resolve("dados").resolve(Constantes.NOME_TEMPLATE));
        }
        for (Path base : basesDoModelo()) {
            candidatos.addAll(listar(base, PREFIXO_ORIGINAL + "*.xlsx"));
        }
        for (Path c : candidatos) {
            if (Files.exists(c)) {
                return c;
            }
        }
        throw new IOException("arquivo modelo da ficha não encontrado (dados/" + Constantes.NOME_TEMPLATE + ")");
    }

    /** {@code achar_template_original}: o modelo completo, de onde vêm os textos com acento do modelo enxuto. */
    public Optional<Path> modeloFichaOriginal() {
        for (Path base : basesDoModelo()) {
            List<Path> cands = new ArrayList<>(listar(base, PREFIXO_ORIGINAL + "*.xlsx"));
            cands.addAll(listar(base, "*oftalmologia*.xlsx"));
            for (Path c : cands) {
                if (!c.getFileName().toString().equals(Constantes.NOME_TEMPLATE) && Files.exists(c)) {
                    return Optional.of(c);
                }
            }
        }
        return Optional.empty();
    }

    private static List<Path> listar(Path pasta, String glob) {
        List<Path> r = new ArrayList<>();
        if (!Files.isDirectory(pasta)) {
            return r;
        }
        try (DirectoryStream<Path> itens = Files.newDirectoryStream(pasta, glob)) {
            itens.forEach(r::add);
        } catch (IOException e) {
            return List.of();
        }
        r.sort(null);
        return r;
    }
}
