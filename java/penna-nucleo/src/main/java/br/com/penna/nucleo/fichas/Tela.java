package br.com.penna.nucleo.fichas;

import java.io.IOException;

/**
 * Onde a ficha é desenhada: as chamadas do canvas do reportlab que o Python usa, uma a uma. O PDF de verdade é a
 * {@link TelaPdf}; a {@link TelaGravada} só anota as chamadas (para conferir com o Python, chamada a chamada).
 *
 * <p>Cores em {@code #RRGGBB}; coordenadas em pontos, origem no canto inferior esquerdo da página.
 */
public interface Tela {

    void titulo(String texto);

    void autor(String texto);

    void assunto(String texto);

    void salvar();

    void restaurar();

    void transladar(double x, double y);

    void escalar(double x, double y);

    void corFundo(String cor);

    void corLinha(String cor);

    void espessura(double largura);

    void retangulo(double x, double y, double largura, double altura, boolean contorno, boolean preenchido);

    void linha(double x0, double y0, double x1, double y1);

    /** Recorta o desenho seguinte (até o {@link #restaurar}) ao retângulo. */
    void recorte(double x, double y, double largura, double altura);

    void fonte(String nome, double tamanho);

    void texto(double x, double y, String texto);

    void textoCentro(double x, double y, String texto);

    void textoDireita(double x, double y, String texto);

    void novaPagina();

    /** Marca a página atual com uma chave (destino do índice). */
    void marcador(String chave);

    /** Uma entrada no índice (marcadores do leitor de PDF) que leva à página da chave. */
    void indice(String titulo, String chave, int nivel);

    /** Termina o documento (o {@code save} do reportlab). */
    void fim() throws IOException;
}
