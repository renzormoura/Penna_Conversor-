package br.com.penna.web.atendimento.web;

import br.com.penna.web.web.ErroHttp;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.DateTimeException;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;

/** Quem entra nas telas do BPA e o que elas têm em comum. */
final class PortaDoBpa {

    static final DateTimeFormatter AAAAMM = DateTimeFormatter.ofPattern("yyyyMM");

    private static final String MES_INVALIDO = "Mês inválido: escolha o mês de novo.";

    private final ContextoWeb contexto;

    PortaDoBpa(ContextoWeb contexto) {
        this.contexto = contexto;
    }

    /** {@code soFaturamento}: gerar, digitar, baixar e configurar; a conferência também é da coordenação. */
    ContextoWeb.Tela entrar(HttpServletRequest pedido, HttpServletResponse resposta, boolean soFaturamento) {
        if ("POST".equals(pedido.getMethod())) {
            ContextoWeb.exigirOrigemPropria(pedido);
        }
        ContextoWeb.Tela tela = contexto.tela(pedido, resposta);
        if (tela.seguir() && !(tela.acesso().gereUsuarios() || (!soFaturamento && tela.acesso().coordena()))) {
            throw new ErroHttp(403, "O BPA é do faturamento.");
        }
        return tela;
    }

    /** O mesmo, para o que não é página (arquivo, busca): sem entrar, é erro e não desvio. */
    ContextoWeb.Tela entrarSemPagina(HttpServletRequest pedido, HttpServletResponse resposta, boolean soFaturamento) {
        ContextoWeb.Tela tela = entrar(pedido, resposta, soFaturamento);
        if (!tela.seguir()) {
            throw new ErroHttp(401, "Entre de novo.");
        }
        return tela;
    }

    static boolean usaBpa(ContextoWeb.Tela tela) {
        return tela.setor().map(s -> !"ceof".equals(s.slug())).orElse(false);
    }

    static void exigirSetor(ContextoWeb.Tela tela) {
        if (!usaBpa(tela)) {
            throw new ErroHttp(400, "Escolha no alto da tela um setor que usa BPA.");
        }
    }

    static YearMonth mes(String valor) {
        if (valor == null || valor.isBlank()) {
            return YearMonth.now();
        }
        try {
            YearMonth m = YearMonth.parse(valor.strip());
            if (m.getYear() >= 2000 && m.getYear() <= 2100) {
                return m;
            }
        } catch (DateTimeException e) {
            throw new ErroHttp(400, MES_INVALIDO);
        }
        throw new ErroHttp(400, MES_INVALIDO);
    }
}
