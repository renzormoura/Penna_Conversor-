package br.com.penna.web.ponte;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.numeracao.Arquivos;
import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.servicos.AcessoRecusado;
import br.com.penna.web.servicos.Catalogo;
import br.com.penna.web.servicos.Cids;
import br.com.penna.web.servicos.ErroEstoque;
import br.com.penna.web.servicos.ErroFicha;
import br.com.penna.web.servicos.ErroPaciente;
import br.com.penna.web.servicos.ErroProfissional;
import br.com.penna.web.servicos.ErroUsuario;
import br.com.penna.web.servicos.Exportacao;
import br.com.penna.web.servicos.Normalizacao;
import br.com.penna.web.servicos.Pacientes;
import br.com.penna.web.servicos.Painel;
import br.com.penna.web.servicos.Programas;
import br.com.penna.web.servicos.Usuario;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.DoubleSupplier;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Ponte entre a tela HTML da ficha e os serviços ({@code ficha/ui/ponte.py}).
 *
 * <p>A tela só chama os métodos públicos (a lista branca fica em {@link PonteWeb#METODOS}); cada um devolve o
 * dicionário JSON {@code {"ok": true, ...}} ou {@code {"ok": false, "erro": "texto para o usuário"}}. Nada de regra de
 * negócio aqui: confere a forma da chamada e o perfil, aciona os serviços e traduz o resultado. A sessão (o usuário)
 * fica em campos privados. Uma chamada por vez (trava da sessão).
 *
 * <p>Regras de perfil aplicadas aqui (as mesmas do Python): sem login nada funciona além de {@code estado},
 * {@code entrar}, {@code criar_administrador} e {@code definir_tema}; o <b>master</b> só chama {@link #MASTER_PODE};
 * só o <b>administrador</b> administra usuários, profissionais, configuração e importações; <b>analista</b> e
 * <b>administrador</b> ({@code reabre_fichas}) cuidam das numerações, da auditoria e do resumo do master; o
 * <b>digitador</b> só enxerga o próprio setor (os serviços filtram pelo usuário que a ponte passa).
 */
public abstract class Ponte {

    /** A versão que a tela mostra ({@code ficha.__version__}). */
    public static final String VERSAO = "0.1.0";
    public static final int TENTATIVAS_LOGIN = 5;
    public static final int ESPERA_LOGIN = 30;
    public static final List<List<String>> RACAS = List.of(List.of("01", "Branca"), List.of("02", "Preta"),
            List.of("03", "Parda"), List.of("04", "Amarela"), List.of("05", "Indígena"));
    public static final String CHAVE_TEMA = "tema";
    /** O master só recebe totais: nenhuma outra chamada da tela funciona para ele. */
    public static final Set<String> MASTER_PODE = Set.of("estado", "entrar", "sair", "definir_tema",
            "trocar_minha_senha", "resumo_master");

    private static final Set<String> SEM_PENNA_PODE =
            Set.of("estado", "entrar", "sair", "definir_tema", "trocar_minha_senha");

    static final String SO_MASTER = "O perfil Master só vê o resumo geral.";
    private static final Logger LOG = LoggerFactory.getLogger("penna.ficha");
    private static final DateTimeFormatter CARIMBO_ARQUIVO = DateTimeFormatter.ofPattern("yyyyMMdd_HHmm");
    private static final int LIMITE_PROCEDIMENTOS = 30;
    private static final int LIMITE_RECENTES = 5;
    private static final int LIMITE_FICHAS = 500;
    private static final int LIMITE_LOTES = 50;
    private static final int LIMITE_HISTORICO = 200;
    private static final int LIMITE_ENVIOS = 20;

    /** O corpo de um método da ponte (pode lançar os erros previstos dos serviços). */
    @FunctionalInterface
    protected interface Corpo {
        Map<String, Object> rodar() throws IOException;
    }

    protected final ServicosDaPonte s;
    /** Uma chamada por sessão de cada vez (o {@code RLock} do Python: reentrante). */
    protected final ReentrantLock trava = new ReentrantLock();
    /** {@code login → instantes (segundos monotônicos) dos erros}; compartilhado entre as sessões. */
    private final Map<String, List<Double>> errosLogin;
    private final DoubleSupplier monotonico;
    private volatile Usuario usuario;
    /** A marca da senha com que se entrou: se a senha for trocada em outro lugar, esta sessão cai. */
    private volatile String marcaDaSenha = "";

    /**
     * @param errosDeLogin compartilhado: a trava de senha errada vale para todas as sessões (os acessos são feitos com
     *     {@code synchronized} no próprio mapa)
     * @param monotonico o {@code time.monotonic()} em segundos
     */
    protected Ponte(ServicosDaPonte servicos, Map<String, List<Double>> errosDeLogin, DoubleSupplier monotonico) {
        this.s = servicos;
        this.errosLogin = errosDeLogin;
        this.monotonico = monotonico;
    }

    // ------------------------------------------------------------------ resposta

    static Map<String, Object> erro(String mensagem) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", false);
        r.put("erro", mensagem);
        return r;
    }

    /** O usuário desta sessão é master e o método não está em {@link #MASTER_PODE}? */
    protected final void exigirPerfil(String nome) {
        Usuario eu = usuarioAtual();
        if (eu != null && eu.somenteTotais() && !MASTER_PODE.contains(nome)) {
            throw new AcessoRecusado(SO_MASTER);
        }
        if (eu != null && eu.semPenna() && !SEM_PENNA_PODE.contains(nome)) {
            throw new AcessoRecusado("O seu setor não usa as fichas do Penna. Entre no Atendimento.");
        }
    }

    /**
     * O decorador {@code resposta} do Python: uma chamada por vez; o master só passa em {@link #MASTER_PODE}; erro
     * previsto vira mensagem, erro inesperado vira mensagem genérica e vai para o log.
     */
    protected final Map<String, Object> resposta(String nome, Corpo corpo) {
        trava.lock();
        try {
            exigirPerfil(nome);
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("ok", true);
            r.putAll(corpo.rodar());
            return semOcultos(r);
        } catch (IOException | RuntimeException e) {  // permitido: IllegalCatch - a página nunca vê um stack trace
            return traduzir(nome, e);
        } finally {
            trava.unlock();
        }
    }

    /** A conta escondida só aparece para ela mesma. */
    private Map<String, Object> semOcultos(Map<String, Object> resposta) {
        Set<String> ocultos = s.usuarios().loginsOcultos();
        if (ocultos.isEmpty() || (usuario != null && ocultos.contains(usuario.login()))) {
            return resposta;
        }
        return SemOcultos.limpar(resposta, ocultos);
    }

    /** Quais exceções viram mensagem (e com que chaves) e quais viram a mensagem genérica, como no Python. */
    static Map<String, Object> traduzir(String nome, Exception e) {
        if (e instanceof Exportacao.LoteComErros lote) {
            Map<String, Object> r = erro(lote.getMessage());
            r.put("ocorrencias", lote.ocorrencias());
            return r;
        }
        if (e instanceof ErroPaciente p) {
            Map<String, Object> r = erro(p.getMessage());
            r.put("problemas", p.problemas());
            return r;
        }
        if (e instanceof ErroFicha f) {
            Map<String, Object> r = erro(f.getMessage());
            r.put("problemas", f.problemas());
            return r;
        }
        if (e instanceof ErroUsuario || e instanceof AcessoRecusado || e instanceof ErroEstoque
                || e instanceof ErroProfissional || e instanceof Catalogo.CatalogoIndisponivel) {
            return erro(e.getMessage());
        }
        LOG.error("falha em {}", nome, e);
        return erro("Erro inesperado: " + mensagem(e));
    }

    private static String mensagem(Exception e) {
        Throwable t = e instanceof UncheckedIOException && e.getCause() != null ? e.getCause() : e;
        // SQL, valores de campos e caminhos do servidor ficam só no log, nunca na tela
        if (t instanceof org.springframework.dao.DataAccessException || t instanceof java.sql.SQLException
                || t instanceof IOException || t instanceof NullPointerException) {
            return "falha interna (os detalhes estão no log do servidor)";
        }
        String m = t.getMessage();
        return m == null || m.isEmpty() ? t.getClass().getSimpleName() : m;
    }

    // ------------------------------------------------------------------ apoio

    /**
     * Quem entrou, conferido no banco: conta desativada, ou senha trocada por outra pessoa ou em outro computador, derruba a
     * sessão na hora; mudança de perfil ou de setor também vale na hora.
     */
    protected final Usuario usuarioAtual() {
        Usuario eu = usuario;
        if (eu == null) {
            return null;
        }
        Usuario agora = s.usuarios().contaAtiva(eu.login()).filter(c -> c.marca().equals(marcaDaSenha))
                .map(br.com.penna.web.servicos.Usuarios.Conta::usuario).orElse(null);
        usuario = agora;
        return agora;
    }

    private void entrou(Usuario quem) {
        marcaDaSenha = s.usuarios().contaAtiva(quem.login()).map(br.com.penna.web.servicos.Usuarios.Conta::marca).orElse("");
        usuario = quem;
    }

    /** A própria pessoa trocou a senha nesta sessão, que continua valendo (as outras dela caem). */
    public final void senhaTrocada() {
        Usuario eu = usuario;
        if (eu != null) {
            entrou(eu);
        }
    }

    /** Quem entrou nesta sessão (usado pelo módulo Atendimento, que não passa pela ponte). */
    public final Optional<Usuario> usuarioLogado() {
        return Optional.ofNullable(usuarioAtual());
    }

    protected final Usuario eu() {
        Usuario eu = usuario;
        if (eu == null) {
            throw new AcessoRecusado("Entre com o seu login primeiro.");
        }
        return eu;
    }

    protected final Usuario admin() {
        Usuario eu = eu();
        if (!eu.administra()) {
            throw new AcessoRecusado("Esta ação é só do administrador.");
        }
        return eu;
    }

    protected final Usuario gestor() {
        Usuario eu = eu();
        if (!eu.reabreFichas()) {
            throw new AcessoRecusado("Esta ação é só do analista ou do administrador.");
        }
        return eu;
    }

    /**
     * {@code _escolher}: no lugar da janela de escolha de arquivo ou pasta. Devolve o caminho escolhido, ou
     * {@code null} se a escolha foi cancelada.
     */
    protected abstract String escolher(String modo, String sugestao, String tipo, String extensao);

    protected final LocalDate hoje() {
        return s.relogio().get().toLocalDate();
    }

    protected final String competenciaDeTrabalho() {
        return s.configuracao().competenciaDeTrabalho(hoje());
    }

    private Map<String, Object> usuarioDict() {
        Usuario eu = usuario;
        if (eu == null) {
            return null;
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("login", eu.login());
        m.put("nome", eu.nome());
        m.put("perfil", eu.perfil());
        m.put("setor", eu.setor());
        m.put("ve_todos", eu.veTodosOsSetores());
        m.put("administra", eu.administra());
        m.put("reabre", eu.reabreFichas());
        m.put("master", eu.somenteTotais());
        return m;
    }

    private static Map<String, Object> um(String chave, Object valor) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(chave, valor);
        return m;
    }

    /** {@code _limite_de_login}: 5 erros nos últimos 30 segundos travam aquele login (em todas as sessões). */
    private void limiteDeLogin(String login) {
        double agora = monotonico.getAsDouble();
        synchronized (errosLogin) {
            List<Double> recentes = new ArrayList<>();
            for (Double t : errosLogin.getOrDefault(login, List.of())) {
                if (agora - t < ESPERA_LOGIN) {
                    recentes.add(t);
                }
            }
            if (recentes.isEmpty()) {
                errosLogin.remove(login); // não guarda chave sem erro: um anônimo não pode encher a memória
            } else {
                errosLogin.put(login, recentes);
            }
            if (recentes.size() >= TENTATIVAS_LOGIN) {
                throw new AcessoRecusado("Muitas tentativas erradas. Aguarde " + ESPERA_LOGIN + " segundos.");
            }
        }
    }

    private void registrarErroDeLogin(String login) {
        double agora = monotonico.getAsDouble();
        synchronized (errosLogin) {
            List<Double> lista = new ArrayList<>(errosLogin.getOrDefault(login, List.of()));
            lista.add(agora);
            errosLogin.put(login, lista);
        }
    }

    /** {@code _resumo_paciente}: o que a lista de busca mostra (do CPF, só os 4 últimos dígitos). */
    private static Map<String, Object> resumoPaciente(Map<String, Object> p) {
        String cpf = p.get("cpf") == null ? "" : p.get("cpf").toString();
        String nascimento = p.get("nascimento") == null ? "" : p.get("nascimento").toString();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.get("id"));
        m.put("nome", p.get("nome"));
        m.put("mae", p.get("mae"));
        m.put("nascimento", p.get("nascimento"));
        m.put("nascimento_br", Normalizacao.dataBr(nascimento));
        m.put("cpf_final", cpf.isEmpty() ? "" : ComoPython.fatia(cpf, -4));
        m.put("achado_por", p.getOrDefault("achado_por", ""));
        m.put("atualizado_em", p.getOrDefault("atualizado_em", ""));
        return m;
    }

    private Map<String, String> nomesDoCatalogo(String competencia) {
        try {
            return s.catalogo().apply(competencia).nomes();
        } catch (Catalogo.CatalogoIndisponivel e) {
            return Map.of();
        }
    }

    /** {@code _setor}: o digitador sempre gera o próprio setor; quem vê todos escolhe (vazio = o dele). */
    protected final String setor(String setor) {
        Usuario eu = eu();
        String escolhido = !eu.veTodosOsSetores() ? eu.setor() : (setor.isEmpty() ? eu.setor() : setor);
        return ComoPython.strip(escolhido).toUpperCase(Locale.ROOT);
    }

    /** Só os dígitos ({@code "".join(c for c in x if c.isdigit())}). */
    private static String digitos(String texto) {
        StringBuilder sb = new StringBuilder();
        texto.codePoints().filter(c -> c >= '0' && c <= '9').forEach(sb::appendCodePoint);
        return sb.toString();
    }

    private static boolean seisDigitos(String texto) {
        return texto.length() == 6 && digitos(texto).length() == 6;
    }

    // ------------------------------------------------------------------ sessão

    public Map<String, Object> estado() {
        return resposta("estado", () -> {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("versao", VERSAO);
            r.put("tem_usuarios", s.usuarios().existeAlgum());
            r.put("usuario", usuarioDict());
            r.put("competencia", competenciaDeTrabalho());
            String tema = s.configuracao().obter(CHAVE_TEMA);
            r.put("tema", tema.isEmpty() ? "escuro" : tema);
            r.put("racas", RACAS);
            r.put("municipio_padrao", ComoPython.fatia(s.ambiente().get().config().padrao("Codigo_Municipio"), 0, 6));
            return r;
        });
    }

    public Map<String, Object> criarAdministrador(String login, String nome, String senha, String confirmar) {
        return resposta("criar_administrador", () -> criarAdministradorSemResposta(login, nome, senha, confirmar));
    }

    /** O corpo de {@code criar_administrador} (o {@code __wrapped__} do Python). */
    protected final Map<String, Object> criarAdministradorSemResposta(String login, String nome, String senha,
            String confirmar) {
        if (s.usuarios().existeAlgum()) {
            throw new AcessoRecusado("O sistema já tem usuários. Entre com o seu login.");
        }
        if (!senha.equals(confirmar)) {
            throw new ErroUsuario("As senhas não conferem.");
        }
        s.usuarios().criar(login, nome, senha, "administrador", "", login);
        entrou(s.usuarios().entrar(login, senha));
        return um("usuario", usuarioDict());
    }

    public Map<String, Object> entrar(String login, String senha) {
        return resposta("entrar", () -> {
            String normal = ComoPython.strip(login).toLowerCase(Locale.ROOT);
            // login enorme nunca existe; o corte limita o tamanho da chave guardada na trava
            String chave = normal.length() > 200 ? normal.substring(0, 200) : normal;
            limiteDeLogin(chave);
            try {
                entrou(s.usuarios().entrar(login, senha));
            } catch (AcessoRecusado e) {
                registrarErroDeLogin(chave);
                throw e;
            }
            synchronized (errosLogin) {
                errosLogin.remove(chave);
            }
            return um("usuario", usuarioDict());
        });
    }

    public Map<String, Object> sair() {
        return resposta("sair", () -> {
            usuario = null;
            return Map.of();
        });
    }

    /** Só o administrador (decisão do responsável; o Python não exigia login). Só aceita {@code claro} e {@code escuro}. */
    public Map<String, Object> definirTema(String tema) {
        return resposta("definir_tema", () -> {
            Usuario eu = admin();
            if (tema.equals("claro") || tema.equals("escuro")) {
                s.configuracao().definir(CHAVE_TEMA, tema, eu.login());
            }
            return Map.of();
        });
    }

    public Map<String, Object> trocarMinhaSenha(String atual, String nova, String confirmar) {
        return resposta("trocar_minha_senha", () -> {
            Usuario eu = eu();
            if (!nova.equals(confirmar)) {
                throw new ErroUsuario("As senhas não conferem.");
            }
            s.usuarios().trocarSenha(eu.login(), atual, nova);
            senhaTrocada();
            return Map.of();
        });
    }

    // ------------------------------------------------------------------ competência e configuração

    public Map<String, Object> definirCompetencia(String competencia) {
        return resposta("definir_competencia", () -> {
            Usuario eu = admin();       // decisão do responsável; o Python deixava qualquer logado
            if (!seisDigitos(competencia) || Integer.parseInt(competencia.substring(4)) < 1
                    || Integer.parseInt(competencia.substring(4)) > 12) {
                throw new ErroUsuario("Competência inválida (use AAAAMM).");
            }
            s.configuracao().definir("competencia_trabalho", competencia, eu.login());
            return um("competencia", competencia);
        });
    }

    public Map<String, Object> configuracao() {
        return resposta("configuracao", () -> {
            admin();
            return um("valores", s.configuracao().todas());
        });
    }

    public Map<String, Object> salvarConfiguracao(Map<String, Object> valores) {
        return resposta("salvar_configuracao", () -> {
            Usuario eu = admin();
            for (String chave : List.of("validade_meses", "autorizador_nome", "autorizador_cns", "autorizador_cpf",
                    "tipo_apac")) {
                if (valores.containsKey(chave)) {
                    String valor = ComoPython.strip(ComoPython.str(valores.get(chave)));
                    if (chave.equals("validade_meses") && (valor.isEmpty() || !digitos(valor).equals(valor)
                            || new BigInteger(valor).compareTo(BigInteger.ONE) < 0
                            || new BigInteger(valor).compareTo(BigInteger.valueOf(12)) > 0)) {
                        throw new ErroUsuario("A validade deve ser de 1 a 12 competências.");
                    }
                    s.configuracao().definir(chave, valor, eu.login());
                }
            }
            return um("valores", s.configuracao().todas());
        });
    }

    // ------------------------------------------------------------------ pacientes

    public Map<String, Object> buscarPaciente(String termo) {
        return resposta("buscar_paciente", () -> {
            eu();
            List<Map<String, Object>> achados = s.pacientes().buscar(termo, Pacientes.LIMITE_PADRAO);
            Map<String, Object> r = um("pacientes", achados.stream().map(Ponte::resumoPaciente).toList());
            r.put("total_base", s.pacientes().total());
            return r;
        });
    }

    public Map<String, Object> obterPaciente(int pacienteId) {
        return resposta("obter_paciente", () -> {
            Usuario eu = eu();
            Map<String, Object> paciente = s.pacientes().obter(pacienteId)
                    .orElseThrow(() -> new ErroFicha("Paciente não encontrado."));
            s.escrita().rodar(jdbc -> Auditoria.registrar(jdbc, s.relogio().get(), eu.login(), "paciente",
                    paciente.get("id"), "ver", null, null));
            Map<String, Object> p = new LinkedHashMap<>(paciente);
            p.put("nascimento_br", Normalizacao.dataBr(paciente.get("nascimento") == null ? ""
                    : paciente.get("nascimento").toString()));
            return um("paciente", p);
        });
    }

    public Map<String, Object> salvarPaciente(Map<String, Object> dados) {
        return resposta("salvar_paciente", () -> {
            Usuario eu = eu();
            Pacientes.Salvo salvo = s.pacientes().salvar(dados, eu.login());
            Map<String, Object> r = um("id", salvo.id());
            r.put("criado", salvo.criado());
            r.put("paciente", s.pacientes().obter(salvo.id()).orElse(null));
            return r;
        });
    }

    public Map<String, Object> confirmarPaciente(int pacienteId) {
        return resposta("confirmar_paciente", () -> {
            Usuario eu = eu();
            s.pacientes().confirmar(pacienteId, eu.login());
            return Map.of();
        });
    }

    public Map<String, Object> enderecoDoCep(String cep) {
        return resposta("endereco_do_cep", () -> {
            eu();
            return um("endereco", s.pacientes().enderecoDoCep(cep).orElse(null));
        });
    }

    // ------------------------------------------------------------------ procedimentos e profissionais

    public Map<String, Object> procedimentos(String termo) {
        return resposta("procedimentos", () -> {
            Usuario eu = eu();
            Catalogo cat = s.catalogo().apply(competenciaDeTrabalho());
            List<Map<String, Object>> achados = new ArrayList<>(cat.buscar(termo, true, LIMITE_PROCEDIMENTOS)
                    .stream().map(Catalogo.Procedimento::comoMapa).toList());
            if (ComoPython.strip(termo).isEmpty()) {
                List<String> recentes = s.fichas().procedimentosRecentes(eu, LIMITE_RECENTES).stream()
                        .filter(c -> cat.obter(c).isPresent()).toList();
                List<Map<String, Object>> juntos = new ArrayList<>();
                for (String c : recentes) {
                    Map<String, Object> m = cat.obter(c).orElseThrow().comoMapa();
                    m.put("recente", true);
                    juntos.add(m);
                }
                achados.stream().filter(p -> !recentes.contains(p.get("codigo"))).forEach(juntos::add);
                achados = juntos;
            }
            return um("procedimentos", achados);
        });
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> pacote(String codigo) {
        return resposta("pacote", () -> {
            eu();
            String competencia = competenciaDeTrabalho();
            Catalogo cat = s.catalogo().apply(competencia);
            Map<String, Object> pacote;
            try {
                pacote = new LinkedHashMap<>(cat.pacote(codigo));
            } catch (IllegalArgumentException e) {  // o KeyError do catálogo
                throw new ErroFicha(e.getMessage());
            }
            List<Map<String, String>> opcoes = Programas.opcoes(codigo);
            pacote.put("programas", opcoes);
            pacote.put("fontes", opcoes.isEmpty() ? List.of() : Programas.fontes());
            String principal = (String) ((Map<String, Object>) pacote.get("principal")).get("codigo");
            pacote.put("cids", s.cids().doProcedimento(principal, competencia).stream().map(Cids.Cid::comoMapa)
                    .toList());
            return um("pacote", pacote);
        });
    }

    public Map<String, Object> profissionais(boolean todos) {
        return resposta("profissionais", () -> {
            eu();
            return um("profissionais", s.profissionais().listar(!todos));
        });
    }

    public Map<String, Object> salvarProfissional(Map<String, Object> dados, Integer profissionalId) {
        return resposta("salvar_profissional", () -> {
            Usuario eu = admin();
            return um("id", s.profissionais().salvar(dados, eu.login(), profissionalId));
        });
    }

    public Map<String, Object> ativarProfissional(int profissionalId, boolean ativo) {
        return resposta("ativar_profissional", () -> {
            Usuario eu = admin();
            s.profissionais().definirAtivo(profissionalId, ativo, eu.login());
            return Map.of();
        });
    }

    // ------------------------------------------------------------------ fichas

    public Map<String, Object> conferirFicha(Map<String, Object> entrada, Integer fichaId) {
        return resposta("conferir_ficha", () -> s.fichas().conferirEntrada(eu(), entrada, fichaId));
    }

    public Map<String, Object> salvarFicha(Map<String, Object> entrada, Integer fichaId, boolean pronta) {
        return resposta("salvar_ficha", () -> s.fichas().salvar(eu(), entrada, fichaId, pronta));
    }

    public Map<String, Object> obterFicha(int fichaId) {
        return resposta("obter_ficha", () -> um("ficha", s.fichas().obter(eu(), fichaId)));
    }

    public Map<String, Object> listarFichas(String estado, String competencia, String setor, String busca) {
        return resposta("listar_fichas", () -> {
            Usuario eu = eu();
            Map<String, Object> r = um("fichas", s.fichas().listar(eu, estado, competencia, setor, busca,
                    LIMITE_FICHAS));
            r.put("contagem", s.fichas().contagemPorEstado(eu, competencia));
            return r;
        });
    }

    public Map<String, Object> descartarFicha(int fichaId) {
        return resposta("descartar_ficha", () -> {
            s.fichas().descartar(eu(), fichaId);
            return Map.of();
        });
    }

    public Map<String, Object> reabrirFicha(int fichaId) {
        return resposta("reabrir_ficha", () -> {
            s.fichas().reabrir(eu(), fichaId);
            return Map.of();
        });
    }

    public Map<String, Object> mudarEstadoFicha(int fichaId, String estado) {
        return resposta("mudar_estado_ficha", () -> {
            s.fichas().mudarEstado(eu(), fichaId, estado);
            return Map.of();
        });
    }

    public Map<String, Object> historicoFicha(int fichaId) {
        return resposta("historico_ficha", () -> {
            Usuario eu = eu();
            s.fichas().obter(eu, fichaId);      // confere o acesso
            return um("historico", Auditoria.historico(s.escrita().jdbc(), "ficha", fichaId, LIMITE_HISTORICO));
        });
    }

    // ------------------------------------------------------------------ gerar

    public Map<String, Object> setores() {
        return resposta("setores", () -> {
            Usuario eu = eu();
            if (!eu.veTodosOsSetores()) {
                return um("setores", List.of(eu.setor()));
            }
            return um("setores", s.escrita().jdbc().sql("SELECT setor FROM ficha UNION SELECT setor FROM usuario "
                    + "WHERE setor != '' ORDER BY 1").query(String.class).list());
        });
    }

    public Map<String, Object> conferirLote(String setor, String competencia) {
        return resposta("conferir_lote", () -> s.exportacao().conferir(eu(), setor(setor), competencia));
    }

    public Map<String, Object> gerarArquivos(String setor, String competencia, boolean txt, boolean fichasPdf) {
        return resposta("gerar_arquivos", () -> {
            Usuario eu = eu();
            String s1 = setor(setor);
            String pasta = escolher("pasta", "", "Pasta para salvar os arquivos", "");
            if (pasta == null || pasta.isEmpty()) {
                return um("cancelado", true);
            }
            Exportacao.ResultadoLote r = s.exportacao().gerar(eu, s1, competencia, Path.of(pasta), txt, fichasPdf,
                    null, null);
            Map<String, Object> m = um("lote", r.loteId());
            m.put("total", r.total());
            m.put("txt", texto(r.txt()));
            m.put("excel", texto(r.excel()));
            m.put("fichas_pdf", texto(r.fichasPdf()));
            m.put("comprovante", texto(r.comprovante()));
            m.put("demonstrativo", texto(r.demonstrativo()));
            m.put("aviso_remessa", r.avisoRemessa());
            return m;
        });
    }

    private static String texto(Path caminho) {
        return caminho == null ? "" : caminho.toString();
    }

    public Map<String, Object> lotes() {
        return resposta("lotes", () -> um("lotes", s.exportacao().lotes(eu(), LIMITE_LOTES)));
    }

    // ------------------------------------------------------------------ numerações de APAC (estoque por mês)

    public Map<String, Object> numerosResumo(String competencia) {
        return resposta("numeros_resumo", () -> {
            Usuario eu = eu();
            String escolhido = competencia.isEmpty() ? competenciaDeTrabalho() : competencia;
            Map<String, Object> r = um("meses", s.estoque().meses());
            r.put("competencia", escolhido);
            r.put("situacao", s.estoque().situacao(escolhido));
            r.put("pode_importar", eu.reabreFichas());
            return r;
        });
    }

    /** Salva um TXT com os números que sobraram ou que já foram usados no mês (um por linha). */
    public Map<String, Object> numerosBaixar(String competencia, String quais) {
        return resposta("numeros_baixar", () -> {
            gestor();
            List<String> numeros = s.estoque().numerosParaBaixar(competencia, quais);
            String destino = escolher("salvar", "numeros_" + quais + "_" + competencia + ".txt", "Arquivo TXT", "txt");
            if (destino == null || destino.isEmpty()) {
                return um("cancelado", true);
            }
            Path arquivo = Path.of(destino);
            Map<String, Object> r = um("total", Arquivos.salvarLista(numeros, arquivo));
            r.put("arquivo", arquivo.getFileName().toString());
            return r;
        });
    }

    // ------------------------------------------------------------------ usuários, exportação, auditoria

    public Map<String, Object> usuarios() {
        return resposta("usuarios", () -> {
            Usuario eu = admin();
            return um("usuarios", s.usuarios().listar(s.usuarios().oculto(eu.login())));
        });
    }

    public Map<String, Object> criarUsuario(String login, String nome, String senha, String perfil, String setor) {
        return resposta("criar_usuario", () -> {
            Usuario eu = admin();
            s.usuarios().criar(login, nome, senha, perfil, setor, eu.login());
            return Map.of();
        });
    }

    public Map<String, Object> ativarUsuario(String login, boolean ativo) {
        return resposta("ativar_usuario", () -> {
            Usuario eu = admin();
            s.usuarios().definirAtivo(login, ativo, eu.login());
            return Map.of();
        });
    }

    public Map<String, Object> redefinirSenha(String login, String nova) {
        return resposta("redefinir_senha", () -> {
            Usuario eu = admin();
            s.usuarios().redefinirSenha(login, nova, eu.login());
            return Map.of();
        });
    }

    public Map<String, Object> exportarPacientesExcel() {
        return resposta("exportar_pacientes_excel", () -> {
            Usuario eu = admin();
            String pasta = escolher("pasta", "", "Pasta para salvar o Excel de pacientes", "");
            if (pasta == null || pasta.isEmpty()) {
                return um("cancelado", true);
            }
            List<Map<String, Object>> linhas = s.escrita().jdbc().sql("SELECT * FROM paciente ORDER BY nome").query()
                    .listOfRows();
            LocalDateTime agora = s.relogio().get();
            Path destino = Path.of(pasta).resolve("Pacientes_" + CARIMBO_ARQUIVO.format(agora) + ".xlsx");
            gravarPacientes(linhas, destino);
            int total = linhas.size();
            s.escrita().rodar(jdbc -> Auditoria.registrar(jdbc, s.relogio().get(), eu.login(), "paciente", "todos",
                    "exportar", null, Map.of("total", total)));
            Map<String, Object> r = um("arquivo", destino.toString());
            r.put("total", total);
            return r;
        });
    }

    /** O {@code DataFrame.to_excel(index=False)} sem as colunas de busca ({@code nome_norm}, {@code mae_norm}). */
    static void gravarPacientes(List<Map<String, Object>> linhas, Path destino) throws IOException {
        List<String> colunas = new ArrayList<>();
        if (!linhas.isEmpty()) {
            linhas.get(0).keySet().stream().filter(c -> !c.equals("nome_norm") && !c.equals("mae_norm"))
                    .forEach(colunas::add);
        }
        try (XSSFWorkbook livro = new XSSFWorkbook(); OutputStream saida = Files.newOutputStream(destino)) {
            XSSFSheet folha = livro.createSheet("Sheet1");
            if (!colunas.isEmpty()) {
                Row cab = folha.createRow(0);
                for (int c = 0; c < colunas.size(); c++) {
                    cab.createCell(c).setCellValue(colunas.get(c));
                }
            }
            for (int i = 0; i < linhas.size(); i++) {
                Row linha = folha.createRow(i + 1);
                for (int c = 0; c < colunas.size(); c++) {
                    Object v = linhas.get(i).get(colunas.get(c));
                    if (v instanceof Number n) {
                        linha.createCell(c).setCellValue(n.doubleValue());
                    } else if (v != null) {
                        linha.createCell(c).setCellValue(v.toString());
                    }
                }
            }
            livro.write(saida);
        }
    }

    public Map<String, Object> auditoria(int limite) {
        return resposta("auditoria", () -> {
            gestor();
            return um("eventos", Auditoria.ultimos(s.escrita().jdbc(), Math.min(limite, 1000), null));
        });
    }

    /** Tela inicial: fichas por estado, comparação com o mês anterior, série dos últimos meses, mais usados e atividade. */
    public Map<String, Object> painel() {
        return resposta("painel", () -> {
            Usuario eu = eu();
            String competencia = competenciaDeTrabalho();
            return s.painel().montar(eu, competencia, nomesDoCatalogo(competencia));
        });
    }

    /** O que o master enxerga: o último resumo enviado da competência. O analista ainda vê a prévia do que enviaria. */
    public Map<String, Object> resumoMaster(String competencia) {
        return resposta("resumo_master", () -> {
            Usuario eu = eu();
            List<String> enviadas = s.resumoMaster().competenciasEnviadas();
            String trabalho = competenciaDeTrabalho();
            String escolhida = digitos(competencia);
            if (escolhida.length() != 6) {
                escolhida = eu.somenteTotais() ? (enviadas.isEmpty() ? trabalho : enviadas.get(0)) : trabalho;
            }
            Map<String, Object> saida = um("competencia", escolhida);
            // o digitador não vê totais de outros setores (decisão do responsável; o Python mostrava tudo)
            boolean veTudo = eu.somenteTotais() || eu.veTodosOsSetores();
            saida.put("enviado", veTudo ? s.resumoMaster().ultimo(escolhida).orElse(null) : null);
            List<Map<String, Object>> competencias = new ArrayList<>();
            for (String c : enviadas) {
                Map<String, Object> m = um("competencia", c);
                m.put("rotulo", Painel.rotuloDoMes(c));
                competencias.add(m);
            }
            saida.put("competencias", competencias);
            if (!eu.somenteTotais() && eu.veTodosOsSetores()) {
                saida.put("previa", s.resumoMaster().montar(escolhida, nomesDoCatalogo(escolhida)));
                saida.put("envios", s.resumoMaster().envios(LIMITE_ENVIOS));
            }
            return saida;
        });
    }

    public Map<String, Object> enviarResumoMaster(String competencia) {
        return resposta("enviar_resumo_master", () -> {
            Usuario eu = gestor();
            String escolhida = digitos(competencia);
            if (escolhida.length() != 6) {
                escolhida = competenciaDeTrabalho();
            }
            return um("resumo", s.resumoMaster().enviar(eu, escolhida, nomesDoCatalogo(escolhida)));
        });
    }
}
