package br.com.penna.web.servicos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.nucleo.referencia.Tabelas;
import br.com.penna.nucleo.remessa.Estabelecimento;
import br.com.penna.nucleo.remessa.Referencias;
import br.com.penna.nucleo.servicos.Ambiente;
import br.com.penna.nucleo.servicos.Servicos;
import br.com.penna.nucleo.validacao.Contexto;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.dados.PostgresDeTeste;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * “Gerar” o lote ({@code TestGerar} de {@code tests_ficha/test_fichas_e_lote.py}): o TXT sai idêntico ao do Conversor
 * lendo o Excel gerado, as fichas viram enviadas, os números travam e nada muda se houver erro. Dados inventados.
 */
class ExportacaoTest {

    private static final String COMPETENCIA = "202606";
    private static final LocalDateTime AGORA = LocalDateTime.of(2026, 6, 20, 10, 0, 0);
    private static final Charset CP1252 = Charset.forName("windows-1252");

    @TempDir
    Path temp;

    Path saida;
    Escrita escrita;
    Pacientes pacientes;
    Estoque estoque;
    Fichas fichas;
    Exportacao exportacao;
    Usuario ana;
    Usuario bia;
    int profissionalId;

    @BeforeEach
    void abrir() throws IOException {
        Path raiz = raiz();
        escrita = new Escrita(PostgresDeTeste.novoBanco());
        Usuarios usuarios = new Usuarios(escrita, () -> AGORA);
        pacientes = new Pacientes(escrita, () -> AGORA);
        estoque = new Estoque(escrita, () -> AGORA);
        Profissionais profissionais = new Profissionais(escrita, () -> AGORA);
        br.com.penna.nucleo.config.Configuracao config = br.com.penna.nucleo.config.Configuracao
                .ler(raiz.resolve("penna_config.example.json"));
        Contexto.Bases bases = new Contexto.Bases(Set.of("26700000"), Map.of(), Map.of(), Map.of(), Set.of(), null,
                List.of(), Map.of(), Set.of());
        Path dadosSia = raiz.resolve("dados").resolve("bases_sia");
        Tabelas tabelas = Tabelas.naPasta(dadosSia);
        Contexto.Fontes fontes = new Contexto.Fontes(tabelas, null, dadosSia, temp.resolve("sem-instalacao-antiga"),
                Set::of);
        Validacao validacao = new Validacao(s -> new Contexto.Opcoes(bases, fontes, config, true, false), Set::of);
        fichas = new Fichas(escrita, () -> AGORA, pacientes, profissionais, new Configuracao(escrita, () -> AGORA),
                estoque, validacao);
        Estabelecimento est = new Estabelecimento("ESTABELECIMENTO EXEMPLO", "EXEMPLO", "12345678000195",
                "SECRETARIA MUNICIPAL DE SAUDE EXEMPLO", "M", "1234567");
        Ambiente ambiente = new Ambiente(config, est, Referencias.ler(tabelas),
                s -> new Contexto.Opcoes(bases, fontes, config, true, false), Set::of, () -> {
                    throw new AssertionError("sem controle de numeração");
                }, temp.resolve("remessas"), () -> AGORA, () -> {
                    throw new AssertionError("os testes não geram o PDF");
                });
        exportacao = new Exportacao(escrita, () -> AGORA, validacao, estoque, () -> ambiente);
        saida = temp.resolve("saida");
        usuarios.criar("adm", "Administrador", "senha-segura-1", "administrador", "", "sistema");
        ana = usuarios.criar("ana", "Ana", "senha-segura-1", "digitador", "FATURAMENTO", "adm");
        bia = usuarios.criar("bia", "Bia", "senha-segura-1", "digitador", "SAMU", "adm");
        List<String> numeros = new ArrayList<>();
        for (int s = 1; s <= 100; s++) {
            numeros.add(EstoqueTest.numero("7", s, COMPETENCIA));
        }
        Path lista = temp.resolve("APAC OCI - " + COMPETENCIA + ".txt");
        Files.writeString(lista, EstoqueTest.textoDaSecretaria("APAC OCI", COMPETENCIA, numeros));
        estoque.importar("adm", List.of(Map.of("caminho", lista.toString())));
        Map<String, Object> prof = new HashMap<>();
        prof.put("nome", "Dr Teste");
        prof.put("cbo", "225265");
        prof.put("cnes", "1234567");
        profissionalId = profissionais.salvar(prof, "adm", null);
    }

    private static Path raiz() {
        Path r = Path.of("").toAbsolutePath();
        while (!Files.isDirectory(r.resolve("paridade"))) {
            r = r.getParent();
        }
        return r;
    }

    private String num(int sequencia) {
        return EstoqueTest.numero("7", sequencia, COMPETENCIA);
    }

    private Map<String, Object> pronta(String nome) {
        Map<String, Object> d = Amostras.paciente("nascimento", "19800101", "sexo", "F");
        d.put("nome", nome);
        int pid = pacientes.salvar(d, "ana").id();
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("paciente_id", pid);
        e.put("procedimento", "0905010035");
        e.put("data", "20260610");
        e.put("competencia", COMPETENCIA);
        e.put("profissional_id", profissionalId);
        List<Object> sec = new ArrayList<>();
        for (String c : List.of("0301010072", "0211060020", "0211060029")) {
            sec.add(new LinkedHashMap<>(Map.of("codigo", c, "quantidade", 1, "marcado", true)));
        }
        e.put("secundarios", sec);
        @SuppressWarnings("unchecked")
        Map<String, Object> f = (Map<String, Object>) fichas.salvar(ana, e, null, true).get("ficha");
        assertThat(f).containsEntry("estado", "pronta");
        return f;
    }

    private List<Map<String, Object>> duasFichas() {
        return List.of(pronta("PESSOA TESTE 0"), pronta("PESSOA TESTE 1"));
    }

    private Exportacao.ResultadoLote gerar(Usuario u, Path destinoTxt) throws IOException {
        return exportacao.gerar(u, "FATURAMENTO", COMPETENCIA, saida, true, false, destinoTxt, null);
    }

    private static List<List<String>> lerExcel(Path arquivo) throws IOException {
        try (Workbook livro = new XSSFWorkbook(Files.newInputStream(arquivo))) {
            Sheet folha = livro.getSheetAt(0);
            List<List<String>> r = new ArrayList<>();
            for (Row linha : folha) {
                List<String> celulas = new ArrayList<>();
                for (int c = 0; c < linha.getLastCellNum(); c++) {
                    celulas.add(linha.getCell(c) == null ? "" : linha.getCell(c).getStringCellValue());
                }
                r.add(celulas);
            }
            return r;
        }
    }

    @Test
    void geraTxtEExcel() throws IOException {
        duasFichas();
        Exportacao.ResultadoLote r = gerar(ana, saida.resolve("saida.txt"));
        assertThat(r.total()).isEqualTo(2);
        assertThat(r.txt().getFileName().toString().toUpperCase()).endsWith(".JUN");
        assertThat(r.excel()).exists();
        assertThat(r.fichasPdf()).isNull();
        String conteudo = new String(Files.readAllBytes(r.txt()), CP1252);
        assertThat(conteudo).startsWith("01#APAC202606000002").contains(num(1)).contains(num(2));
    }

    @Test
    void txtIdenticoAoDoConversorLendoOExcelGerado() throws IOException {
        duasFichas();
        Exportacao.ResultadoLote r = gerar(ana, saida.resolve("da_ficha.txt"));
        Path doConversor = Servicos.converterExcelParaTxt(r.excel(), saida.resolve("do_conversor.txt"), null,
                ambienteDoTeste());
        assertThat(Files.readAllBytes(r.txt())).isEqualTo(Files.readAllBytes(doConversor));
    }

    private Ambiente ambienteDoTeste() {
        try {
            var campo = Exportacao.class.getDeclaredField("ambiente");
            campo.setAccessible(true);
            @SuppressWarnings("unchecked")
            java.util.function.Supplier<Ambiente> s = (java.util.function.Supplier<Ambiente>) campo.get(exportacao);
            return s.get();
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void excelTemAsColunasDoConversorEMantemZeros() throws IOException {
        duasFichas();
        Exportacao.ResultadoLote r = gerar(ana, null);
        List<List<String>> tabela = lerExcel(r.excel());
        assertThat(tabela.get(0).subList(0, 3)).containsExactly("Numero_Apac", "Numero_Apac_Anterior",
                "Cnes_Solicitante");
        assertThat(tabela).hasSize(3);
        assertThat(tabela.get(1).get(0)).isEqualTo(num(1));
        assertThat(tabela.get(2).get(0)).isEqualTo(num(2));
        int cpf = tabela.get(0).indexOf("Cpf_Paciente");
        assertThat(tabela.stream().skip(1).map(l -> l.get(cpf).length())).containsOnly(11);
    }

    @Test
    void marcaEnviadaTravaNumerosECriaLote() throws IOException {
        List<Map<String, Object>> criadas = duasFichas();
        Exportacao.ResultadoLote r = gerar(ana, null);
        for (Map<String, Object> f : criadas) {
            Map<String, Object> atual = fichas.obter(ana, (Integer) f.get("id"));
            assertThat(atual).containsEntry("estado", "enviada");
            assertThat(estoque.estadoDoNumero((String) atual.get("numero_apac"))).hasValue("enviado");
        }
        List<Map<String, Object>> lotes = exportacao.lotes(ana, 50);
        assertThat(lotes).hasSize(1);
        assertThat(lotes.get(0)).containsEntry("id", r.loteId()).containsEntry("total", 2)
                .containsEntry("estado", "enviado");
    }

    @Test
    void segundoLoteSoLevaAsNovasEOExcelAcumula() throws IOException {
        duasFichas();
        gerar(ana, saida.resolve("a.txt"));
        pronta("TERCEIRA PESSOA");
        Exportacao.ResultadoLote r = gerar(ana, saida.resolve("b.txt"));
        assertThat(r.total()).isEqualTo(1);
        assertThat(lerExcel(r.excel())).hasSize(4);
        String txt = new String(Files.readAllBytes(r.txt()), CP1252);
        assertThat(txt).contains(num(3)).doesNotContain(num(1));
    }

    @Test
    void erroBloqueanteNaoGeraNadaENaoMudaEstado() throws IOException {
        Map<String, Object> f = pronta("MARIA TESTE");
        escrita.jdbc().sql("UPDATE ficha SET dados = REPLACE(dados, '26700000', '26710000') WHERE id = ?")
                .param(f.get("id")).update();
        assertThatThrownBy(() -> gerar(ana, null)).isInstanceOfSatisfying(Exportacao.LoteComErros.class,
                e -> assertThat(e.ocorrencias()).isNotEmpty());
        assertThat(fichas.obter(ana, (Integer) f.get("id"))).containsEntry("estado", "pronta");
        assertThat(saida).doesNotExist();
        assertThat(exportacao.lotes(ana, 50)).isEmpty();
    }

    @Test
    void semFichasProntas() {
        assertThatThrownBy(() -> gerar(ana, null)).isInstanceOf(ErroFicha.class)
                .hasMessage("Não há fichas prontas para gerar neste mês.");
    }

    @Test
    void digitadorNaoGeraDeOutroSetor() {
        duasFichas();
        assertThatThrownBy(() -> gerar(bia, null)).isInstanceOf(SemPermissao.class);
        assertThatThrownBy(() -> exportacao.conferir(bia, "FATURAMENTO", COMPETENCIA))
                .isInstanceOf(SemPermissao.class);
        assertThat(exportacao.lotes(bia, 50)).isEmpty();
    }

    @Test
    void conferirMostraORelatorioSemGerar() throws IOException {
        duasFichas();
        Map<String, Object> c = exportacao.conferir(ana, "faturamento", COMPETENCIA);
        assertThat(c).containsEntry("fichas", 2);
        @SuppressWarnings("unchecked")
        Map<String, Object> contagem = (Map<String, Object>) c.get("contagem");
        assertThat(contagem).containsEntry("erros", 0);
        assertThat(saida).doesNotExist();
        try (Stream<Path> arquivos = Files.list(temp)) {
            assertThat(arquivos.map(p -> p.getFileName().toString())).doesNotContain("remessas");
        }
        assertThat(exportacao.conferir(ana, "FATURAMENTO", "202601")).containsEntry("fichas", 0);
    }
}
