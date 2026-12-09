package br.com.penna.web.ponte;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * O caminho inteiro como a tela faz, sempre pela ponte ({@code TestFluxoPelaPonte} de
 * {@code tests_ficha/test_ponte_e_pagina.py}): busca, confirma, salva e gera. Dados inventados.
 */
class PonteFluxoTest extends BasePonte {

    private String codigoDoLink(String url) {
        assertThat(url).startsWith(PonteWeb.PREFIXO_DOWNLOAD);
        return url.substring(PonteWeb.PREFIXO_DOWNLOAD.length()).split("/")[0];
    }

    @Test
    void fluxoCompleto() throws Exception {
        PonteWeb p = entrar("ana");
        assertThat(chamar(p, "salvar_paciente", paciente("MARIA DA PONTE"))).containsEntry("ok", true)
                .containsEntry("criado", true);
        List<Map<String, Object>> achados = pegar(chamar(p, "buscar_paciente", "maria da ponte"), "pacientes");
        Map<String, Object> achado = achados.get(0);
        assertThat(achado).containsEntry("nome", "MARIA DA PONTE").containsEntry("achado_por", "nome")
                .containsEntry("nascimento_br", "01/01/1980").doesNotContainKey("cpf");
        assertThat((String) achado.get("cpf_final")).hasSize(4);
        Map<String, Object> obtido = pegar(chamar(p, "obter_paciente", achado.get("id")), "paciente");
        assertThat(obtido).containsEntry("nascimento_br", "01/01/1980").doesNotContainKey("nome_norm");
        assertThat(chamar(p, "obter_paciente", 999999)).containsEntry("erro", "Paciente não encontrado.");
        assertThat(chamar(p, "confirmar_paciente", achado.get("id"))).containsEntry("ok", true);
        assertThat(chamar(p, "endereco_do_cep", "26700-000")).containsEntry("ok", true);

        Map<String, Object> pacote = pegar(chamar(p, "pacote", "0905010035"), "pacote");
        assertThat(this.<List<?>>pegar(pacote, "secundarios")).isNotEmpty();
        assertThat(pacote).containsEntry("programas", List.of()).containsEntry("fontes", List.of())
                .containsEntry("cids", List.of());
        assertThat(chamar(p, "pacote", "0000000000")).containsEntry("ok", false).containsKey("problemas");

        Map<String, Object> entrada = entrada(achado.get("id"));
        Map<String, Object> conferencia = chamar(p, "conferir_ficha", entrada);
        assertThat(conferencia).containsEntry("ok", true).containsEntry("incompleta", false);
        assertThat(this.<Map<String, Object>>pegar(conferencia, "contagem")).containsEntry("erros", 0);
        Map<String, Object> salva = chamar(p, "salvar_ficha", entrada);
        Map<String, Object> ficha = pegar(salva, "ficha");
        assertThat(ficha).containsEntry("estado", "pronta");
        assertThat(this.<Map<String, Object>>pegar(chamar(p, "listar_fichas"), "contagem")).containsEntry("pronta",
                1L);
        assertThat(chamar(p, "conferir_lote", "FATURAMENTO", COMPETENCIA)).containsEntry("fichas", 1);

        Map<String, Object> gerado = chamar(p, "gerar_arquivos", "FATURAMENTO", COMPETENCIA, true, false);
        assertThat(gerado).containsEntry("ok", true).containsEntry("total", 1).containsEntry("fichas_pdf", "");
        for (String chave : List.of("txt", "excel")) {
            Path arquivo = p.arquivoGerado(codigoDoLink((String) gerado.get(chave))).orElseThrow();
            assertThat(Files.size(arquivo)).isPositive();
            assertThat((String) gerado.get(chave)).endsWith("/" + arquivo.getFileName());
        }
        assertThat(gerado.toString()).doesNotContain(temp.toString());
        assertThat(this.<Map<String, Object>>pegar(chamar(p, "obter_ficha", ficha.get("id")), "ficha"))
                .containsEntry("estado", "enviada");
        assertThat(this.<List<?>>pegar(chamar(p, "historico_ficha", ficha.get("id")), "historico")).hasSizeGreaterThan(1);
        assertThat(this.<List<?>>pegar(chamar(p, "lotes"), "lotes")).hasSize(1);
    }

    @Test
    void procedimentosMaisUsadosVemPrimeiroNaLista() {
        PonteWeb p = entrar("ana");
        List<Map<String, Object>> antes = pegar(chamar(p, "procedimentos", ""), "procedimentos");
        assertThat(antes).noneMatch(m -> m.containsKey("recente"));
        int pid = (Integer) chamar(p, "salvar_paciente", paciente("PESSOA RECENTE")).get("id");
        chamar(p, "salvar_ficha", entrada(pid));
        List<Map<String, Object>> lista = pegar(chamar(p, "procedimentos"), "procedimentos");
        assertThat(lista.get(0)).containsEntry("codigo", "0905010035").containsEntry("recente", true);
        assertThat(lista.stream().filter(m -> m.get("codigo").equals("0905010035"))).hasSize(1);
        List<Map<String, Object>> busca = pegar(chamar(p, "procedimentos", "estrabismo"), "procedimentos");
        assertThat(busca.get(0)).doesNotContainKey("recente").containsEntry("codigo", "0905010043");
    }

    @Test
    void pacienteNovoComErroDevolveAListaDeProblemas() {
        PonteWeb p = entrar("ana");
        Map<String, Object> r = chamar(p, "salvar_paciente", Map.of("cpf", "123", "nome", "", "mae", "",
                "nascimento", "", "sexo", ""));
        assertThat(r).containsEntry("ok", false);
        assertThat(this.<List<?>>pegar(r, "problemas")).hasSizeGreaterThanOrEqualTo(3);
    }

    @Test
    void gerarComErroDevolveAsOcorrencias() {
        PonteWeb p = entrar("ana");
        int pid = (Integer) chamar(p, "salvar_paciente", paciente("PESSOA COM ERRO")).get("id");
        chamar(p, "salvar_ficha", entrada(pid));
        escrita.jdbc().sql("UPDATE ficha SET dados = REPLACE(dados, '\"Raca\": \"03\"', '\"Raca\": \"77\"')")
                .update();
        Map<String, Object> r = chamar(p, "gerar_arquivos", "FATURAMENTO", COMPETENCIA, true, false);
        assertThat(r).containsEntry("ok", false)
                .containsEntry("erro", "Há erros bloqueantes nas fichas. Corrija antes de gerar os arquivos.");
        assertThat(this.<List<?>>pegar(r, "ocorrencias")).isNotEmpty();
    }

    @Test
    void painelContaAsFichasDoMes() {
        PonteWeb p = entrar("ana");
        int pid = (Integer) chamar(p, "salvar_paciente", paciente("PESSOA PAINEL")).get("id");
        Map<String, Object> e = entrada(pid);
        e.put("segundos", 120);
        chamar(p, "salvar_ficha", e);
        Map<String, Object> painel = chamar(p, "painel");
        assertThat(painel).containsEntry("ok", true).containsEntry("total", 1L).containsEntry("media_segundos", 120L)
                .containsEntry("numeros_restantes", 99L);
    }

    @Test
    void descartarEMudarEstado() {
        PonteWeb p = entrar("ana");
        int pid = (Integer) chamar(p, "salvar_paciente", paciente("PESSOA DESCARTE")).get("id");
        Object id = this.<Map<String, Object>>pegar(chamar(p, "salvar_ficha", entrada(pid), null, false), "ficha")
                .get("id");
        assertThat(chamar(p, "mudar_estado_ficha", id, "fechada")).containsEntry("ok", false);
        assertThat(chamar(p, "descartar_ficha", id)).containsEntry("ok", true);
        assertThat(this.<List<?>>pegar(chamar(p, "listar_fichas"), "fichas")).isEmpty();
    }
}
