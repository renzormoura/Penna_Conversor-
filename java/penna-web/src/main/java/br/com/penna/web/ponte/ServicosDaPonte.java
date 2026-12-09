package br.com.penna.web.ponte;

import br.com.penna.nucleo.fichas.Modelo;
import br.com.penna.nucleo.servicos.Ambiente;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.servicos.Catalogo;
import br.com.penna.web.servicos.Cids;
import br.com.penna.web.servicos.Configuracao;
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
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Tudo o que a ponte aciona ({@code ficha/ui/ponte.py} importa os módulos de {@code ficha.servicos}; aqui eles chegam
 * prontos, de fora). Os serviços são os mesmos para todas as sessões; o estado da sessão fica na ponte.
 *
 * @param escrita o banco (transações de escrita e leituras)
 * @param relogio o "agora" (competência de trabalho, nome do Excel de pacientes, auditoria)
 * @param catalogo o catálogo de procedimentos da competência ({@code catalogo.carregar(competencia)}); pode lançar
 *     {@link Catalogo.CatalogoIndisponivel}. Use {@link #memorizado} para guardar por competência, como o Python
 * @param ambiente o ambiente do núcleo (config, remessas, controle da numeração, bases), para o Conversor Excel
 * @param baixarSigtap {@code sigtap.baixar_competencia}: o ZIP da competência em disco, ou vazio se não conseguiu
 * @param limparSigtap {@code sigtap.limpar_cache_memoria}, chamado depois de um download
 * @param modeloProntuario o modelo do prontuário em PDF ({@code dados/modelo_prontuario.xlsx})
 */
public record ServicosDaPonte(Escrita escrita, Supplier<LocalDateTime> relogio, Usuarios usuarios,
        Pacientes pacientes, Profissionais profissionais, Estoque estoque, Fichas fichas, Exportacao exportacao,
        Importador importador, ImportadorBanco importadorBanco, ImportadorProfissionais importadorProfissionais,
        Painel painel, ResumoMaster resumoMaster, Configuracao configuracao, Cids cids,
        Function<String, Catalogo> catalogo, Supplier<Ambiente> ambiente,
        Function<String, Optional<Path>> baixarSigtap, Runnable limparSigtap, Supplier<Modelo> modeloProntuario) {

    /**
     * O {@code _cache} do {@code catalogo.carregar}: cada competência é montada uma vez. Falha (catálogo indisponível)
     * não fica guardada, como no Python.
     */
    public static Function<String, Catalogo> memorizado(Function<String, Catalogo> carregar) {
        Map<String, Catalogo> guardados = new ConcurrentHashMap<>();
        return competencia -> guardados.computeIfAbsent(competencia == null ? "" : competencia, carregar);
    }
}
