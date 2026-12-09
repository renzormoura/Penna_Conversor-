package br.com.penna.nucleo.fichas;

import br.com.penna.nucleo.core.ComoPython;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * As fichas em PDF ({@code penna.cards.render}): uma ficha por linha da planilha, todas no mesmo arquivo, com um
 * marcador por paciente no índice do leitor de PDF.
 *
 * <p>O modelo, o nome do estabelecimento e as descrições da S_PA vêm de quem chama (no Python, o módulo os acha
 * sozinho).
 */
public final class Fichas {

    private Fichas() {
    }

    /** O PDF gravado e quantas fichas tem. */
    public record Resultado(Path caminho, int total) {
    }

    /** O que a ficha precisa além da linha: o modelo, o estabelecimento e as descrições da S_PA. */
    public record Contexto(Modelo modelo, String estabelecimento, Map<String, String> descricoes) {
    }

    /** {@code escala_da_ficha}. */
    public static double escala(Modelo modelo, Ficha ficha) {
        return Extras.escala(modelo, ficha);
    }

    /** {@code _desenhar_ficha}: as páginas de uma ficha na tela aberta (o rodapé recomeça em cada ficha). */
    public static void desenhar(Tela c, Contexto ctx, Map<?, ?> linha) {
        Modelo modelo = ctx.modelo();
        Ficha ficha = Conteudo.montar(modelo, linha, ctx.estabelecimento(), ctx.descricoes());
        double escala = Extras.escala(modelo, ficha);
        int nc = modelo.colunasPara(ficha.sobrescritas().keySet());
        List<int[]> paginas = modelo.paginas();
        int numero = 1;
        for (int i = 0; i < paginas.size(); i++) {
            double yFim = Pagina.desenhar(c, modelo, ficha.sobrescritas(), paginas.get(i)[0], paginas.get(i)[1],
                    ficha.ocultar(), ficha.suprimir(), escala);
            if (i == paginas.size() - 1 && !ficha.extras().isEmpty()) {
                Extras.desenhar(c, modelo, ficha.extras(), escala, yFim - Extras.GAP, nc);
            }
            Pagina.cabecalhoRodape(c, modelo, numero);
            c.novaPagina();
            numero++;
        }
    }

    private static void abrir(Tela c, String titulo) {
        c.titulo(ComoPython.fatia(titulo, 0, 120));
        c.autor("Penna Conversor");
        c.assunto("Ficha da OCI (APAC)");
    }

    /** {@code gerar_ficha_pdf}: o PDF da ficha de uma linha. */
    public static Path gerar(Map<?, ?> linha, Path caminho, Contexto ctx) throws IOException {
        criarPasta(caminho);
        gerar(linha, new TelaPdf(caminho, ctx.modelo().pagina()), ctx);
        return caminho;
    }

    /** O mesmo, numa tela já aberta (que termina com {@link Tela#fim}). */
    public static void gerar(Map<?, ?> linha, Tela c, Contexto ctx) throws IOException {
        String paciente = linha == null ? "" : TextoFicha.valorTexto(linha.get("Nome_Paciente"));
        abrir(c, "Ficha da OCI - " + (paciente.isEmpty() ? "Paciente" : paciente));
        desenhar(c, ctx, linha);
        c.fim();
    }

    /**
     * {@code exportar_fichas}: UM PDF com a ficha de cada linha não vazia, na ordem da planilha.
     *
     * @param progresso recebe ({@code "Gerando fichas em PDF… i/total"}, nome) a cada ficha; pode ser {@code null}
     * @throws IllegalArgumentException sem nenhuma linha com valor (o {@code ValueError} do Python)
     */
    public static Resultado exportar(List<? extends Map<?, ?>> planilha, Path caminho, Contexto ctx,
            BiConsumer<String, String> progresso) throws IOException {
        List<Map<String, String>> linhas = linhas(planilha);
        criarPasta(caminho);
        exportar(linhas, p -> {
            try {
                return new TelaPdf(caminho, p);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, ctx, progresso);
        return new Resultado(caminho, linhas.size());
    }

    /** {@link #exportar(List, Path, Contexto, BiConsumer)} sem progresso. */
    public static Resultado exportar(List<? extends Map<?, ?>> planilha, Path caminho, Contexto ctx)
            throws IOException {
        return exportar(planilha, caminho, ctx, null);
    }

    /** O mesmo, desenhando na tela que a fábrica cria (recebe o tamanho da página); devolve o total de fichas. */
    public static int exportar(List<? extends Map<?, ?>> planilha, Function<double[], Tela> fabrica, Contexto ctx,
            BiConsumer<String, String> progresso) throws IOException {
        List<Map<String, String>> linhas = linhas(planilha);
        int total = linhas.size();
        Tela c = fabrica.apply(ctx.modelo().pagina());
        abrir(c, "Fichas da OCI - " + total + " paciente(s)");
        int indice = 1;
        for (Map<String, String> row : linhas) {
            String nome = row.getOrDefault("Nome_Paciente", "");
            if (nome.isEmpty()) {
                nome = String.format("Ficha %03d", indice);
            }
            String chave = "ficha" + indice;
            c.marcador(chave);
            c.indice(ComoPython.fatia(String.format("%03d - %s", indice, nome), 0, 100), chave, 0);
            desenhar(c, ctx, row);
            if (progresso != null) {
                progresso.accept("Gerando fichas em PDF… " + indice + "/" + total, nome);
            }
            indice++;
        }
        c.fim();
        return total;
    }

    private static List<Map<String, String>> linhas(List<? extends Map<?, ?>> planilha) {
        List<Map<String, String>> linhas = new ArrayList<>();
        for (Map<?, ?> serie : planilha) {
            Map<String, String> row = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : serie.entrySet()) {
                row.put(e.getKey() == null ? "None" : TextoFicha.str(e.getKey()), TextoFicha.valorTexto(e.getValue()));
            }
            if (row.values().stream().anyMatch(v -> !v.isEmpty())) {
                linhas.add(row);
            }
        }
        if (linhas.isEmpty()) {
            throw new IllegalArgumentException("A planilha não tem linhas para gerar fichas.");
        }
        return linhas;
    }

    private static void criarPasta(Path caminho) throws IOException {
        Path pai = caminho.toAbsolutePath().getParent();
        if (pai != null) {
            Files.createDirectories(pai);
        }
    }
}
