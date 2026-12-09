package br.com.penna.web.servicos;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.JsonPython;
import br.com.penna.nucleo.layout.Colunas;
import br.com.penna.nucleo.layout.NomesArquivo;
import br.com.penna.nucleo.servicos.Ambiente;
import br.com.penna.nucleo.servicos.PlanoExportacao;
import br.com.penna.nucleo.servicos.ResultadoExportacao;
import br.com.penna.nucleo.servicos.Servicos;
import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import tools.jackson.databind.ObjectMapper;

/**
 * “Gerar”: das fichas prontas sai o TXT, o Excel atualizado e as fichas em PDF (D-30), com o código do Conversor
 * ({@code ficha/servicos/exportacao.py}). O TXT sai do mesmo caminho do Conversor
 * ({@link Servicos#exportar}), a partir das linhas das fichas: <b>idêntico</b> ao de uma planilha equivalente. Só depois
 * de os arquivos estarem gravados as fichas passam a <b>enviadas</b> e os números ficam travados.
 */
public final class Exportacao {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** O que um lote gerou. */
    public record ResultadoLote(int loteId, int total, Path txt, Path excel, Path fichasPdf, Path comprovante,
            Path demonstrativo, String avisoRemessa) {
    }

    /** O conjunto de fichas tem erro bloqueante: nada foi gerado ({@link #ocorrencias()} mostra onde). */
    public static class LoteComErros extends ErroFicha {

        private static final long serialVersionUID = 1L;

        private final transient List<Map<String, Object>> ocorrencias;

        public LoteComErros(List<Map<String, Object>> ocorrencias) {
            super("Há erros bloqueantes nas fichas. Corrija antes de gerar os arquivos.");
            this.ocorrencias = ocorrencias;
        }

        public List<Map<String, Object>> ocorrencias() {
            return ocorrencias;
        }
    }

    private final Escrita escrita;
    private final Supplier<LocalDateTime> relogio;
    private final Validacao validacao;
    private final Estoque estoque;
    private final Supplier<Ambiente> ambiente;

    public Exportacao(Escrita escrita, Supplier<LocalDateTime> relogio, Validacao validacao, Estoque estoque,
            Supplier<Ambiente> ambiente) {
        this.escrita = escrita;
        this.relogio = relogio;
        this.validacao = validacao;
        this.estoque = estoque;
        this.ambiente = ambiente;
    }

    private List<Map<String, Object>> prontas(String setor, String competencia) {
        return escrita.jdbc().sql("SELECT * FROM ficha WHERE setor = ? AND competencia = ? AND estado = 'pronta' "
                + "ORDER BY id").params(setor, competencia).query().listOfRows();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> linha(Object dados) {
        Map<String, Object> m = JSON.readValue(dados.toString(), Map.class);
        Map<String, String> r = new LinkedHashMap<>();
        ((Map<String, Object>) m.get("linha")).forEach((k, v) -> r.put(k, v == null ? "" : v.toString()));
        return r;
    }

    private static void exigir(Usuario usuario, String setor) {
        if (!usuario.veTodosOsSetores() && !usuario.setor().equals(setor)) {
            throw new SemPermissao("Você só pode gerar os arquivos do seu setor.");
        }
    }

    private static String setorNormal(String setor) {
        return ComoPython.strip(setor).toUpperCase(Locale.ROOT);
    }

    /** {@code conferir}: o conjunto das fichas prontas com as regras do Conversor, sem gerar nada. */
    public Map<String, Object> conferir(Usuario usuario, String setor, String competencia) {
        String s = setorNormal(setor);
        exigir(usuario, s);
        List<Map<String, Object>> prontas = prontas(s, competencia);
        Map<String, Object> r = new LinkedHashMap<>();
        if (prontas.isEmpty()) {
            r.put("fichas", 0);
            r.put("ocorrencias", List.of());
            r.put("contagem", Map.of("erros", 0, "avisos", 0));
            return r;
        }
        var ocorrencias = validacao.validar(prontas.stream().map(p -> linha(p.get("dados"))).toList(), competencia)
                .ocorrencias();
        r.put("fichas", prontas.size());
        r.put("ocorrencias", Validacao.comoDicts(ocorrencias));
        r.put("contagem", Validacao.contagem(ocorrencias));
        return r;
    }

    /** {@code _tabela_do_mes}: todas as fichas do setor no mês (prontas e já enviadas): o “Excel atualizado”. */
    private List<Map<String, Object>> tabelaDoMes(String setor, String competencia) {
        List<Map<String, Object>> linhas = escrita.jdbc().sql("SELECT dados FROM ficha WHERE setor = ? AND "
                + "competencia = ? AND estado IN ('pronta', 'enviada', 'em_conferencia', 'fechada') ORDER BY id")
                .params(setor, competencia).query().listOfRows();
        return Validacao.tabela(linhas.stream().map(l -> linha(l.get("dados"))).toList());
    }

    /** O {@code DataFrame.to_excel(index=False)}: cabeçalho e linhas, tudo como texto; vazio fica em branco. */
    static void gravarExcel(List<Map<String, Object>> tabela, Path destino) throws IOException {
        List<String> colunas = new ArrayList<>(Colunas.PLANILHA);
        for (Map<String, Object> l : tabela) {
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
            for (int i = 0; i < tabela.size(); i++) {
                Row linha = folha.createRow(i + 1);
                for (int c = 0; c < colunas.size(); c++) {
                    Object v = tabela.get(i).get(colunas.get(c));
                    if (v != null && !v.toString().isEmpty()) {
                        linha.createCell(c).setCellValue(v.toString());
                    }
                }
            }
            livro.write(saida);
        }
    }

    /** {@code gerar}: gera os arquivos do lote e marca as fichas como enviadas; nada muda se algo falhar antes. */
    public ResultadoLote gerar(Usuario usuario, String setor, String competencia, Path pasta, boolean txt,
            boolean fichasPdf, Path destinoTxt, BiConsumer<String, String> progresso) throws IOException {
        String s = setorNormal(setor);
        exigir(usuario, s);
        BiConsumer<String, String> p = progresso != null ? progresso : (t, d) -> { };
        List<Map<String, Object>> prontas = prontas(s, competencia);
        if (prontas.isEmpty()) {
            throw new ErroFicha("Não há fichas prontas para gerar neste mês.");
        }
        p.accept("Conferindo as fichas…", prontas.size() + " ficha(s)");
        List<Map<String, String>> linhas = prontas.stream().map(f -> linha(f.get("dados"))).toList();
        var ocorrencias = validacao.validar(linhas, competencia).ocorrencias();
        if (ocorrencias.stream().anyMatch(o -> o.bloqueia())) {
            throw new LoteComErros(Validacao.comoDicts(ocorrencias));
        }

        Files.createDirectories(pasta);
        Path excel = pasta.resolve("Fichas_" + s + "_" + competencia + ".xlsx");
        p.accept("Atualizando o Excel…", excel.getFileName().toString());
        gravarExcel(tabelaDoMes(s, competencia), excel);

        List<Map<String, Object>> tabela = Validacao.tabela(linhas);
        long anteriores = escrita.jdbc().sql("SELECT COUNT(*) FROM lote WHERE setor = ? AND competencia = ?")
                .params(s, competencia).query(Long.class).single();
        String base = s + "_" + competencia + "_lote" + (anteriores + 1);
        Path destino = destinoTxt;
        if (txt && destino == null) {
            destino = pasta.resolve("APAC_" + base + ".txt");
        }
        Ambiente amb = ambiente.get();
        ResultadoExportacao resultado = Servicos.exportar(tabela, excel, new PlanoExportacao(txt, false, destino, null),
                competencia, NomesArquivo.extensao(competencia), p, amb);
        Path pdf = null;
        if (fichasPdf) {
            p.accept("Gerando as fichas em PDF…", tabela.size() + " paciente(s)");
            pdf = br.com.penna.nucleo.fichas.Fichas.exportar(new ArrayList<Map<?, ?>>(tabela),
                    pasta.resolve("Fichas_" + base + ".pdf"), amb.fichas().get(), p).caminho();
        }

        Path txtGerado = resultado.txt();
        Path pdfFinal = pdf;
        int loteId = escrita.executar(jdbc -> {
            LocalDateTime agora = relogio.get();
            String carimbo = Auditoria.carimbo(agora);
            Map<String, Object> arquivos = new LinkedHashMap<>();
            arquivos.put("txt", txtGerado == null ? "" : txtGerado.toString());
            arquivos.put("excel", excel.toString());
            arquivos.put("fichas", pdfFinal == null ? "" : pdfFinal.toString());
            int id = jdbc.sql("INSERT INTO lote (setor, competencia, estado, arquivos, total, criado_em, criado_por) "
                    + "VALUES (?, ?, 'enviado', ?, ?, ?, ?) RETURNING id").params(s, competencia,
                    JsonPython.linha(arquivos, false), prontas.size(), carimbo, usuario.login())
                    .query(Integer.class).single();
            for (Map<String, Object> ficha : prontas) {
                jdbc.sql("UPDATE ficha SET estado = 'enviada', lote_id = ?, atualizado_em = ?, atualizado_por = ? "
                        + "WHERE id = ?").params(id, carimbo, usuario.login(), ficha.get("id")).update();
                estoque.marcarEnviadoCom(jdbc, (String) ficha.get("numero_apac"), usuario.login());
                Auditoria.registrar(jdbc, agora, usuario.login(), "ficha", ficha.get("id"), "enviar", null,
                        Map.of("lote", id));
            }
            Map<String, Object> depois = new LinkedHashMap<>();
            depois.put("total", prontas.size());
            depois.put("setor", s);
            depois.put("competencia", competencia);
            Auditoria.registrar(jdbc, agora, usuario.login(), "lote", id, "gerar", null, depois);
            return id;
        });
        return new ResultadoLote(loteId, prontas.size(), txtGerado, excel, pdfFinal, resultado.comprovante(),
                resultado.demonstrativo(), resultado.avisoRemessa());
    }

    /** {@code lotes}: os lotes visíveis ao usuário, os mais novos primeiro. */
    public List<Map<String, Object>> lotes(Usuario usuario, int limite) {
        if (usuario.veTodosOsSetores()) {
            return escrita.jdbc().sql("SELECT * FROM lote ORDER BY id DESC LIMIT ?").param(limite).query()
                    .listOfRows();
        }
        return escrita.jdbc().sql("SELECT * FROM lote WHERE setor = ? ORDER BY id DESC LIMIT ?")
                .params(usuario.setor(), limite).query().listOfRows();
    }

    static UncheckedIOException io(IOException e) {
        return new UncheckedIOException(e);
    }
}
