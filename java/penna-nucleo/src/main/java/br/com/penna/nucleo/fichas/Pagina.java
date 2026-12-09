package br.com.penna.nucleo.fichas;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** O desenho de uma página da ficha a partir do modelo ({@code penna.cards.page}); o prontuário usa o mesmo. */
public final class Pagina {

    private static final Modelo.Celula PADRAO = new Modelo.Celula("", new Modelo.Fonte("Calibri", 11.0, false, false),
            "#000000", new Modelo.Alinhamento(null, null, false), null, Map.of());

    private Pagina() {
    }

    /** As posições verticais compactadas (linha oculta não ocupa altura). */
    private static final class Posicoes {
        final int r1;
        final int r2;
        final Set<Integer> visiveis = new HashSet<>();
        final double[] topo;
        final double[] base;
        final int ultimaVisivel;

        Posicoes(Modelo modelo, int r1, int r2, Set<Integer> ocultar, double inicio) {
            this.r1 = r1;
            this.r2 = r2;
            topo = new double[r2 + 2];
            base = new double[r2 + 2];
            int ultima = -1;
            double y = inicio;
            for (int linha = r1; linha <= r2; linha++) {
                double alt = modelo.alturas().get(linha - 1);
                if (alt > 0 && !ocultar.contains(linha)) {
                    visiveis.add(linha);
                    topo[linha] = y;
                    base[linha] = y - alt;
                    y = base[linha];
                    ultima = linha;
                } else {
                    topo[linha] = y;
                    base[linha] = y;
                }
            }
            ultimaVisivel = ultima;
        }

        /** {x0, x1, y1, y0} de uma mesclagem, pulando as linhas ocultas; {@code null} se nada dela aparece. */
        double[] faixaY(List<Double> xs, int[] faixa) {
            int primeira = -1;
            int ultima = -1;
            for (int r = Math.max(faixa[0], r1); r <= Math.min(faixa[2], r2); r++) {
                if (visiveis.contains(r)) {
                    if (primeira < 0) {
                        primeira = r;
                    }
                    ultima = r;
                }
            }
            if (primeira < 0) {
                return null;
            }
            return new double[] {xs.get(faixa[1] - 1), xs.get(faixa[3]), topo[primeira], base[ultima]};
        }
    }

    /**
     * {@code desenhar_pagina}: desenha as linhas {@code r1..r2} e devolve o {@code y} (unidades do modelo) onde o
     * conteúdo terminou.
     */
    public static double desenhar(Tela c, Modelo modelo, Map<String, String> sobrescritas, int r1, int r2,
            Set<Integer> ocultar, Set<List<Integer>> suprimir, double escala) {
        double[] pagina = modelo.pagina();
        double largPag = pagina[0];
        double altPag = pagina[1];
        List<Double> xs = modelo.xs();
        int nc = modelo.colunasPara(sobrescritas.keySet());

        c.salvar();
        double utilW = largPag - modelo.margemEsq() - modelo.margemDir();
        double desloc = Constantes.max(utilW - xs.get(nc) * escala, 0.0) / 2.0;
        c.transladar(modelo.margemEsq() + desloc, 0);
        c.escalar(escala, escala);
        double topo = (altPag - modelo.margemTopo()) / escala;
        Posicoes pos = new Posicoes(modelo, r1, r2, ocultar, topo);

        // fundos e bordas
        Set<Long> desenhadas = new HashSet<>();
        for (int linha = r1; linha <= r2; linha++) {
            if (!pos.visiveis.contains(linha)) {
                continue;
            }
            for (int coluna = 1; coluna <= nc; coluna++) {
                if (suprimir.contains(List.of(linha, coluna))) {
                    continue;
                }
                String ref = Constantes.ref(linha, coluna);
                Modelo.Celula info = modelo.celula(linha, coluna);
                if (info == null && sobrescritas.containsKey(ref)) {
                    info = PADRAO;          // alvo de sobrescrita sem estilo no modelo
                }
                int[] faixa = modelo.mesclagem(linha, coluna);
                double x0;
                double x1;
                double y1;
                double y0;
                if (faixa != null) {
                    if (linha != faixa[0] || coluna != faixa[1]) {
                        continue;
                    }
                    double[] caixa = pos.faixaY(xs, faixa);
                    if (caixa == null) {
                        continue;
                    }
                    x0 = caixa[0];
                    x1 = caixa[1];
                    y1 = caixa[2];
                    y0 = caixa[3];
                } else {
                    x0 = xs.get(coluna - 1);
                    x1 = xs.get(coluna);
                    y1 = pos.topo[linha];
                    y0 = pos.base[linha];
                }
                if (info == null) {
                    continue;
                }
                String fundo = info.fill();
                if (!modelo.condicionais().isEmpty()) {
                    String realce = modelo.realceCondicional(linha, coluna,
                            sobrescritas.getOrDefault(ref, info.valor()));
                    if (realce != null && !realce.isEmpty()) {
                        fundo = realce;
                    }
                }
                if (fundo != null && !fundo.isEmpty()) {
                    c.corFundo(fundo);
                    c.retangulo(x0, y0, x1 - x0, y1 - y0, false, true);
                }
                for (Map.Entry<String, Modelo.Borda> e : info.bordas().entrySet()) {
                    double esp = Constantes.BORDA_ESP.getOrDefault(e.getValue().estilo(), 0.6);
                    c.corLinha(e.getValue().cor());
                    c.espessura(esp);
                    switch (e.getKey()) {
                        case "left" -> c.linha(x0, y0, x0, y1);
                        case "right" -> c.linha(x1, y0, x1, y1);
                        case "top" -> c.linha(x0, y1, x1, y1);
                        default -> c.linha(x0, y0, x1, y0);
                    }
                }
                desenhadas.add(Modelo.chave(linha, coluna));
            }
        }

        // textos
        for (int linha = r1; linha <= r2; linha++) {
            if (!pos.visiveis.contains(linha)) {
                continue;
            }
            for (int coluna = 1; coluna <= nc; coluna++) {
                if (!desenhadas.contains(Modelo.chave(linha, coluna))) {
                    continue;
                }
                Modelo.Celula info = modelo.celula(linha, coluna);
                if (info == null) {
                    info = PADRAO;
                }
                String texto = sobrescritas.getOrDefault(Constantes.ref(linha, coluna), info.valor());
                if (texto == null || texto.isEmpty()) {
                    continue;
                }
                int[] faixa = modelo.mesclagem(linha, coluna);
                double x0;
                double x1;
                double y1;
                double y0;
                if (faixa != null) {
                    double[] caixa = pos.faixaY(xs, faixa);
                    if (caixa == null) {
                        continue;
                    }
                    x0 = caixa[0];
                    x1 = caixa[1];
                    y1 = caixa[2];
                    y0 = caixa[3];
                } else {
                    x0 = xs.get(coluna - 1);
                    x1 = xs.get(coluna);
                    y1 = pos.topo[linha];
                    y0 = pos.base[linha];
                }
                Modelo.Fonte f = info.fonte();
                double tam = f.tamanho();
                String nomePdf = Fontes.fonte(f.nome(), f.negrito(), f.italico());
                texto = Fontes.prepararTexto(texto, nomePdf);
                String alH = info.al().horizontal();
                String alV = info.al().vertical();
                boolean quebra = info.al().quebra();
                double larg = x1 - x0;
                double alt = y1 - y0;

                // texto que transborda para as vizinhas vazias à direita (como no Excel)
                if (!quebra && faixa == null) {
                    int fim = coluna + 1;
                    boolean bloqueada = false;
                    while (fim < nc) {
                        if (modelo.mesclagem(linha, fim) != null) {
                            bloqueada = true;
                            break;
                        }
                        Modelo.Celula vizinha = modelo.celula(linha, fim);
                        if (vizinha != null && !vizinha.valor().isEmpty()) {
                            bloqueada = true;
                            break;
                        }
                        String sobre = sobrescritas.get(Constantes.ref(linha, fim));
                        if (sobre != null && !sobre.isEmpty()) {
                            bloqueada = true;
                            break;
                        }
                        fim++;
                    }
                    larg = (bloqueada ? xs.get(fim - 1) : xs.get(fim)) - x0;
                }

                double espaco = Constantes.max(larg - 2 * Constantes.INSET, 4);
                List<String> linhasTxt = quebra ? Fontes.quebrar(texto, nomePdf, tam, espaco) : List.of(texto);

                double ascent = tam * 0.78;
                double descent = tam * 0.22;
                double leading = tam * 1.22;
                double alturaTxt = leading * linhasTxt.size();
                double primeira;
                if ("top".equals(alV)) {
                    primeira = y1 - Constantes.INSET - ascent;
                } else if ("center".equals(alV)) {
                    primeira = y1 - (alt - alturaTxt) / 2 - ascent;
                } else {        // bottom (padrão do Excel)
                    double ultima = y0 + Constantes.INSET + descent;
                    primeira = ultima + (linhasTxt.size() - 1) * leading;
                }

                // corte: a célula e as vizinhas vazias (transbordamento)
                double xCorte = x0 + larg;
                c.salvar();
                c.recorte(x0 - 0.5, y0 - 0.5, (xCorte - x0) + 1, (y1 - y0) + 1);
                c.corFundo(info.corFonte());
                c.fonte(nomePdf, tam);
                for (int i = 0; i < linhasTxt.size(); i++) {
                    String linhaTxt = linhasTxt.get(i);
                    double base = primeira - i * leading;
                    if (base < y0 - 1) {
                        break;
                    }
                    double xTxt;
                    if ("center".equals(alH)) {
                        xTxt = x0 + (larg - Fontes.medir(linhaTxt, nomePdf, tam)) / 2;
                    } else if ("right".equals(alH)) {
                        xTxt = x1 - Constantes.INSET - Fontes.medir(linhaTxt, nomePdf, tam);
                    } else {
                        xTxt = x0 + Constantes.INSET;
                    }
                    c.texto(xTxt, base, linhaTxt);
                }
                c.restaurar();
            }
        }

        c.restaurar();
        return pos.ultimaVisivel >= 0 ? pos.base[pos.ultimaVisivel] : topo;
    }

    /** {@code cabecalho_rodape}: o cabeçalho central do modelo e o "Página N" do rodapé. */
    public static void cabecalhoRodape(Tela c, Modelo modelo, int numero) {
        double[] pagina = modelo.pagina();
        double largPag = pagina[0];
        double altPag = pagina[1];
        c.salvar();
        if (!modelo.cabecalhoCentro().isEmpty()) {
            String nomePdf = Fontes.fonte("Calibri", false, false);
            c.corFundo("#000000");
            c.fonte(nomePdf, 9);
            double base = altPag - modelo.altCabecalho() - 9 * 1.2;
            for (String ln : modelo.cabecalhoCentro().split("\n", -1)) {
                if (ln.isEmpty()) {
                    continue;
                }
                c.textoCentro(largPag / 2, base, Fontes.prepararTexto(ln, nomePdf));
                base -= 9 * 1.2;
            }
        }
        String rodape = modelo.rodapeDireita().replace("&P", String.valueOf(numero));
        if (!rodape.isEmpty()) {
            String nomePdf = Fontes.fonte("Calibri", false, false);
            c.corFundo("#000000");
            c.fonte(nomePdf, 9);
            c.textoDireita(largPag - modelo.margemDir(), modelo.altRodape() * 0.55,
                    Fontes.prepararTexto(rodape, nomePdf));
        }
        c.restaurar();
    }
}
