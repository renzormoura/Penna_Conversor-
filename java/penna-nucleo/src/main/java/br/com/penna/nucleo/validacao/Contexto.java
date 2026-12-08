package br.com.penna.nucleo.validacao;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.referencia.HabilitacoesCnes;
import br.com.penna.nucleo.referencia.Tabelas;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Dados de referência de uma validação, carregados uma única vez por execução ({@code penna/validation/context.py}).
 *
 * <p>{@code null} (ou vazio, conforme a regra) = base ausente: a regra fica desativada. {@link #regrasCondicionadas}
 * nunca é {@code null}.
 */
public record Contexto(
        Set<String> baseCeps,
        Map<String, Map<String, String>> catalogoPa,
        Map<String, Map<String, String>> paresSecundarios,
        Map<String, Set<String>> habilitacoesExigidas,
        Set<String> habilitacoesCnes,
        Set<String> cidsValidos,
        List<Map<String, String>> cidsRegistros,
        Map<String, String> cidsRestricoes,
        Map<String, Set<String>> regrasCondicionadas,
        Set<String> historicoApacs,
        Configuracao config) {

    /**
     * Bases já prontas que a validação usa em vez de ler as tabelas (os parâmetros de {@code validar_planilha}).
     * {@code null} = carregar; uma base vazia é injetada mesmo assim, o que desativa a regra.
     */
    public record Bases(
            Set<String> baseCeps,
            Map<String, Map<String, String>> catalogoPa,
            Map<String, Map<String, String>> paresSecundarios,
            Map<String, Set<String>> habilitacoesExigidas,
            Set<String> habilitacoesCnes,
            Set<String> cidsValidos,
            List<Map<String, String>> cidsRegistros,
            Map<String, Set<String>> regrasCondicionadas,
            Set<String> historicoApacs) {

        /** Nada injetado: tudo vem das tabelas. */
        public static final Bases NENHUMA = new Bases(null, null, null, null, null, null, null, null, null);
    }

    /**
     * De onde as bases são lidas quando não foram injetadas.
     *
     * @param tabelas as tabelas SIA/SIGTAP
     * @param sigtapCompetencia competência do ZIP do SIGTAP usado quando as tabelas locais não cobrem o mês (pode ser
     *     {@code null})
     * @param basesDoProjeto e {@code instalacao}: onde procurar a XUPSHA (habilitações do CNES)
     * @param historico as APACs já exportadas (o histórico de remessas); só é chamado com {@code usarRemessa}
     */
    public record Fontes(Tabelas tabelas, String sigtapCompetencia, Path basesDoProjeto, Path instalacao,
            Supplier<Set<String>> historico) {
    }

    /**
     * Como validar.
     *
     * @param usarSigtap {@code false} desativa de uma vez as regras de S_PAPA, S_PAHA, S_CID e S_PAREGR (mantendo idade
     *     e CEP)
     * @param usarRemessa consultar o histórico de remessas (010084)
     */
    public record Opcoes(Bases injetadas, Fontes fontes, Configuracao config, boolean usarSigtap,
            boolean usarRemessa) {
    }

    /**
     * {@code cnes_padrao}: o CNES executante do estabelecimento, lido do config no momento do uso, com 7 dígitos.
     *
     * @throws IllegalStateException se o valor do config não é texto (o Python quebra com {@code AttributeError})
     */
    public String cnesPadrao() {
        Object v = config.padroes().get("Cnes_Executante");
        if (v == null || "".equals(v) || Boolean.FALSE.equals(v) || v instanceof Number n && n.doubleValue() == 0) {
            return "0000000";
        }
        if (v instanceof String s) {
            return ComoPython.zfill(s, 7);
        }
        throw new IllegalStateException("Cnes_Executante do config não é texto: " + v);
    }

    /**
     * {@code montar_contexto}: carrega as bases da competência; o que foi injetado vence a leitura.
     *
     * <p>A ordem de leitura e as condições são as do Python: a S_CID é lida uma vez e alimenta a existência do CID e a
     * restrição de sexo; sem SIGTAP ou sem competência, só a S_PA e a S_CEP são lidas.
     */
    public static Contexto montar(String competencia, Opcoes o) {
        Bases inj = o.injetadas();
        Fontes f = o.fontes();
        String sigtap = f.sigtapCompetencia();
        Set<String> baseCeps = inj.baseCeps();
        Map<String, Map<String, String>> catalogo = inj.catalogoPa();
        Map<String, Map<String, String>> pares = inj.paresSecundarios();
        Map<String, Set<String>> exigidas = inj.habilitacoesExigidas();
        Set<String> doCnes = inj.habilitacoesCnes();
        Set<String> cidsValidos = inj.cidsValidos();
        List<Map<String, String>> cidsRegistros = inj.cidsRegistros();
        Map<String, Set<String>> regras = inj.regrasCondicionadas() != null
                ? inj.regrasCondicionadas() : new LinkedHashMap<>();
        Set<String> historico = inj.historicoApacs();

        if (baseCeps == null) {
            baseCeps = Consultas.baseCeps(f.tabelas());
        }
        if (catalogo == null) {
            catalogo = Consultas.catalogoProcedimentos(f.tabelas(), competencia, sigtap);
        }
        // o CNES do config só é lido se precisar (como no Python, onde ele quebra se o config tem número)
        Contexto parcial = new Contexto(null, null, null, null, null, null, null, null, regras, null, o.config());
        if (o.usarSigtap() && !competencia.isEmpty()) {
            if (pares == null) {
                pares = Consultas.paresSecundarios(f.tabelas(), competencia, sigtap);
            }
            if (exigidas == null) {
                exigidas = Consultas.habilitacoesExigidas(f.tabelas(), competencia, sigtap);
            }
            if (doCnes == null) {
                doCnes = HabilitacoesCnes.carregar(parcial.cnesPadrao(), competencia, null, f.basesDoProjeto(),
                        f.instalacao()).<Set<String>>map(LinkedHashSet::new).orElse(null);
            }
            if (cidsRegistros == null) {
                cidsRegistros = f.tabelas().carregar("S_CID", sigtap).orElse(null);
            }
            if (cidsValidos == null) {
                cidsValidos = Consultas.cidsValidosDe(cidsRegistros, competencia);
            }
            if (inj.regrasCondicionadas() == null) {
                regras = Consultas.regrasCondicionadas(f.tabelas(), competencia, sigtap);
            }
        }
        if (historico == null && o.usarRemessa()) {
            historico = f.historico().get();
        }
        if (cidsRegistros == null && cidsValidos != null) {
            cidsRegistros = f.tabelas().carregar("S_CID", sigtap).orElse(null);
        }
        return new Contexto(baseCeps, catalogo, pares, exigidas, doCnes, cidsValidos, cidsRegistros,
                Consultas.indiceRestricoesSexo(cidsRegistros), regras, historico, o.config());
    }
}
