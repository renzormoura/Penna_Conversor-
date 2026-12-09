package br.com.penna.web;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.fichas.Fichas;
import br.com.penna.nucleo.fichas.Modelo;
import br.com.penna.nucleo.fichas.TextoFicha;
import br.com.penna.nucleo.numeracao.Controle;
import br.com.penna.nucleo.prontuarios.Prontuarios;
import br.com.penna.nucleo.referencia.Tabelas;
import br.com.penna.nucleo.referencia.sigtap.BaixadorSigtap;
import br.com.penna.nucleo.referencia.sigtap.CacheSigtap;
import br.com.penna.nucleo.remessa.Estabelecimento;
import br.com.penna.nucleo.remessa.Historico;
import br.com.penna.nucleo.remessa.Referencias;
import br.com.penna.nucleo.servicos.Ambiente;
import br.com.penna.nucleo.validacao.Contexto;
import br.com.penna.web.servicos.Catalogo;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * O que o Python lê de variáveis globais do processo para a ficha e o Conversor Excel na web: o
 * {@code penna_config.json} ({@code get_config}, lido uma vez por processo), as tabelas SIA/SIGTAP
 * ({@code reference.carregar_tabela}), o cache do SIGTAP ({@code sigtap/store.py}), o estabelecimento
 * ({@code remittance/establishment.py}), o modelo da ficha ({@code cards/template.py}, memorizado) e o do prontuário.
 *
 * <p>Nada aqui lê arquivo na partida além do config (que nunca lança: ausente ou ruim = valores de fábrica, com o
 * problema guardado para o portão da exportação). O resto é lido no uso, com os mesmos fallbacks do Python (sem a
 * S_SS, o estabelecimento vem só do {@code header} do config).
 */
public final class AmbienteDoServidor {

    private final Pastas pastas;
    private final Configuracao config;
    private final CacheSigtap sigtap;
    private final Tabelas tabelas;
    private final Supplier<LocalDateTime> relogio;
    private final Supplier<Modelo> modeloFicha;
    private final Supplier<Modelo> modeloProntuario;

    /**
     * @param config o {@code penna_config.json} já lido
     * @param baixador quem busca o SIGTAP no DATASUS ({@code null} = só o que já está no cache)
     * @param relogio o "agora" (data do TXT, comprovante e pasta da remessa)
     */
    public AmbienteDoServidor(Pastas pastas, Configuracao config, BaixadorSigtap baixador,
            Supplier<LocalDateTime> relogio) {
        this.pastas = pastas;
        this.config = config;
        this.sigtap = new CacheSigtap(pastas.sigtapCache(), baixador);
        // reference.carregar_tabela: a instalação do APAC-MAG antes das bases do projeto, e o ZIP do SIGTAP por último
        this.tabelas = new Tabelas(List.of(pastas.instalacaoAntiga(), pastas.basesSia()), sigtap);
        this.relogio = relogio;
        this.modeloFicha = memorizado(() -> Modelo.ler(pastas.modeloFicha(), pastas.modeloFichaOriginal().orElse(null)));
        this.modeloProntuario = memorizado(() -> Prontuarios.carregarModelo(pastas.modeloProntuario()));
    }

    /** O config procurado onde as {@link Pastas} mandam ({@code settings._config_path}). */
    public static AmbienteDoServidor ler(Pastas pastas, BaixadorSigtap baixador, Supplier<LocalDateTime> relogio) {
        return new AmbienteDoServidor(pastas, Configuracao.ler(pastas.arquivoConfig()), baixador, relogio);
    }

    /** Uma leitura que pode falhar em disco. */
    @FunctionalInterface
    interface Leitura<T> {
        T ler() throws IOException;
    }

    /** O {@code global _MODELO} do Python: lê uma vez; falha não fica guardada (tenta de novo no próximo uso). */
    static <T> Supplier<T> memorizado(Leitura<T> leitura) {
        Object trava = new Object();
        Object[] guardado = new Object[1];
        return () -> {
            synchronized (trava) {
                if (guardado[0] == null) {
                    try {
                        guardado[0] = leitura.ler();
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                }
                @SuppressWarnings("unchecked")
                T t = (T) guardado[0];
                return t;
            }
        };
    }

    public Pastas pastas() {
        return pastas;
    }

    public Configuracao config() {
        return config;
    }

    public Tabelas tabelas() {
        return tabelas;
    }

    /**
     * As opções do {@code validar_planilha(df, sigtap_competencia=...)}: nada injetado, SIGTAP e histórico de remessas
     * ligados (os padrões do Python), o ZIP da competência como reserva das tabelas locais.
     */
    public Contexto.Opcoes opcoes(String sigtapCompetencia) {
        Contexto.Fontes fontes = new Contexto.Fontes(tabelas, sigtapCompetencia, pastas.basesSia(),
                pastas.instalacaoAntiga(), () -> Historico.apacsExportadas(pastas.remessas()));
        return new Contexto.Opcoes(Contexto.Bases.NENHUMA, fontes, config, true, true);
    }

    /** {@code listar_competencias_cache}, da mais recente para a mais antiga. */
    public List<String> competenciasEmCache() {
        return sigtap.competenciasEmCache();
    }

    /** O mesmo, como conjunto (a ordem de cima é mantida). */
    public Set<String> competenciasEmCacheConjunto() {
        return new LinkedHashSet<>(sigtap.competenciasEmCache());
    }

    /** {@code baixar_competencia}: o ZIP da competência em disco (baixa do DATASUS se faltar). */
    public Optional<Path> baixarSigtap(String competencia) {
        return sigtap.baixar(competencia, null);
    }

    /** {@code limpar_cache_memoria}. */
    public void limparSigtap() {
        sigtap.limparMemoria();
    }

    /** {@code catalogo.carregar(competencia)} (sem competência SIGTAP escolhida, como a ponte do Python chama). */
    public Catalogo catalogo(String competencia) {
        return Catalogo.carregar(tabelas, competencia == null ? "" : competencia, null);
    }

    /** {@code dados_estabelecimento()}: a S_SS do programa antigo, com o {@code header} do config no que faltar. */
    public Estabelecimento estabelecimento() {
        return Estabelecimento.dados(config, tabelas);
    }

    /**
     * O contexto do PDF das fichas ({@code cards}): o modelo, o {@code nome_estabelecimento()} do config e as
     * descrições da S_PA ({@code _desc_procedimentos}).
     */
    public Fichas.Contexto contextoDasFichas() {
        return new Fichas.Contexto(modeloFicha.get(), TextoFicha.nomeEstabelecimento(config),
                TextoFicha.descricoes(tabelas.carregar("S_PA").orElse(List.of())));
    }

    /** O modelo do prontuário em PDF ({@code dados/modelo_prontuario.xlsx}). */
    public Modelo modeloProntuario() {
        return modeloProntuario.get();
    }

    /**
     * O ambiente do núcleo, montado a cada uso (como o Python, que relê a S_SS, a S_PA e a pasta de remessas a cada
     * exportação). O controle da numeração é relido a cada acesso: outro processo pode tê-lo gravado.
     */
    public Ambiente ambiente() {
        Path controle = pastas.controle();
        return new Ambiente(config, estabelecimento(), Referencias.ler(tabelas), this::opcoes,
                this::competenciasEmCacheConjunto, () -> Controle.ler(controle), pastas.remessas(), relogio,
                this::contextoDasFichas);
    }
}
