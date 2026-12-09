package br.com.penna.web.ponte;

import br.com.penna.nucleo.config.ConfigInvalidaException;
import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.layout.NomesArquivo;
import br.com.penna.nucleo.numeracao.Arquivos;
import br.com.penna.nucleo.numeracao.ArquivoNumeros;
import br.com.penna.nucleo.numeracao.Distribuicao;
import br.com.penna.nucleo.numeracao.ListaNumeros;
import br.com.penna.nucleo.numeracao.Tipos;
import br.com.penna.nucleo.prontuarios.Leitura;
import br.com.penna.nucleo.prontuarios.Listagem;
import br.com.penna.nucleo.prontuarios.Prontuarios;
import br.com.penna.nucleo.servicos.Ambiente;
import br.com.penna.nucleo.servicos.PlanilhaValidada;
import br.com.penna.nucleo.servicos.PlanoExportacao;
import br.com.penna.nucleo.servicos.ResultadoExportacao;
import br.com.penna.nucleo.servicos.Servicos;
import br.com.penna.nucleo.validacao.ResultadoValidacao;
import br.com.penna.web.servicos.ErroUsuario;
import br.com.penna.web.servicos.Validacao;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * O Conversor (Excel para TXT, remessa e fichas em PDF) dentro do Penna Web ({@code ficha/web/conversor.py}).
 *
 * <p>É o mesmo caminho do Penna Conversor instalado, chamando o mesmo núcleo ({@code penna-nucleo}): a pessoa envia a
 * planilha, o programa confere a consistência, e só sem erro bloqueante gera o TXT, o comprovante, o demonstrativo e as
 * fichas em PDF. A diferença é só o transporte: o arquivo chega pelo navegador e o que sai é um link de download.
 * Planilha de prontuário (aba LISTAGEM) gera o PDF dos prontuários, como no Conversor.
 *
 * <p>O estado (planilha, lista de números) é de cada sessão; o histórico de remessas e o controle de números usados são
 * do servidor.
 */
final class ConversorWeb {

    /** Acima disso o filtro da LISTAGEM provavelmente não foi aplicado: pede confirmação. */
    static final int LIMITE_PRONTUARIOS = 200;
    /** O controle de números usados é um arquivo do servidor, dividido por todas as sessões. */
    private static final Object TRAVA_CONTROLE = new Object();
    private static final Set<String> EXTENSOES_EXCEL = Set.of(".xlsx", ".xlsm", ".xls");
    private static final BiConsumer<String, String> SEM_PROGRESSO = (titulo, detalhe) -> { };

    private final Supplier<Path> novaSaida;
    private final ServicosDaPonte s;
    private Path planilha;
    private boolean prontuario;
    private Listagem listagem;
    private ListaNumeros lista;
    private PlanilhaValidada validada;
    private String escolhaSigtap = "";          // "" = Automático (o mês da planilha)

    /** @param novaSaida uma pasta nova, só desta sessão, de onde saem os downloads */
    ConversorWeb(Supplier<Path> novaSaida, ServicosDaPonte servicos) {
        this.novaSaida = novaSaida;
        this.s = servicos;
    }

    private Ambiente ambiente() {
        return s.ambiente().get();
    }

    private static String extensao(Path caminho) {
        String n = caminho.getFileName() == null ? "" : caminho.getFileName().toString();
        int ponto = n.lastIndexOf('.');
        return ponto <= 0 || ponto == n.length() - 1 ? "" : n.substring(ponto).toLowerCase(Locale.ROOT);
    }

    private static String raiz(Path caminho) {
        String n = caminho.getFileName() == null ? "" : caminho.getFileName().toString();
        int ponto = n.lastIndexOf('.');
        return ponto <= 0 || ponto == n.length() - 1 ? n : n.substring(0, ponto);
    }

    // ------------------------------------------------------------------ o que a tela mostra

    private Map<String, Object> configuracao() {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            ambiente().config().verificar();
        } catch (ConfigInvalidaException erro) {
            r.put("ok", false);
            r.put("problemas", List.copyOf(erro.problemas()));
            return r;
        }
        r.put("ok", true);
        r.put("problemas", List.of());
        return r;
    }

    private Distribuicao distribuicao() {
        return validada != null ? validada.distribuicao() : null;
    }

    private Map<String, Object> numeracao() {
        Distribuicao d = distribuicao();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("total", lista != null ? lista.tamanho() : 0);
        List<Map<String, Object>> porTipo = new ArrayList<>();
        if (lista != null) {
            lista.contagem().entrySet().stream().sorted((a, b) -> ComoPython.comparar(a.getKey(), b.getKey()))
                    .forEach(e -> porTipo.add(par("rotulo", Tipos.rotulo(e.getKey()), "livres", e.getValue())));
        }
        r.put("por_tipo", porTipo);
        r.put("arquivos", lista != null ? lista.arquivos().stream().map(ArquivoNumeros::nome).toList() : List.of());
        r.put("avisos", lista != null ? List.copyOf(lista.avisos()) : List.of());
        r.put("resumo", d != null ? d.frase() : "");
        r.put("avisos_da_distribuicao", d != null ? List.copyOf(d.avisos()) : List.of());
        r.put("novos", d != null ? d.novos().size() : 0);
        List<Map<String, Object>> faltam = new ArrayList<>();
        if (d != null) {
            d.faltaram().forEach((t, linhas) -> faltam.add(par("rotulo", Tipos.rotulo(t), "linhas", linhas.size())));
        }
        r.put("faltam", faltam);
        r.put("pode_baixar", d != null && !d.novos().isEmpty());
        return r;
    }

    private static Map<String, Object> par(String k1, Object v1, String k2, Object v2) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(k1, v1);
        m.put(k2, v2);
        return m;
    }

    private Map<String, Object> sigtap(String competencia) {
        List<String> emCache;
        try {
            emCache = new ArrayList<>(ambiente().competenciasSigtapEmCache().get());
            emCache.sort((a, b) -> ComoPython.comparar(b, a));     // da mais recente para a mais antiga
        } catch (UncheckedIOException e) {
            emCache = List.of();
        }
        String alvo = escolhaSigtap.isEmpty() ? competencia : escolhaSigtap;
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("escolha", escolhaSigtap);
        r.put("em_cache", emCache);
        r.put("faltando", !alvo.isEmpty() && !emCache.contains(alvo) ? alvo : "");
        return r;
    }

    Map<String, Object> estado() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("arquivo", planilha != null ? planilha.getFileName().toString() : "");
        r.put("prontuario", prontuario);
        r.put("configuracao", configuracao());
        r.put("numeracao", numeracao());
        r.put("sigtap", sigtap(validada != null ? validada.competencia() : ""));
        if (prontuario && listagem != null) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("pacientes", listagem.pacientes().size());
            p.put("total", listagem.total());
            p.put("ocultos", listagem.ocultos());
            p.put("limite", LIMITE_PRONTUARIOS);
            r.put("prontuarios", p);
        }
        if (validada != null) {
            r.put("conferencia", conferencia(validada));
        }
        return r;
    }

    private static Map<String, Object> conferencia(PlanilhaValidada v) {
        ResultadoValidacao.Resumo resumo = v.ocorrencias().resumo();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("competencia", v.competencia());
        r.put("competencia_planilha", v.competenciaPlanilha());
        r.put("extensao", NomesArquivo.extensao(v.competencia()));
        r.put("linhas", v.planilha().size());
        r.put("erros", resumo.erros());
        r.put("avisos", resumo.avisos());
        r.put("ocorrencias", Validacao.comoDicts(v.ocorrencias().ocorrencias()));
        r.put("regras_desativadas", Servicos.textoRegrasDesativadas(v.ocorrencias().regrasDesativadas()));
        return r;
    }

    // ------------------------------------------------------------------ planilha

    Map<String, Object> carregar(Path caminho) throws IOException {
        if (!EXTENSOES_EXCEL.contains(extensao(caminho))) {
            throw new ErroUsuario("Envie uma planilha Excel (.xlsx, .xlsm ou .xls).");
        }
        planilha = caminho;
        validada = null;
        prontuario = false;
        listagem = null;
        escolhaSigtap = "";
        if (Leitura.ehArquivoDeProntuario(caminho)) {
            prontuario = true;
            listagem = Leitura.lerListagem(caminho);
        } else {
            validar();
        }
        return estado();
    }

    private PlanilhaValidada validar() throws IOException {
        if (planilha == null || !Files.isRegularFile(planilha)) {
            throw new ErroUsuario("Envie a planilha Excel primeiro.");
        }
        validada = Servicos.validarArquivo(planilha, escolhaSigtap, SEM_PROGRESSO, lista, ambiente());
        return validada;
    }

    Map<String, Object> conferirDeNovo() throws IOException {
        if (prontuario) {
            return estado();
        }
        validar();
        return estado();
    }

    Map<String, Object> limpar() {
        planilha = null;
        validada = null;
        prontuario = false;
        listagem = null;
        escolhaSigtap = "";
        return estado();
    }

    // ------------------------------------------------------------------ SIGTAP

    private static boolean competenciaValida(String competencia) {
        return competencia.length() == 6 && competencia.chars().allMatch(c -> c >= '0' && c <= '9');
    }

    Map<String, Object> escolherSigtap(String competencia) throws IOException {
        String c = ComoPython.strip(competencia);
        if (!c.isEmpty() && !competenciaValida(c)) {
            throw new ErroUsuario("Competência inválida.");
        }
        escolhaSigtap = c;
        return conferirDeNovo();
    }

    Map<String, Object> baixarSigtap(String competencia) throws IOException {
        String c = ComoPython.strip(competencia);
        if (!competenciaValida(c)) {
            throw new ErroUsuario("Competência inválida.");
        }
        Optional<Path> destino = s.baixarSigtap().apply(c);
        if (destino.isEmpty()) {
            throw new ErroUsuario("Não consegui baixar a base SIGTAP de " + c.substring(0, 4) + "/" + c.substring(4)
                    + " do DATASUS agora. Tente de novo mais tarde.");
        }
        s.limparSigtap().run();
        return conferirDeNovo();
    }

    // ------------------------------------------------------------------ numerações

    Map<String, Object> adicionarNumeros(List<Path> caminhos) throws IOException {
        if (prontuario) {
            throw new ErroUsuario("O Excel carregado é de prontuário: as numerações de APAC não se aplicam a ele.");
        }
        ListaNumeros juntas = lista;
        for (Path caminho : caminhos) {
            ListaNumeros nova;
            try {
                nova = ListaNumeros.lerArquivo(caminho);
            } catch (IOException erro) {
                throw new ErroUsuario("Não foi possível ler o arquivo de numeração: " + erro.getMessage());
            }
            juntas = juntas == null ? nova : juntas.juntar(nova);
        }
        lista = juntas;
        if (planilha != null && Files.isRegularFile(planilha) && juntas != null && juntas.tamanho() > 0) {
            validar();
        }
        return estado();
    }

    Map<String, Object> removerNumeros() throws IOException {
        lista = null;
        if (planilha != null && Files.isRegularFile(planilha) && !prontuario) {
            validar();
        }
        return estado();
    }

    /** {@code excel} (a planilha com a numeração), {@code sobras} ou {@code usados}; o arquivo gerado nesta sessão. */
    Path baixarNumeros(String quais) throws IOException {
        Distribuicao d = distribuicao();
        Path saida = novaSaida.get();
        if (quais.equals("excel")) {
            if (d == null || d.novos().isEmpty() || planilha == null) {
                throw new ErroUsuario("Não há numeração distribuída para baixar.");
            }
            String ext = extensao(planilha);
            String sufixo = ext.equals(".xlsx") || ext.equals(".xlsm") ? planilha.getFileName().toString()
                    .substring(raiz(planilha).length()) : ".xlsx";
            return salvarPlanilhaNumerada(planilha, d, saida.resolve(raiz(planilha) + "_numerado" + sufixo));
        }
        if (quais.equals("sobras") || quais.equals("usados")) {
            List<String> numeros;
            if (d != null) {
                numeros = quais.equals("sobras") ? d.sobras() : d.usados();
            } else if (lista != null) {
                Map<String, Map<Object, Object>> usados = ambiente().controle().get().usados();
                numeros = lista.numeros().stream().filter(n -> usados.containsKey(n) == quais.equals("usados"))
                        .toList();
            } else {
                numeros = List.of();
            }
            if (numeros.isEmpty()) {
                throw new ErroUsuario("Não há números para baixar.");
            }
            Path destino = saida.resolve(quais.equals("sobras") ? "numeros_que_sobraram.txt" : "numeros_usados.txt");
            Arquivos.salvarLista(numeros, destino);
            return destino;
        }
        throw new ErroUsuario("Escolha inválida.");
    }

    /**
     * {@code salvar_planilha_numerada} ({@code penna/numeracao/arquivos.py}; o núcleo ainda não tem): cópia da planilha
     * com {@code Numero_Apac} preenchido, o original nunca muda. {@code .xlsx} e {@code .xlsm} mantêm formatação e
     * demais colunas (só as células de número mudam, como texto); {@code .xls} (ou planilha sem a coluna) vira um
     * {@code .xlsx} novo só com os dados lidos. Devolve o caminho realmente gravado.
     */
    static Path salvarPlanilhaNumerada(Path origem, Distribuicao distribuicao, Path destino) throws IOException {
        String ext = extensao(origem);
        if (ext.equals(".xlsx") || ext.equals(".xlsm")) {
            try (InputStream entrada = Files.newInputStream(origem); Workbook livro = new XSSFWorkbook(entrada)) {
                Sheet folha = livro.getSheetAt(livro.getActiveSheetIndex());
                Integer coluna = colunaDoNumero(folha);
                if (coluna != null) {
                    CellStyle texto = livro.createCellStyle();
                    texto.setDataFormat(livro.createDataFormat().getFormat("@"));
                    for (Map.Entry<Integer, String> e : distribuicao.novos().entrySet()) {
                        Row linha = folha.getRow(e.getKey() - 1);
                        if (linha == null) {
                            linha = folha.createRow(e.getKey() - 1);
                        }
                        Cell celula = linha.getCell(coluna);
                        if (celula == null) {
                            celula = linha.createCell(coluna);
                        }
                        celula.setCellStyle(texto);
                        celula.setCellValue(e.getValue());
                    }
                    try (OutputStream saida = Files.newOutputStream(destino)) {
                        livro.write(saida);
                    }
                    return destino;
                }
            }
        }
        Path xlsx = destino.resolveSibling(raiz(destino) + ".xlsx");
        gravarLinhas(distribuicao.linhas(), xlsx);
        return xlsx;
    }

    private static Integer colunaDoNumero(Sheet folha) {
        Row cabecalho = folha.getRow(folha.getFirstRowNum());
        if (cabecalho == null || cabecalho.getRowNum() != 0) {
            return null;
        }
        DataFormatter formato = new DataFormatter();
        for (Cell c : cabecalho) {
            if (ComoPython.strip(formato.formatCellValue(c)).toLowerCase(Locale.ROOT).equals("numero_apac")) {
                return c.getColumnIndex();
            }
        }
        return null;
    }

    /** O {@code DataFrame.to_excel(index=False)} das linhas lidas (todas as colunas como texto). */
    private static void gravarLinhas(List<Map<String, Object>> linhas, Path destino) throws IOException {
        List<String> colunas = new ArrayList<>();
        for (Map<String, Object> l : linhas) {
            for (String c : l.keySet()) {
                if (!colunas.contains(c)) {
                    colunas.add(c);
                }
            }
        }
        try (XSSFWorkbook livro = new XSSFWorkbook(); OutputStream saida = Files.newOutputStream(destino)) {
            XSSFSheet folha = livro.createSheet("Sheet1");
            Row cab = folha.createRow(0);
            for (int c = 0; c < colunas.size(); c++) {
                cab.createCell(c).setCellValue(colunas.get(c));
            }
            for (int i = 0; i < linhas.size(); i++) {
                Row linha = folha.createRow(i + 1);
                for (int c = 0; c < colunas.size(); c++) {
                    Object v = linhas.get(i).get(colunas.get(c));
                    if (v != null && !v.toString().isEmpty()) {
                        linha.createCell(c).setCellValue(v.toString());
                    }
                }
            }
            livro.write(saida);
        }
    }

    // ------------------------------------------------------------------ gerar

    /** Confere de novo e, sem erro bloqueante, gera o que foi marcado. {@code reprovada} traz o relatório. */
    Map<String, Object> gerar(boolean txt, boolean fichas) throws IOException {
        if (prontuario) {
            throw new ErroUsuario("A planilha carregada é de prontuário: use \"Gerar prontuários\".");
        }
        if (!(txt || fichas)) {
            throw new ErroUsuario("Marque TXT fiscal, Fichas em PDF ou os dois antes de gerar.");
        }
        Ambiente amb = ambiente();
        try {
            amb.config().verificar();
        } catch (ConfigInvalidaException erro) {
            throw new ErroUsuario("O penna_config.json do servidor está ausente, corrompido ou com valores de fábrica; "
                    + "sem ele o arquivo sairia com a identidade de outro estabelecimento. "
                    + String.join(" ", erro.problemas()));
        }
        PlanilhaValidada v = validar();
        Map<String, Object> conf = conferencia(v);
        Map<String, Object> r = new LinkedHashMap<>();
        if (((Integer) conf.get("erros")) > 0) {
            r.put("reprovada", true);
            r.put("conferencia", conf);
            r.put("numeracao", numeracao());
            return r;
        }
        Path saida = novaSaida.get();
        PlanoExportacao plano = new PlanoExportacao(txt, fichas,
                txt ? saida.resolve(NomesArquivo.nomeSugerido(planilha, v.competencia())) : null, fichas ? saida : null);
        String ext = NomesArquivo.extensao(v.competencia());
        ResultadoExportacao resultado = Servicos.exportar(v.planilha(), planilha, plano, v.competencia(), ext,
                SEM_PROGRESSO, amb);
        String avisoControle = "";
        Distribuicao d = v.distribuicao();
        if (d != null && txt && !d.chaves().isEmpty()) {
            try {
                synchronized (TRAVA_CONTROLE) {
                    amb.controle().get().registrar(d.chaves(), amb.relogio().get());
                }
            } catch (IOException e) {
                avisoControle = "O TXT foi gerado, mas não consegui gravar o controle dos números usados.";
            }
        }
        r.put("reprovada", false);
        r.put("conferencia", conf);
        r.put("numeracao", numeracao());
        r.put("aviso_controle", avisoControle);
        r.put("txt", resultado.txt());
        r.put("comprovante", resultado.comprovante());
        r.put("demonstrativo", resultado.demonstrativo());
        r.put("aviso_remessa", resultado.avisoRemessa());
        r.put("fichas", resultado.fichas());
        r.put("total_fichas", resultado.totalFichas());
        return r;
    }

    Map<String, Object> gerarProntuarios(boolean confirmar) throws IOException {
        if (!prontuario || listagem == null || planilha == null) {
            throw new ErroUsuario("Envie uma planilha de prontuário (com a aba LISTAGEM) primeiro.");
        }
        int n = listagem.pacientes().size();
        if (n == 0) {
            throw new ErroUsuario("Nenhum paciente visível na LISTAGEM. Aplique o filtro no Excel, salve e envie de novo.");
        }
        Map<String, Object> r = new LinkedHashMap<>();
        if (n > LIMITE_PRONTUARIOS && !confirmar) {
            r.put("confirmar", true);
            r.put("pacientes", n);
            return r;
        }
        Path destino = novaSaida.get().resolve(Prontuarios.nomeArquivo(planilha.toString(),
                s.relogio().get().toLocalDate()));
        Prontuarios.Resultado feito = Prontuarios.exportar(listagem.pacientes(), destino, s.modeloProntuario().get(),
                SEM_PROGRESSO);
        r.put("confirmar", false);
        r.put("arquivo", feito.caminho());
        r.put("quantidade", feito.total());
        return r;
    }
}
