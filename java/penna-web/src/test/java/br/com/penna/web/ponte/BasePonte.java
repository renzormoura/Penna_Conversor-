package br.com.penna.web.ponte;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.numeracao.Controle;
import br.com.penna.nucleo.prontuarios.Prontuarios;
import br.com.penna.nucleo.referencia.Tabelas;
import br.com.penna.nucleo.remessa.Estabelecimento;
import br.com.penna.nucleo.remessa.Referencias;
import br.com.penna.nucleo.servicos.Ambiente;
import br.com.penna.nucleo.validacao.Contexto;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.dados.PostgresDeTeste;
import br.com.penna.web.servicos.Catalogo;
import br.com.penna.web.servicos.Cids;
import br.com.penna.web.servicos.Estoque;
import br.com.penna.web.servicos.Exportacao;
import br.com.penna.web.servicos.Fichas;
import br.com.penna.web.servicos.Importador;
import br.com.penna.web.servicos.ImportadorBanco;
import br.com.penna.web.servicos.ImportadorProfissionais;
import br.com.penna.web.servicos.Pacientes;
import br.com.penna.web.servicos.Painel;
import br.com.penna.web.servicos.Profissionais;
import br.com.penna.web.servicos.ResumoMaster;
import br.com.penna.web.servicos.Usuarios;
import br.com.penna.web.servicos.Validacao;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

/**
 * O cenário dos testes da ponte ({@code tests_ficha/base.py} e {@code test_web.py}): banco novo, usuários dos quatro
 * perfis, 100 números de OCI em junho de 2026, um profissional, um SIGTAP pequeno e inventado e o ambiente do núcleo
 * com o config de exemplo. Tudo inventado (nenhum CPF, nome ou CNES real).
 */
abstract class BasePonte {

    static final String COMPETENCIA = "202606";
    static final LocalDateTime AGORA = LocalDateTime.of(2026, 6, 20, 10, 0, 0);
    static final String SENHA = "senha-segura-1";
    private static final AtomicInteger CONTADOR = new AtomicInteger();

    @TempDir
    Path temp;

    Escrita escrita;
    ServicosDaPonte servicos;
    Map<String, List<Double>> errosDeLogin;
    /** O relógio monotônico de mentira (segundos), para a trava de login. */
    final double[] relogioMonotonico = {1000.0};
    /** O que o download do SIGTAP devolve. */
    Function<String, Optional<Path>> baixarSigtap = c -> Optional.empty();
    Set<String> sigtapEmCache = Set.of();
    int profissionalId;

    static Path raiz() {
        Path r = Path.of("").toAbsolutePath();
        while (!Files.isDirectory(r.resolve("paridade"))) {
            r = r.getParent();
        }
        return r;
    }

    @BeforeEach
    void montarCenario() throws IOException {
        Path raiz = raiz();
        escrita = new Escrita(PostgresDeTeste.novoBanco());
        Usuarios usuarios = new Usuarios(escrita, () -> AGORA);
        Pacientes pacientes = new Pacientes(escrita, () -> AGORA);
        Estoque estoque = new Estoque(escrita, () -> AGORA);
        Profissionais profissionais = new Profissionais(escrita, () -> AGORA);
        br.com.penna.web.servicos.Configuracao configuracao = new br.com.penna.web.servicos.Configuracao(escrita,
                () -> AGORA);
        Configuracao config = Configuracao.ler(raiz.resolve("penna_config.example.json"));
        Contexto.Bases bases = new Contexto.Bases(Set.of("26700000", "01001000"), Map.of(), Map.of(), Map.of(),
                Set.of(), null, List.of(), Map.of(), Set.of());
        Path dadosSia = raiz.resolve("dados").resolve("bases_sia");
        Tabelas tabelas = Tabelas.naPasta(dadosSia);
        Contexto.Fontes fontes = new Contexto.Fontes(tabelas, null, dadosSia, temp.resolve("sem-instalacao-antiga"),
                Set::of);
        Function<String, Contexto.Opcoes> opcoes = s -> new Contexto.Opcoes(bases, fontes, config, true, false);
        Validacao validacao = new Validacao(opcoes, Set::of);
        Fichas fichas = new Fichas(escrita, () -> AGORA, pacientes, profissionais, configuracao, estoque, validacao);
        Estabelecimento est = new Estabelecimento("ESTABELECIMENTO EXEMPLO", "EXEMPLO", "12345678000195",
                "SECRETARIA MUNICIPAL DE SAUDE EXEMPLO", "M", "1234567");
        Path controle = temp.resolve("controle").resolve(Controle.ARQUIVO);
        Files.createDirectories(controle.getParent());
        Ambiente ambiente = new Ambiente(config, est, Referencias.ler(tabelas), opcoes, () -> sigtapEmCache,
                () -> Controle.ler(controle), temp.resolve("remessas"), () -> AGORA, () -> {
                    throw new AssertionError("os testes da ponte não geram o PDF das fichas");
                });
        Exportacao exportacao = new Exportacao(escrita, () -> AGORA, validacao, estoque, () -> ambiente);
        Painel painel = new Painel(escrita, estoque, fichas, pacientes, profissionais, usuarios);
        Path cacheCids = temp.resolve("cids");
        Files.createDirectories(cacheCids);
        servicos = new ServicosDaPonte(escrita, () -> AGORA, usuarios, pacientes, profissionais, estoque, fichas,
                exportacao, new Importador(escrita, pacientes, () -> AGORA),
                new ImportadorBanco(escrita, pacientes, () -> AGORA),
                new ImportadorProfissionais(escrita, profissionais, () -> AGORA), painel,
                new ResumoMaster(escrita, () -> AGORA, estoque, painel), configuracao, new Cids(cacheCids, List::of),
                ServicosDaPonte.memorizado(c -> catalogo()), () -> ambiente, c -> baixarSigtap.apply(c), () -> { },
                () -> {
                    try {
                        return Prontuarios.carregarModelo(raiz.resolve("dados").resolve(Prontuarios.NOME_MODELO));
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
        errosDeLogin = new ConcurrentHashMap<>();
        usuarios.criar("adm", "Administrador", SENHA, "administrador", "", "sistema");
        usuarios.criar("ana", "Ana", SENHA, "digitador", "FATURAMENTO", "adm");
        usuarios.criar("bia", "Bia", SENHA, "digitador", "SAMU", "adm");
        usuarios.criar("ceci", "Ceci", SENHA, "analista", "", "adm");
        usuarios.criar("mas", "Master", SENHA, "master", "", "adm");
        List<String> numeros = new ArrayList<>();
        for (int s = 1; s <= 100; s++) {
            numeros.add(numero("7", s, COMPETENCIA));
        }
        Path lista = temp.resolve("APAC OCI - " + COMPETENCIA + ".txt");
        Files.writeString(lista, textoDaSecretaria("APAC OCI", COMPETENCIA, numeros));
        estoque.importar("adm", List.of(Map.of("caminho", lista.toString())));
        Map<String, Object> prof = new HashMap<>();
        prof.put("nome", "Dr Teste");
        prof.put("cbo", "225265");
        prof.put("cnes", "1234567");
        profissionalId = profissionais.salvar(prof, "adm", null);
    }

    /** Um SIGTAP pequeno e inventado (o real não está no repositório). */
    static Catalogo catalogo() {
        Map<String, Map<String, String>> bruto = new LinkedHashMap<>();
        bruto.put("090501003", pa("090501003", "5", "OCI AVALIACAO INICIAL EM OFTALMOLOGIA", "S", "N"));
        bruto.put("090501004", pa("090501004", "3", "OCI ESTRABISMO", "S", "N"));
        bruto.put("030101007", pa("030101007", "2", "CONSULTA MEDICA ESPECIALIZADA", "N", "S"));
        bruto.put("021106002", pa("021106002", "0", "BIOMICROSCOPIA DE FUNDO DE OLHO", "N", "S"));
        Map<String, String> secundarios = new LinkedHashMap<>();
        secundarios.put("030101007", "1");
        secundarios.put("021106002", "1");
        return Catalogo.deRegistros(bruto, Map.of("090501003", secundarios), COMPETENCIA);
    }

    private static Map<String, String> pa(String id9, String dv, String nome, String princ, String secun) {
        Map<String, String> r = new LinkedHashMap<>();
        r.put("PA_ID", id9);
        r.put("PA_DV", dv);
        r.put("PA_DC", nome);
        r.put("PA_PRINC", princ);
        r.put("PA_SECUN", secun);
        r.put("PA_SECOBRI", "N");
        r.put("PA_EXIGCBO", "N");
        r.put("PA_QTDMAX", "1");
        r.put("PA_SEXO", "");
        r.put("PA_IDADEMN", "");
        r.put("PA_IDADEMX", "");
        return r;
    }

    // ---------------------------------------------------------------- números e pessoas inventados

    static String numero(String quinto, int sequencia, String mes) {
        String base = "33" + mes.substring(2, 4) + quinto + String.format("%07d", sequencia);
        return base + (Long.parseLong(base) % 11) % 10;
    }

    static String textoDaSecretaria(String titulo, String mes, List<String> numeros) {
        StringBuilder sb = new StringBuilder("\"Distribuição de " + titulo + " (Competência: " + mes.substring(4) + "/"
                + mes.substring(0, 4) + " - Quantidade: " + numeros.size() + ")\"\n");
        sb.append("Município: Cidade Inventada(0000000)\"\n\n");
        for (int i = 0; i < numeros.size(); i += 4) {
            List<String> parte = numeros.subList(i, Math.min(i + 4, numeros.size()));
            sb.append('"').append(String.join(" | ", parte.stream().map(n -> n.substring(0, 12) + "-" + n.charAt(12))
                    .toList())).append("\"\n");
        }
        return sb.toString();
    }

    /** CPF válido a partir de 9 dígitos (calcula os dois verificadores). */
    static String cpf(String base9) {
        int[] d = new int[11];
        for (int i = 0; i < 9; i++) {
            d[i] = base9.charAt(i) - '0';
        }
        for (int tamanho = 9; tamanho <= 10; tamanho++) {
            int soma = 0;
            for (int i = 0; i < tamanho; i++) {
                soma += d[i] * (tamanho + 1 - i);
            }
            d[tamanho] = (soma * 10 % 11) % 10;
        }
        StringBuilder sb = new StringBuilder();
        for (int x : d) {
            sb.append(x);
        }
        return sb.toString();
    }

    /** Paciente de mentira, com CPF único e válido a cada chamada. */
    static Map<String, Object> paciente(String nome) {
        int n = CONTADOR.incrementAndGet();
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("cpf", cpf(String.format("%09d", 200000000 + n)));
        d.put("cns", "");
        d.put("nome", nome);
        d.put("mae", "JOANA DE ALMEIDA");
        d.put("nascimento", "19800101");
        d.put("sexo", "F");
        d.put("raca", "03");
        d.put("nacionalidade", "10");
        d.put("cep", "26700000");
        d.put("logradouro", "RUA DAS FLORES");
        d.put("cod_logradouro", "081");
        d.put("numero", "100");
        d.put("bairro", "CENTRO");
        d.put("municipio_ibge", "330280");
        d.put("municipio_nome", "CIDADE INVENTADA");
        d.put("telefone", "24999990000");
        return d;
    }

    Map<String, Object> entrada(Object pacienteId) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("paciente_id", pacienteId);
        e.put("procedimento", "0905010035");
        e.put("data", "20260610");
        e.put("competencia", COMPETENCIA);
        e.put("profissional_id", profissionalId);
        List<Object> sec = new ArrayList<>();
        for (String c : List.of("0301010072", "0211060020", "0211060029")) {
            sec.add(new LinkedHashMap<>(Map.of("codigo", c, "quantidade", 1, "marcado", true)));
        }
        e.put("secundarios", sec);
        return e;
    }

    // ---------------------------------------------------------------- a ponte

    PonteWeb novaPonte(String pasta, boolean permitirPrimeiroAcesso) {
        return new PonteWeb(servicos, temp.resolve("sessoes").resolve(pasta), errosDeLogin, permitirPrimeiroAcesso,
                () -> relogioMonotonico[0]);
    }

    /** Uma ponte com o usuário já dentro. */
    PonteWeb entrar(String login) {
        PonteWeb p = novaPonte(login + "-" + CONTADOR.incrementAndGet(), false);
        assertThat(p.chamar("entrar", List.of(login, SENHA))).containsEntry("ok", true);
        return p;
    }

    static Map<String, Object> chamar(PonteDaSessao p, String metodo, Object... args) {
        return p.chamar(metodo, new ArrayList<>(Arrays.asList(args)));
    }

    static String enviar(PonteDaSessao p, String nome, byte[] conteudo) throws IOException {
        Map<String, Object> r = p.receber(nome, new ByteArrayInputStream(conteudo), 50L * 1024 * 1024);
        return (String) r.get("codigo");
    }

    static String enviar(PonteDaSessao p, String nome, String conteudo) throws IOException {
        return enviar(p, nome, conteudo.getBytes(StandardCharsets.UTF_8));
    }

    @SuppressWarnings("unchecked")
    <T> T pegar(Map<String, Object> m, String chave) {
        return (T) m.get(chave);
    }
}
