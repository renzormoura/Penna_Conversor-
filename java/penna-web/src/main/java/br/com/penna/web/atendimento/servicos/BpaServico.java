package br.com.penna.web.atendimento.servicos;

import br.com.penna.web.atendimento.dados.BpaRepo;
import br.com.penna.web.atendimento.dados.BpaRepo.Atendido;
import br.com.penna.web.atendimento.dados.BpaRepo.NovaRemessa;
import br.com.penna.web.atendimento.dados.BpaRepo.Orgao;
import br.com.penna.web.atendimento.dados.BpaRepo.Origem;
import br.com.penna.web.atendimento.dados.CnesRepo;
import br.com.penna.web.atendimento.dados.Escopo;
import br.com.penna.web.atendimento.dados.LancamentosRepo;
import br.com.penna.web.atendimento.dados.NaoEncontrado;
import br.com.penna.web.atendimento.dados.RecebidosRepo;
import br.com.penna.web.atendimento.servicos.TabelaSigtap.Procedimento;
import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.servicos.ErroUsuario;
import br.com.penna.web.servicos.Usuarios;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * O BPA de um setor no lugar do BPA-Mag: junta os "Atendido" da agenda com o que foi digitado ou importado, confere tudo
 * contra a tabela do SUS da competência, gera o arquivo com o que está pronto e guarda a remessa. O que tem pendência fica
 * de fora e entra numa remessa seguinte.
 */
public final class BpaServico {

    private static final DateTimeFormatter AAAAMM = DateTimeFormatter.ofPattern("yyyyMM");
    /** Produção pode ser apresentada na competência dela e nas três seguintes. */
    static final int MESES_PARA_APRESENTAR = 3;
    private static final int IDADE_MAXIMA = 130;
    private static final long QUANTIDADE_MAXIMA = 999_999;

    /** Uma produção, o que impede (vazio = pronta) e o que só merece atenção. */
    public record Item(Producao p, List<String> pendencias, List<String> alertas) {
        public boolean pronto() {
            return pendencias.isEmpty();
        }
    }

    /**
     * O retrato do mês. {@code itens}: o que ainda não foi em arquivo; {@code faturados}: o que já foi;
     * {@code impedimentos}: o que falta no setor inteiro; {@code avisos}: não impedem.
     */
    public record Conferencia(List<Item> itens, List<Producao> faturados, List<String> impedimentos, List<String> avisos,
            String sigtap) {
        public List<Item> prontos() {
            return itens.stream().filter(Item::pronto).toList();
        }

        public List<Item> pendentes() {
            return itens.stream().filter(i -> !i.pronto()).toList();
        }

        public boolean podeGerar() {
            return impedimentos.isEmpty() && !prontos().isEmpty();
        }
    }

    private final Escrita escrita;
    private final BpaRepo repo;
    private final LancamentosRepo lancamentos;
    private final CnesRepo cnes;
    private final Function<String, Optional<TabelaSigtap>> tabelas;
    private final Usuarios usuarios;
    private final Supplier<LocalDateTime> relogio;
    private final Supplier<LocalDate> hoje;

    /** @param tabelas a tabela do SUS a usar na competência AAAAMM (vazia se não há nenhuma no servidor) */
    public BpaServico(Escrita escrita, BpaRepo repo, LancamentosRepo lancamentos, CnesRepo cnes,
            Function<String, Optional<TabelaSigtap>> tabelas, Usuarios usuarios, Supplier<LocalDateTime> relogio,
            Supplier<LocalDate> hoje) {
        this.escrita = escrita;
        this.repo = repo;
        this.lancamentos = lancamentos;
        this.cnes = cnes;
        this.tabelas = tabelas;
        this.usuarios = usuarios;
        this.relogio = relogio;
        this.hoje = hoje;
    }

    // ------------------------------------------------------------------ conferência

    /** Tudo que o setor produziu na competência, da agenda e digitado, tenha ido em arquivo ou não. */
    List<Producao> producao(Escopo escopo, YearMonth mes) {
        String competencia = mes.format(AAAAMM);
        TabelaSigtap tabela = tabelas.apply(competencia).orElse(null);
        List<Producao> l = new ArrayList<>();
        LocalDate de = mes.atDay(1).isBefore(RecebidosRepo.DATA_DE_CORTE) ? RecebidosRepo.DATA_DE_CORTE : mes.atDay(1);
        LocalDate ate = mes.plusMonths(1).atDay(1);
        if (de.isBefore(ate)) {
            String doSetor = repo.cnes(escopo);
            for (Atendido a : repo.atendidos(escopo, de, ate)) {
                l.add(Producao.de(a, doSetor, competencia, tabela));
            }
        }
        lancamentos.doMes(escopo, competencia).forEach(x -> l.add(Producao.de(x)));
        return l;
    }

    public Conferencia conferir(Escopo escopo, YearMonth mes) {
        String competencia = mes.format(AAAAMM);
        List<String> impedimentos = new ArrayList<>();
        List<String> avisos = new ArrayList<>();
        List<Producao> tudo = producao(escopo, mes);
        List<Producao> faturados = tudo.stream().filter(p -> p.remessaId() != null).toList();
        List<Producao> novos = tudo.stream().filter(p -> p.remessaId() == null).toList();
        if (novos.stream().anyMatch(Producao::daAgenda) && !repo.cnes(escopo).matches("\\d{7}")) {
            impedimentos.add("Falta o CNES do setor.");
        }
        Orgao o = repo.orgao(escopo);
        if (o.nome().isEmpty() || o.sigla().isEmpty() || o.cnpj().isEmpty() || o.destino().isEmpty()) {
            impedimentos.add("Faltam os dados do órgão que envia o arquivo.");
        }
        TabelaSigtap tabela = tabelas.apply(competencia).orElse(null);
        if (tabela == null) {
            impedimentos.add("O servidor não tem a tabela do SUS (SIGTAP): baixe a tabela do mês antes de conferir.");
        } else if (!tabela.competencia().equals(competencia)) {
            avisos.add("Conferido com a tabela do SUS de " + rotulo(tabela.competencia()) + ", porque a de "
                    + rotulo(competencia) + " não está no servidor.");
        }
        CnesRepo.Retrato base = cnes.retrato();
        if (base.vazia()) {
            avisos.add("A base do CNES não foi importada: não conferi se os profissionais e os serviços estão cadastrados nas unidades.");
        }
        Map<String, Integer> usados = new HashMap<>();
        Map<String, String> instrumentos = new HashMap<>();
        for (Producao p : faturados) {
            if (p.individual()) {
                usados.merge(p.paciente() + "|" + p.c("procedimento"), p.quantidade(), Integer::sum);
            }
            instrumentos.put(p.c("cnes") + "|" + p.c("procedimento"), p.c("instrumento"));
        }
        // sem arquivo no mês, se há dos dois tipos vale o individualizado
        for (Producao p : novos) {
            if (p.individual()) {
                instrumentos.putIfAbsent(p.c("cnes") + "|" + p.c("procedimento"), "I");
            }
        }
        Set<String> horarios = new HashSet<>();
        faturados.stream().filter(Producao::daAgenda).forEach(p -> horarios.add(p.horario()));
        List<Item> itens = new ArrayList<>();
        for (Producao p : novos) {
            List<String> falta = pendencias(p, tabela);
            aindaNaoAconteceu(p, falta);
            se(falta, p.daAgenda() && !horarios.add(p.horario()), "Repetido: o paciente já tem um atendimento neste dia e hora");
            Procedimento pr = tabela == null ? null : tabela.procedimento(p.c("procedimento")).orElse(null);
            String usado = instrumentos.get(p.c("cnes") + "|" + p.c("procedimento"));
            if (pr != null && usado != null && !usado.equals(p.c("instrumento")) && !pr.aceitaOsDoisJuntos()) {
                falta.add("Este procedimento já está no BPA " + ("I".equals(usado) ? "individualizado" : "consolidado")
                        + " deste mês nesta unidade: não pode ir nos dois");
            }
            if (falta.isEmpty() && pr != null && p.individual() && pr.maximo() > 0) {
                String quem = p.paciente() + "|" + p.c("procedimento");
                int total = usados.getOrDefault(quem, 0) + p.quantidade();
                if (total > pr.maximo()) {
                    falta.add(PASSA_DO_LIMITE + pr.maximo() + " por paciente no mês");
                } else {
                    usados.put(quem, total);
                }
            }
            itens.add(new Item(p, List.copyOf(falta), alertas(p, pr, base)));
        }
        return new Conferencia(itens, faturados, impedimentos, avisos, tabela == null ? "" : tabela.competencia());
    }

    static final String PASSA_DO_LIMITE = "Passa do limite de ";

    /** O que falta numa produção sozinha (sem olhar o resto do mês), para mostrar logo depois de digitar. */
    public List<String> pendencias(Producao p) {
        List<String> falta = pendencias(p, tabelas.apply(p.c("competencia")).orElse(null));
        aindaNaoAconteceu(p, falta);
        return falta;
    }

    private void aindaNaoAconteceu(Producao p, List<String> falta) {
        se(falta, p.dia() != null && p.dia().isAfter(hoje.get()), "A data do atendimento ainda não chegou");
    }

    public Optional<TabelaSigtap> tabela(YearMonth mes) {
        return tabelas.apply(mes.format(AAAAMM));
    }

    public static String rotulo(String competencia) {
        return competencia.substring(4) + "/" + competencia.substring(0, 4);
    }

    private static void se(List<String> p, boolean falta, String texto) {
        if (falta) {
            p.add(texto);
        }
    }

    /** O que impede esta produção de ir no arquivo: as críticas do BPA-Mag. */
    static List<String> pendencias(Producao x, TabelaSigtap tabela) {
        List<String> p = new ArrayList<>();
        se(p, !x.recusa().isEmpty(), "Recusado pelo SIA: " + x.recusa());
        se(p, !x.daAgenda() && !x.c("cnes").matches("\\d{7}"), "Sem CNES da unidade");
        se(p, x.quantidade() == 0, "Quantidade inválida");
        if (x.individual()) {
            pessoas(x, p);
        }
        String codigo = x.c("procedimento");
        if (codigo.isEmpty()) {
            p.add(x.daAgenda() ? "Tratamento sem procedimento do SUS" : "Sem procedimento");
            return p;
        }
        if (tabela == null) {
            return p;
        }
        Procedimento pr = tabela.procedimento(codigo).orElse(null);
        if (pr == null) {
            p.add("Procedimento " + codigo + " não existe na tabela do SUS");
            return p;
        }
        se(p, pr.tem(TabelaSigtap.SO_NO_SISCAN), "O procedimento só pode ser informado pelo SISCAN");
        if (x.c("cbo").isEmpty()) {
            se(p, !pr.tem(TabelaSigtap.NAO_EXIGE_CBO) && (!x.daAgenda() || !x.individual() || !x.c("prof_nome").isEmpty()),
                    "Profissional sem CBO");
        } else {
            se(p, !pr.aceitaOcupacao(x.c("cbo")), "O CBO do profissional não faz este procedimento");
        }
        if (x.individual()) {
            individual(x, pr, p);
        } else {
            se(p, !pr.aceitaBpaConsolidado(), "O procedimento não aceita BPA consolidado");
            boolean temIdade = x.c("idade").matches("\\d{1,3}") && Integer.parseInt(x.c("idade")) <= IDADE_MAXIMA;
            boolean exige = pr.tem(TabelaSigtap.EXIGE_IDADE_NO_CONSOLIDADO);
            se(p, !temIdade && (exige || !x.c("idade").isEmpty()), exige ? "O procedimento exige a idade" : "Idade inválida");
            if (temIdade && exige) {
                int meses = Integer.parseInt(x.c("idade")) * 12;
                se(p, !pr.aceitaIdade(meses) && !pr.aceitaIdade(meses + 11), "O procedimento não é para esta idade");
            }
        }
        return p;
    }

    /** Quem atendeu e quem foi atendido. */
    private static void pessoas(Producao x, List<String> p) {
        if (x.daAgenda() && x.c("prof_nome").isEmpty()) {
            p.add("Sem profissional na agenda");
        } else {
            se(p, !Documentos.cnsValido(x.c("prof_cns")), "Profissional sem Cartão SUS válido");
        }
        LocalDate dia = x.dia();
        se(p, dia == null, "Sem a data do atendimento");
        se(p, dia != null && !dia.format(AAAAMM).equals(x.c("competencia")), "A data do atendimento é de outro mês");
        se(p, x.c("nome").isEmpty(), "Sem o nome do paciente");
        se(p, !x.c("cpf").isEmpty() && !Documentos.cpfValido(x.c("cpf")), "CPF do paciente inválido");
        se(p, x.c("cpf").isEmpty() && !x.c("cns").isEmpty() && !Documentos.cnsValido(x.c("cns")), "Cartão SUS do paciente inválido");
        se(p, x.nascimento() == null, "Sem data de nascimento");
        se(p, x.nascimento() != null && dia != null && (x.nascimento().isAfter(dia) || x.idade() > IDADE_MAXIMA),
                "A data de nascimento não combina com a do atendimento");
        se(p, !List.of("M", "F", "I").contains(x.c("sexo")), "Sem sexo");
        String raca = zeros(x.c("raca"), 2);
        se(p, !DominiosSus.lista("raca").containsKey(raca), "Sem raça/cor");
        se(p, "05".equals(raca) && !DominiosSus.lista("etnia").containsKey(etnia(x)), "Indígena sem etnia");
        se(p, !DominiosSus.lista("nacionalidade").containsKey(zeros(x.c("nacionalidade"), 3)), "Sem nacionalidade");
        se(p, !Documentos.soDigitos(x.c("cep")).matches("\\d{8}"), "Sem CEP");
        se(p, !x.c("municipio_ibge").matches("\\d{6,7}"), "Sem código IBGE do município");
        se(p, !DominiosSus.lista("logradouro").containsKey(zeros(x.c("cod_logradouro"), 3)), "Sem tipo de via");
        se(p, x.c("endereco").isEmpty(), "Sem endereço");
        se(p, x.c("bairro").isEmpty(), "Sem bairro");
        se(p, !x.c("carater").isEmpty() && !DominiosSus.lista("carater").containsKey(zeros(x.c("carater"), 2)),
                "Caráter do atendimento inválido");
    }

    private static String etnia(Producao x) {
        String e = x.c("etnia").toUpperCase(java.util.Locale.ROOT);
        return e.startsWith("X") ? e : zeros(e, 4);
    }

    /** As regras da tabela do SUS para o individualizado. */
    private static void individual(Producao x, Procedimento pr, List<String> p) {
        boolean temCpf = !x.c("cpf").isEmpty();
        se(p, !pr.aceitaBpaIndividualizado(), "O procedimento não aceita BPA individualizado");
        se(p, !temCpf && x.c("cns").isEmpty() && !pr.tem(TabelaSigtap.NAO_EXIGE_DOCUMENTO), "Paciente sem CPF nem Cartão SUS");
        se(p, pr.exigeCpf() && !temCpf && !"S".equals(x.c("sem_cpf")),
                "O procedimento exige CPF (ou marcar no cadastro que a pessoa não tem)");
        se(p, pr.pedeCid() && x.c("cid").isEmpty(), "Sem CID");
        se(p, !x.c("cid").isEmpty() && !pr.aceitaCid(x.c("cid")), "O CID " + x.c("cid") + " não é aceito no procedimento");
        se(p, pr.pedeServico() && !pr.aceitaServico(x.c("servico"), x.c("classificacao")),
                "Serviço e classificação não combinam com o procedimento");
        se(p, x.idade() >= 0 && !pr.aceitaIdade(ChronoUnit.MONTHS.between(x.nascimento(), x.dia())),
                "O procedimento não é para esta idade");
        se(p, pr.tem(TabelaSigtap.EXIGE_AUTORIZACAO) && x.c("autorizacao").isEmpty(), "O procedimento exige número de autorização");
        se(p, pr.tem(TabelaSigtap.EXIGE_CNPJ) && x.c("cnpj").isEmpty(), "O procedimento exige o CNPJ do fornecedor");
    }

    /** O que o SIA pode recusar, mas não impede de gerar (a base do CNES do Penna pode estar atrasada). */
    private static List<String> alertas(Producao x, Procedimento pr, CnesRepo.Retrato base) {
        List<String> a = new ArrayList<>();
        se(a, pr != null && x.individual() && !x.c("sexo").isEmpty() && !pr.aceitaSexo(x.c("sexo")),
                "A tabela do SUS sugere o outro sexo para este procedimento");
        String unidade = x.c("cnes");
        if (base.vazia() || unidade.isEmpty()) {
            return a;
        }
        if (!base.unidades().contains(unidade)) {
            a.add("A unidade " + unidade + " não está na base do CNES");
            return a;
        }
        if (!x.c("cbo").isEmpty()) {
            se(a, x.individual() && !x.c("prof_cns").isEmpty()
                    && !base.profissionais().contains(unidade + "|" + x.c("prof_cns") + "|" + x.c("cbo")),
                    "No CNES, o profissional não está nesta unidade com este CBO");
            se(a, !x.individual() && !base.ocupacoes().contains(unidade + "|" + x.c("cbo")),
                    "No CNES, a unidade não tem profissional com este CBO");
        }
        se(a, !x.c("servico").isEmpty() && !base.servicos().contains(unidade + "|" + x.c("servico") + x.c("classificacao")),
                "No CNES, a unidade não tem este serviço e classificação");
        return a;
    }

    /** Só dígitos, com zeros à esquerda; vazio continua vazio. */
    static String zeros(String valor, int tamanho) {
        String d = Documentos.soDigitos(valor);
        return d.isEmpty() || d.length() >= tamanho ? d : "0".repeat(tamanho - d.length()) + d;
    }

    // ------------------------------------------------------------------ arquivo

    private static ArquivoBpa.Linha linha(Producao x, int folha, int seq) {
        boolean temCpf = !x.c("cpf").isEmpty();
        String raca = zeros(x.c("raca"), 2);
        String telefone = Documentos.soDigitos(x.c("telefone"));
        String emRua = x.c("situacao_rua");
        return new ArquivoBpa.Linha(x.c("cnes"), x.c("competencia"), x.c("prof_cns"), x.c("cbo"), x.dia(), folha, seq,
                x.c("procedimento"), temCpf ? "" : x.c("cns"), x.c("cpf"), x.c("sexo"), x.c("municipio_ibge").substring(0, 6),
                x.c("cid"), x.idade(), x.quantidade(), x.c("nome"), x.nascimento(), raca, "05".equals(raca) ? etnia(x) : "",
                zeros(x.c("nacionalidade"), 3), x.c("servico"), x.c("classificacao"), Documentos.soDigitos(x.c("cep")),
                zeros(x.c("cod_logradouro"), 3), x.c("endereco"), x.c("complemento"), x.c("numero").isEmpty() ? "SN" : x.c("numero"),
                x.c("bairro"), telefone.length() == 10 || telefone.length() == 11 ? telefone : "",
                "S".equals(emRua) || "N".equals(emRua) ? emRua : "", temCpf ? "N" : "S".equals(x.c("sem_cpf")) ? "S" : "",
                zeros(x.c("carater"), 2), x.c("autorizacao"), x.c("cnpj"), x.c("ine"), x.c("email"));
    }

    /** Dá folha e linha a cada produção. A folha é de uma unidade (e, no individualizado, de um profissional). */
    private static final class Folhas {
        private int folha;
        private int seq;
        private String dono = "";

        Folhas(int ultima) {
            folha = ultima;
        }

        void proxima(String deQuem, int linhasPorFolha) {
            if (!deQuem.equals(dono) || seq == linhasPorFolha) {
                folha++;
                seq = 0;
                dono = deQuem;
            }
            seq++;
            if (folha > ArquivoBpa.FOLHA_MAXIMA) {
                throw new ErroUsuario("O mês passou de " + ArquivoBpa.FOLHA_MAXIMA + " folhas.");
            }
        }
    }

    private static void exigirPrazo(YearMonth mes, YearMonth apresentacao) {
        if (apresentacao.isBefore(mes) || apresentacao.isAfter(mes.plusMonths(MESES_PARA_APRESENTAR))) {
            throw new ErroUsuario("A apresentação vai do mês do atendimento até " + MESES_PARA_APRESENTAR + " meses depois.");
        }
    }

    /**
     * Gera a remessa com o que está pronto e prende essa produção a ela. Devolve o id.
     *
     * @param parte vazio = tudo; {@code PAB} ou {@code MAC} = só esse financiamento, como os dois arquivos do BPA-Mag
     */
    public int gerar(Acesso acesso, Escopo escopo, YearMonth mes, YearMonth apresentacao, String parte) {
        exigirPrazo(mes, apresentacao);
        String qual = "PAB".equals(parte) || "MAC".equals(parte) ? parte : "";
        return escrita.executar(jdbc -> {
            Conferencia c = conferir(escopo, mes);
            if (!c.podeGerar()) {
                throw new ErroUsuario(c.impedimentos().isEmpty() ? "Nenhum atendimento pronto para o BPA neste mês."
                        : c.impedimentos().get(0));
            }
            String competencia = mes.format(AAAAMM);
            TabelaSigtap tabela = tabelas.apply(competencia).orElseThrow();
            List<Producao> prontos = c.prontos().stream().map(Item::p).filter(p -> qual.isEmpty()
                    || tabela.procedimento(p.c("procedimento")).orElseThrow().pab() == "PAB".equals(qual)).toList();
            if (prontos.isEmpty()) {
                throw new ErroUsuario("Nada pronto com esse financiamento neste mês.");
            }
            int ultima = repo.ultimaFolha(escopo, competencia);
            Folhas f = new Folhas(ultima);
            List<Origem> origens = new ArrayList<>();
            List<ArquivoBpa.Consolidada> consolidadas = consolidar(prontos, competencia, tabela, f, origens);
            List<ArquivoBpa.Linha> linhas = new ArrayList<>();
            for (Producao p : prontos.stream().filter(Producao::individual).sorted(Comparator
                    .comparing((Producao p) -> p.c("cnes")).thenComparing(p -> p.c("prof_nome")).thenComparing(p -> p.c("prof_cns"))
                    .thenComparing(p -> p.c("cbo")).thenComparing(p -> p.c("dia")).thenComparing(Producao::hora)
                    .thenComparing(p -> p.c("nome"))).toList()) {
                f.proxima("I" + p.c("cnes") + "|" + p.c("prof_cns") + "|" + p.c("cbo"), ArquivoBpa.LINHAS_POR_FOLHA);
                linhas.add(linha(p, f.folha, f.seq));
                origens.add(new Origem(f.folha, f.seq, p.atendimentoId(), p.lancamentoId(), ""));
            }
            Orgao o = repo.orgao(escopo);
            byte[] arquivo = ArquivoBpa.gerar(new ArquivoBpa.Cabecalho(apresentacao.format(AAAAMM), o.nome(), o.sigla(), o.cnpj(),
                    o.destino(), o.indicador()), consolidadas, linhas);
            LocalDateTime agora = relogio.get();
            String unidades = String.join(", ", new TreeSet<>(prontos.stream().map(p -> p.c("cnes")).toList()));
            int total = consolidadas.size() + linhas.size();
            int id = repo.criarRemessa(escopo, new NovaRemessa(unidades, competencia, apresentacao.format(AAAAMM),
                    tabela.competencia(), total, ultima + 1, f.folha, ArquivoBpa.controle(consolidadas, linhas), arquivo, qual),
                    acesso.usuarioId(), agora);
            List<Integer> daAgenda = prontos.stream().map(Producao::atendimentoId).filter(Objects::nonNull).toList();
            List<Integer> digitados = prontos.stream().map(Producao::lancamentoId).filter(Objects::nonNull).toList();
            if (repo.prender(escopo, id, daAgenda) != daAgenda.size()
                    || repo.prenderLancamentos(escopo, id, digitados) != digitados.size()) {
                throw new ErroUsuario("Os atendimentos mudaram enquanto o arquivo era gerado. Tente de novo.");
            }
            repo.gravarOrigens(escopo, id, origens);
            Auditoria.registrar(jdbc, agora, usuarios.loginDe(acesso.usuarioId()), "bpa", id, "gerar", null,
                    competencia + ", " + total + " linhas");
            return id;
        });
    }

    /** Soma o consolidado por unidade, CBO, procedimento e idade (que só vai quando a tabela do SUS exige). */
    private static List<ArquivoBpa.Consolidada> consolidar(List<Producao> prontos, String competencia, TabelaSigtap tabela,
            Folhas f, List<Origem> origens) {
        Map<String, List<Producao>> grupos = new TreeMap<>();
        for (Producao p : prontos) {
            if (!p.individual()) {
                boolean comIdade = tabela.procedimento(p.c("procedimento")).orElseThrow()
                        .tem(TabelaSigtap.EXIGE_IDADE_NO_CONSOLIDADO);
                grupos.computeIfAbsent(String.join("|", p.c("cnes"), p.c("procedimento"), p.c("cbo"),
                        comIdade ? zeros(p.c("idade"), 3) : "0"), k -> new ArrayList<>()).add(p);
            }
        }
        List<ArquivoBpa.Consolidada> l = new ArrayList<>();
        grupos.forEach((chave, quais) -> {
            String[] k = chave.split("\\|");
            long soma = quais.stream().mapToLong(Producao::quantidade).sum();
            if (soma > QUANTIDADE_MAXIMA) {
                throw new ErroUsuario("O total do procedimento " + k[1] + " passa do que cabe no arquivo (" + QUANTIDADE_MAXIMA + ").");
            }
            f.proxima("C" + k[0], ArquivoBpa.LINHAS_POR_FOLHA_CONSOLIDADO);
            l.add(new ArquivoBpa.Consolidada(k[0], competencia, k[2], f.folha, f.seq, k[1], Integer.parseInt(k[3]), soma));
            quais.forEach(p -> origens.add(new Origem(f.folha, f.seq, p.atendimentoId(), p.lancamentoId(), "")));
        });
        return l;
    }

    // ------------------------------------------------------------------ remessa

    /** Uma linha de um arquivo já gerado, com a recusa do SIA (se houve). {@code temOrigem}: dá para recusar. */
    public record LinhaDaRemessa(LeitorBpa.Linha linha, String recusa, boolean temOrigem) {
    }

    /** Um arquivo gerado aberto: o registro, o cabeçalho e as linhas. */
    public record RemessaAberta(BpaRepo.Remessa remessa, LeitorBpa.Lido lido, List<LinhaDaRemessa> linhas) {
        public long consolidadas() {
            return linhas.stream().filter(l -> "C".equals(l.linha().campos().get("instrumento"))).count();
        }

        public long procedimentos() {
            return linhas.stream().mapToLong(l -> Long.parseLong(l.linha().campos().get("quantidade"))).sum();
        }
    }

    public RemessaAberta abrir(Escopo escopo, int id) {
        BpaRepo.Remessa r = repo.remessa(escopo, id).filter(x -> !x.desfeita())
                .orElseThrow(() -> new NaoEncontrado("Arquivo de BPA"));
        LeitorBpa.Lido lido = LeitorBpa.ler(arquivo(escopo, id));
        Map<String, String> recusas = new HashMap<>();
        repo.origens(escopo, id).forEach(o -> recusas.put(o.folha() + "-" + o.sequencia(), o.recusa()));
        return new RemessaAberta(r, lido, lido.linhas().stream().map(l -> {
            String recusa = recusas.get(l.folha() + "-" + l.sequencia());
            return new LinhaDaRemessa(l, recusa == null ? "" : recusa, recusa != null);
        }).toList());
    }

    /** O SIA recusou uma linha: ela volta para a conferência com o motivo e só sai de lá depois de corrigida. */
    public void recusar(Acesso acesso, Escopo escopo, int id, int folha, int sequencia, String motivo) {
        String m = motivo == null ? "" : motivo.strip().replaceAll("\\s+", " ");
        if (m.isEmpty() || m.length() > 200) {
            throw new ErroUsuario("Escreva o motivo que o SIA deu (até 200 letras).");
        }
        escrita.rodar(jdbc -> {
            repo.remessa(escopo, id).filter(x -> !x.desfeita()).orElseThrow(() -> new NaoEncontrado("Arquivo de BPA"));
            if (!repo.recusar(escopo, id, folha, sequencia, m)) {
                throw new ErroUsuario("Esta linha já estava recusada.");
            }
            Auditoria.registrar(jdbc, relogio.get(), usuarios.loginDe(acesso.usuarioId()), "bpa", id, "recusa do SIA", null,
                    "folha " + folha + ", linha " + sequencia);
        });
    }

    public void corrigido(Escopo escopo, Integer atendimentoId, Integer lancamentoId) {
        escrita.rodar(jdbc -> {
            if (!repo.corrigido(escopo, atendimentoId, lancamentoId)) {
                throw new NaoEncontrado("Atendimento");
            }
        });
    }

    public byte[] arquivo(Escopo escopo, int id) {
        return repo.arquivo(escopo, id).orElseThrow(() -> new NaoEncontrado("Arquivo de BPA"));
    }

    public void desfazer(Acesso acesso, Escopo escopo, int id) {
        escrita.rodar(jdbc -> {
            LocalDateTime agora = relogio.get();
            if (!repo.desfazer(escopo, id, acesso.usuarioId(), agora)) {
                throw new NaoEncontrado("Arquivo de BPA");
            }
            Auditoria.registrar(jdbc, agora, usuarios.loginDe(acesso.usuarioId()), "bpa", id, "desfazer", null, null);
        });
    }

    // ------------------------------------------------------------------ códigos do setor

    private static String campo(Map<String, String> f, String nome) {
        return f.getOrDefault(nome, "").strip().replaceAll("\\s+", " ");
    }

    private static String codigo(Map<String, String> f, String nome, int tamanho, String rotulo) {
        String v = campo(f, nome).replaceAll("[ ./-]", "");
        if (!v.isEmpty() && !v.matches("\\d{" + tamanho + "}")) {
            throw new ErroUsuario(rotulo + ": são " + tamanho + " números.");
        }
        return v;
    }

    private static String cid(Map<String, String> f, String nome, String de) {
        String v = campo(f, nome).replace(".", "").toUpperCase(java.util.Locale.ROOT);
        if (!v.isEmpty() && !v.matches("[A-Z]\\d{2}[0-9A-Z]?")) {
            throw new ErroUsuario("CID de " + de + " inválido (exemplo: M54.5).");
        }
        return v;
    }

    private static String ibge(Map<String, String> f) {
        String v = campo(f, "municipio_ibge");
        if (!v.isEmpty() && !v.matches("\\d{6,7}")) {
            throw new ErroUsuario("Código IBGE do município: são 6 ou 7 números.");
        }
        return v;
    }

    /** Lê os códigos de um tratamento do formulário (campos com o {@code prefixo}); um código errado é {@link ErroUsuario}. */
    public static BpaRepo.Tratamento codigos(int id, String nome, Map<String, String> f, String prefixo) {
        return new BpaRepo.Tratamento(id, nome, codigo(f, prefixo + "procedimento", 10, "Procedimento de " + nome),
                codigo(f, prefixo + "servico", 3, "Serviço de " + nome),
                codigo(f, prefixo + "classificacao", 3, "Classificação de " + nome), cid(f, prefixo + "cid", nome));
    }

    /** Grava os códigos de um tratamento só. */
    public void gravarCodigos(Acesso acesso, Escopo escopo, BpaRepo.Tratamento t) {
        escrita.rodar(jdbc -> {
            repo.gravarTratamento(escopo, t);
            Auditoria.registrar(jdbc, relogio.get(), usuarios.loginDe(acesso.usuarioId()), "bpa", escopo.exigirSetor(),
                    "códigos do tratamento", null, t.nome() + ": " + t.procedimento());
        });
    }

    /** Grava os códigos do setor; se um estiver errado, nada é gravado. */
    public void configurar(Acesso acesso, Escopo escopo, Map<String, String> f) {
        escrita.rodar(jdbc -> {
            repo.gravarCnes(escopo, codigo(f, "cnes", 7, "CNES"));
            repo.gravarOrgao(escopo, new Orgao(campo(f, "orgao"), campo(f, "sigla"), codigo(f, "cnpj", 14, "CNPJ"),
                    campo(f, "destino"), "E".equals(f.get("indicador")) ? "E" : "M", ibge(f)));
            for (BpaRepo.Tratamento t : repo.tratamentos(escopo)) {
                String x = "t" + t.id() + "_";
                if (f.containsKey(x + "procedimento")) {
                    repo.gravarTratamento(escopo, codigos(t.id(), t.nome(), f, x));
                }
            }
            for (BpaRepo.Indicacao i : repo.indicacoes(escopo)) {
                if (f.containsKey("d" + i.id() + "_cid")) {
                    repo.gravarIndicacao(escopo, i.id(), cid(f, "d" + i.id() + "_cid", i.nome()));
                }
            }
            Auditoria.registrar(jdbc, relogio.get(), usuarios.loginDe(acesso.usuarioId()), "bpa", escopo.exigirSetor(),
                    "configurar", null, null);
        });
    }
}
