package br.com.penna.nucleo.fichas;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Texto;

/** Nome seguro do PDF único das fichas ({@code cards/files.py}). */
public final class NomeArquivo {

    private NomeArquivo() {
    }

    /**
     * {@code nome_arquivo_fichas}: {@code Fichas_<planilha>_AAAAMM.pdf}, seguro para o Windows.
     *
     * <p>O nome da planilha é tirado do caminho como o Python no Windows faz (barra e barra invertida separam pastas, e
     * {@code C:} no começo é a unidade).
     */
    public static String fichas(Object caminhoDaPlanilha, String competencia) {
        String base = ComoPython.fatia(seguro(raiz(TextoFicha.str(caminhoDaPlanilha))), 0, 80);
        base = tirar(base, " ._");
        if (base.isEmpty() || Constantes.RESERVADOS_WINDOWS.contains(ComoPython.upper(base))) {
            base = "planilha";
        }
        String mes = Texto.tamanho(competencia) == 6 && ComoPython.eDigito(competencia) ? "_" + competencia : "";
        return "Fichas_" + base + mes + ".pdf";
    }

    /** {@code Path(texto).stem}: o nome do arquivo sem a última extensão. */
    public static String raiz(String caminho) {
        String s = caminho.length() >= 2 && caminho.charAt(1) == ':' && Character.isLetter(caminho.charAt(0))
                ? caminho.substring(2) : caminho;
        String nome = "";
        for (String parte : s.split("[/\\\\]")) {
            if (!parte.isEmpty() && !parte.equals(".")) {
                nome = parte;
            }
        }
        int i = nome.lastIndexOf('.');
        return i > 0 && i < nome.length() - 1 ? nome.substring(0, i) : nome;
    }

    private static String seguro(String texto) {
        String t = texto.replaceAll("[\\\\/:*?\"<>|]", " ").replaceAll(Constantes.S + "+", " ");
        return tirar(t, " .");
    }

    /** {@code s.strip(caracteres)}. */
    static String tirar(String s, String caracteres) {
        int ini = 0;
        int fim = s.length();
        while (ini < fim && caracteres.indexOf(s.charAt(ini)) >= 0) {
            ini++;
        }
        while (fim > ini && caracteres.indexOf(s.charAt(fim - 1)) >= 0) {
            fim--;
        }
        return s.substring(ini, fim);
    }
}
