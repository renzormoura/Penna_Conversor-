package br.com.penna.nucleo.prontuarios;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.fichas.Constantes;
import br.com.penna.nucleo.fichas.Modelo;
import br.com.penna.nucleo.fichas.NomeArquivo;
import br.com.penna.nucleo.fichas.Pagina;
import br.com.penna.nucleo.fichas.Tela;
import br.com.penna.nucleo.fichas.TelaPdf;
import br.com.penna.nucleo.fichas.TextoFicha;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * O PDF dos prontuários ({@code penna.prontuarios.render}): um por paciente, duas páginas A4 cada (dados, exames e
 * assinaturas na frente; anotações no verso), num único arquivo, com o mesmo desenho das fichas.
 */
public final class Prontuarios {

    public static final String NOME_MODELO = "modelo_prontuario.xlsx";
    public static final String FOLHA = "PRONTUARIO";
    public static final int COLUNAS = 8;
    /** Frente: dados, exames e assinaturas; verso: anotações de enfermagem e observações. */
    public static final List<int[]> PAGINAS = List.of(new int[] {1, 32}, new int[] {36, 63});
    /** Acima disso o filtro da LISTAGEM provavelmente não foi aplicado: a tela pergunta antes de gerar. */
    public static final int LIMITE = 200;

    /** O PDF gravado e quantos prontuários ele tem. */
    public record Resultado(Path caminho, int total) {
    }

    private Prontuarios() {
    }

    /** O modelo do prontuário ({@code dados/modelo_prontuario.xlsx}, aba PRONTUARIO, colunas A..H) e as duas páginas. */
    public static Modelo carregarModelo(Path arquivo) throws IOException {
        Modelo m = Modelo.ler(arquivo, FOLHA, COLUNAS, true);
        m.paginas(PAGINAS);
        return m;
    }

    /** A lista tem mais pacientes visíveis do que o normal (a tela pergunta antes de gerar). */
    public static boolean muitosPacientes(int visiveis) {
        return visiveis > LIMITE;
    }

    /** Escala única para as duas páginas: 100% quando cabe, senão a menor que faz a página mais alta caber em A4. */
    public static double escala(Modelo modelo) {
        double[] pagina = modelo.pagina();
        double utilW = pagina[0] - modelo.margemEsq() - modelo.margemDir();
        double utilH = pagina[1] - modelo.margemTopo() - modelo.margemBase();
        double maisAlta = Double.NEGATIVE_INFINITY;
        for (int[] p : modelo.paginas()) {
            maisAlta = Math.max(maisAlta, modelo.alturaIntervalo(p[0], p[1]));
        }
        return Math.min(Math.min(1.0, utilH / maisAlta), utilW / modelo.xs().get(modelo.nColunas()));
    }

    /** {@code Prontuarios_<planilha>_AAAAMMDD.pdf} (seguro para o Windows), com a data de hoje. */
    public static String nomeArquivo(Object planilha, LocalDate hoje) {
        String base = NomeArquivo.raiz(TextoFicha.str(planilha)).replaceAll("[\\\\/:*?\"<>|]", " ");
        base = ComoPython.fatia(tirarPontas(base.replaceAll(Constantes.S + "+", " "), " ._"), 0, 80);
        if (base.isEmpty()) {
            base = "planilha";
        }
        return "Prontuarios_" + base + "_" + hoje.format(DateTimeFormatter.BASIC_ISO_DATE) + ".pdf";
    }

    /** {@code s.strip(caracteres)}. */
    private static String tirarPontas(String s, String chars) {
        int ini = 0;
        int fim = s.length();
        while (ini < fim && chars.indexOf(s.charAt(ini)) >= 0) {
            ini++;
        }
        while (fim > ini && chars.indexOf(s.charAt(fim - 1)) >= 0) {
            fim--;
        }
        return s.substring(ini, fim);
    }

    /**
     * {@code exportar_prontuarios}: UM PDF com o prontuário de cada paciente, na ordem recebida.
     *
     * @param progresso recebe ({@code "Gerando prontuários em PDF… i/total"}, nome) a cada paciente; pode ser nulo
     * @throws IllegalArgumentException sem pacientes
     */
    public static Resultado exportar(List<? extends Map<?, ?>> pacientes, Path caminho, Modelo modelo,
            BiConsumer<String, String> progresso) throws IOException {
        if (pacientes.isEmpty()) {
            throw new IllegalArgumentException("Nenhum paciente para gerar prontuários.");
        }
        Path pai = caminho.toAbsolutePath().getParent();
        if (pai != null) {
            Files.createDirectories(pai);
        }
        int total = exportar(pacientes, p -> {
            try {
                return new TelaPdf(caminho, p);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, modelo, progresso);
        return new Resultado(caminho, total);
    }

    /** O mesmo, desenhando na tela que a fábrica cria (recebe o tamanho da página); devolve o total. */
    public static int exportar(List<? extends Map<?, ?>> pacientes, Function<double[], Tela> fabrica, Modelo modelo,
            BiConsumer<String, String> progresso) throws IOException {
        if (pacientes.isEmpty()) {
            throw new IllegalArgumentException("Nenhum paciente para gerar prontuários.");
        }
        double escala = escala(modelo);
        Tela c = fabrica.apply(modelo.pagina());
        int total = pacientes.size();
        c.titulo("Prontuários - " + total + " paciente(s)");
        c.autor("Penna Conversor");
        c.assunto("Prontuário médico");
        int indice = 1;
        for (Map<?, ?> paciente : pacientes) {
            String nome = TextoFicha.valorTexto(paciente.get("NOME DO PACIENTE"));
            if (nome.isEmpty()) {
                nome = String.format("Paciente %03d", indice);
            }
            String chave = "prontuario" + indice;
            c.marcador(chave);
            c.indice(ComoPython.fatia(String.format("%03d - %s", indice, nome), 0, 100), chave, 0);
            Map<String, String> sobrescritas = Conteudo.montarProntuario(paciente);
            int numero = 1;
            for (int[] p : modelo.paginas()) {
                Pagina.desenhar(c, modelo, sobrescritas, p[0], p[1], Set.of(), Set.of(), escala);
                Pagina.cabecalhoRodape(c, modelo, numero++);
                c.novaPagina();
            }
            if (progresso != null) {
                progresso.accept("Gerando prontuários em PDF… " + indice + "/" + total, nome);
            }
            indice++;
        }
        c.fim();
        return total;
    }
}
