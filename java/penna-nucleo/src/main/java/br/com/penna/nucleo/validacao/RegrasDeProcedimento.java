package br.com.penna.nucleo.validacao;

import static br.com.penna.nucleo.validacao.Ocorrencia.AVS;
import static br.com.penna.nucleo.validacao.Ocorrencia.ERR;
import static br.com.penna.nucleo.validacao.Ocorrencia.ROTULO_CORPO;
import static br.com.penna.nucleo.validacao.Ocorrencia.ROTULO_HABILITACAO;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.validacao.Regra.ItemProcedimento;
import java.math.BigInteger;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * As regras dos procedimentos (principal e secundários) e a regra condicionada 0009
 * ({@code penna/validation/rules/procedures.py}).
 *
 * <p>Os procedimentos são percorridos em ordem e, para cada um, as regras de item rodam na ordem de {@link #DO_ITEM}: a
 * ordem de emissão define a numeração {@code SEQ} do relatório e é a do programa original.
 */
public final class RegrasDeProcedimento {

    /** Procedimento principal da planilha OCI (APAC PMAE na mensagem 000024). */
    static final String APAC_PMAE = "0905010035";

    /**
     * Lista fixa (AVS 030008) usada só quando não há base XUPSHA nem S_PAHA: procedimentos que geraram o aviso real no
     * RCONSIST. Com as bases presentes, a regra usa S_PAHA x XUPSHA.
     */
    static final Set<String> PROCEDIMENTOS_EXIGEM_HABILITACAO = Set.of(
            "0211060020", "0211060127", "0211060232", "0301010072");

    static final BigInteger SEM_LIMITE_IDADE = BigInteger.valueOf(999);
    static final BigInteger SEM_LIMITE_QUANTIDADE = BigInteger.valueOf(9999);

    private static final String SEM_S_PA = "idade, sexo, quantidade e secundario obrigatorio (S_PA)";

    private RegrasDeProcedimento() {
    }

    /** {@code _int}: {@code int(valor or padrao)}, e o padrão se não for número. */
    private static BigInteger inteiro(String valor, BigInteger padrao) {
        if (valor == null || valor.isEmpty()) {
            return padrao;
        }
        try {
            return ComoPython.paraInt(valor);
        } catch (NumberFormatException e) {
            return padrao;
        }
    }

    /** {@code int(valor or padrao)} sem proteção: o {@code ValueError} sobe. */
    private static BigInteger inteiroOuQuebra(String valor, BigInteger padrao) {
        return valor == null || valor.isEmpty() ? padrao : ComoPython.paraInt(valor);
    }

    private static BigInteger quantidade(ItemProcedimento item) {
        String q = ComoPython.tirarEsquerda(item.quantidade().isEmpty() ? "0" : item.quantidade(), '0');
        return q.isEmpty() ? BigInteger.ZERO : ComoPython.paraInt(q);
    }

    /** {@code (pa.get(campo) or "").strip().upper()}. */
    private static String campoPa(Map<String, String> pa, String campo) {
        String v = pa.get(campo);
        return ComoPython.upper(ComoPython.strip(v == null ? "" : v));
    }

    /** {@code idade_em_anos}: idade completa na competência; {@code -1} se alguma das datas for ilegível. */
    public static long idadeEmAnos(String nascimento, String competencia) {
        try {
            long anoNasc = ComoPython.paraInt(ComoPython.fatia(nascimento, 0, 4)).longValueExact();
            long mesNasc = ComoPython.paraInt(ComoPython.fatia(nascimento, 4, 6)).longValueExact();
            long anoRef = ComoPython.paraInt(ComoPython.fatia(competencia, 0, 4)).longValueExact();
            long mesRef = ComoPython.paraInt(ComoPython.fatia(competencia, 4, 6)).longValueExact();
            return anoRef - anoNasc - (mesRef < mesNasc ? 1 : 0);
        } catch (NumberFormatException | ArithmeticException e) {
            return -1;
        }
    }

    // ------------------------------------------------------------------ regras de linha

    /** 000024: APAC PMAE não admite quantidade zero (mensagem literal do RCONSIST.NOV). */
    static void quantidadeZeroPmae(LinhaApac linha, Contexto ctx, Emissor emit) {
        if (linha.itens().stream().noneMatch(i -> i.codigo().equals(APAC_PMAE))) {
            return;
        }
        for (LinhaApac.Item i : linha.itens()) {
            String semZeros = ComoPython.tirarEsquerda(i.quantidade().isEmpty() ? "0" : i.quantidade(), '0');
            if (semZeros.isEmpty()) {
                emit.emitir(ERR, "000024", "PROC.(" + i.codigo() + ") DE APAC PMAE, NAO É PERMITIDO QTD.("
                        + ComoPython.rjust("0", 6) + ") ZERO PROC.PRINC. OU SECUNDARIO.");
            }
        }
    }

    private static Map<String, String> noCatalogo(String chave, Contexto ctx) {
        if (ctx.catalogoPa() == null) {
            return null;
        }
        Map<String, String> pa = ctx.catalogoPa().get(chave);
        if (pa == null || pa.isEmpty()) {
            pa = ctx.catalogoPa().get(ComoPython.zfill(ComoPython.tirarEsquerda(chave, '0'), 9));
        }
        return pa;
    }

    /** Aplica {@link #DO_ITEM} a cada procedimento, em ordem. */
    static void porProcedimento(LinhaApac linha, Contexto ctx, Emissor emit) {
        List<LinhaApac.Item> itens = linha.itens();
        for (int posicao = 0; posicao < itens.size(); posicao++) {
            LinhaApac.Item i = itens.get(posicao);
            ItemProcedimento item = new ItemProcedimento(posicao, i.codigo(), i.quantidade(),
                    noCatalogo(ComoPython.fatia(i.codigo(), 0, 9), ctx));
            for (Regra.Item regra : DO_ITEM) {
                regra.verificar().verificar(item, linha, ctx, emit);
            }
        }
    }

    /** 030009: o principal impede valor nos secundários (AVS impresso no R0201). */
    static void regraCondicionada0009(LinhaApac linha, Contexto ctx, Emissor emit) {
        List<LinhaApac.Item> itens = linha.itens();
        String principal = itens.isEmpty() ? "" : ComoPython.fatia(itens.get(0).codigo(), 0, 9);
        if (ctx.regrasCondicionadas().getOrDefault(principal, Set.of()).contains("0009") && itens.size() > 1
                && itens.subList(1, itens.size()).stream()
                        .anyMatch(i -> !ComoPython.tirarEsquerda(i.quantidade(), '0').isEmpty())) {
            emit.emitir(AVS, "030009", "REGRA CONDICIONADA 0009 : PROCEDIMENTO PRINCIPAL IMPEDE VALOR NOS SECUNDARIOS",
                    ROTULO_CORPO);
        }
    }

    // ------------------------------------------------------------------ regras de item

    /** 000016: idade fora do intervalo do procedimento (S_PA: PA_IDADEMN/PA_IDADEMX, em anos). */
    static void idade(ItemProcedimento item, LinhaApac linha, Contexto ctx, Emissor emit) {
        if (item.pa() == null || !linha.nascimentoValido() || linha.cmpt().isEmpty()) {
            return;
        }
        BigInteger idade = BigInteger.valueOf(idadeEmAnos(linha.nascimento(), linha.cmpt()));
        if (idade.signum() < 0) {
            return;
        }
        BigInteger maxima;
        BigInteger minima;
        try {
            maxima = inteiroOuQuebra(item.pa().get("PA_IDADEMX"), SEM_LIMITE_IDADE);
            minima = inteiroOuQuebra(item.pa().get("PA_IDADEMN"), SEM_LIMITE_IDADE);
        } catch (NumberFormatException e) {
            // valor corrompido na tabela: sem limite
            maxima = SEM_LIMITE_IDADE;
            minima = SEM_LIMITE_IDADE;
        }
        if (maxima.compareTo(SEM_LIMITE_IDADE) < 0 && idade.compareTo(maxima) > 0) {
            emit.emitir(ERR, "000016", "PROC.(" + item.codigo() + ") NAO PERMITIDO PARA IDADE MAX.DO USUARIO : " + maxima);
        } else if (minima.compareTo(SEM_LIMITE_IDADE) < 0 && idade.compareTo(minima) < 0) {
            emit.emitir(ERR, "000016", "PROC.(" + item.codigo() + ") NAO PERMITIDO PARA IDADE MIN.DO USUARIO : " + minima);
        }
    }

    /** 000007 (HIPOTESE): procedimento restrito a um sexo (S_PA: PA_SEXO = M/F/A). */
    static void sexo(ItemProcedimento item, LinhaApac linha, Contexto ctx, Emissor emit) {
        String sexo = linha.sexo();
        if (item.pa() == null || !Set.of("M", "F", "I").contains(sexo)) {
            return;
        }
        String sexoPa = campoPa(item.pa(), "PA_SEXO");
        if ((sexoPa.equals("M") || sexoPa.equals("F")) && !sexo.equals(sexoPa) && !sexo.equals("I")) {
            emit.emitir(Catalogo.SEVERIDADE_HIPOTESE, "000007",
                    "PROC.(" + item.codigo() + ") NAO PERMITIDO PARA SEXO DO USUARIO");
        }
    }

    /** 000008 (HIPOTESE): quantidade acima do máximo do procedimento (S_PA: PA_QTDMAX). */
    static void quantidadeMaxima(ItemProcedimento item, LinhaApac linha, Contexto ctx, Emissor emit) {
        if (item.pa() == null) {
            return;
        }
        BigInteger maxima = inteiro(item.pa().get("PA_QTDMAX"), SEM_LIMITE_QUANTIDADE);
        if (maxima.compareTo(SEM_LIMITE_QUANTIDADE) < 0 && quantidade(item).compareTo(maxima) > 0) {
            emit.emitir(Catalogo.SEVERIDADE_HIPOTESE, "000008",
                    "PROC.(" + item.codigo() + ") QTD. ACIMA DO MAXIMO PERMITIDO : " + maxima);
        }
    }

    /** 000006 (HIPOTESE): principal que exige ao menos um secundário (S_PA: PA_SECOBRI = S). */
    static void secundarioObrigatorio(ItemProcedimento item, LinhaApac linha, Contexto ctx, Emissor emit) {
        if (item.posicao() == 0 && item.pa() != null && campoPa(item.pa(), "PA_SECOBRI").equals("S")
                && linha.itens().size() < 2) {
            emit.emitir(Catalogo.SEVERIDADE_HIPOTESE, "000006",
                    "PROC.(" + item.codigo() + ") EXIGE PELO MENOS (1) PROC. SECUNDARIO OBRIGATORIO.");
        }
    }

    /** 030008: habilitação exigida (S_PAHA) ausente no CNES (XUPSHA); sem as duas bases, a lista fixa. */
    static void habilitacao(ItemProcedimento item, LinhaApac linha, Contexto ctx, Emissor emit) {
        Map<String, Set<String>> exigidas = ctx.habilitacoesExigidas();
        Set<String> doCnes = ctx.habilitacoesCnes();
        if (exigidas != null && doCnes != null) {
            Set<String> necessarias = exigidas.get(item.chave());
            if (necessarias == null || necessarias.isEmpty() || necessarias.stream().anyMatch(doCnes::contains)) {
                return;
            }
        } else if (!(exigidas == null && doCnes == null && PROCEDIMENTOS_EXIGEM_HABILITACAO.contains(item.codigo()))) {
            return;
        }
        emit.emitir(AVS, "030008", "PROCED.(" + item.codigo() + ") EXIGE HABILITACAO NAO ENCONTRADA NO CNES("
                + RegrasDaLinha.cnesDaLinha(linha, ctx) + ")", ROTULO_HABILITACAO);
    }

    /** 000009 (HIPOTESE): secundário fora dos compatíveis do principal (S_PAPA); e a quantidade do par (000008). */
    static void parPrincipalSecundario(ItemProcedimento item, LinhaApac linha, Contexto ctx, Emissor emit) {
        if (ctx.paresSecundarios() == null || item.posicao() == 0) {
            return;
        }
        String principal = linha.itens().get(0).codigo();
        Map<String, String> permitidos = ctx.paresSecundarios().get(ComoPython.fatia(principal, 0, 9));
        if (permitidos == null) {
            return;
        }
        String chave = item.chave();
        String chaveSemZeros = ComoPython.tirarEsquerda(chave, '0');
        Set<String> semZeros = new HashSet<>();
        permitidos.keySet().forEach(p -> semZeros.add(ComoPython.tirarEsquerda(p, '0')));
        if (!permitidos.containsKey(chave) && !semZeros.contains(chaveSemZeros)) {
            emit.emitir(Catalogo.SEVERIDADE_HIPOTESE, "000009", "PROC. SECUNDARIO (" + item.codigo()
                    + ") NAO PERMITIDO PARA O PROC. PRINCIPAL (" + principal + ")");
            return;
        }
        String limite = permitidos.get(chave);
        if (limite == null || limite.isEmpty()) {
            limite = permitidos.entrySet().stream()
                    .filter(e -> ComoPython.tirarEsquerda(e.getKey(), '0').equals(chaveSemZeros))
                    .map(Map.Entry::getValue).findFirst().orElse("");
        }
        BigInteger maxima = inteiro(ComoPython.tirarEsquerda(limite.isEmpty() ? "9999" : limite, '0'),
                SEM_LIMITE_QUANTIDADE);
        if (maxima.compareTo(SEM_LIMITE_QUANTIDADE) < 0 && quantidade(item).compareTo(maxima) > 0) {
            emit.emitir(Catalogo.SEVERIDADE_HIPOTESE, "000008",
                    "PROC.(" + item.codigo() + ") QTD. ACIMA DO MAXIMO PERMITIDO : " + maxima);
        }
    }

    private static boolean semCatalogo(Contexto ctx) {
        return ctx.catalogoPa() == null || ctx.catalogoPa().isEmpty();
    }

    /** As regras de item, na ordem em que rodam para cada procedimento. */
    public static final List<Regra.Item> DO_ITEM = List.of(
            new Regra.Item("idade_do_procedimento", RegrasDeProcedimento::idade, List.of("000016"),
                    RegrasDeProcedimento::semCatalogo, SEM_S_PA, false),
            new Regra.Item("sexo_do_procedimento", RegrasDeProcedimento::sexo, List.of("000007"),
                    RegrasDeProcedimento::semCatalogo, SEM_S_PA, false),
            new Regra.Item("quantidade_maxima", RegrasDeProcedimento::quantidadeMaxima, List.of("000008"),
                    RegrasDeProcedimento::semCatalogo, SEM_S_PA, false),
            new Regra.Item("secundario_obrigatorio", RegrasDeProcedimento::secundarioObrigatorio, List.of("000006"),
                    RegrasDeProcedimento::semCatalogo, SEM_S_PA, false),
            new Regra.Item("habilitacao_do_cnes", RegrasDeProcedimento::habilitacao, List.of("030008"),
                    ctx -> ctx.habilitacoesExigidas() == null || ctx.habilitacoesCnes() == null,
                    "habilitacao do CNES (S_PAHA/XUPSHA)", true),
            new Regra.Item("par_principal_secundario", RegrasDeProcedimento::parPrincipalSecundario,
                    List.of("000009", "000008"), ctx -> ctx.paresSecundarios() == null,
                    "par principal/secundario (S_PAPA)", true));
}
