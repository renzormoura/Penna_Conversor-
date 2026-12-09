package br.com.penna.nucleo.fichas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.nucleo.referencia.Tabelas;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Os testes do Python das fichas ({@code tests/test_fichas.py}), portados: a montagem cobre a linha inteira, os
 * formatos do formulário, o nome do PDF, o PDF único com índice, só o que o paciente tem e a ficha em uma página.
 *
 * <p>Ficam de fora as opções de exportação da tela (Tkinter), a busca do modelo no executável e o reportlab ausente.
 */
class FichasTest {

    private static Fichas.Contexto ctx;
    private static Modelo modelo;

    @TempDir
    Path tmp;

    @BeforeAll
    static void carregar() throws IOException {
        Path raiz = raiz();
        modelo = Modelo.ler(raiz.resolve("dados").resolve(Constantes.NOME_TEMPLATE), null);
        Map<String, String> desc = TextoFicha.descricoes(
                Tabelas.naPasta(raiz.resolve("dados").resolve("bases_sia")).carregar("S_PA").orElseThrow());
        ctx = new Fichas.Contexto(modelo, "ESTABELECIMENTO DE TESTE", desc);
    }

    private static Path raiz() {
        for (Path p = Path.of("").toAbsolutePath(); p != null; p = p.getParent()) {
            if (Files.isRegularFile(p.resolve("dados").resolve(Constantes.NOME_TEMPLATE))) {
                return p;
            }
        }
        throw new IllegalStateException("dados/" + Constantes.NOME_TEMPLATE + " não encontrado");
    }

    /** Linha equivalente à ficha da aba OCI OFTALMOLOGIA do Excel modelo (dados inventados). */
    static Map<String, Object> linhaModelo() {
        Map<String, Object> l = new LinkedHashMap<>();
        String[] pares = {
            "Numero_Apac", "3399999999999", "Competencia", "202508", "Cnes_Solicitante", "1234567",
            "Cnes_Executante", "1234567", "Inicio_Validade", "20250801", "Fim_Validade", "20251130",
            "Tipo_Apac", "003", "Tipo_Atendimento", "01", "Cpf_Paciente", "11144477735",
            "Cns_Paciente", "712345678901234", "Nome_Paciente", "MARIA CLARA DE ALMEIDA",
            "Nome_Da_Mae", "JOANA DE ALMEIDA", "Nome_Do_Responsavel", "",
            "Nome_Profissional", "ROBERTO CARLOS FERREIRA LIMA", "Cep", "01001000", "Logradouro", "31",
            "Rua", "RUA DAS FLORES", "Numero_Endereco", "123", "Codigo_Logradouro", "31", "Complemento", "",
            "Bairro", "CENTRO", "Telefone", "21912345678", "Email", "", "Codigo_Municipio", "3550308",
            "IBGE", "3550308", "Nome_Municipio", "MUNICIPIO EXEMPLO", "Raca", "1", "Data_Nascimento", "19850412",
            "Sexo", "F", "Etnia", "", "Cod_Procedimento", "0905010035", "Cbo", "225265", "Quantidade", "1",
            "Cns_Executante", "123456789012345", "Cid_Princ", "H40", "Cid_Secun", "", "Cid_Causas_Assoc", "H00, H52",
            "Motivo_Saida", "11", "Data_Alta_Obito", "20250929", "Carater_Atend", "01",
            "Data_Solicitacao", "20250728", "Data_Autorizacao", "20250801", "Autorizador_Cns", "712345678901235",
            "Autorizador_Cpf", "12345678909", "Autorizador_Nome", "ROBERTO CARLOS FERREIRA LIMA",
            "Cod_Orgao_Emiss", "M355030001", "Medico_Cns", "712345678901235", "Medico_Cpf", "12345678909",
            "Medico_Nome", "ROBERTO CARLOS FERREIRA LIMA", "Situacao_De_Rua", "N",
            "Numero_Apac_Anterior", "000000000000/0", "Nacionalidade", "10", "No_Prontuario", "", "Equipe", "",
            "Equipe_Area", "", "Cnes_Terceiro", "", "Servico", "", "Classif", "", "Cnpj_Fornecedor", "",
            "Num_Nota_Fiscal", "", "Data_Identificacao", "20250728", "INE", "", "Fonte_Orcamentaria", "",
            "Emenda_Parlamentar", "", "Sec1_Cod_Procedimento", "021106023", "Sec1_Cbo", "225265",
            "Sec1_Quantidade", "1",
        };
        for (int i = 0; i < pares.length; i += 2) {
            l.put(pares[i], pares[i + 1]);
        }
        for (int i = 2; i <= 8; i++) {
            l.put("Sec" + i + "_Cod_Procedimento", "");
            l.put("Sec" + i + "_Cbo", "");
            l.put("Sec" + i + "_Quantidade", "");
        }
        return l;
    }

    private static Ficha montar(Map<?, ?> linha) {
        return Conteudo.montar(modelo, linha, ctx.estabelecimento(), ctx.descricoes());
    }

    private static String textoDaFicha(Ficha f) {
        List<String> partes = new ArrayList<>();
        for (Ficha.Bloco b : f.blocos()) {
            partes.add(b.titulo());
            for (Ficha.Item i : b.itens()) {
                partes.add(i.rotulo());
                partes.add(i.valor());
            }
        }
        return String.join("\n", partes);
    }

    private static Set<String> rotulosExtras(Ficha f) {
        Set<String> r = new HashSet<>();
        f.extras().forEach(i -> r.add(i.rotulo()));
        return r;
    }

    /** Os textos desenhados, página por página (o canvas falso do Python). */
    static List<List<String>> textosDaFicha(Map<?, ?> linha) throws IOException {
        TelaGravada tela = new TelaGravada(1, 1);
        Fichas.gerar(linha, tela, ctx);
        return paginas(tela);
    }

    static List<List<String>> paginas(TelaGravada tela) {
        List<List<String>> paginas = new ArrayList<>();
        List<String> atual = new ArrayList<>();
        for (String ch : tela.chamadas()) {
            String[] p = ch.split("\t", -1);
            if (p[0].startsWith("texto")) {
                atual.add(p[3]);
            } else if (p[0].equals("nova_pagina")) {
                paginas.add(atual);
                atual = new ArrayList<>();
            }
        }
        return paginas;
    }

    private static String desenhado(Map<?, ?> linha) throws IOException {
        return String.join("\n", textosDaFicha(linha).stream().flatMap(List::stream).toList());
    }

    // ------------------------------------------------------------------ montar ficha

    @Test
    void cobreTodaALinha() {
        Map<String, Object> linha = linhaModelo();
        Ficha f = montar(linha);
        Set<String> rotulos = rotulosExtras(f);
        linha.forEach((coluna, valor) -> {
            if (!String.valueOf(valor).isBlank()) {
                assertThat(f.cobertos().contains(coluna) || rotulos.contains(TextoFicha.rotuloColuna(coluna) + ":"))
                        .as("coluna " + coluna + " não aparece em nenhuma seção da ficha").isTrue();
            }
        });
    }

    @Test
    void valoresDoModeloComFormatos() {
        String texto = textoDaFicha(montar(linhaModelo()));
        for (String esperado : List.of("MARIA CLARA DE ALMEIDA", "3399999999999", "1234567", "M355030001",
                "111.444.777-35", "12/04/1985", "28/07/2025", "01/08/2025", "01001-000", "1 - BRANCO",
                "F - FEMININO", "2025/08", "11 - ALTA CURADO", "09.05.01.003-5", "02.11.06.023", "H40", "H00",
                "DADOS DO PACIENTE", "DADOS DO SOLICITANTE", "EMISSOR DA OCI", "ENCERRAMENTO DA APAC",
                "MÉDICO AUTORIZADOR DA APAC")) {
            assertThat(texto).contains(esperado);
        }
    }

    @Test
    void extrasListamColunasForaDasSecoes() {
        Set<String> rotulos = rotulosExtras(montar(linhaModelo()));
        assertThat(rotulos).contains("COMPETENCIA:", "INICIO VALIDADE:")
                .doesNotContain("EQUIPE:", "CNPJ FORNECEDOR:", "NOME PACIENTE:");
    }

    @Test
    void colunaVaziaViraExtraComValor() {
        Map<String, Object> linha = linhaModelo();
        linha.put("Equipe", "EQUIPE 1");
        Map<String, String> rotulos = new HashMap<>();
        montar(linha).extras().forEach(i -> rotulos.put(i.rotulo(), i.valor()));
        assertThat(rotulos.get("EQUIPE:")).isEqualTo("EQUIPE 1");
    }

    @Test
    void linhaVaziaNaoExplode() {
        assertThat(montar(Map.of()).blocos()).isNotEmpty();
    }

    // ------------------------------------------------------------------ nome do PDF

    @Test
    void nomeUsaAPlanilhaEACompetencia() {
        assertThat(NomeArquivo.fichas(Path.of("C:/x/OCI JULHO.xlsx"), "202606")).isEqualTo("Fichas_OCI JULHO_202606.pdf");
    }

    @Test
    void semCompetenciaNaoAcrescentaMes() {
        assertThat(NomeArquivo.fichas(Path.of("planilha.xlsx"), "")).isEqualTo("Fichas_planilha.pdf");
    }

    @Test
    void nomeSeguroSemCaracteresInvalidos() {
        String nome = NomeArquivo.fichas("JOAO/DA:SILVA*?\"<>|.xlsx", "abc");
        for (char proibido : "/:*?\"<>|".toCharArray()) {
            assertThat(nome).doesNotContain(String.valueOf(proibido));
        }
        assertThat(nome).endsWith(".pdf");
    }

    @Test
    void nomeReservadoDoWindowsViraPlanilha() {
        assertThat(NomeArquivo.fichas(Path.of("CON.xlsx"), "202606")).isEqualTo("Fichas_planilha_202606.pdf");
    }

    // ------------------------------------------------------------------ exportar

    @Test
    void umUnicoPdfComTodasAsFichas() throws IOException {
        List<String> fases = new ArrayList<>();
        Fichas.Resultado r = Fichas.exportar(List.of(linhaModelo(), linhaModelo(), linhaModelo()),
                tmp.resolve("Fichas.pdf"), ctx, (titulo, detalhe) -> fases.add(titulo));
        assertThat(r.total()).isEqualTo(3);
        try (Stream<Path> s = Files.list(tmp)) {
            assertThat(s.map(p -> p.getFileName().toString()).toList()).as("só um arquivo na pasta")
                    .containsExactly("Fichas.pdf");
        }
        byte[] dados = Files.readAllBytes(r.caminho());
        assertThat(new String(dados, 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");
        assertThat(dados.length).isGreaterThan(5_000);
        try (PDDocument doc = Loader.loadPDF(r.caminho().toFile())) {
            assertThat(doc.getNumberOfPages()).as("uma página por ficha").isEqualTo(3);
        }
        assertThat(fases).as("progresso reportado a cada ficha").hasSize(3);
        assertThat(fases.get(2)).contains("3/3");
    }

    @Test
    void paginasIguaisAsDasFichasAvulsasENaOrdemDaPlanilha() throws IOException {
        Map<String, Object> a = linhaModelo();
        Map<String, Object> b = linhaModelo();
        b.put("Nome_Paciente", "JOAO PEREIRA DE TESTE");
        List<TelaGravada> telas = new ArrayList<>();
        Fichas.exportar(List.of(a, b), p -> {
            TelaGravada t = new TelaGravada(p[0], p[1]);
            telas.add(t);
            return t;
        }, ctx, null);
        assertThat(telas).as("um único PDF").hasSize(1);
        List<List<String>> esperado = new ArrayList<>(textosDaFicha(a));
        esperado.addAll(textosDaFicha(b));
        assertThat(paginas(telas.get(0))).isEqualTo(esperado);
    }

    @Test
    void pdfTemIndicePorPaciente() throws IOException {
        Fichas.Resultado r = Fichas.exportar(List.of(linhaModelo()), tmp.resolve("todas.pdf"), ctx);
        try (PDDocument doc = Loader.loadPDF(r.caminho().toFile())) {
            assertThat(doc.getDocumentCatalog().getDocumentOutline().getFirstChild().getTitle())
                    .isEqualTo("001 - MARIA CLARA DE ALMEIDA");
        }
    }

    @Test
    void pastaDeDestinoECriada() throws IOException {
        Path destino = tmp.resolve("nova").resolve("fichas").resolve("Fichas.pdf");
        Fichas.Resultado r = Fichas.exportar(List.of(linhaModelo()), destino, ctx);
        assertThat(destino.getParent()).isDirectory();
        assertThat(r.caminho()).exists();
    }

    @Test
    void planilhaSemLinhasAvisa() {
        assertThatThrownBy(() -> Fichas.exportar(List.of(Map.of("Nome_Paciente", "")), tmp.resolve("x.pdf"), ctx))
                .isInstanceOf(IllegalArgumentException.class);
    }

    // ------------------------------------------------------------------ só o que o paciente tem

    @Test
    void procedimentoNaoRealizadoSaiDaFicha() {
        Ficha f = montar(linhaModelo());
        Set<Integer> feitas = new HashSet<>();
        modelo.procLinhas().forEach(lc -> {
            if (lc.codigo().equals("021106023")) {
                feitas.add(lc.linha());
            }
        });
        assertThat(feitas).as("fixture sem o procedimento secundário").isNotEmpty();
        for (Modelo.LinhaCodigo lc : modelo.procLinhas()) {
            if (feitas.contains(lc.linha())) {
                assertThat(f.ocultar()).doesNotContain(lc.linha());
            } else {
                assertThat(f.ocultar()).as("linha " + lc.linha() + " sem procedimento ficou na ficha")
                        .contains(lc.linha());
            }
        }
    }

    @Test
    void consultaDoPacienteFicaEAOutraSai() {
        Map<String, Object> linha = linhaModelo();
        linha.put("Cod_Procedimento", "0301010072");
        Ficha f = montar(linha);
        for (Modelo.LinhaCodigo lc : modelo.geralLinhas()) {
            if (lc.codigo().equals("030101007")) {
                assertThat(f.ocultar()).doesNotContain(lc.linha());
            } else {
                assertThat(f.ocultar()).contains(lc.linha());
            }
        }
        assertThat(f.ocultar()).doesNotContain(Constantes.CONSULTAS_INI);
    }

    @Test
    void consultaAusenteRemoveTituloENotaDaSecao() throws IOException {
        Ficha f = montar(linhaModelo());
        for (int r = Constantes.CONSULTAS_INI; r <= Constantes.CONSULTAS_FIM; r++) {
            assertThat(f.ocultar()).contains(r);
        }
        assertThat(desenhado(linhaModelo())).doesNotContain("Ao menos um dos procedimentos");
    }

    @Test
    void procedimentoForaDasListasVaiParaOsExtras() {
        Map<String, Object> linha = linhaModelo();
        linha.put("Sec2_Cod_Procedimento", "0401010033");
        linha.put("Sec2_Cbo", "225265");
        linha.put("Sec2_Quantidade", "1");
        assertThat(rotulosExtras(montar(linha))).contains("SEC2 COD PROCEDIMENTO:");
    }

    @Test
    void pdfNaoImprimeProcedimentoQueNaoFoiFeito() throws IOException {
        String desenhado = desenhado(linhaModelo());
        for (Modelo.LinhaCodigo lc : modelo.procLinhas()) {
            String descricao = modelo.valor(lc.linha(), 4);
            if (descricao.isEmpty()) {
                continue;
            }
            if (lc.codigo().equals("021106023")) {
                assertThat(desenhado).contains(descricao);
            } else {
                assertThat(desenhado).as("procedimento não feito saiu na ficha: " + descricao)
                        .doesNotContain(descricao);
            }
        }
    }

    @Test
    void tabelaDeCidsFicaSoComOCidDoPaciente() {
        Ficha f = montar(linhaModelo());
        Map<Integer, String> esquerda = new HashMap<>();
        Map<Integer, String> direita = new HashMap<>();
        modelo.cidEsq().forEach(lc -> esquerda.put(lc.linha(), lc.codigo()));
        modelo.cidDir().forEach(lc -> direita.put(lc.linha(), lc.codigo()));
        Set<Integer> linhas = new HashSet<>(esquerda.keySet());
        linhas.addAll(direita.keySet());
        Set<String> desenhados = new HashSet<>();
        for (int ref : linhas) {
            if (f.ocultar().contains(ref)) {
                continue;
            }
            if (!f.suprimir().contains(List.of(ref, 2))) {
                desenhados.add(esquerda.getOrDefault(ref, ""));
            }
            if (!f.suprimir().contains(List.of(ref, Constantes.CID_COL_DIR))) {
                desenhados.add(direita.getOrDefault(ref, ""));
            }
        }
        assertThat(desenhados).containsExactlyInAnyOrder("H00", "H40", "H52");
        assertThat(desenhados.size()).isLessThan(modelo.cidEsq().size() + modelo.cidDir().size());
    }

    @Test
    void cidForaDoCatalogoNaoSomeDaFicha() {
        Map<String, Object> linha = linhaModelo();
        linha.put("Cid_Princ", "Z999");
        linha.put("Cid_Causas_Assoc", "");
        Ficha f = montar(linha);
        modelo.cidEsq().forEach(lc -> assertThat(f.ocultar()).contains(lc.linha()));
        modelo.cidDir().forEach(lc -> assertThat(f.ocultar()).contains(lc.linha()));
        assertThat(rotulosExtras(f)).contains("CID PRINC:");
    }

    @Test
    void pdfNaoImprimeOCatalogoDeCids() throws IOException {
        String desenhado = desenhado(linhaModelo());
        Set<String> doPaciente = Set.of("H00", "H40", "H52");
        List<Modelo.LinhaCodigo> todos = new ArrayList<>(modelo.cidEsq());
        todos.addAll(modelo.cidDir());
        for (Modelo.LinhaCodigo lc : todos) {
            if (doPaciente.contains(lc.codigo())) {
                assertThat(desenhado).contains(lc.codigo());
            } else {
                assertThat(desenhado).as("CID do catálogo saiu na ficha: " + lc.codigo()).doesNotContain(lc.codigo());
            }
        }
    }

    // ------------------------------------------------------------------ ficha em uma página

    @Test
    void modeloNaoQuebraMaisOFormulario() {
        assertThat(modelo.paginas()).hasSize(1);
        assertThat(modelo.paginas().get(0)).containsExactly(1, modelo.linhasTotal());
    }

    @Test
    void pdfTemUmaUnicaPagina() throws IOException {
        assertThat(textosDaFicha(linhaModelo())).hasSize(1);
    }

    @Test
    void extrasEntramNaMesmaPaginaDoFormulario() throws IOException {
        String desenhado = String.join("\n", textosDaFicha(linhaModelo()).get(0));
        assertThat(desenhado).contains("ENCERRAMENTO DA APAC", "OUTROS DADOS DA LINHA", "2025/08");
    }

    @Test
    void escalaCabeNaPaginaENuncaAmplia() {
        Ficha f = montar(linhaModelo());
        double escala = Fichas.escala(modelo, f);
        double utilH = modelo.pagina()[1] - modelo.margemTopo() - modelo.margemBase();
        double altura = modelo.alturaVisivel(f.ocultar()) + Extras.GAP + Extras.altura(f.extras());
        assertThat(escala * altura).isLessThanOrEqualTo(utilH + 0.5);
        assertThat(escala).isLessThanOrEqualTo(1.0).isGreaterThan(0.9);
    }

    @Test
    void linhasSemTintaDoFormularioNaoOcupamEspaco() {
        Ficha f = montar(linhaModelo());
        Map<String, String> sobre = f.sobrescritas();
        List<Integer> brancas = new ArrayList<>();
        for (int r = 1; r <= modelo.linhasTotal(); r++) {
            if (modelo.alturas().get(r - 1) <= 0) {
                continue;
            }
            boolean mesclada = false;
            boolean tinta = false;
            for (int c = 1; c <= modelo.nColunas(); c++) {
                mesclada |= modelo.mesclagem(r, c) != null;
                Modelo.Celula info = modelo.celula(r, c);
                String texto = sobre.getOrDefault(Constantes.ref(r, c), info == null ? null : info.valor());
                String fundo = info == null || info.fill() == null ? "" : info.fill().replace("#", "").toUpperCase();
                if (texto != null && !texto.isBlank() || info != null && !info.bordas().isEmpty()
                        || !fundo.isEmpty() && !fundo.equals("FFFFFF")) {
                    tinta = true;
                }
            }
            if (!mesclada && !tinta) {
                brancas.add(r);
            }
        }
        assertThat(brancas).as("o formulário não tem folga em branco").isNotEmpty();
        for (int r : brancas) {
            assertThat(f.ocultar()).as("linha em branco " + r + " ficou ocupando espaço").contains(r);
        }
    }

    @Test
    void ficaEmUmaPaginaMesmoSemExtras() throws IOException {
        Map<String, Object> linha = linhaModelo();
        for (String c : List.of("Competencia", "Inicio_Validade", "Fim_Validade", "Tipo_Apac", "Tipo_Atendimento",
                "Codigo_Municipio", "IBGE", "Cns_Executante", "Carater_Atend", "Autorizador_Cpf", "Medico_Cpf",
                "Situacao_De_Rua", "Numero_Apac_Anterior", "Nacionalidade")) {
            linha.put(c, "");
        }
        assertThat(textosDaFicha(linha)).hasSize(1);
    }

    // ------------------------------------------------------------------ além do Python

    @Test
    void caractereQueAFonteNaoTemSaiComoInterrogacao() throws IOException {
        Map<String, Object> linha = linhaModelo();
        linha.put("Nome_Paciente", "PACIENTE \u00ad 😀 日本");
        Path pdf = Fichas.gerar(linha, tmp.resolve("f.pdf"), ctx);
        try (PDDocument doc = Loader.loadPDF(pdf.toFile())) {
            assertThat(new org.apache.pdfbox.text.PDFTextStripper().getText(doc)).contains("PACIENTE ? ? ??");
        }
    }

    @Test
    void modeloSemAAbaDaFichaEhErro() throws IOException {
        Path vazio = tmp.resolve("vazio.xlsx");
        try (org.apache.poi.xssf.usermodel.XSSFWorkbook wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook();
                java.io.OutputStream out = Files.newOutputStream(vazio)) {
            wb.createSheet("OUTRA");
            wb.write(out);
        }
        assertThatThrownBy(() -> Modelo.ler(vazio, null)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(Constantes.FOLHA);
    }
}
