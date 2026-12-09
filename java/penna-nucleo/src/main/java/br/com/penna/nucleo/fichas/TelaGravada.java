package br.com.penna.nucleo.fichas;

import br.com.penna.nucleo.core.Texto;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Uma {@link Tela} que só anota as chamadas, uma por linha: nome e argumentos com o {@code str()} do Python,
 * separados por tabulação (o formato do {@code Gravador} de {@code paridade/vetores_fichas.py}).
 */
public final class TelaGravada implements Tela {

    private final List<String> chamadas = new ArrayList<>();

    /** Abre a "página" ({@code pagina} largura altura, como o {@code Canvas(pagesize=...)}). */
    public TelaGravada(double largura, double altura) {
        op("pagina", largura, altura);
    }

    /** As chamadas, na ordem. */
    public List<String> chamadas() {
        return Collections.unmodifiableList(chamadas);
    }

    private void op(String nome, Object... args) {
        StringBuilder sb = new StringBuilder(nome);
        for (Object a : args) {
            sb.append('\t').append(Texto.comoPython(a));
        }
        chamadas.add(sb.toString());
    }

    @Override
    public void titulo(String texto) {
        op("titulo", texto);
    }

    @Override
    public void autor(String texto) {
        op("autor", texto);
    }

    @Override
    public void assunto(String texto) {
        op("assunto", texto);
    }

    @Override
    public void salvar() {
        op("salvar");
    }

    @Override
    public void restaurar() {
        op("restaurar");
    }

    @Override
    public void transladar(double x, double y) {
        op("transladar", x, y);
    }

    @Override
    public void escalar(double x, double y) {
        op("escalar", x, y);
    }

    @Override
    public void corFundo(String cor) {
        op("cor_fundo", cor);
    }

    @Override
    public void corLinha(String cor) {
        op("cor_linha", cor);
    }

    @Override
    public void espessura(double largura) {
        op("espessura", largura);
    }

    @Override
    public void retangulo(double x, double y, double largura, double altura, boolean contorno, boolean preenchido) {
        op("retangulo", x, y, largura, altura, contorno ? 1 : 0, preenchido ? 1 : 0);
    }

    @Override
    public void linha(double x0, double y0, double x1, double y1) {
        op("linha", x0, y0, x1, y1);
    }

    @Override
    public void recorte(double x, double y, double largura, double altura) {
        op("recorte", x, y, largura, altura);
    }

    @Override
    public void fonte(String nome, double tamanho) {
        op("fonte", nome, tamanho);
    }

    @Override
    public void texto(double x, double y, String texto) {
        op("texto", x, y, texto);
    }

    @Override
    public void textoCentro(double x, double y, String texto) {
        op("texto_centro", x, y, texto);
    }

    @Override
    public void textoDireita(double x, double y, String texto) {
        op("texto_direita", x, y, texto);
    }

    @Override
    public void novaPagina() {
        op("nova_pagina");
    }

    @Override
    public void marcador(String chave) {
        op("marcador", chave);
    }

    @Override
    public void indice(String titulo, String chave, int nivel) {
        op("indice", titulo, chave, nivel);
    }

    @Override
    public void fim() {
        op("fim");
    }
}
