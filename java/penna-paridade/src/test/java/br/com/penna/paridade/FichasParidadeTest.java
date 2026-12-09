package br.com.penna.paridade;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.penna.nucleo.core.Texto;
import br.com.penna.nucleo.fichas.Conteudo;
import br.com.penna.nucleo.fichas.Ficha;
import br.com.penna.nucleo.fichas.Fichas;
import br.com.penna.nucleo.fichas.Fontes;
import br.com.penna.nucleo.fichas.Modelo;
import br.com.penna.nucleo.fichas.NomeArquivo;
import br.com.penna.nucleo.fichas.TelaGravada;
import br.com.penna.nucleo.fichas.TextoFicha;
import br.com.penna.nucleo.referencia.Tabelas;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * F2.8: o Java lê o modelo, monta e desenha as fichas exatamente como o Python ({@code vetores/fichas/}, gerado por
 * {@code paridade/vetores_fichas.py}).
 */
class FichasParidadeTest {

    private static final JsonMapper JSON = JsonMapper.builder().enable(JsonReadFeature.ALLOW_NON_NUMERIC_NUMBERS).build();

    private final Path pasta = Esperado.localizar().pasta().resolve("vetores").resolve("fichas");
    private final Path raiz = Esperado.localizar().pasta().getParent().getParent();
    private final Path modeloEnxuto = raiz.resolve("dados").resolve("modelo_ficha_oci_oftalmologia.xlsx");

    @TempDir
    Path temp;

    static JsonNode ler(Path arquivo) {
        try {
            return JSON.readTree(Files.readString(arquivo));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static JsonNode arvore(Object valor) {
        return JSON.valueToTree(valor);
    }

    // ------------------------------------------------------------------ modelo

    /** O {@code _dump_modelo} do gerador, com o que o Java leu. */
    static Map<String, Object> dump(Modelo m) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("nc", m.nc());
        d.put("n_colunas", m.nColunas());
        d.put("linhas_total", m.linhasTotal());
        d.put("larguras", m.larguras());
        d.put("xs", m.xs());
        d.put("alturas", m.alturas());
        d.put("ys", m.ys());
        d.put("margens", m.margens());
        d.put("pagina", m.pagina());
        d.put("cabecalho_centro", m.cabecalhoCentro());
        d.put("rodape_direita", m.rodapeDireita());
        Map<String, String> tema = new LinkedHashMap<>();
        m.tema().forEach((k, v) -> tema.put(String.valueOf(k), v));
        d.put("tema", tema);
        d.put("valores_originais", m.valoresOriginais());
        d.put("merges", m.merges());
        List<Object> celulas = new ArrayList<>();
        m.celulasEmOrdem().forEach((rc, i) -> {
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("valor", i.valor());
            info.put("fonte", List.of(i.fonte().nome(), i.fonte().tamanho(), i.fonte().negrito(), i.fonte().italico()));
            info.put("cor_fonte", i.corFonte());
            List<Object> al = new ArrayList<>();
            al.add(i.al().horizontal());
            al.add(i.al().vertical());
            al.add(i.al().quebra());
            info.put("al", al);
            info.put("fill", i.fill());
            Map<String, Object> bordas = new LinkedHashMap<>();
            i.bordas().forEach((lado, b) -> bordas.put(lado, List.of(b.estilo(), b.cor())));
            info.put("bordas", bordas);
            celulas.add(List.of(rc[0], rc[1], info));
        });
        d.put("celulas", celulas);
        d.put("condicionais", m.condicionais().stream()
                .map(r -> List.of(r.linha1(), r.coluna1(), r.linha2(), r.coluna2(), r.procurado(), r.cor())).toList());
        d.put("secoes", m.secoes().stream().map(s -> List.of(s.titulo(), s.inicio(), s.fim())).toList());
        d.put("paginas", m.paginas());
        d.put("proc_linhas", m.procLinhas().stream().map(p -> List.of(p.linha(), p.codigo())).toList());
        d.put("geral_linhas", m.geralLinhas().stream().map(p -> List.of(p.linha(), p.codigo())).toList());
        d.put("cid_esq", m.cidEsq().stream().map(p -> List.of(p.linha(), p.codigo())).toList());
        d.put("cid_dir", m.cidDir().stream().map(p -> List.of(p.linha(), p.codigo())).toList());
        d.put("escala", m.escala());
        return d;
    }

    /** Compara campo a campo (e item a item nas listas), para a falha apontar onde diverge. */
    static void igual(JsonNode java, JsonNode python, String onde) {
        if (java.isObject() && python.isObject()) {
            assertThat(nomes(java)).as(onde + " (chaves)").isEqualTo(nomes(python));
            for (String k : nomes(python)) {
                igual(java.get(k), python.get(k), onde + "." + k);
            }
        } else if (java.isArray() && python.isArray()) {
            for (int i = 0; i < Math.min(java.size(), python.size()); i++) {
                igual(java.get(i), python.get(i), onde + "[" + i + "]");
            }
            assertThat(java.size()).as(onde + " (tamanho)").isEqualTo(python.size());
        } else if (java.isNumber() && python.isNumber()) {
            assertThat(java.doubleValue()).as(onde).isEqualTo(python.doubleValue());
            assertThat(java.isIntegralNumber()).as(onde + " (inteiro?)").isEqualTo(python.isIntegralNumber());
        } else {
            assertThat(java).as(onde).isEqualTo(python);
        }
    }

    private static List<String> nomes(JsonNode no) {
        List<String> l = new ArrayList<>();
        Iterator<String> it = no.propertyNames().iterator();
        it.forEachRemaining(l::add);
        return l;
    }

    @TestFactory
    Stream<DynamicTest> modelosIguaisAoPython() throws IOException {
        Path original = temp.resolve("MODELO_FATURAMENTO_OCI_FICTICIO.xlsx");
        Files.copy(pasta.resolve("original_ficticio.xlsx"), original);
        return Stream.of(
                DynamicTest.dynamicTest("enxuto", () -> igual(arvore(dump(Modelo.ler(modeloEnxuto, null))),
                        ler(pasta.resolve("modelo_enxuto.json")), "enxuto")),
                DynamicTest.dynamicTest("original", () -> igual(arvore(dump(Modelo.ler(original, null))),
                        ler(pasta.resolve("modelo_original.json")), "original")),
                DynamicTest.dynamicTest("estranho", () -> {
                    JsonNode v = ler(pasta.resolve("modelo_estranho.json"));
                    Modelo m = Modelo.ler(pasta.resolve("modelo_estranho.xlsx"), null);
                    Map<String, Object> d = dump(m);
                    List<Object> realces = new ArrayList<>();
                    for (JsonNode r : v.get("realces")) {
                        int lin = r.get(0).intValue();
                        int col = r.get(1).intValue();
                        String t = r.get(2).asString();
                        realces.add(java.util.Arrays.asList(lin, col, t, m.realceCondicional(lin, col, t)));
                    }
                    d.put("realces", realces);
                    igual(arvore(d), v, "estranho");
                }),
                DynamicTest.dynamicTest("com_original", () -> {
                    JsonNode v = ler(pasta.resolve("modelo_com_original.json"));
                    Map<String, Object> com = dump(Modelo.ler(modeloEnxuto, original));
                    igual(arvore(com.get("valores_originais")), v.get("valores_originais"), "valores_originais");
                    Map<String, Object> sem = dump(Modelo.ler(modeloEnxuto, null));
                    com.remove("valores_originais");
                    sem.remove("valores_originais");
                    assertThat(arvore(com).equals(arvore(sem))).isEqualTo(v.get("resto_igual_ao_enxuto").asBoolean());
                }));
    }

    // ------------------------------------------------------------------ valores do JSON e erros

    /** O valor do JSON como o Python o tinha: inteiro -> BigInteger, real -> Double, lista -> List. */
    static Object valor(JsonNode no) {
        if (no == null || no.isNull()) {
            return null;
        }
        if (no.isIntegralNumber()) {
            return no.bigIntegerValue();
        }
        if (no.isNumber()) {
            return no.doubleValue();
        }
        if (no.isBoolean()) {
            return no.booleanValue();
        }
        if (no.isString()) {
            return no.asString();
        }
        if (no.isArray()) {
            List<Object> l = new ArrayList<>();
            no.forEach(x -> l.add(valor(x)));
            return l;
        }
        throw new IllegalArgumentException("tipo inesperado no vetor: " + no);
    }

    /** O {@code "ERRO: Tipo"} do gerador: a exceção do Java no lugar da do Python. */
    static String erro(Throwable e) {
        if (e instanceof ArithmeticException) {
            return "ERRO: OverflowError";
        }
        if (e instanceof IllegalArgumentException) {
            return "ERRO: ValueError";
        }
        return "ERRO: " + e.getClass().getSimpleName();
    }

    interface Chamada {
        Object executar() throws Exception;
    }

    static Object ouErro(Chamada c) {
        try {
            return c.executar();
        } catch (Exception e) { // permitido: IllegalCatch - o vetor guarda o tipo da exceção do Python
            return erro(e);
        }
    }

    // ------------------------------------------------------------------ fontes

    @Test
    void larguraDeTodoCaractereIgualAoReportlab() {
        JsonNode v = ler(pasta.resolve("larguras.json"));
        for (String alias : nomes(v)) {
            double padrao = Fontes.larguraPadrao(alias);
            List<String> linhas = new ArrayList<>();
            for (int cp = 0; cp < 0x110000; cp++) {
                double w = Fontes.largura(alias, cp);
                if (w != padrao) {
                    linhas.add(cp + ":" + Texto.comoPython(w));
                }
            }
            assertThat(padrao).as(alias + " padrão").isEqualTo(v.get(alias).get("padrao").doubleValue());
            assertThat(linhas.size()).as(alias + " códigos").isEqualTo(v.get(alias).get("codigos").intValue());
            assertThat(sha256(String.join("\n", linhas))).as(alias).isEqualTo(v.get(alias).get("sha256").asString());
        }
    }

    static String sha256(String texto) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(texto.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void medidasEQuebrasIguaisAoPython() {
        JsonNode v = ler(pasta.resolve("medidas.json"));
        double[] larguras = {4.0, 20.0, 55.5, 120.0, 400.0};
        for (JsonNode c : v) {
            String alias = Fontes.fonte(c.get("fonte").get(0).asString(), c.get("fonte").get(1).asBoolean(),
                    c.get("fonte").get(2).asBoolean());
            assertThat(alias).isEqualTo(c.get("nome_pdf").asString());
            String texto = c.get("texto").asString();
            double tamanho = c.get("tamanho").doubleValue();
            String onde = alias + " " + tamanho + " " + texto;
            assertThat(Fontes.medir(texto, alias, tamanho)).as(onde).isEqualTo(c.get("largura").doubleValue());
            for (int i = 0; i < larguras.length; i++) {
                assertThat(arvore(Fontes.quebrar(texto, alias, tamanho, larguras[i]))).as(onde + " em " + larguras[i])
                        .isEqualTo(c.get("quebras").get(i));
            }
        }
    }

    // ------------------------------------------------------------------ textos

    @Test
    void textosIguaisAoPython() {
        JsonNode v = ler(pasta.resolve("textos.json"));
        Map<String, String> desc = TextoFicha.descricoes(
                Tabelas.naPasta(raiz.resolve("dados").resolve("bases_sia")).carregar("S_PA").orElseThrow());
        v.get("valor_texto").forEach(c -> confere(c, ouErro(() -> TextoFicha.valorTexto(valor(c.get(0))))));
        v.get("formatar_data").forEach(c -> confere(c, ouErro(() -> TextoFicha.formatarData(valor(c.get(0))))));
        v.get("formatar_procedimento").forEach(c ->
                confere(c, ouErro(() -> TextoFicha.formatarProcedimento(valor(c.get(0))))));
        v.get("formatar_cep").forEach(c -> confere(c, ouErro(() -> TextoFicha.formatarCep(valor(c.get(0))))));
        v.get("formatar").forEach(c -> assertThat(ouErro(() -> TextoFicha.formatar(c.get(0).asString(),
                valor(c.get(1))))).as(c.toString()).isEqualTo(valor(c.get(2))));
        v.get("rotulo_coluna").forEach(c -> confere(c, TextoFicha.rotuloColuna(valor(c.get(0)))));
        v.get("procedimento_completo").forEach(c -> assertThat(TextoFicha.procedimentoCompleto(c.get(0).asString(),
                (String) valor(c.get(1)), desc)).as(c.toString()).isEqualTo(c.get(2).asString()));
        v.get("nome_arquivo_fichas").forEach(c -> assertThat(NomeArquivo.fichas(c.get(0).asString(),
                c.get(1).asString())).as(c.toString()).isEqualTo(c.get(2).asString()));
        v.get("preparar_texto").forEach(c -> confere(c, Fontes.prepararTexto(c.get(0).asString(),
                "Penna-Calibri-00")));
        v.get("caixa").forEach(c -> {
            assertThat(Conteudo.caixa(c.get(0).asString(), true)).as(c.toString()).isEqualTo(c.get(1).asString());
            assertThat(Conteudo.caixa(c.get(0).asString(), false)).as(c.toString()).isEqualTo(c.get(2).asString());
        });
        v.get("caixa_do_codigo").forEach(c -> confere(c, Conteudo.caixaDoCodigo(c.get(0).asString(),
                c.get(1).asString())));
    }

    private static void confere(JsonNode caso, Object java) {
        assertThat(java).as(caso.toString()).isEqualTo(valor(caso.get(caso.size() - 1)));
    }

    // ------------------------------------------------------------------ fichas

    /** A linha do vetor ({@code [[chave, valor], ...]}) como o dicionário do Python. */
    static Map<Object, Object> linha(JsonNode no) {
        Map<Object, Object> l = new LinkedHashMap<>();
        no.forEach(par -> l.put(valor(par.get(0)), valor(par.get(1))));
        return l;
    }

    /** O {@code _resultado_ficha} do gerador. */
    static Map<String, Object> resultado(Ficha f) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("sobrescritas", f.sobrescritas().entrySet().stream().map(e -> List.of(e.getKey(), e.getValue())).toList());
        r.put("cobertos", f.cobertos().stream().sorted(FichasParidadeTest::compararPython).toList());
        r.put("extras", f.extras().stream().map(i -> List.of(i.rotulo(), i.valor(), i.tipo())).toList());
        r.put("blocos", f.blocos().stream().map(b -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("titulo", b.titulo());
            m.put("itens", b.itens().stream().map(i -> List.of(i.rotulo(), i.valor(), i.tipo())).toList());
            return m;
        }).toList());
        r.put("ocultar", f.ocultar().stream().sorted().toList());
        r.put("suprimir", f.suprimir().stream()
                .sorted((a, b) -> a.get(0).equals(b.get(0)) ? a.get(1) - b.get(1) : a.get(0) - b.get(0)).toList());
        return r;
    }

    /** A ordem do {@code sorted} do Python para textos: por código, não por unidade UTF-16. */
    static int compararPython(String a, String b) {
        return java.util.Arrays.compare(a.codePoints().toArray(), b.codePoints().toArray());
    }

    private Map<String, String> descricoes() {
        return TextoFicha.descricoes(
                Tabelas.naPasta(raiz.resolve("dados").resolve("bases_sia")).carregar("S_PA").orElseThrow());
    }

    @TestFactory
    Stream<DynamicTest> fichasIguaisAoPython() throws IOException {
        Path original = temp.resolve("MODELO_FATURAMENTO_OCI_FICTICIO.xlsx");
        Files.copy(pasta.resolve("original_ficticio.xlsx"), original);
        Modelo enxuto = Modelo.ler(modeloEnxuto, null);
        Modelo comOriginal = Modelo.ler(modeloEnxuto, original);
        Map<String, String> desc = descricoes();
        List<DynamicTest> testes = new ArrayList<>();
        for (JsonNode c : ler(pasta.resolve("fichas.json"))) {
            String nome = c.get("nome").asString();
            Modelo m = nome.startsWith("com_original") ? comOriginal : enxuto;
            testes.add(DynamicTest.dynamicTest(nome, () -> confereFicha(c, m, desc)));
        }
        return testes.stream();
    }

    private void confereFicha(JsonNode c, Modelo m, Map<String, String> desc) {
        String nome = c.get("nome").asString();
        Map<Object, Object> l = linha(c.get("linha"));
        String estab = c.get("estabelecimento").asString();
        Ficha f;
        try {
            f = Conteudo.montar(m, l, estab, desc);
        } catch (RuntimeException e) { // permitido: IllegalCatch - a quebra do Python também é referência
            assertThat(erro(e)).as(nome).isEqualTo(c.has("erro") ? c.get("erro").asString() : "(sem erro)");
            return;
        }
        assertThat(c.has("erro")).as(nome + ": o Python quebrou com " + c.get("erro")).isFalse();
        igual(arvore(resultado(f)), c.get("ficha"), nome);
        assertThat(m.colunasPara(f.sobrescritas().keySet())).as(nome + " nc").isEqualTo(c.get("nc").intValue());
        assertThat(Fichas.escala(m, f)).as(nome + " escala").isEqualTo(c.get("escala").doubleValue());
        double[] pagina = m.pagina();
        TelaGravada tela = new TelaGravada(pagina[0], pagina[1]);
        Fichas.desenhar(tela, new Fichas.Contexto(m, estab, desc), l);
        confereDesenho(tela.chamadas(), c, nome);
    }

    /** Contagem e SHA-256 das chamadas; com as chamadas no vetor, a primeira que diverge. */
    static void confereDesenho(List<String> chamadas, JsonNode c, String nome) {
        if (c.has("chamadas")) {
            List<String> esperadas = new ArrayList<>();
            c.get("chamadas").forEach(x -> esperadas.add(x.asString()));
            for (int i = 0; i < Math.min(chamadas.size(), esperadas.size()); i++) {
                assertThat(chamadas.get(i)).as(nome + " chamada " + i).isEqualTo(esperadas.get(i));
            }
        }
        assertThat(chamadas.size()).as(nome + " chamadas").isEqualTo(c.get("desenho").get("chamadas").intValue());
        assertThat(sha256(String.join("\n", chamadas))).as(nome + " sha256")
                .isEqualTo(c.get("desenho").get("sha256").asString());
    }

    // ------------------------------------------------------------------ exportar

    @Test
    void exportarIgualAoPython() throws IOException {
        JsonNode v = ler(pasta.resolve("exportar.json"));
        Fichas.Contexto ctx = new Fichas.Contexto(Modelo.ler(modeloEnxuto, null), "CLINICA INVENTADA DE OLHOS",
                descricoes());
        List<String> colunas = new ArrayList<>();
        v.get("colunas").forEach(x -> colunas.add(x.asString()));
        List<Map<String, Object>> planilha = new ArrayList<>();
        for (JsonNode r : v.get("linhas")) {
            Map<String, Object> linha = new LinkedHashMap<>();
            for (int i = 0; i < colunas.size(); i++) {
                linha.put(colunas.get(i), valor(r.get(i)));
            }
            planilha.add(linha);
        }
        List<TelaGravada> telas = new ArrayList<>();
        int total = Fichas.exportar(planilha, p -> {
            TelaGravada t = new TelaGravada(p[0], p[1]);
            telas.add(t);
            return t;
        }, ctx, null);
        assertThat(total).isEqualTo(v.get("total").intValue());
        List<String> chamadas = telas.get(0).chamadas();
        List<String> documento = chamadas.stream().filter(x -> DOCUMENTO.contains(x.split("\t", -1)[0])).toList();
        assertThat(arvore(documento)).isEqualTo(v.get("documento"));
        confereDesenho(chamadas, v, "exportar");

        Map<String, Object> vazia = new LinkedHashMap<>();
        vazia.put("a", "");
        vazia.put("b", null);
        assertThat(ouErro(() -> Fichas.exportar(List.of(vazia), temp.resolve("v.pdf"), ctx)))
                .isEqualTo(v.get("planilha_vazia").asString());
        assertThat(ouErro(() -> Fichas.exportar(List.of(), temp.resolve("v.pdf"), ctx)))
                .isEqualTo(v.get("planilha_sem_linhas").asString());

        int n = 0;
        for (JsonNode a : v.get("avulsas")) {
            TelaGravada t = new TelaGravada(ctx.modelo().pagina()[0], ctx.modelo().pagina()[1]);
            Fichas.gerar(linha(a.get("linha")), t, ctx);
            List<String> doc = t.chamadas().stream().filter(x -> DOCUMENTO.contains(x.split("\t", -1)[0])).toList();
            assertThat(arvore(doc)).as("avulsa " + n).isEqualTo(a.get("documento"));
            confereDesenho(t.chamadas(), a, "avulsa " + n++);
        }

        Fichas.Resultado r = Fichas.exportar(planilha, temp.resolve("sub").resolve("fichas.pdf"), ctx);
        assertThat(r.total()).isEqualTo(v.get("total").intValue());
        assertThat(r.caminho().getFileName().toString()).isEqualTo(v.get("nome").asString());
        ComparaPdf.conferir(r.caminho(), pasta.resolve("fichas.pdf"), temp);
    }

    private static final java.util.Set<String> DOCUMENTO = java.util.Set.of("pagina", "titulo", "autor", "assunto",
            "marcador", "indice", "nova_pagina", "fim");
}
