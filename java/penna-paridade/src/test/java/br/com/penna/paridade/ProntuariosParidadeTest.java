package br.com.penna.paridade;

import static br.com.penna.paridade.FichasParidadeTest.arvore;
import static br.com.penna.paridade.FichasParidadeTest.confereDesenho;
import static br.com.penna.paridade.FichasParidadeTest.dump;
import static br.com.penna.paridade.FichasParidadeTest.igual;
import static br.com.penna.paridade.FichasParidadeTest.ler;
import static br.com.penna.paridade.FichasParidadeTest.linha;
import static br.com.penna.paridade.FichasParidadeTest.sha256;
import static br.com.penna.paridade.FichasParidadeTest.valor;
import static org.assertj.core.api.Assertions.assertThat;

import br.com.penna.nucleo.fichas.Modelo;
import br.com.penna.nucleo.fichas.TelaGravada;
import br.com.penna.nucleo.prontuarios.Conteudo;
import br.com.penna.nucleo.prontuarios.Leitura;
import br.com.penna.nucleo.prontuarios.Listagem;
import br.com.penna.nucleo.prontuarios.Prontuarios;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipException;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;

/**
 * Paridade do prontuário em PDF ({@code penna.prontuarios}) com os vetores de {@code paridade/vetores_prontuarios.py}:
 * a leitura da LISTAGEM (Excels feitos pelo openpyxl e à mão), o cabeçalho, o conteúdo, o modelo, o nome do arquivo,
 * o desenho chamada a chamada e o PDF de verdade (página, texto e imagem, seção 9.3).
 */
class ProntuariosParidadeTest {

    private static final Set<String> DOCUMENTO = Set.of("pagina", "titulo", "autor", "assunto", "marcador", "indice",
            "nova_pagina", "fim");

    private final Path pasta = Esperado.localizar().pasta().resolve("vetores").resolve("prontuarios");
    private final Path raiz = Esperado.localizar().pasta().getParent().getParent();

    @TempDir
    Path temp;

    private Modelo modelo() throws IOException {
        return Prontuarios.carregarModelo(raiz.resolve("dados").resolve(Prontuarios.NOME_MODELO));
    }

    /** O {@code "ERRO: Tipo"} do gerador; a mensagem só nos erros do próprio programa. */
    static String erro(Throwable e) {
        String nome = e.getClass().getSimpleName();
        if (e instanceof NumberFormatException) {
            return "ERRO: ValueError";
        }
        if (e instanceof IllegalArgumentException) {
            String m = e.getMessage() == null ? "" : e.getMessage();
            return m.startsWith("O arquivo") || m.startsWith("A aba") || m.startsWith("Nenhum")
                    ? "ERRO: ValueError: " + m : "ERRO: ValueError";
        }
        if (e instanceof ArithmeticException) {
            return "ERRO: OverflowError";
        }
        if (e instanceof IndexOutOfBoundsException) {
            return "ERRO: IndexError";
        }
        if (e instanceof NoSuchFileException || e instanceof FileNotFoundException) {
            return "ERRO: FileNotFoundError";
        }
        if (e instanceof ZipException) {
            return "ERRO: BadZipFile";
        }
        return switch (nome) {
            case "XmlInvalidoException" -> "ERRO: ParseError";
            case "ParteAusenteException" -> "ERRO: KeyError";
            case "FormatoNaoSuportadoException" -> "ERRO: InvalidFileException";
            default -> "ERRO: " + nome;
        };
    }

    @TestFactory
    Stream<DynamicTest> listagensIguaisAoPython() {
        List<DynamicTest> testes = new ArrayList<>();
        for (JsonNode c : ler(pasta.resolve("listagens.json"))) {
            String nome = c.get("nome").asString();
            if (!c.has("arquivo")) {
                continue;  // os de nome de arquivo vão no teste abaixo
            }
            Path arquivo = pasta.resolve("listagens").resolve(c.get("arquivo").asString());
            testes.add(DynamicTest.dynamicTest(nome, () -> confereListagem(nome, arquivo, c)));
        }
        return testes.stream();
    }

    @Test
    void arquivosQueNemSaoExcel() throws IOException {
        for (JsonNode c : ler(pasta.resolve("listagens.json"))) {
            String nome = c.get("nome").asString();
            if (!nome.startsWith("arquivo:")) {
                continue;
            }
            String arquivo = nome.substring("arquivo:".length());
            Path p = temp.resolve(arquivo);
            switch (arquivo) {
                case "planilha.xls", "PLANILHA.XLSM" -> java.nio.file.Files.copy(
                        pasta.resolve("listagens").resolve("padrao.xlsx"), p);
                case "texto.xlsx" -> java.nio.file.Files.writeString(p, "isto nao e um Excel");
                case "vazio.xlsx" -> java.nio.file.Files.write(p, new byte[0]);
                default -> {
                }
            }
            confereListagem(nome, p, c);
        }
    }

    private static void confereListagem(String nome, Path arquivo, JsonNode c) {
        assertThat(Leitura.ehArquivoDeProntuario(arquivo)).as(nome + " eh").isEqualTo(c.get("eh").booleanValue());
        Object lido;
        try {
            Listagem l = Leitura.lerListagem(arquivo);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("pacientes", l.pacientes());
            m.put("total", l.total());
            m.put("ocultos", l.ocultos());
            lido = m;
        } catch (Exception e) {  // permitido: IllegalCatch - o vetor guarda o tipo da exceção do Python
            lido = erro(e);
        }
        if (c.get("ler").isString()) {
            assertThat(lido).as(nome).isEqualTo(c.get("ler").asString());
        } else {
            assertThat(lido).as(nome + " (o Python leu, o Java quebrou)").isInstanceOf(Map.class);
            igual(arvore(lido), c.get("ler"), nome);
        }
    }

    @Test
    void chaveDoCabecalhoIgualAoPython() {
        JsonNode v = ler(pasta.resolve("chaves.json"));
        for (JsonNode caso : v.get("casos")) {
            assertThat(Leitura.chave(valor(caso.get(0)))).as(caso.toString()).isEqualTo(caso.get(1).asString());
        }
        List<String> linhas = new ArrayList<>();
        for (JsonNode faixa : v.get("intervalos")) {
            for (int cp = faixa.get(0).intValue(); cp <= faixa.get(1).intValue(); cp++) {
                linhas.add(cp + ":" + Leitura.chave(new String(Character.toChars(cp))));
            }
        }
        assertThat(sha256(String.join("\n", linhas))).as("todos os caracteres")
                .isEqualTo(v.get("todos_sha256").asString());
    }

    @Test
    void conteudoIgualAoPython() {
        for (JsonNode c : ler(pasta.resolve("conteudo.json"))) {
            String nome = c.get("nome").asString();
            Object r;
            try {
                List<List<String>> pares = new ArrayList<>();
                Conteudo.montarProntuario(linha(c.get("paciente"))).forEach((k, x) -> pares.add(List.of(k, x)));
                r = pares;
            } catch (RuntimeException e) {  // permitido: IllegalCatch - o vetor guarda o tipo da exceção do Python
                r = FichasParidadeTest.erro(e);
            }
            assertThat(arvore(r)).as(nome).isEqualTo(c.get("resultado"));
        }
    }

    @Test
    void modeloIgualAoPython() throws IOException {
        Modelo m = modelo();
        Map<String, Object> d = dump(m);
        d.put("escala_das_paginas", Prontuarios.escala(m));
        igual(arvore(d), ler(pasta.resolve("modelo.json")), "modelo");
    }

    @Test
    void nomeDoArquivoIgualAoPython() {
        for (JsonNode c : ler(pasta.resolve("nomes.json"))) {
            assertThat(Prontuarios.nomeArquivo(valor(c.get(0)), LocalDate.of(2026, 6, 5))).as(c.toString())
                    .isEqualTo(c.get(1).asString());
        }
    }

    @Test
    void exportarIgualAoPython() throws IOException {
        JsonNode v = ler(pasta.resolve("exportar.json"));
        Modelo m = modelo();
        List<Map<Object, Object>> pacientes = new ArrayList<>();
        v.get("pacientes").forEach(p -> pacientes.add(linha(p)));
        List<TelaGravada> telas = new ArrayList<>();
        List<List<String>> progresso = new ArrayList<>();
        int total = Prontuarios.exportar(pacientes, p -> {
            TelaGravada t = new TelaGravada(p[0], p[1]);
            telas.add(t);
            return t;
        }, m, (t, d) -> progresso.add(List.of(t, d)));
        assertThat(total).isEqualTo(v.get("total").intValue());
        assertThat(arvore(progresso)).isEqualTo(v.get("progresso"));
        List<String> chamadas = telas.get(0).chamadas();
        assertThat(arvore(chamadas.stream().filter(x -> DOCUMENTO.contains(x.split("\t", -1)[0])).toList()))
                .isEqualTo(v.get("documento"));
        confereDesenho(chamadas, v, "exportar");

        TelaGravada um = new TelaGravada(m.pagina()[0], m.pagina()[1]);
        Prontuarios.exportar(List.of(pacientes.get(0)), p -> um, m, null);
        List<String> esperadas = new ArrayList<>();
        v.get("um_paciente").forEach(x -> esperadas.add(x.asString()));
        for (int i = 0; i < Math.min(esperadas.size(), um.chamadas().size()); i++) {
            assertThat(um.chamadas().get(i)).as("um paciente, chamada " + i).isEqualTo(esperadas.get(i));
        }
        assertThat(um.chamadas()).hasSize(esperadas.size());

        String vazio;
        try {
            Prontuarios.exportar(List.of(), temp.resolve("v.pdf"), m, null);
            vazio = "(sem erro)";
        } catch (IllegalArgumentException e) {
            vazio = erro(e);
        }
        assertThat(vazio).isEqualTo(v.get("vazio").asString());

        Prontuarios.Resultado r = Prontuarios.exportar(pacientes, temp.resolve("sub").resolve("p.pdf"), m, null);
        assertThat(r.total()).isEqualTo(v.get("total").intValue());
        assertThat(r.caminho().getFileName().toString()).isEqualTo(v.get("nome").asString());
        Prontuarios.Resultado tres = Prontuarios.exportar(pacientes.subList(0, 3), temp.resolve("tres.pdf"), m, null);
        ComparaPdf.conferir(tres.caminho(), pasta.resolve("prontuarios.pdf"), temp);
    }
}
