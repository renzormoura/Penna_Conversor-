package br.com.penna.web.servicos;

import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/** Configurações da ficha guardadas no banco ({@code ficha/servicos/configuracao.py}). */
public final class Configuracao {

    /** Os valores de fábrica, na ordem do Python. */
    public static final Map<String, String> PADROES = padroes();

    private final Escrita escrita;
    private final Supplier<LocalDateTime> relogio;

    public Configuracao(Escrita escrita, Supplier<LocalDateTime> relogio) {
        this.escrita = escrita;
        this.relogio = relogio;
    }

    private static Map<String, String> padroes() {
        Map<String, String> p = new LinkedHashMap<>();
        p.put("validade_meses", "3");
        p.put("autorizador_nome", "");
        p.put("autorizador_cns", "");
        p.put("autorizador_cpf", "");
        p.put("tipo_apac", "");
        p.put("competencia_trabalho", "");
        p.put("tema", "escuro");
        return java.util.Collections.unmodifiableMap(p);
    }

    /** {@code obter}: o valor gravado, ou o padrão (vazio se a chave não existe). */
    public String obter(String chave) {
        return escrita.jdbc().sql("SELECT valor FROM configuracao WHERE chave = ?").param(chave).query(String.class)
                .optional().orElse(PADROES.getOrDefault(chave, ""));
    }

    /** {@code todas}. */
    public Map<String, String> todas() {
        Map<String, String> r = new LinkedHashMap<>();
        PADROES.keySet().forEach(k -> r.put(k, obter(k)));
        return r;
    }

    /** {@code definir}: só grava (e audita) se mudou; chave desconhecida é erro. */
    public void definir(String chave, String valor, String por) {
        if (!PADROES.containsKey(chave)) {
            throw new IllegalArgumentException(chave);
        }
        String antes = obter(chave);
        if (antes.equals(valor)) {
            return;
        }
        escrita.rodar(jdbc -> {
            jdbc.sql("INSERT INTO configuracao (chave, valor) VALUES (?, ?) "
                    + "ON CONFLICT(chave) DO UPDATE SET valor = excluded.valor").params(chave, valor).update();
            Auditoria.registrar(jdbc, relogio.get(), por, "configuracao", chave, "definir", antes, valor);
        });
    }

    /** {@code competencia_de_trabalho}: {@code AAAAMM}; sem escolha, o mês de {@code hoje}. */
    public String competenciaDeTrabalho(LocalDate hoje) {
        String escolhida = obter("competencia_trabalho");
        return escolhida.isEmpty() ? String.format("%04d%02d", hoje.getYear(), hoje.getMonthValue()) : escolhida;
    }
}
