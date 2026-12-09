package br.com.penna.nucleo.servicos;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.fichas.Fichas;
import br.com.penna.nucleo.numeracao.Controle;
import br.com.penna.nucleo.remessa.Estabelecimento;
import br.com.penna.nucleo.remessa.Referencias;
import br.com.penna.nucleo.validacao.Contexto;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * O que o Python lê de variáveis globais (o {@code penna_config.json}, as pastas, o relógio, as bases) e aqui é entregue
 * de fora, para os casos de uso poderem ser testados e rodar em mais de um lugar.
 *
 * @param config o {@code penna_config.json}
 * @param estabelecimento os dados do estabelecimento do comprovante e do demonstrativo
 * @param referencias as descrições de procedimentos do demonstrativo
 * @param opcoesDeValidacao as opções da validação para a competência SIGTAP ({@code null} = as bases locais)
 * @param competenciasSigtapEmCache as competências SIGTAP já baixadas ({@code listar_competencias_cache}); pode lançar
 *     {@link java.io.UncheckedIOException} se a pasta do cache não abre
 * @param controle o controle da numeração das APACs
 * @param pastaRemessas onde ficam as remessas, comprovantes e demonstrativos
 * @param relogio o "agora" (a data do TXT, o comprovante e a pasta da remessa)
 * @param fichas o contexto do PDF das fichas, lido só se o plano pede fichas
 */
public record Ambiente(Configuracao config, Estabelecimento estabelecimento, Referencias referencias,
        Function<String, Contexto.Opcoes> opcoesDeValidacao, Supplier<Set<String>> competenciasSigtapEmCache,
        Supplier<Controle> controle, Path pastaRemessas, Supplier<LocalDateTime> relogio,
        Supplier<Fichas.Contexto> fichas) {
}
