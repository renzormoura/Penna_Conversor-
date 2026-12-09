package br.com.penna.web.ponte;

import static br.com.penna.web.ponte.Argumentos.arg;
import static br.com.penna.web.ponte.Argumentos.inteiro;
import static br.com.penna.web.ponte.Argumentos.inteiroOuNulo;
import static br.com.penna.web.ponte.Argumentos.lista;
import static br.com.penna.web.ponte.Argumentos.mapa;
import static br.com.penna.web.ponte.Argumentos.texto;
import static br.com.penna.web.ponte.Argumentos.verdade;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.web.servicos.AcessoRecusado;
import br.com.penna.web.servicos.ErroEstoque;
import br.com.penna.web.servicos.ErroUsuario;
import br.com.penna.web.servicos.ImportadorBanco;
import br.com.penna.web.servicos.Usuario;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.DoubleSupplier;

/**
 * A ponte da ficha para o navegador ({@code ficha/web/ponte_web.py}): uma por sessão (login), com envio e download de
 * arquivos no lugar das janelas de escolha.
 *
 * <p>Na janela instalada a ponte abria "escolher arquivo/pasta" no computador da pessoa. No servidor isso não existe: o
 * navegador envia o arquivo antes ({@code /api/enviar}, {@link #receber}) e a chamada recebe só o <b>código</b> do
 * envio; o que o programa gera sai como link de download ({@link #arquivoGerado}). O servidor nunca lê um caminho que
 * veio da página: só arquivos que ele mesmo recebeu ou gerou nesta sessão, dentro da pasta da sessão.
 *
 * <p>A lista branca do que a página pode chamar é {@link #METODOS}: um mapa explícito nome → (aridade, chamada).
 */
public class PonteWeb extends Ponte implements PonteDaSessao {

    public static final String PREFIXO_DOWNLOAD = "/api/arquivo/";
    /** Abrem janela no computador: no navegador a página envia o arquivo ({@code CHAMADAS_DO_PROGRAMA}). */
    public static final Set<String> CHAMADAS_DO_PROGRAMA = Set.of("numeros_escolher");
    static final String PEDIDO_INVALIDO = "Pedido inválido.";
    static final String CHAMADA_DESCONHECIDA = "Chamada desconhecida.";
    private static final int BLOCO = 1024 * 1024;
    private static final SecureRandom ALEATORIO = new SecureRandom();

    /** Um método da lista branca: quantos argumentos aceita e como chamá-lo com o que a página mandou. */
    private record Chamada(int minimo, int maximo, BiFunction<PonteWeb, List<Object>, Map<String, Object>> corpo) {
    }

    private static final Map<String, Chamada> CHAMADAS = chamadas();

    /**
     * Os nomes que a página pode chamar ({@code servidor.METODOS} do Python: todos os métodos públicos da
     * {@code PonteWeb}, menos {@code chamar}, {@code receber}, {@code arquivo_gerado}, {@code encerrar} e
     * {@code entrou}).
     */
    public static final Set<String> METODOS = Set.copyOf(CHAMADAS.keySet());

    private final Path pasta;
    private final boolean permitirPrimeiroAcesso;
    private final Map<String, Path> enviados = new ConcurrentHashMap<>();     // código do envio → arquivo recebido
    private final Map<String, Path> saidas = new ConcurrentHashMap<>();       // código do download → arquivo gerado
    private Path ultimoSalvo;
    private ConversorWeb conversor;

    /**
     * @param pasta a pasta temporária da sessão (os envios e as saídas ficam debaixo dela)
     * @param errosDeLogin compartilhado entre as sessões (a trava de senha errada vale para todas)
     * @param permitirPrimeiroAcesso deixa a tela de "criar administrador" aberta (só para a instalação)
     */
    public PonteWeb(ServicosDaPonte servicos, Path pasta, Map<String, List<Double>> errosDeLogin,
            boolean permitirPrimeiroAcesso) {
        this(servicos, pasta, errosDeLogin, permitirPrimeiroAcesso, () -> System.nanoTime() / 1e9);
    }

    /** @param monotonico o {@code time.monotonic()} em segundos (os testes controlam o tempo da trava de login) */
    public PonteWeb(ServicosDaPonte servicos, Path pasta, Map<String, List<Double>> errosDeLogin,
            boolean permitirPrimeiroAcesso, DoubleSupplier monotonico) {
        super(servicos, errosDeLogin, monotonico);
        this.pasta = pasta.toAbsolutePath().normalize();
        this.permitirPrimeiroAcesso = permitirPrimeiroAcesso;
    }

    /** A fábrica que a camada HTTP recebe. */
    public static FabricaDePontes fabrica(ServicosDaPonte servicos, boolean permitirPrimeiroAcesso) {
        return (pastaDaSessao, errosDeLogin) -> new PonteWeb(servicos, pastaDaSessao, errosDeLogin,
                permitirPrimeiroAcesso);
    }

    // ------------------------------------------------------------------ a lista branca

    private static void m(Map<String, Chamada> mapa, String nome, int minimo, int maximo,
            BiFunction<PonteWeb, List<Object>, Map<String, Object>> corpo) {
        mapa.put(nome, new Chamada(minimo, maximo, corpo));
    }

    private static Map<String, Chamada> chamadas() {
        Map<String, Chamada> c = new LinkedHashMap<>();
        // sessão
        m(c, "estado", 0, 0, (p, a) -> p.estado());
        m(c, "criar_administrador", 4, 4, (p, a) -> p.criarAdministrador(texto(a.get(0)), texto(a.get(1)),
                texto(a.get(2)), texto(a.get(3))));
        m(c, "entrar", 2, 2, (p, a) -> p.entrar(texto(a.get(0)), texto(a.get(1))));
        m(c, "sair", 0, 0, (p, a) -> p.sair());
        m(c, "definir_tema", 1, 1, (p, a) -> p.definirTema(texto(a.get(0))));
        m(c, "trocar_minha_senha", 3, 3, (p, a) -> p.trocarMinhaSenha(texto(a.get(0)), texto(a.get(1)),
                texto(a.get(2))));
        // competência e configuração
        m(c, "definir_competencia", 1, 1, (p, a) -> p.definirCompetencia(texto(a.get(0))));
        m(c, "configuracao", 0, 0, (p, a) -> p.configuracao());
        m(c, "salvar_configuracao", 1, 1, (p, a) -> p.salvarConfiguracao(mapa(a.get(0))));
        // pacientes
        m(c, "buscar_paciente", 1, 1, (p, a) -> p.buscarPaciente(texto(a.get(0))));
        m(c, "obter_paciente", 1, 1, (p, a) -> p.obterPaciente(inteiro(a.get(0))));
        m(c, "salvar_paciente", 1, 1, (p, a) -> p.salvarPaciente(mapa(a.get(0))));
        m(c, "confirmar_paciente", 1, 1, (p, a) -> p.confirmarPaciente(inteiro(a.get(0))));
        m(c, "endereco_do_cep", 1, 1, (p, a) -> p.enderecoDoCep(texto(a.get(0))));
        // procedimentos e profissionais
        m(c, "procedimentos", 0, 1, (p, a) -> p.procedimentos(texto(arg(a, 0, ""))));
        m(c, "pacote", 1, 1, (p, a) -> p.pacote(texto(a.get(0))));
        m(c, "profissionais", 0, 1, (p, a) -> p.profissionais(verdade(arg(a, 0, false))));
        m(c, "salvar_profissional", 1, 2, (p, a) -> p.salvarProfissional(mapa(a.get(0)),
                inteiroOuNulo(arg(a, 1, null))));
        m(c, "ativar_profissional", 2, 2, (p, a) -> p.ativarProfissional(inteiro(a.get(0)), verdade(a.get(1))));
        // fichas
        m(c, "conferir_ficha", 1, 2, (p, a) -> p.conferirFicha(mapa(a.get(0)), inteiroOuNulo(arg(a, 1, null))));
        m(c, "salvar_ficha", 1, 3, (p, a) -> p.salvarFicha(mapa(a.get(0)), inteiroOuNulo(arg(a, 1, null)),
                verdade(arg(a, 2, true))));
        m(c, "obter_ficha", 1, 1, (p, a) -> p.obterFicha(inteiro(a.get(0))));
        m(c, "listar_fichas", 0, 4, (p, a) -> p.listarFichas(texto(arg(a, 0, "")), texto(arg(a, 1, "")),
                texto(arg(a, 2, "")), texto(arg(a, 3, ""))));
        m(c, "descartar_ficha", 1, 1, (p, a) -> p.descartarFicha(inteiro(a.get(0))));
        m(c, "reabrir_ficha", 1, 1, (p, a) -> p.reabrirFicha(inteiro(a.get(0))));
        m(c, "mudar_estado_ficha", 2, 2, (p, a) -> p.mudarEstadoFicha(inteiro(a.get(0)), texto(a.get(1))));
        m(c, "historico_ficha", 1, 1, (p, a) -> p.historicoFicha(inteiro(a.get(0))));
        // gerar
        m(c, "setores", 0, 0, (p, a) -> p.setores());
        m(c, "conferir_lote", 2, 2, (p, a) -> p.conferirLote(texto(a.get(0)), texto(a.get(1))));
        m(c, "gerar_arquivos", 2, 4, (p, a) -> p.gerarArquivos(texto(a.get(0)), texto(a.get(1)),
                verdade(arg(a, 2, true)), verdade(arg(a, 3, true))));
        m(c, "lotes", 0, 0, (p, a) -> p.lotes());
        // numerações de APAC
        m(c, "numeros_resumo", 0, 1, (p, a) -> p.numerosResumo(texto(arg(a, 0, ""))));
        m(c, "numeros_escolher", 0, 0, (p, a) -> p.numerosEscolher());
        m(c, "numeros_previa", 1, 1, (p, a) -> p.numerosPrevia(a.get(0)));
        m(c, "numeros_importar", 1, 1, (p, a) -> p.numerosImportar(a.get(0)));
        m(c, "numeros_baixar", 2, 2, (p, a) -> p.numerosBaixar(texto(a.get(0)), texto(a.get(1))));
        // usuários, importação, backup, auditoria
        m(c, "usuarios", 0, 0, (p, a) -> p.usuarios());
        m(c, "criar_usuario", 5, 5, (p, a) -> p.criarUsuario(texto(a.get(0)), texto(a.get(1)), texto(a.get(2)),
                texto(a.get(3)), texto(a.get(4))));
        m(c, "ativar_usuario", 2, 2, (p, a) -> p.ativarUsuario(texto(a.get(0)), verdade(a.get(1))));
        m(c, "redefinir_senha", 2, 2, (p, a) -> p.redefinirSenha(texto(a.get(0)), texto(a.get(1))));
        m(c, "importar_excel", 0, 2, (p, a) -> p.importarExcel(arg(a, 0, ""), verdade(arg(a, 1, false))));
        m(c, "importar_profissionais", 0, 2, (p, a) -> p.importarProfissionais(arg(a, 0, ""),
                verdade(arg(a, 1, false))));
        m(c, "exportar_pacientes_excel", 0, 0, (p, a) -> p.exportarPacientesExcel());
        m(c, "backup", 0, 0, (p, a) -> p.backup());
        m(c, "auditoria", 0, 1, (p, a) -> p.auditoria(inteiro(arg(a, 0, 200))));
        m(c, "painel", 0, 0, (p, a) -> p.painel());
        m(c, "resumo_master", 0, 1, (p, a) -> p.resumoMaster(texto(arg(a, 0, ""))));
        m(c, "enviar_resumo_master", 0, 1, (p, a) -> p.enviarResumoMaster(texto(arg(a, 0, ""))));
        // Conversor (Excel para TXT)
        m(c, "conversor_estado", 0, 0, (p, a) -> p.conversorEstado());
        m(c, "conversor_planilha", 1, 1, (p, a) -> p.conversorPlanilha(a.get(0)));
        m(c, "conversor_conferir", 0, 0, (p, a) -> p.conversorConferir());
        m(c, "conversor_limpar", 0, 0, (p, a) -> p.conversorLimpar());
        m(c, "conversor_sigtap", 1, 1, (p, a) -> p.conversorSigtap(texto(a.get(0))));
        m(c, "conversor_sigtap_baixar", 1, 1, (p, a) -> p.conversorSigtapBaixar(texto(a.get(0))));
        m(c, "conversor_numeros_adicionar", 1, 1, (p, a) -> p.conversorNumerosAdicionar(a.get(0)));
        m(c, "conversor_numeros_remover", 0, 0, (p, a) -> p.conversorNumerosRemover());
        m(c, "conversor_numeros_baixar", 1, 1, (p, a) -> p.conversorNumerosBaixar(texto(a.get(0))));
        m(c, "conversor_gerar", 0, 2, (p, a) -> p.conversorGerar(verdade(arg(a, 0, true)),
                verdade(arg(a, 1, false))));
        m(c, "conversor_prontuarios", 0, 1, (p, a) -> p.conversorProntuarios(verdade(arg(a, 0, false))));
        return c;
    }

    // ------------------------------------------------------------------ chamada

    /**
     * Roda um método da lista branca. Fora dela: {@code "Chamada desconhecida."}; número de argumentos errado:
     * {@code "Pedido inválido."} (o {@code inspect.signature(...).bind} do Python). O master é barrado antes de os
     * argumentos serem convertidos; argumento de tipo errado vira a mensagem genérica de erro inesperado.
     */
    @Override
    public Map<String, Object> chamar(String metodo, List<Object> argumentos) {
        Chamada c = metodo == null ? null : CHAMADAS.get(metodo);
        if (c == null) {
            return erro(CHAMADA_DESCONHECIDA);
        }
        List<Object> args = argumentos == null ? List.of() : argumentos;
        if (args.size() < c.minimo() || args.size() > c.maximo()) {
            return erro(PEDIDO_INVALIDO);
        }
        trava.lock();
        try {
            exigirPerfil(metodo);
            return c.corpo().apply(this, args);
        } catch (RuntimeException e) {  // permitido: IllegalCatch - argumento do tipo errado vira mensagem genérica
            return traduzir(metodo, e);
        } finally {
            trava.unlock();
        }
    }

    @Override
    public boolean entrou() {
        return usuarioAtual() != null;
    }

    // ------------------------------------------------------------------ arquivos

    /** {@code secrets.token_urlsafe(n)}: {@code n} bytes aleatórios em base64 para endereço, sem {@code =}. */
    static String codigoAleatorio(int bytes) {
        byte[] b = new byte[bytes];
        ALEATORIO.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    /**
     * {@code _nome_seguro}: só o nome final (sem pastas), com o que não é letra, número, {@code _ . -} ou espaço
     * trocado por {@code _}, sem espaço nem ponto nas pontas e com até 120 caracteres; vazio vira {@code padrao}.
     */
    static String nomeSeguro(String nome, String padrao) {
        String finalDoCaminho = "";
        for (String parte : (nome == null ? "" : nome).split("/")) {
            if (!parte.isEmpty() && !parte.equals(".")) {
                finalDoCaminho = parte;
            }
        }
        StringBuilder sb = new StringBuilder();
        boolean trocando = false;
        for (int i = 0; i < finalDoCaminho.length(); ) {
            int cp = finalDoCaminho.codePointAt(i);
            i += Character.charCount(cp);
            if (permitido(cp)) {
                sb.appendCodePoint(cp);
                trocando = false;
            } else if (!trocando) {
                sb.append('_');
                trocando = true;
            }
        }
        String limpo = tirarPontas(sb.toString());
        limpo = ComoPython.fatia(limpo, 0, 120);
        return limpo.isEmpty() ? padrao : limpo;
    }

    /** O {@code [\w.\- ]} do {@code re} do Python (com {@code re.UNICODE}): letras, números, {@code _ . -} e espaço. */
    private static boolean permitido(int cp) {
        if (cp == '_' || cp == '.' || cp == '-' || cp == ' ' || Character.isLetter(cp)) {
            return true;
        }
        int tipo = Character.getType(cp);
        return tipo == Character.DECIMAL_DIGIT_NUMBER || tipo == Character.LETTER_NUMBER
                || tipo == Character.OTHER_NUMBER;
    }

    /** {@code .strip(" .")}. */
    private static String tirarPontas(String s) {
        int ini = 0;
        int fim = s.length();
        while (ini < fim && (s.charAt(ini) == ' ' || s.charAt(ini) == '.')) {
            ini++;
        }
        while (fim > ini && (s.charAt(fim - 1) == ' ' || s.charAt(fim - 1) == '.')) {
            fim--;
        }
        return s.substring(ini, fim);
    }

    /** O arquivo fica mesmo dentro da pasta indicada (defesa extra contra caminho que escapa da sessão). */
    private static Path dentro(Path base, String nome) {
        Path destino = base.resolve(nome).normalize();
        if (!destino.getParent().equals(base.normalize())) {
            throw new AcessoRecusado("Nome de arquivo inválido.");
        }
        return destino;
    }

    @Override
    public Map<String, Object> receber(String nome, InputStream origem, long limite) throws IOException {
        if (usuarioAtual() == null) {
            throw new AcessoRecusado("Entre com o seu login primeiro.");
        }
        String codigo = codigoAleatorio(12);
        Path destinoPasta = pasta.resolve("enviados").resolve(codigo);
        Files.createDirectories(destinoPasta);
        Path destino = dentro(destinoPasta, nomeSeguro(nome, "arquivo"));
        long tamanho = 0;
        boolean pronto = false;
        try {
            try (OutputStream saida = Files.newOutputStream(destino)) {
                byte[] bloco = new byte[BLOCO];
                int lidos;
                while ((lidos = origem.readNBytes(bloco, 0, BLOCO)) > 0) {
                    tamanho += lidos;
                    if (tamanho > limite) {
                        throw new ErroUsuario("Arquivo grande demais (o limite é " + (limite / BLOCO) + " MB).");
                    }
                    saida.write(bloco, 0, lidos);
                }
            }
            pronto = true;
        } finally {
            if (!pronto) {
                apagar(destinoPasta);
            }
        }
        enviados.put(codigo, destino);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("codigo", codigo);
        r.put("nome", destino.getFileName().toString());
        r.put("tamanho", tamanho);
        return r;
    }

    @Override
    public Optional<Path> arquivoGerado(String codigo) {
        Path caminho = codigo == null ? null : saidas.get(codigo);
        return caminho != null && Files.isRegularFile(caminho) ? Optional.of(caminho) : Optional.empty();
    }

    /** {@code _enviado}: só arquivos recebidos nesta sessão, pelo código do envio (nunca um caminho da página). */
    private Path enviado(Object codigo) {
        String chave = Argumentos.verdade(codigo) ? texto(codigo) : "";
        Path caminho = enviados.get(chave);
        if (caminho == null || !Files.isRegularFile(caminho)) {
            throw new ErroEstoque("O arquivo não foi encontrado no servidor. Envie de novo.");
        }
        return caminho;
    }

    /** {@code _itens_enviados}: a lista da tela com o código de cada envio trocado pelo arquivo recebido. */
    private List<Map<String, Object>> itensEnviados(Object itens) {
        List<Map<String, Object>> r = new ArrayList<>();
        for (Object item : lista(itens)) {
            Map<String, Object> m = new LinkedHashMap<>(mapa(item));
            m.put("caminho", enviado(m.get("caminho")).toString());
            r.add(m);
        }
        return r;
    }

    private Path novaPasta() {
        Path nova = pasta.resolve("saidas").resolve(codigoAleatorio(8));
        try {
            Files.createDirectories(nova);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return nova;
    }

    /** No lugar da janela de escolha: uma pasta (ou arquivo) nova só desta sessão, de onde sai o download. */
    @Override
    protected String escolher(String modo, String sugestao, String tipo, String extensao) {
        Path nova = novaPasta();
        if (modo.equals("pasta")) {
            return nova.toString();
        }
        if (modo.equals("salvar")) {
            ultimoSalvo = dentro(nova, nomeSeguro(sugestao, "arquivo.txt"));
            return ultimoSalvo.toString();
        }
        throw new AcessoRecusado("Esta escolha é feita pelo envio de arquivo da página.");
    }

    /** {@code _link}: o endereço de download de um arquivo gerado (vazio quando não houve arquivo). */
    private String link(Object caminho) {
        if (caminho == null || caminho.toString().isEmpty()) {
            return "";
        }
        Path arquivo = Path.of(caminho.toString());
        String codigo = codigoAleatorio(16);
        saidas.put(codigo, arquivo);
        return PREFIXO_DOWNLOAD + codigo + "/" + arquivo.getFileName();
    }

    @Override
    public void encerrar() {
        apagar(pasta);
    }

    /** {@code shutil.rmtree(..., ignore_errors=True)}. */
    private static void apagar(Path raiz) {
        if (!Files.exists(raiz)) {
            return;
        }
        try {
            Files.walkFileTree(raiz, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path arquivo, BasicFileAttributes atributos) {
                    apagarUm(arquivo);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFileFailed(Path arquivo, IOException e) {
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException e) {
                    apagarUm(dir);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            // ignore_errors=True: o que não deu para apagar fica para a limpeza da pasta temporária
            return;
        }
    }

    private static void apagarUm(Path p) {
        try {
            Files.deleteIfExists(p);
        } catch (IOException e) {
            // ignore_errors=True
            return;
        }
    }

    // ------------------------------------------------------------------ o que muda no servidor

    /** Sem tela de "criar administrador" aberta na internet, a não ser na instalação. */
    @Override
    public Map<String, Object> estado() {
        Map<String, Object> r = super.estado();
        if (Boolean.TRUE.equals(r.get("ok")) && Boolean.FALSE.equals(r.get("tem_usuarios"))
                && !permitirPrimeiroAcesso) {
            r.put("tem_usuarios", true);
        }
        return r;
    }

    @Override
    public Map<String, Object> criarAdministrador(String login, String nome, String senha, String confirmar) {
        return resposta("criar_administrador", () -> {
            if (!permitirPrimeiroAcesso) {
                throw new AcessoRecusado("O primeiro administrador é criado no servidor: docker compose exec "
                        + "penna-web python -m ficha.web.criar_admin");
            }
            return criarAdministradorSemResposta(login, nome, senha, confirmar);
        });
    }

    public Map<String, Object> numerosEscolher() {
        return resposta("numeros_escolher", () -> {
            throw new AcessoRecusado("No navegador, escolha os arquivos pela própria página.");
        });
    }

    public Map<String, Object> numerosPrevia(Object itens) {
        return resposta("numeros_previa", () -> {
            gestor();
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("previa", s.estoque().previa(itensEnviados(itens)));
            return r;
        });
    }

    public Map<String, Object> numerosImportar(Object itens) {
        return resposta("numeros_importar", () -> {
            Usuario eu = gestor();
            return s.estoque().importar(eu.login(), itensEnviados(itens));
        });
    }

    @Override
    public Map<String, Object> numerosBaixar(String competencia, String quais) {
        Map<String, Object> r = super.numerosBaixar(competencia, quais);
        if (Boolean.TRUE.equals(r.get("ok")) && !Argumentos.verdade(r.get("cancelado"))) {
            r.put("url", link(ultimoSalvo));
        }
        return r;
    }

    public Map<String, Object> importarExcel(Object codigo, boolean soPrevia) {
        return resposta("importar_excel", () -> {
            Usuario eu = admin();
            Path caminho = enviado(codigo);
            Map<String, Object> r = new LinkedHashMap<>();
            if (ImportadorBanco.ehBancoDeDados(caminho)) {      // aba "BANCO DE DADOS" da Secretaria
                r.put("relatorio", s.importadorBanco().importar(caminho, eu.login(), null, soPrevia).comoMapa());
            } else {
                r.put("relatorio", s.importador().importar(caminho, eu.login(), null).comoMapa());
            }
            r.put("arquivo", caminho.getFileName().toString());
            return r;
        });
    }

    public Map<String, Object> importarProfissionais(Object codigo, boolean soPrevia) {
        return resposta("importar_profissionais", () -> {
            Usuario eu = admin();
            Path caminho = enviado(codigo);
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("relatorio", s.importadorProfissionais().importar(caminho, eu.login(), null, soPrevia).comoMapa());
            r.put("arquivo", caminho.getFileName().toString());
            return r;
        });
    }

    @Override
    public Map<String, Object> exportarPacientesExcel() {
        Map<String, Object> r = super.exportarPacientesExcel();
        if (Boolean.TRUE.equals(r.get("ok")) && !Argumentos.verdade(r.get("cancelado"))) {
            r.put("url", link(r.get("arquivo")));
            r.put("arquivo", Path.of(r.get("arquivo").toString()).getFileName().toString());
        }
        return r;
    }

    @Override
    public Map<String, Object> gerarArquivos(String setor, String competencia, boolean txt, boolean fichasPdf) {
        Map<String, Object> r = super.gerarArquivos(setor, competencia, txt, fichasPdf);
        if (Boolean.TRUE.equals(r.get("ok")) && !Argumentos.verdade(r.get("cancelado"))) {
            for (String chave : List.of("txt", "excel", "fichas_pdf", "comprovante", "demonstrativo")) {
                r.put(chave, link(r.get(chave)));
            }
        }
        return r;
    }

    /** No servidor não há cópia do banco pela tela (PostgreSQL: {@code pg_dump}); a mesma mensagem do Python. */
    public Map<String, Object> backup() {
        return resposta("backup", () -> {
            throw new ErroUsuario("No servidor, a cópia de segurança do banco é feita com o pg_dump "
                    + "(veja docs/PENNA_WEB.md).");
        });
    }

    // ------------------------------------------------------------------ Conversor (Excel para TXT)

    /** O Conversor desta sessão (só analista e administrador, como a geração dos arquivos da ficha). */
    private ConversorWeb conv() {
        gestor();
        if (conversor == null) {
            conversor = new ConversorWeb(this::novaPasta, s);
        }
        return conversor;
    }

    public Map<String, Object> conversorEstado() {
        return resposta("conversor_estado", () -> conv().estado());
    }

    public Map<String, Object> conversorPlanilha(Object codigo) {
        return resposta("conversor_planilha", () -> {
            ConversorWeb c = conv();
            return c.carregar(enviado(codigo));
        });
    }

    public Map<String, Object> conversorConferir() {
        return resposta("conversor_conferir", () -> conv().conferirDeNovo());
    }

    public Map<String, Object> conversorLimpar() {
        return resposta("conversor_limpar", () -> conv().limpar());
    }

    public Map<String, Object> conversorSigtap(String competencia) {
        return resposta("conversor_sigtap", () -> conv().escolherSigtap(competencia));
    }

    public Map<String, Object> conversorSigtapBaixar(String competencia) {
        return resposta("conversor_sigtap_baixar", () -> conv().baixarSigtap(competencia));
    }

    public Map<String, Object> conversorNumerosAdicionar(Object codigos) {
        return resposta("conversor_numeros_adicionar", () -> {
            ConversorWeb c = conv();
            List<Path> caminhos = new ArrayList<>();
            for (Object codigo : lista(codigos)) {
                caminhos.add(enviado(codigo));
            }
            return c.adicionarNumeros(caminhos);
        });
    }

    public Map<String, Object> conversorNumerosRemover() {
        return resposta("conversor_numeros_remover", () -> conv().removerNumeros());
    }

    public Map<String, Object> conversorNumerosBaixar(String quais) {
        return resposta("conversor_numeros_baixar", () -> {
            Path arquivo = conv().baixarNumeros(quais);
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("url", link(arquivo));
            r.put("arquivo", arquivo.getFileName().toString());
            return r;
        });
    }

    public Map<String, Object> conversorGerar(boolean txt, boolean fichas) {
        return resposta("conversor_gerar", () -> {
            Map<String, Object> r = conv().gerar(txt, fichas);
            for (String chave : List.of("txt", "comprovante", "demonstrativo", "fichas")) {
                if (r.containsKey(chave)) {
                    r.put(chave, link(r.get(chave)));
                }
            }
            return r;
        });
    }

    public Map<String, Object> conversorProntuarios(boolean confirmar) {
        return resposta("conversor_prontuarios", () -> {
            Map<String, Object> r = conv().gerarProntuarios(confirmar);
            if (r.get("arquivo") != null) {
                r.put("url", link(r.remove("arquivo")));
            }
            return r;
        });
    }
}
