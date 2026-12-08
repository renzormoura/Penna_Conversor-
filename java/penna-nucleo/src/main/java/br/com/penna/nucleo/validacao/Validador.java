package br.com.penna.nucleo.validacao;

import static br.com.penna.nucleo.validacao.Ocorrencia.ERR;
import static br.com.penna.nucleo.validacao.Ocorrencia.ROTULO_CORPO;

import br.com.penna.nucleo.core.Competencia;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * O motor de validação: aplica as regras a cada linha da planilha e monta o relatório no formato RCONSIST
 * ({@code penna/validation/engine.py}).
 *
 * <p>Enquanto houver ocorrência {@code ERR} o TXT fiscal não pode ser gerado; {@code AVS} é listado e permite gerar.
 */
public final class Validador {

    private static final Ocorrencia PLANILHA_VAZIA = new Ocorrencia("", "", ERR, ROTULO_CORPO, "000005",
            "PLANILHA VAZIA - NENHUMA APAC PARA EXPORTAR");

    /** As regras de linha, na ordem em que rodam (a ordem define a numeração {@code SEQ}). */
    public static final List<Regra> DA_LINHA = List.of(
            new Regra("numero_apac", RegrasDaLinha::numeroApac, List.of("000005"), null, "", false),
            Regra.simples("historico_remessa", RegrasDaLinha::historico, "010084"),
            Regra.simples("cnes_executante", RegrasDaLinha::cnes, "030001"),
            Regra.simples("data_nascimento", RegrasDaLinha::nascimento, "010025"),
            Regra.simples("datas_do_txt", RegrasDaLinha::datasTxt, "010090"),
            Regra.simples("textos_do_txt", RegrasDaLinha::textos, "010091", "010092"),
            semParar("cep", RegrasDaLinha::cep, List.of("010022"), ctx -> ctx.baseCeps() == null,
                    "CEP inexistente (S_CEP)", false),
            Regra.simples("raca", RegrasDaLinha::raca, "010027"),
            Regra.simples("raca_sem_informacao", RegrasDaLinha::racaSemInformacao, "010096"),
            Regra.simples("cpf_do_paciente", RegrasDaLinha::cpfDoPaciente, "010093"),
            Regra.simples("cns_do_paciente", RegrasDaLinha::cnsDoPaciente, "010094"),
            Regra.simples("cpf_e_cns_juntos", RegrasDaLinha::cpfECnsJuntos, "010095"),
            Regra.simples("logradouro", RegrasDaLinha::logradouro, "010032"),
            Regra.simples("solicitacao_vs_nascimento", RegrasDaLinha::solicitacaoVsNascimento, "010042"),
            Regra.simples("encerramento_vs_fim", RegrasDaLinha::encerramentoVsFim, "010083"),
            Regra.simples("quantidade_zero_pmae", RegrasDeProcedimento::quantidadeZeroPmae, "000024"),
            Regra.simples("procedimentos", RegrasDeProcedimento::porProcedimento,
                    "000016", "000007", "000008", "000006", "030008", "000009"),
            semParar("regra_condicionada_0009", RegrasDeProcedimento::regraCondicionada0009, List.of("030009"),
                    ctx -> ctx.regrasCondicionadas().isEmpty(), "regra condicionada (S_PAREGR)", true),
            semParar("cid_principal", RegrasDaLinha::cidPrincipal, List.of("010040", "010041"),
                    ctx -> ctx.cidsValidos() == null, "CID valido e restricao de sexo (S_CID)", true));

    private Validador() {
    }

    private static Regra semParar(String nome, Regra.VerificarSemParar verificar, List<String> codigos,
            Predicate<Contexto> baseAusente, String desativada, boolean sigtap) {
        return new Regra(nome, (l, c, e) -> {
            verificar.verificar(l, c, e);
            return false;
        }, codigos, baseAusente, desativada, sigtap);
    }

    /** {@code regras_desativadas}: as descrições das regras que não rodaram por falta de base, sem repetir, em ordem. */
    public static List<String> regrasDesativadas(Contexto ctx, boolean sigtapAtivo) {
        List<String> descricoes = new ArrayList<>();
        Stream.<ComBase>concat(DA_LINHA.stream(), RegrasDeProcedimento.DO_ITEM.stream()).forEach(regra -> {
            if (regra.estaDesativada(ctx, sigtapAtivo) && !descricoes.contains(regra.desativada())) {
                descricoes.add(regra.desativada());
            }
        });
        return descricoes;
    }

    /**
     * {@code validar_planilha}: valida todas as linhas da planilha e devolve o relatório.
     *
     * <p>A competência do arquivo é a da primeira linha; as bases são carregadas uma vez, para ela (ou vêm injetadas
     * em {@code opcoes}).
     */
    public static ResultadoValidacao validar(List<? extends Map<String, ?>> planilha, Contexto.Opcoes opcoes) {
        if (planilha == null || planilha.isEmpty()) {
            return new ResultadoValidacao(List.of(PLANILHA_VAZIA), List.of());
        }
        String referencia = Competencia.doFormulario(planilha.get(0));
        Contexto ctx = Contexto.montar(referencia, opcoes);

        Coletor coletor = new Coletor();
        Set<String> jaApontadas = new HashSet<>();
        for (Map<String, ?> row : planilha) {
            LinhaApac linha = LinhaApac.de(row);
            apontarCompetenciaDivergente(linha, referencia, jaApontadas, coletor);
            Emissor emit = linha.emissor(coletor);
            for (Regra regra : DA_LINHA) {
                if (regra.verificar().verificar(linha, ctx, emit)) {
                    break; // regra fatal: as demais perdem o sentido para esta linha
                }
            }
        }
        if (referencia.isEmpty()) {
            coletor.adicionar("", "", ERR, ROTULO_CORPO, "000005", "COMPETENCIA (VAZIA) INVALIDA PARA EXPORTACAO");
        }
        return new ResultadoValidacao(coletor.itens(),
                regrasDesativadas(ctx, opcoes.usarSigtap() && !referencia.isEmpty()));
    }

    /** 000005: o arquivo é de uma só competência; cada competência divergente é apontada uma vez. */
    private static void apontarCompetenciaDivergente(LinhaApac linha, String referencia, Set<String> jaApontadas,
            Coletor coletor) {
        if (!referencia.isEmpty() && !linha.cmpt().isEmpty() && !linha.cmpt().equals(referencia)
                && jaApontadas.add(linha.cmpt())) {
            coletor.adicionar(referencia, linha.numApac(), ERR, ROTULO_CORPO, "000005",
                    "COMPETENCIA (" + linha.cmpt() + ") DIFERENTE DA COMPETENCIA (" + referencia + ") DO ARQUIVO");
        }
    }
}
