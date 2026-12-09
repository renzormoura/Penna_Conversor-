package br.com.penna.nucleo.fichas;

import java.util.List;

/** O bloco "OUTROS DADOS DA LINHA" abaixo do formulário ({@code penna.cards.extras}) e a escala da ficha. */
final class Extras {

    static final double TITULO_ALT = 15.75;
    static final double LINHA_ALT = 15.75;
    static final double GAP = 8.0;
    private static final String TITULO = "OUTROS DADOS DA LINHA — informação da linha sem campo no formulário da ficha";

    private Extras() {
    }

    static double altura(List<Ficha.Item> extras) {
        if (extras.isEmpty()) {
            return 0.0;
        }
        int nLinhas = Math.max((extras.size() + 1) / 2, 1);
        return TITULO_ALT + nLinhas * LINHA_ALT;
    }

    /** {@code escala_da_ficha}: a escala (nunca maior que a do modelo) que põe a ficha inteira numa página A4. */
    static double escala(Modelo modelo, Ficha ficha) {
        double[] pagina = modelo.pagina();
        double utilW = pagina[0] - modelo.margemEsq() - modelo.margemDir();
        double utilH = pagina[1] - modelo.margemTopo() - modelo.margemBase();
        double altura = modelo.alturaVisivel(ficha.ocultar());
        if (!ficha.extras().isEmpty()) {
            altura += GAP + altura(ficha.extras());
        }
        if (altura <= 0) {
            return modelo.escala();
        }
        int nc = modelo.colunasPara(ficha.sobrescritas().keySet());
        double escala = Constantes.min(utilH / altura, utilW / modelo.xs().get(nc));
        return Constantes.min(modelo.escala(), escala);
    }

    /** {@code desenhar_extras}: os pares rótulo/valor, na mesma transformação do formulário, a partir de yTopo. */
    static void desenhar(Tela c, Modelo modelo, List<Ficha.Item> extras, double escala, double yTopo, int nc) {
        double largPag = modelo.pagina()[0];
        double util = modelo.xs().get(nc);

        c.salvar();
        double desloc = Constantes.max(largPag - modelo.margemEsq() - modelo.margemDir() - util * escala, 0.0) / 2.0;
        c.transladar(modelo.margemEsq() + desloc, 0);
        c.escalar(escala, escala);

        double[] larguras = {util * 0.20, util * 0.30, util * 0.20, util * 0.30};
        double[] xs = new double[5];
        for (int i = 0; i < 4; i++) {
            xs[i + 1] = xs[i] + larguras[i];
        }
        int nLinhas = Math.max((extras.size() + 1) / 2, 1);
        double yTitulo = yTopo - TITULO_ALT;
        double yFim = yTitulo - LINHA_ALT * nLinhas;

        c.corFundo("#FFFFFF");
        c.retangulo(xs[0], yTitulo, util, TITULO_ALT, false, true);
        c.corLinha("#000000");
        c.espessura(1.25);
        c.retangulo(xs[0], yTitulo, util, TITULO_ALT, true, false);
        String nomeTitulo = Fontes.fonte("Calibri", true, false);
        c.corFundo("#000000");
        c.fonte(nomeTitulo, 11);
        c.texto(xs[0] + 6, yTitulo + 4, Fontes.prepararTexto(TITULO, nomeTitulo));

        c.corLinha(Constantes.GRADE_COR);
        c.espessura(Constantes.GRADE_ESP);
        double yy = yTitulo;
        while (yy >= yFim - 0.1) {
            c.linha(xs[0], yy, xs[4], yy);
            yy -= LINHA_ALT;
        }
        for (double x : xs) {
            c.linha(x, yFim, x, yTitulo);
        }

        String nomeRot = Fontes.fonte("Calibri", true, false);
        String nomeVal = Fontes.fonte("Calibri", false, false);
        for (int i = 0; i < extras.size(); i++) {
            Ficha.Item item = extras.get(i);
            int par = i % 2;
            double linhaY = yTitulo - (i / 2 + 1) * LINHA_ALT;
            c.corFundo("#000000");
            c.fonte(nomeRot, 9.5);
            String rotulo = cortar(Fontes.prepararTexto(item.rotulo(), nomeRot), nomeRot, larguras[par * 2] - 6);
            c.texto(xs[par * 2] + 3, linhaY + 4.5, rotulo);
            c.fonte(nomeVal, 9.5);
            String valor = cortar(Fontes.prepararTexto(item.valor(), nomeVal), nomeVal, larguras[par * 2 + 1] - 6);
            c.texto(xs[par * 2 + 1] + 3, linhaY + 4.5, valor);
        }
        c.restaurar();
    }

    /** Tira de dois em dois caracteres até caber (ou sobrarem 4). */
    private static String cortar(String texto, String fonte, double largura) {
        String t = texto;
        while (Fontes.medir(t, fonte, 9.5) > largura && t.codePointCount(0, t.length()) > 4) {
            t = t.substring(0, t.offsetByCodePoints(0, t.codePointCount(0, t.length()) - 2));
        }
        return t;
    }
}
