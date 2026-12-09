package br.com.penna.nucleo.servicos;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.fichas.Fichas;
import br.com.penna.nucleo.fichas.NomeArquivo;
import br.com.penna.nucleo.layout.NomesArquivo;
import br.com.penna.nucleo.layout.Planilha;
import br.com.penna.nucleo.layout.PlanilhaExcel;
import br.com.penna.nucleo.layout.Txt;
import br.com.penna.nucleo.numeracao.Distribuicao;
import br.com.penna.nucleo.numeracao.ListaNumeros;
import br.com.penna.nucleo.remessa.Comprovante;
import br.com.penna.nucleo.remessa.Demonstrativo;
import br.com.penna.nucleo.remessa.Historico;
import br.com.penna.nucleo.remessa.Remessa;
import br.com.penna.nucleo.validacao.Validador;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/**
 * Os casos de uso do Penna, sem interface ({@code penna/services}): ler e validar a planilha, converter em TXT e
 * exportar (TXT, remessa e fichas).
 */
public final class Servicos {

    private Servicos() {
    }

    /**
     * {@code resolver_sigtap}: a competência SIGTAP a usar. Seleção manual: a escolhida; Automático: o mês da planilha,
     * se o ZIP dele já está em cache (evita o mês anterior dos DBF locais); senão vazio.
     */
    public static String resolverSigtap(String escolhido, String competenciaPlanilha, Ambiente ambiente) {
        if (!escolhido.isEmpty()) {
            return escolhido;
        }
        if (competenciaPlanilha.isEmpty()) {
            return "";
        }
        try {
            return ambiente.competenciasSigtapEmCache().get().contains(competenciaPlanilha) ? competenciaPlanilha : "";
        } catch (UncheckedIOException e) {  // a pasta do cache não abre: segue com as bases locais
            return "";
        }
    }

    /**
     * {@code validar_arquivo}: lê a planilha, define a competência, resolve a base SIGTAP e valida. A escolha manda sobre
     * a planilha: todas as linhas passam a valer esse mês, para a validação e para o TXT. Com a lista de números, as
     * linhas sem {@code Numero_Apac} recebem número antes da validação.
     *
     * @param escolhaSigtap o mês escolhido ({@code ""} = Automático, o mês da planilha)
     * @param numeracao a lista de números ({@code null} ou vazia: não distribui)
     * @param progresso recebe (título, detalhe) de cada etapa
     */
    public static PlanilhaValidada validarArquivo(Path excel, String escolhaSigtap, BiConsumer<String, String> progresso,
            ListaNumeros numeracao, Ambiente ambiente) throws IOException {
        progresso.accept("Lendo a planilha…", nome(excel));
        PlanilhaExcel.Carregada lida = PlanilhaExcel.carregar(excel);
        List<Map<String, Object>> planilha = comoObjetos(lida.linhas());
        String daPlanilha = Planilha.competencia(planilha);
        String competencia = escolhaSigtap.isEmpty() ? daPlanilha : escolhaSigtap;
        if (!escolhaSigtap.isEmpty()) {
            planilha = Planilha.aplicarCompetencia(planilha, escolhaSigtap);
        }
        Distribuicao distribuicao = null;
        if (numeracao != null && numeracao.tamanho() > 0) {
            progresso.accept("Distribuindo a numeração…", numeracao.tamanho() + " números na lista");
            distribuicao = Distribuicao.distribuir(planilha, lida.linhasExcel(), numeracao,
                    ambiente.controle().get(), competencia);
            planilha = new ArrayList<>(distribuicao.linhas());
        }
        String sigtap = resolverSigtap(escolhaSigtap, competencia, ambiente);
        progresso.accept("Conferindo a consistência…", "aplicando as regras APAC-MAG — pode levar alguns segundos");
        return new PlanilhaValidada(planilha, lida.linhasExcel(), competencia,
                Validador.validar(planilha, ambiente.opcoesDeValidacao().apply(sigtap.isEmpty() ? null : sigtap)),
                daPlanilha, distribuicao);
    }

    /** {@code texto_regras_desativadas}: o aviso de validação parcial ({@code ""} quando todas as regras rodaram). */
    public static String textoRegrasDesativadas(Collection<String> regras) {
        if (regras == null || regras.isEmpty()) {
            return "";
        }
        String plural = regras.size() != 1 ? "regras desativadas" : "regra desativada";
        StringBuilder s = new StringBuilder().append(regras.size()).append(' ').append(plural)
                .append(" nesta validação (base ausente).\n");
        String sep = "";
        for (String r : regras) {
            s.append(sep).append("• ").append(r);
            sep = "\n";
        }
        return s.toString();
    }

    /**
     * {@code converter_excel_para_txt}: converte em TXT fiscal e devolve o caminho gerado. O mês dos formulários fixa o
     * final do nome ({@code .JUN}); o nome em si é livre.
     *
     * @param saida onde gravar ({@code null}: o nome sugerido, na pasta {@code Formatado} ao lado da planilha)
     * @param planilha a planilha já lida e validada, ou {@code null} para lê-la do disco
     * @throws java.io.FileNotFoundException a planilha não existe
     * @throws IllegalArgumentException a planilha está vazia
     */
    public static Path converterExcelParaTxt(Path excel, Path saida, List<? extends Map<String, ?>> planilha,
            Ambiente ambiente) throws IOException {
        List<? extends Map<String, ?>> linhas = planilha;
        if (linhas == null) {
            if (!Files.exists(excel)) {
                throw new java.io.FileNotFoundException("Arquivo não encontrado: " + excel);
            }
            linhas = PlanilhaExcel.carregar(excel).linhas();
        }
        if (linhas.isEmpty()) {
            throw new IllegalArgumentException("A planilha está vazia. Nenhuma linha foi exportada.");
        }
        String competencia = Planilha.competencia(linhas);
        Path destino;
        if (saida == null) {
            Path pai = excel.toAbsolutePath().getParent();
            Path pasta = pai.resolve("Formatado");
            Files.createDirectories(pasta);
            destino = pasta.resolve(NomesArquivo.nomeSugerido(excel, competencia));
        } else {
            destino = NomesArquivo.forcarExtensao(saida, competencia);
            Path pai = destino.toAbsolutePath().getParent();
            if (pai != null) {
                Files.createDirectories(pai);
            }
        }
        Files.write(destino, Txt.exportar(linhas, ambiente.config(), ambiente.relogio().get().toLocalDate()));
        return destino;
    }

    /** O resultado da remessa: o comprovante, o demonstrativo e o aviso de falha (vazio se deu certo). */
    private record Remessado(Path comprovante, Path demonstrativo, String aviso) {
    }

    /**
     * {@code _registrar_remessa}: nunca bloqueia a exportação. O erro vira aviso, mas não some, porque o histórico de
     * APACs depende dele.
     */
    private static Remessado registrarRemessa(Path txt, List<? extends Map<String, ?>> planilha, Ambiente ambiente) {
        try {
            LocalDateTime agora = ambiente.relogio().get();
            Remessa remessa = Historico.registrar(txt, planilha, ambiente.config(), "1", "", ambiente.pastaRemessas(),
                    agora);
            Path comprovante = Comprovante.gravar(remessa, ambiente.estabelecimento(), agora.toLocalDate(), null,
                    ambiente.pastaRemessas());
            Path padrao = Demonstrativo.destinoPadrao(planilha, ambiente.config(), ambiente.pastaRemessas());
            Path demonstrativo = Demonstrativo.gravar(planilha, ambiente.estabelecimento(), ambiente.referencias(),
                    padrao);
            return new Remessado(comprovante, demonstrativo, "");
        } catch (IOException | RuntimeException e) {  // permitido: IllegalCatch - fronteira: qualquer falha vira aviso
            String mensagem = e.getMessage();
            return new Remessado(null, null, mensagem == null || mensagem.isEmpty() ? e.getClass().getSimpleName()
                    : mensagem);
        }
    }

    /**
     * {@code exportar}: executa o plano: TXT, depois remessa, depois fichas.
     *
     * @param planilha a planilha validada
     * @param excel a planilha de origem (dá o nome do TXT e do PDF)
     */
    public static ResultadoExportacao exportar(List<? extends Map<String, ?>> planilha, Path excel,
            PlanoExportacao plano, String competencia, String extensao, BiConsumer<String, String> progresso,
            Ambiente ambiente) throws IOException {
        Path txt = null;
        Path comprovante = null;
        Path demonstrativo = null;
        String aviso = "";
        if (plano.txt()) {
            progresso.accept("Gerando o TXT fiscal…", "extensão " + (extensao.isEmpty() ? ".txt" : extensao)
                    + " — competência " + ComoPython.fatia(competencia, 0, 4) + "/" + ComoPython.fatia(competencia, 4, 6));
            txt = converterExcelParaTxt(excel, plano.destinoTxt(), planilha, ambiente);
            progresso.accept("Registrando a remessa…", "comprovante, demonstrativo e histórico");
            Remessado r = registrarRemessa(txt, planilha, ambiente);
            comprovante = r.comprovante();
            demonstrativo = r.demonstrativo();
            aviso = r.aviso();
        }
        Path fichas = null;
        int totalFichas = 0;
        if (plano.fichas()) {
            progresso.accept("Gerando as fichas em PDF…", planilha.size() + " paciente(s)");
            Path destino = plano.pastaFichas().resolve(NomeArquivo.fichas(excel.toString(), competencia));
            Fichas.Resultado r = Fichas.exportar(comoMapasGenericos(planilha), destino, ambiente.fichas().get(),
                    progresso);
            fichas = r.caminho();
            totalFichas = r.total();
        }
        return new ResultadoExportacao(txt, comprovante, demonstrativo, aviso, fichas, totalFichas);
    }

    private static List<Map<?, ?>> comoMapasGenericos(List<? extends Map<String, ?>> planilha) {
        return new ArrayList<>(planilha);
    }

    private static List<Map<String, Object>> comoObjetos(List<Map<String, String>> linhas) {
        List<Map<String, Object>> r = new ArrayList<>();
        for (Map<String, String> l : linhas) {
            r.add(new LinkedHashMap<>(l));
        }
        return r;
    }

    private static String nome(Path caminho) {
        Path n = caminho.getFileName();
        return n == null ? "" : n.toString();
    }
}
