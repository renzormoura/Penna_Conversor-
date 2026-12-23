package br.com.penna.web.atendimento.servicos;

import br.com.penna.web.atendimento.dados.BpaRepo;
import br.com.penna.web.atendimento.dados.CnesRepo;
import br.com.penna.web.atendimento.dados.Escopo;
import br.com.penna.web.atendimento.dados.LancamentosRepo;
import br.com.penna.web.atendimento.dados.LancamentosRepo.Lancamento;
import br.com.penna.web.atendimento.dados.NaoEncontrado;
import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.servicos.ErroUsuario;
import br.com.penna.web.servicos.Usuarios;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/** A digitação do BPA (individualizado e consolidado), a importação de remessas e a base do CNES. */
public final class LancamentosServico {

    private static final DateTimeFormatter AAAAMM = DateTimeFormatter.ofPattern("yyyyMM");

    /** Campos só de números: tamanho máximo e nome para a mensagem. */
    private static final Map<String, Object[]> NUMEROS = Map.ofEntries(Map.entry("cnes", new Object[] {7, "CNES"}),
            Map.entry("procedimento", new Object[] {10, "Procedimento"}), Map.entry("cbo", new Object[] {6, "CBO"}),
            Map.entry("quantidade", new Object[] {6, "Quantidade"}), Map.entry("idade", new Object[] {3, "Idade"}),
            Map.entry("prof_cns", new Object[] {15, "Cartão SUS do profissional"}), Map.entry("servico", new Object[] {3, "Serviço"}),
            Map.entry("classificacao", new Object[] {3, "Classificação"}), Map.entry("carater", new Object[] {2, "Caráter"}),
            Map.entry("autorizacao", new Object[] {13, "Número de autorização"}), Map.entry("ine", new Object[] {10, "Equipe (INE)"}),
            Map.entry("cnpj", new Object[] {14, "CNPJ"}), Map.entry("cpf", new Object[] {11, "CPF"}),
            Map.entry("cns", new Object[] {15, "Cartão SUS"}), Map.entry("nacionalidade", new Object[] {3, "Nacionalidade"}),
            Map.entry("raca", new Object[] {2, "Raça/cor"}), Map.entry("cep", new Object[] {8, "CEP"}),
            Map.entry("cod_logradouro", new Object[] {3, "Tipo de via"}), Map.entry("municipio_ibge", new Object[] {7, "Município"}),
            Map.entry("telefone", new Object[] {11, "Telefone"}));
    private static final int TEXTO_MAXIMO = 150;
    private static final int LISTA_DE_REPETIDOS = 200;

    /** O que aconteceu numa importação. {@code repetidos}: linhas que já existiam (e se entraram mesmo assim). */
    public record Importado(int linhas, int gravadas, Set<String> meses, List<LeitorBpa.Linha> repetidos, int totalRepetidos,
            boolean incluiuRepetidos, int foraDoPrazo, List<String> avisos) {
    }

    private final Escrita escrita;
    private final LancamentosRepo repo;
    private final BpaRepo bpa;
    private final CnesRepo cnes;
    private final BpaServico conferencia;
    private final Usuarios usuarios;
    private final Supplier<LocalDateTime> relogio;

    public LancamentosServico(Escrita escrita, LancamentosRepo repo, BpaRepo bpa, CnesRepo cnes, BpaServico conferencia,
            Usuarios usuarios, Supplier<LocalDateTime> relogio) {
        this.escrita = escrita;
        this.repo = repo;
        this.bpa = bpa;
        this.cnes = cnes;
        this.conferencia = conferencia;
        this.usuarios = usuarios;
        this.relogio = relogio;
    }

    // ------------------------------------------------------------------ digitação

    /**
     * Limpa o que veio da tela ou do arquivo. Como no BPA-Mag, dado que falta ou não combina não impede gravar (a
     * conferência mostra); só é erro o que não cabe no campo.
     */
    static Map<String, String> normalizar(Map<String, String> f) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String campo : LancamentosRepo.CAMPOS) {
            String v = f.getOrDefault(campo, "").strip().replaceAll("\\s+", " ");
            Object[] numero = NUMEROS.get(campo);
            if (numero != null) {
                String d = Documentos.soDigitos(v);
                if (!v.isEmpty() && d.isEmpty() || d.length() > (int) numero[0]) {
                    throw new ErroUsuario(numero[1] + ": são até " + numero[0] + " números.");
                }
                v = d;
            } else if (v.length() > TEXTO_MAXIMO) {
                v = v.substring(0, TEXTO_MAXIMO);
            }
            m.put(campo, v);
        }
        boolean individual = !"C".equals(m.get("instrumento"));
        m.put("instrumento", individual ? "I" : "C");
        for (String data : List.of("dia", "nascimento")) {
            if (Producao.data(m.get(data)) == null) {
                m.put(data, "");
            }
        }
        m.put("competencia", individual && !m.get("dia").isEmpty() ? m.get("dia").substring(0, 7).replace("-", "")
                : Documentos.soDigitos(m.get("competencia")));
        if (!m.get("competencia").matches("\\d{4}(0[1-9]|1[0-2])")) {
            throw new ErroUsuario("Informe o mês do atendimento.");
        }
        m.put("cid", m.get("cid").replace(".", "").toUpperCase(Locale.ROOT));
        if (m.get("cid").length() > 4) {
            throw new ErroUsuario("CID inválido (exemplo: M54.5).");
        }
        m.put("etnia", m.get("etnia").toUpperCase(Locale.ROOT));
        if (!m.get("etnia").matches("[0-9]{0,4}|[A-Z][0-9]{3}")) {
            throw new ErroUsuario("Etnia: é um código de 4 posições.");
        }
        m.put("sexo", Producao.sexo(m.get("sexo").toUpperCase(Locale.ROOT)));
        for (String sn : List.of("situacao_rua", "sem_cpf")) {
            m.put(sn, m.get(sn).matches("[SN]") ? m.get(sn) : "");
        }
        zeros(m, "raca", 2);
        zeros(m, "carater", 2);
        zeros(m, "nacionalidade", 3);
        zeros(m, "cod_logradouro", 3);
        zeros(m, "servico", 3);
        zeros(m, "classificacao", 3);
        m.put("quantidade", m.get("quantidade").replaceFirst("^0+(?=\\d)", ""));
        if (!individual) {
            for (String campo : LancamentosRepo.CAMPOS) {
                if (!List.of("instrumento", "competencia", "cnes", "procedimento", "cbo", "quantidade", "idade").contains(campo)) {
                    m.put(campo, "");
                }
            }
        } else {
            m.put("idade", "");
        }
        return m;
    }

    private static void zeros(Map<String, String> m, String campo, int tamanho) {
        m.put(campo, BpaServico.zeros(m.get(campo), tamanho));
    }

    /** Grava uma linha nova ({@code id} nulo) ou regrava; devolve o id. */
    public int gravar(Acesso acesso, Escopo escopo, Integer id, Map<String, String> f) {
        Map<String, String> m = normalizar(f);
        return escrita.executar(jdbc -> {
            if (id == null) {
                return repo.criar(escopo, m, "", "", acesso.usuarioId(), relogio.get());
            }
            if (!repo.alterar(escopo, id, m)) {
                throw repo.porId(escopo, id).isPresent()
                        ? new ErroUsuario("Esta linha já está em um arquivo: desfaça o arquivo para corrigir.")
                        : new NaoEncontrado("Linha do BPA");
            }
            return id;
        });
    }

    public Lancamento obter(Escopo escopo, int id) {
        return repo.porId(escopo, id).orElseThrow(() -> new NaoEncontrado("Linha do BPA"));
    }

    /** O que falta nesta linha, sem olhar o resto do mês. */
    public List<String> pendencias(Lancamento l) {
        return conferencia.pendencias(Producao.de(l));
    }

    public int excluir(Acesso acesso, Escopo escopo, Collection<Integer> ids) {
        return escrita.executar(jdbc -> {
            int n = repo.excluir(escopo, ids);
            Auditoria.registrar(jdbc, relogio.get(), usuarios.loginDe(acesso.usuarioId()), "bpa", escopo.exigirSetor(),
                    "excluir linhas digitadas", null, n + " linha(s)");
            return n;
        });
    }

    // ------------------------------------------------------------------ completar sozinho

    /** O paciente de um documento inteiro: a última digitação dele e, no que faltar, o banco de pacientes do Penna. */
    public Map<String, String> paciente(Escopo escopo, String cpf, String cns) {
        Map<String, String> m = new HashMap<>(repo.ultimoPaciente(escopo, cpf, cns));
        Map<String, String> banco = new HashMap<>(bpa.doBanco(escopo, cpf, cns));
        if (banco.containsKey("data_nascimento")) {
            banco.put("nascimento", banco.get("data_nascimento"));
        }
        if (banco.containsKey("endereco")) {
            String[] rua = Producao.ruaENumero(banco.get("endereco"));
            banco.put("endereco", rua[0]);
            banco.put("numero", rua[1]);
        }
        banco.computeIfPresent("sexo", (k, v) -> Producao.sexo(v));
        banco.computeIfPresent("raca", (k, v) -> BpaServico.zeros(v, 2));
        banco.keySet().retainAll(LancamentosRepo.DO_PACIENTE);
        banco.forEach(m::putIfAbsent);
        return m;
    }

    /** Nome e CBO de um profissional: a base do CNES e, sem ela, a última digitação. */
    public Map<String, String> profissional(Escopo escopo, String cns, String unidade) {
        Map<String, String> m = cnes.profissional(cns, unidade);
        return m.isEmpty() ? repo.ultimoProfissional(escopo, cns) : m;
    }

    // ------------------------------------------------------------------ importação

    /** As chaves do que o setor já tem no mês (da agenda e digitado), para não faturar duas vezes. */
    private Set<String> existentes(Escopo escopo, String competencia) {
        Set<String> s = new HashSet<>();
        for (Producao p : conferencia.producao(escopo, YearMonth.parse(competencia, AAAAMM))) {
            s.add(p.individual() ? p.chave() : null);
        }
        for (Lancamento l : repo.doMes(escopo, competencia)) {
            s.add(l.folhaOrigem() + "|" + Producao.de(l).chave());
        }
        return s;
    }

    /**
     * Traz para a digitação as linhas de uma remessa. O que já existe (mesmo paciente, dia, procedimento e profissional; no
     * consolidado, a mesma folha e linha) fica de fora, a não ser que se peça para incluir.
     */
    public Importado importar(Acesso acesso, Escopo escopo, String nomeDoArquivo, byte[] arquivo, boolean incluirRepetidos) {
        LeitorBpa.Lido lido = LeitorBpa.ler(arquivo);
        String nome = nomeDoArquivo == null || nomeDoArquivo.isBlank() ? "arquivo" : nomeDoArquivo.replaceAll(".*[/\\\\]", "").strip();
        String origem = nome.length() > 60 ? nome.substring(0, 60) : nome;
        String limite = YearMonth.from(relogio.get()).minusMonths(BpaServico.MESES_PARA_APRESENTAR + 1L).format(AAAAMM);
        return escrita.executar(jdbc -> {
            Map<String, Set<String>> jaTem = new HashMap<>();
            Map<String, String> nomes = new HashMap<>();
            Set<String> meses = new java.util.TreeSet<>();
            List<LeitorBpa.Linha> repetidos = new ArrayList<>();
            int total = 0;
            int gravadas = 0;
            int velhas = 0;
            LocalDateTime agora = relogio.get();
            for (LeitorBpa.Linha l : lido.linhas()) {
                Map<String, String> m;
                try {
                    m = normalizar(l.campos());
                } catch (ErroUsuario e) {
                    throw new ErroUsuario("Folha " + l.folha() + ", linha " + l.sequencia() + ": " + e.getMessage()
                            + " Nada foi importado.");
                }
                m.put("competencia", l.campos().get("competencia"));   // a do arquivo, mesmo que o dia seja de outro mês
                if (!m.get("competencia").matches("\\d{4}(0[1-9]|1[0-2])")) {
                    throw new ErroUsuario("Folha " + l.folha() + ", linha " + l.sequencia() + ": mês inválido. Nada foi importado.");
                }
                if (m.get("competencia").compareTo(limite) < 0) {
                    velhas++;
                    continue;
                }
                // o arquivo não traz o nome do profissional
                if (!m.get("prof_cns").isEmpty()) {
                    m.put("prof_nome", nomes.computeIfAbsent(m.get("prof_cns"),
                            c -> profissional(escopo, c, m.get("cnes")).getOrDefault("prof_nome", "")));
                }
                String folha = String.format("%03d-%02d", l.folha(), l.sequencia());
                String chave = new Producao(null, null, null, "", "", origem, null, "", m).chave();
                boolean repetido = jaTem.computeIfAbsent(m.get("competencia"), c -> existentes(escopo, c))
                        .contains("C".equals(m.get("instrumento")) ? folha + "|" + chave : chave);
                if (repetido) {
                    total++;
                    if (repetidos.size() < LISTA_DE_REPETIDOS) {
                        repetidos.add(l);
                    }
                    if (!incluirRepetidos) {
                        continue;
                    }
                }
                if ("I".equals(m.get("instrumento"))) {
                    jaTem.get(m.get("competencia")).add(chave);   // repetida dentro do próprio arquivo: vale a primeira
                }
                repo.criar(escopo, m, origem, folha, acesso.usuarioId(), agora);
                meses.add(m.get("competencia"));
                gravadas++;
            }
            Auditoria.registrar(jdbc, agora, usuarios.loginDe(acesso.usuarioId()), "bpa", escopo.exigirSetor(), "importar remessa",
                    null, gravadas + " de " + lido.linhas().size() + " linha(s)");
            return new Importado(lido.linhas().size(), gravadas, meses, repetidos, total, incluirRepetidos, velhas, lido.avisos());
        });
    }

    /** Troca a base do CNES pela dos arquivos LFCES; arquivo ruim não mexe na que existe. */
    public CnesRepo.Base importarCnes(Acesso acesso, Escopo escopo, Map<String, byte[]> arquivos) {
        CnesRepo.Base base = BaseCnes.ler(arquivos);
        escrita.rodar(jdbc -> {
            cnes.substituir(base, acesso.usuarioId(), relogio.get());
            Auditoria.registrar(jdbc, relogio.get(), usuarios.loginDe(acesso.usuarioId()), "bpa", 0, "importar CNES", null,
                    base.unidades().size() + " unidades, " + base.profissionais().size() + " vínculos");
        });
        return base;
    }
}
