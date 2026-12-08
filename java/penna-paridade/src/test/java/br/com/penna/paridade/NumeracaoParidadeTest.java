package br.com.penna.paridade;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.nucleo.numeracao.ArquivoNumeros;
import br.com.penna.nucleo.numeracao.Arquivos;
import br.com.penna.nucleo.numeracao.Controle;
import br.com.penna.nucleo.numeracao.Distribuicao;
import br.com.penna.nucleo.numeracao.Indefinidos;
import br.com.penna.nucleo.numeracao.ListaNumeros;
import br.com.penna.nucleo.numeracao.Tipos;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * F2.7: o Java numera exatamente como o Python ({@code vetores/numeracao/}, gerado por
 * {@code paridade/vetores_numeracao.py}): tipos, dígito verificador, leitura das listas da Secretaria, junção, o
 * {@code numeracao_usada.json} lido e gravado no mesmo formato e a distribuição pelas linhas da planilha.
 */
class NumeracaoParidadeTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final TypeReference<LinkedHashMap<String, Object>> LINHA = new TypeReference<>() {
    };
    private static final LocalDateTime AGORA = LocalDateTime.of(2026, 7, 1, 10, 20, 30);

    private final Path pasta = Esperado.localizar().pasta().resolve("vetores").resolve("numeracao");

    @TempDir
    Path temp;

    private static JsonNode ler(Path arquivo) {
        try {
            return JSON.readTree(Files.readString(arquivo));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Object valor(JsonNode no) {
        return JSON.convertValue(no, Object.class);
    }

    private static String texto(JsonNode no) {
        return no == null || no.isNull() ? null : no.asString();
    }

    private static List<String> textos(JsonNode no) {
        List<String> l = new ArrayList<>();
        no.forEach(x -> l.add(x.asString()));
        return l;
    }

    // ------------------------------------------------------------------ tipos

    @Test
    void tiposIguaisAoPython() {
        JsonNode v = ler(pasta.resolve("tipos.json"));
        v.get("numeros").forEach(c -> assertThat(Tipos.daNumeracao(c.get(0).asString())).as(c.get(0).asString())
                .isEqualTo(c.get(1).asString()));
        v.get("procedimentos").forEach(c -> assertThat(Tipos.doProcedimento(texto(c.get(0)))).as(String.valueOf(c.get(0)))
                .isEqualTo(texto(c.get(1))));
        JsonNode ind = v.get("indefinidos");
        assertThat(Set.copyOf(textos(ind.get("imagem_e_pmae")))).isEqualTo(Indefinidos.IMAGEM_E_PMAE);
        assertThat(Set.copyOf(textos(ind.get("cirurgia_ambulatorial")))).isEqualTo(Indefinidos.CIRURGIA_AMBULATORIAL);
        assertThat(Set.copyOf(textos(ind.get("radioterapia")))).isEqualTo(Indefinidos.RADIOTERAPIA);
    }

    @Test
    void digitoVerificadorIgualAoPython() {
        for (JsonNode c : ler(pasta.resolve("tipos.json")).get("dv_confere")) {
            String numero = c.get(0).asString();
            if (c.get(1).isString()) {
                assertThat(c.get(1).asString()).isEqualTo("ERRO: ValueError");
                assertThatThrownBy(() -> ListaNumeros.dvConfere(numero)).isInstanceOf(NumberFormatException.class);
            } else {
                assertThat(ListaNumeros.dvConfere(numero)).as(numero).isEqualTo(c.get(1).asBoolean());
            }
        }
    }

    // ------------------------------------------------------------------ listas

    /** {@code vetores_numeracao._lista}. */
    private static Map<String, Object> comoMapa(ListaNumeros l) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("numeros", l.numeros());
        m.put("ja_utilizados", l.jaUtilizados().stream().sorted(br.com.penna.nucleo.core.ComoPython::comparar).toList());
        List<Object> arqs = new ArrayList<>();
        for (ArquivoNumeros a : l.arquivos()) {
            Map<String, Object> am = new LinkedHashMap<>();
            am.put("nome", a.nome());
            am.put("titulo", a.titulo());
            am.put("competencia", a.competencia());
            am.put("declarada", a.declarada() == null ? null : a.declarada().intValueExact());
            am.put("lidos", a.lidos());
            am.put("ja_utilizado", a.jaUtilizado());
            arqs.add(am);
        }
        m.put("arquivos", arqs);
        m.put("repetidos", l.repetidos());
        m.put("invalidas", l.invalidas());
        m.put("dv_errado", l.dvErrado());
        m.put("avisos", l.avisos());
        List<Object> contagem = new ArrayList<>();
        l.contagem().forEach((k, x) -> contagem.add(List.of(k, x)));
        m.put("contagem", contagem);
        List<Object> porTipo = new ArrayList<>();
        l.porTipo().forEach((k, x) -> porTipo.add(List.of(k, x)));
        m.put("por_tipo", porTipo);
        m.put("competencias", l.competencias());
        m.put("tamanho", l.tamanho());
        return m;
    }

    private static void conferir(String oQue, ListaNumeros java, JsonNode python) {
        assertThat((JsonNode) JSON.valueToTree(comoMapa(java))).as(oQue).isEqualTo(python);
    }

    @TestFactory
    Stream<DynamicTest> listasIguaisAoPython() {
        JsonNode v = ler(pasta.resolve("listas.json"));
        List<DynamicTest> testes = new ArrayList<>();
        for (Map.Entry<String, JsonNode> e : v.get("ler_texto").properties()) {
            String nome = e.getKey();
            testes.add(DynamicTest.dynamicTest("ler_texto " + nome, () -> conferir(nome,
                    ListaNumeros.lerTexto(texto(v.get("textos").get(nome)), nome, nome.startsWith("aih")),
                    e.getValue())));
        }
        for (JsonNode a : v.get("ler_arquivo")) {
            String nome = a.get("nome").asString();
            testes.add(DynamicTest.dynamicTest("ler_arquivo " + nome, () -> {
                Path arquivo = Files.createDirectories(temp.resolve("arquivos")).resolve(nome);
                Files.write(arquivo, Base64.getDecoder().decode(a.get("bytes").asString()));
                conferir(nome, ListaNumeros.lerArquivo(arquivo), a.get("lista"));
            }));
        }
        for (JsonNode j : v.get("juntar")) {
            String a = j.get("a").asString();
            String b = j.get("b").asString();
            testes.add(DynamicTest.dynamicTest("juntar " + a + " + " + b, () -> {
                ListaNumeros junta;
                if (a.startsWith("arquivo:")) {
                    junta = arquivoDaLista(v, "APAC OCI - 02 - 2026 - JA UTILIZADA.txt")
                            .juntar(arquivoDaLista(v, "APAC Comum - 02 - 2026.txt"));
                } else if (a.equals("simples+simples")) {
                    ListaNumeros s = ListaNumeros.lerTexto(texto(v.get("textos").get("simples")));
                    junta = s.juntar(s).juntar(ListaNumeros.lerTexto(texto(v.get("textos").get(b))));
                } else {
                    junta = ListaNumeros.lerTexto(texto(v.get("textos").get(a)), a, false)
                            .juntar(ListaNumeros.lerTexto(texto(v.get("textos").get(b)), b, false));
                }
                conferir(a + " + " + b, junta, j.get("lista"));
            }));
        }
        return testes.stream();
    }

    private ListaNumeros arquivoDaLista(JsonNode v, String nome) throws IOException {
        for (JsonNode a : v.get("ler_arquivo")) {
            if (a.get("nome").asString().equals(nome)) {
                Path arquivo = Files.createDirectories(temp.resolve("juntar")).resolve(nome);
                Files.write(arquivo, Base64.getDecoder().decode(a.get("bytes").asString()));
                return ListaNumeros.lerArquivo(arquivo);
            }
        }
        throw new IllegalArgumentException(nome);
    }

    // ------------------------------------------------------------------ controle

    private static String semFimDeLinhaDoSistema(Path arquivo) throws IOException {
        return Files.readString(arquivo, StandardCharsets.UTF_8).replace(System.lineSeparator(), "\n");
    }

    private Controle controleCom(String conteudoBase64, Path caminho) throws IOException {
        if (conteudoBase64 != null) {
            Files.createDirectories(caminho.getParent());
            Files.write(caminho, Base64.getDecoder().decode(conteudoBase64));
        }
        return Controle.ler(caminho);
    }

    @TestFactory
    Stream<DynamicTest> controleIgualAoPython() {
        List<DynamicTest> testes = new ArrayList<>();
        for (JsonNode c : ler(pasta.resolve("controle.json"))) {
            String nome = c.get("nome").asString();
            testes.add(DynamicTest.dynamicTest(nome, () -> {
                Path caminho = temp.resolve(nome).resolve("sub").resolve(Controle.ARQUIVO);
                if (c.get("lido").asString().startsWith("ERRO: ")) {
                    assertThat(c.get("lido").asString()).isEqualTo("ERRO: TypeError");
                    assertThatThrownBy(() -> controleCom(texto(c.get("conteudo")), caminho))
                            .isInstanceOf(IllegalStateException.class);
                    return;
                }
                Controle controle = controleCom(texto(c.get("conteudo")), caminho);
                assertThat(controle.json()).as("lido").isEqualTo(c.get("lido").asString());
                for (Map.Entry<String, JsonNode> e : c.get("achados").properties()) {
                    assertThat(controle.numeroDaChave(e.getKey())).as("chave %s", e.getKey())
                            .isEqualTo(texto(e.getValue()));
                }
                Map<String, String> atribuicoes = new LinkedHashMap<>();
                atribuicoes.put("3526700000043", "nova");
                atribuicoes.put("1", "nao_troca");
                atribuicoes.put("3526700000010", "outra");
                controle.registrar(atribuicoes, AGORA);
                assertThat(semFimDeLinhaDoSistema(caminho)).as("gravado").isEqualTo(c.get("gravado").asString());
                try (Stream<Path> l = Files.list(caminho.getParent())) {
                    assertThat(l.map(p -> p.getFileName().toString()).sorted().toList())
                            .isEqualTo(textos(c.get("sobras_na_pasta")));
                }
            }));
        }
        return testes.stream();
    }

    // ------------------------------------------------------------------ distribuição

    private ListaNumeros listaDoPasso(String texto) throws IOException {
        if (texto.equals("arquivo:usado+livre")) {
            JsonNode v = ler(pasta.resolve("listas.json"));
            return arquivoDaLista(v, "APAC OCI - 02 - 2026 - JA UTILIZADA.txt")
                    .juntar(arquivoDaLista(v, "APAC Comum - 02 - 2026.txt"));
        }
        return ListaNumeros.lerTexto(texto);
    }

    private static List<Object> pares(Map<?, ?> m) {
        List<Object> l = new ArrayList<>();
        m.forEach((k, x) -> l.add(List.of(k, x)));
        return l;
    }

    private static Map<String, Object> comoMapa(Distribuicao d) {
        Map<String, Object> m = new LinkedHashMap<>();
        List<Object> numeros = new ArrayList<>();
        Set<String> colunas = new LinkedHashSet<>();
        for (Map<String, Object> l : d.linhas()) {
            numeros.add(l.get(Distribuicao.COLUNA));
            colunas.addAll(l.keySet());
        }
        m.put("numero_apac", numeros);
        m.put("colunas", List.copyOf(colunas));
        m.put("novos", pares(d.novos()));
        m.put("reaproveitados", d.reaproveitados());
        m.put("digitados", d.digitados());
        m.put("sem_tipo", d.semTipo());
        m.put("faltaram", pares(d.faltaram()));
        m.put("avisos", d.avisos());
        m.put("chaves", pares(d.chaves()));
        m.put("tipos_das_linhas", pares(d.tiposDasLinhas()));
        m.put("sobras", d.sobras());
        m.put("usados", d.usados());
        m.put("completa", d.completa());
        m.put("distribuidos", d.distribuidos());
        m.put("resumo", d.resumo());
        m.put("frase", d.frase());
        return m;
    }

    @TestFactory
    Stream<DynamicTest> distribuicaoIgualAoPython() {
        JsonNode controles = ler(pasta.resolve("controle.json"));
        List<DynamicTest> testes = new ArrayList<>();
        for (JsonNode c : ler(pasta.resolve("distribuicao.json"))) {
            String nome = c.get("nome").asString();
            testes.add(DynamicTest.dynamicTest(nome, () -> {
                Path caminho = temp.resolve("dist_" + nome).resolve(Controle.ARQUIVO);
                Files.createDirectories(caminho.getParent());
                JsonNode passos = c.get("passos");
                String inicial = texto(passos.get(0).get("controle"));
                if (inicial != null) {
                    for (JsonNode k : controles) {
                        if (k.get("nome").asString().equals(inicial)) {
                            Files.write(caminho, Base64.getDecoder().decode(k.get("conteudo").asString()));
                        }
                    }
                }
                Controle controle = Controle.ler(caminho);
                for (int i = 0; i < passos.size(); i++) {
                    JsonNode p = passos.get(i);
                    List<Map<String, Object>> linhas = new ArrayList<>();
                    p.get("linhas").forEach(l -> linhas.add(JSON.convertValue(l, LINHA)));
                    List<Map<String, Object>> original = new ArrayList<>();
                    linhas.forEach(l -> original.add(new LinkedHashMap<>(l)));
                    List<Integer> excel = null;
                    if (p.has("indice")) {
                        excel = new ArrayList<>();
                        for (JsonNode x : p.get("indice")) {
                            excel.add(x.asInt() + 2);
                        }
                    }
                    String competencia = p.has("competencia") ? p.get("competencia").asString() : "";
                    Distribuicao d = Distribuicao.distribuir(linhas, excel, listaDoPasso(p.get("lista").asString()),
                            controle, competencia);
                    assertThat(linhas).as("o original não muda").isEqualTo(original);
                    JsonNode r = c.get("resultados").get(i);
                    Map<String, Object> java = comoMapa(d);
                    if (linhas.isEmpty()) {
                        // sem linhas não há colunas no Java; o DataFrame vazio do pandas ainda guarda a coluna
                        java.put("colunas", JSON.convertValue(r.get("colunas"), Object.class));
                    }
                    if (p.has("registrar") && p.get("registrar").asBoolean()) {
                        controle.registrar(d.chaves(), AGORA);
                        java.put("gravado", semFimDeLinhaDoSistema(caminho));
                    }
                    assertThat((JsonNode) JSON.valueToTree(java)).as("passo %d", i).isEqualTo(r);
                }
            }));
        }
        return testes.stream();
    }

    // ------------------------------------------------------------------ salvar lista

    @Test
    void salvarListaIgualAoPython() throws IOException {
        JsonNode v = ler(pasta.resolve("salvar_lista.json"));
        Path destino = temp.resolve("sobras.txt");
        assertThat(Arquivos.salvarLista(textos(v.get("numeros")), destino)).isEqualTo(v.get("quantos").asInt());
        assertThat(semFimDeLinhaDoSistema(destino)).isEqualTo(v.get("bytes").asString());
        Path vazio = temp.resolve("vazio.txt");
        Arquivos.salvarLista(List.of(), vazio);
        assertThat(Files.readString(vazio)).isEqualTo(v.get("vazio").asString());
        assertThat(valor(v.get("numeros"))).isInstanceOf(List.class);
    }
}
