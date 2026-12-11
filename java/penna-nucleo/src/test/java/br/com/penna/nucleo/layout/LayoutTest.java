package br.com.penna.nucleo.layout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.nucleo.config.ConfigInvalidaException;
import br.com.penna.nucleo.config.Configuracao;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Os testes do Python sobre o layout, portados: {@code tests/test_golden_txt.py}, {@code tests/test_layout_estrutura.py},
 * {@code tests/test_competencia_mes.py}, {@code tests/test_datas_txt.py} (a parte do gerador), a leitura de
 * {@code tests/test_dados_antigos.py} e as partes do gerador de {@code tests/test_config_seguro.py},
 * {@code tests/test_validador_texto_txt.py} e {@code tests/test_competencia_escolhida.py}. A comparação caso a caso
 * com o Python fica em {@code penna-paridade} ({@code LayoutParidadeTest}).
 */
class LayoutTest {

    private static final LocalDate DATA_TXT = LocalDate.of(2026, 7, 1);
    private static final Charset CP1252 = Charset.forName("windows-1252");

    @TempDir
    Path pasta;

    private static Path raiz() {
        for (Path p = Path.of("").toAbsolutePath(); p != null; p = p.getParent()) {
            if (Files.exists(p.resolve("penna_config.example.json"))) {
                return p;
            }
        }
        throw new IllegalStateException("raiz do projeto não encontrada");
    }

    private static final Configuracao EXEMPLO = Configuracao.ler(raiz().resolve("penna_config.example.json"));

    /** A APAC fictícia do golden do Python: principal + 2 secundários, CID, acentos (cp1252). */
    static Map<String, String> linhaReferencia() {
        Map<String, String> l = new LinkedHashMap<>();
        String[] pares = {
            "Competencia", "202606", "Numero_Apac", "3326700000017", "Cnes_Executante", "1234567",
            "Nome_Paciente", "JOÃO DA SILVA SAURO", "Nome_Da_Mae", "MARIA APARECIDA DA SILVA",
            "Data_Nascimento", "15061955", "Sexo", "M", "Raca", "01", "Cep", "01001000", "Logradouro", "081",
            "Rua", "RUA DAS FLORES", "Numero_Endereco", "340", "Complemento", "CASA 2", "Bairro", "CENTRO",
            "Codigo_Municipio", "3550308", "Telefone", "21987654321", "Email", "fulano@example.com",
            "Cpf_Paciente", "12345678909", "Cns_Paciente", "700000000000001", "Cod_Procedimento", "0905010035",
            "Cbo", "225265", "Quantidade", "1", "Sec1_Cod_Procedimento", "0211060232", "Sec1_Cbo", "225265",
            "Sec1_Quantidade", "1", "Sec2_Cod_Procedimento", "0211060100", "Sec2_Cbo", "225265",
            "Sec2_Quantidade", "2", "Cid_Princ", "H40", "Inicio_Validade", "20260501", "Fim_Validade", "20260630",
            "Data_Solicitacao", "20260601", "Data_Autorizacao", "20260602", "Data_Alta_Obito", "20260630",
            "Motivo_Saida", "11", "Nome_Profissional", "BELTRANO DE TAL", "Medico_Cns", "700000000000002",
            "Autorizador_Nome", "CICRANO DE TAL", "Autorizador_Cns", "700000000000003",
            "Cod_Orgao_Emiss", "M355030001",
        };
        for (int i = 0; i < pares.length; i += 2) {
            l.put(pares[i], pares[i + 1]);
        }
        return l;
    }

    private static Map<String, String> com(Map<String, String> base, String... pares) {
        Map<String, String> l = new LinkedHashMap<>(base);
        for (int i = 0; i < pares.length; i += 2) {
            l.put(pares[i], pares[i + 1]);
        }
        return l;
    }

    // ------------------------------------------------------------------ golden (tests/test_golden_txt.py)

    private static byte[] gerarReferencia() {
        return Txt.exportar(List.of(linhaReferencia()), EXEMPLO, DATA_TXT);
    }

    @Test
    void arquivoIdenticoAoGoldenByteAByte() throws IOException {
        byte[] golden = Files.readAllBytes(raiz().resolve("tests/fixtures/apac_referencia.txt"));
        assertThat(gerarReferencia()).isEqualTo(golden);
    }

    @Test
    void estruturaELarguraDosBlocos() {
        List<String> linhas = Arrays.asList(new String(gerarReferencia(), CP1252).split("\r\n", -1));
        assertThat(linhas.subList(linhas.size() - 2, linhas.size())).containsExactly("", ""); // CRLF duplo no fim
        linhas = linhas.subList(0, linhas.size() - 2);
        assertThat(linhas).extracting(l -> l.substring(0, 2)).containsExactly("01", "14", "06", "13", "13", "13");
        assertThat(linhas.get(0)).hasSize(134).startsWith("01#APAC202606000001");
        assertThat(linhas.get(1)).hasSize(Constantes.LARGURA_CORPO);
        assertThat(linhas.subList(3, 5)).allSatisfy(l -> assertThat(l).hasSize(Constantes.LARGURA_PROCEDIMENTO));
        assertThat(linhas.get(5)).hasSize(44); // o último 13 sem os espaços
    }

    // ------------------------------------------------------------------ estrutura (tests/test_layout_estrutura.py)

    @Test
    void camposSomam535MaisOTipo() {
        CorpoApac corpo = CorpoApac.deLinha(linhaReferencia(), EXEMPLO);
        int total = corpo.campos().values().stream().mapToInt(String::length).sum();
        assertThat(total).isEqualTo(Constantes.LARGURA_CORPO - 2);
        assertThat(corpo.renderizar()).hasSize(Constantes.LARGURA_CORPO);
    }

    @Test
    void linhaVaziaMantemALarguraFixa() {
        CorpoApac corpo = CorpoApac.deLinha(Map.of(), EXEMPLO);
        assertThat(corpo.renderizar()).hasSize(Constantes.LARGURA_CORPO);
        assertThat(corpo.valor("competencia")).isEqualTo("000000");
    }

    @Test
    void ultimaPosicaoESempreNDePessoaSemCpf() {
        for (Map<String, String> l : List.of(Map.<String, String>of(), linhaReferencia(),
                com(linhaReferencia(), "Cpf_Paciente", ""))) {
            assertThat(CorpoApac.deLinha(l, EXEMPLO).renderizar().charAt(536)).isEqualTo('N');
        }
    }

    @Test
    void ordemDoLayout() {
        List<String> nomes = CorpoApac.CAMPOS;
        assertThat(List.of(nomes.getFirst(), nomes.get(1), nomes.getLast()))
                .containsExactly("competencia", "numero_apac", "sem_cpf");
        assertThat(nomes).doesNotHaveDuplicates();
    }

    @Test
    void semLinhasSoOCrlfFinal() {
        assertThat(Txt.renderizar(List.of(), EXEMPLO, DATA_TXT)).isEqualTo("\r\n");
    }

    @Test
    void ultimoBloco13PerdeOsEspacosEHaCabecalho() {
        String bloco = "13" + "202606" + "3326700000017" + "0905010035" + "225265" + "0000001";
        String texto = Txt.renderizar(List.of(CorpoApac.completar(bloco, Constantes.LARGURA_PROCEDIMENTO)), EXEMPLO,
                DATA_TXT);
        String[] linhas = texto.split("\r\n", -1);
        assertThat(linhas[0]).startsWith("01#APAC");
        assertThat(linhas[1]).hasSize(44);
        assertThat(texto).endsWith("\r\n\r\n");
    }

    // ------------------------------------------------------------------ competência (tests/test_competencia_mes.py)

    private static Map<String, String> formulario(String... substituicoes) {
        Map<String, String> l = new LinkedHashMap<>();
        String[] pares = {
            "Numero_Apac", "3326700000033", "Cnes_Executante", "1234567", "Nome_Paciente", "MARIA DE SOUZA",
            "Nome_Da_Mae", "JOSEFA DE SOUZA", "Data_Nascimento", "15061955", "Cep", "01001000", "Raca", "01",
            "Logradouro", "081", "Rua", "RUA EXEMPLO", "Cod_Procedimento", "0905010035", "Cbo", "225265",
            "Quantidade", "1", "Cid_Princ", "H40", "Inicio_Validade", "20260501", "Fim_Validade", "20260630",
            "Data_Solicitacao", "20260601", "Motivo_Saida", "11",
        };
        for (int i = 0; i < pares.length; i += 2) {
            l.put(pares[i], pares[i + 1]);
        }
        return com(l, substituicoes);
    }

    @Test
    void competenciaDoFormulario() {
        assertThat(Derivados.competencia(Map.of("Competencia", "01/06/2026"))).isEqualTo("202606");
        assertThat(Derivados.competencia(Map.of("Fim_Validade", "30/06/2026", "Inicio_Validade", "01/05/2026")))
                .isEqualTo("202606");
        assertThat(Derivados.competencia(Map.of("Competencia", "000000", "Data_Solicitacao", "20260601")))
                .isEqualTo("202606");
        assertThat(Derivados.competencia(Map.of())).isEqualTo("000000"); // preserva a largura do layout
    }

    @Test
    void cabecalhoComACompetenciaAnalisadaNosFormularios() {
        for (String c : List.of("", "01/06/2026")) {
            String cab = Cabecalho.montar(Blocos.daApac(formulario("Competencia", c), EXEMPLO), EXEMPLO, DATA_TXT);
            assertThat(cab).startsWith("01#APAC202606");
        }
    }

    @Test
    void competenciaDaPlanilha() {
        assertThat(Planilha.competencia(List.of(formulario("Competencia", "")))).isEqualTo("202606");
        assertThat(Planilha.competencia(List.of(Map.of("Competencia", "06/2026")))).isEqualTo("202606");
        assertThat(Planilha.competencia(List.of())).isEmpty();
        assertThat(Planilha.competencia(List.of(Map.of()))).isEmpty();
    }

    @Test
    void aplicarCompetenciaNaoAlteraAOriginal() {
        List<Map<String, String>> planilha = List.of(formulario("Competencia", "202607"));
        List<Map<String, Object>> nova = Planilha.aplicarCompetencia(planilha, "202606");
        assertThat(Planilha.competencia(nova)).isEqualTo("202606");
        assertThat(Planilha.competencia(planilha)).isEqualTo("202607");
    }

    @Test
    void siglaEExtensaoDoMes() {
        assertThat(NomesArquivo.sigla("202606")).isEqualTo("JUN");
        assertThat(NomesArquivo.extensao("202606")).isEqualTo(".JUN");
        assertThat(NomesArquivo.extensao("202601")).isEqualTo(".JAN");
        assertThat(NomesArquivo.extensao("202612")).isEqualTo(".DEZ");
        assertThat(NomesArquivo.sigla("")).isEmpty();
        assertThat(NomesArquivo.extensao("000000")).isEmpty();
        assertThat(NomesArquivo.extensao("132026")).isEmpty();
    }

    @Test
    void forcaAExtensaoDoMesSobreONomeEscolhido() {
        Map<String, String> casos = Map.of("meu_arquivo", "meu_arquivo.JUN", "meu_arquivo.txt", "meu_arquivo.JUN",
                "meu_arquivo.JUL", "meu_arquivo.JUN", "meu_arquivo.jun", "meu_arquivo.JUN",
                "meu_arquivo.JUN", "meu_arquivo.JUN");
        casos.forEach((nome, esperado) -> assertThat(NomesArquivo.forcarExtensao(Path.of("C:/saida").resolve(nome),
                "202606").getFileName().toString()).as(nome).isEqualTo(esperado));
        assertThat(NomesArquivo.forcarExtensao(Path.of("meu.txt"), "").getFileName().toString()).isEqualTo("meu.txt");
    }

    @Test
    void nomeSugeridoUsaAExtensaoDoMes() {
        assertThat(NomesArquivo.nomeSugerido(Path.of("base exemplo.xlsx"), "202606"))
                .isEqualTo("base_exemplo_formatado.JUN");
        assertThat(NomesArquivo.nomeSugerido(Path.of("C:/planilhas/apac junho.xlsx"), "202606"))
                .isEqualTo("apac junho_formatado.JUN");
        assertThat(NomesArquivo.nomeSugerido(Path.of("planilha.xlsx"), "")).isEqualTo("planilha_formatado.txt");
    }

    // ------------------------------------------------------------------ datas (tests/test_datas_txt.py)

    @Test
    void todosOsFormatosDeDataGeramOMesmoTxt() {
        List<String> campos = List.of("Inicio_Validade", "Fim_Validade", "Data_Solicitacao", "Data_Autorizacao",
                "Data_Alta_Obito", "Data_Emissao");
        List<String> formatos = List.of("20260615", "15/06/2026", "15062026", "2026-06-15", "2026-06-15 00:00:00",
                "2026-06-15T10:30:00");
        for (String campo : campos) {
            String referencia = CorpoApac.deLinha(formulario(campo, "20260615"), EXEMPLO).renderizar();
            assertThat(referencia).as(campo).contains("20260615");
            for (String f : formatos) {
                assertThat(CorpoApac.deLinha(formulario(campo, f), EXEMPLO).renderizar()).as(campo + " " + f)
                        .isEqualTo(referencia);
            }
        }
    }

    // ------------------------------------------------------------------ config e codificação

    @Test
    void exportarRecusaConfigDeFabricaOuAusente() {
        List<Map<String, String>> planilha = List.of(Map.of("Numero_Apac", "3326700000033"));
        assertThatThrownBy(() -> Txt.exportar(planilha, Configuracao.deFabrica(), DATA_TXT))
                .isInstanceOf(ConfigInvalidaException.class);
        assertThatThrownBy(() -> Txt.exportar(planilha, Configuracao.ler(pasta.resolve("nao_existe.json")), DATA_TXT))
                .isInstanceOf(ConfigInvalidaException.class);
    }

    @Test
    void geradorUsaOsPadroesDoConfigRecebido() throws IOException {
        Path arquivo = pasta.resolve(Configuracao.ARQUIVO);
        String json = Files.readString(raiz().resolve("penna_config.example.json"))
                .replace("\"Cnes_Executante\": \"1234567\"", "\"Cnes_Executante\": \"7654321\"");
        Files.writeString(arquivo, json);
        Map<String, String> linha = new HashMap<>(Map.of("Numero_Apac", "3326700000033"));
        assertThat(CorpoApac.deLinha(linha, Configuracao.ler(arquivo)).renderizar()).contains("7654321");
        assertThat(CorpoApac.deLinha(linha, EXEMPLO).renderizar()).contains("1234567");
    }

    @Test
    void geradorNaoTrocaPorInterrogacao() {
        assertThatThrownBy(() -> Txt.exportar(List.of(com(formulario(), "Nome_Paciente", "MARIA Ω")), EXEMPLO,
                DATA_TXT)).isInstanceOf(Txt.ForaDoCp1252Exception.class);
        assertThat(Txt.codificar("JOÃO ÇÉ")).hasSize(7); // os acentos do português passam
    }

    // ------------------------------------------------------------------ leitura (tests/test_dados_antigos.py)

    @Test
    void leCompetenciaProcedimentosESoONecessario() throws IOException {
        String texto = new String(Files.readAllBytes(raiz().resolve("tests/fixtures/apac_referencia.txt")), CP1252);
        LeituraTxt.Resultado r = LeituraTxt.ler(texto);
        assertThat(r.competencia()).isEqualTo("202606");
        assertThat(r.apacs()).hasSize(1);
        Map<String, String> a = r.apacs().getFirst();
        assertThat(List.of(a.get("Data_Nascimento"), a.get("Sexo"), a.get("IBGE")))
                .containsExactly("19550615", "M", "355030");
        assertThat(List.of(a.get("Cod_Procedimento"), a.get("Quantidade"), a.get("Sec1_Cod_Procedimento"),
                a.get("Sec1_Quantidade"), a.get("Sec2_Cod_Procedimento"), a.get("Sec2_Quantidade")))
                .containsExactly("0905010035", "0000001", "0211060232", "0000001", "0211060100", "0000002");
        assertThat(a).doesNotContainKeys("Nome_Paciente", "Cpf_Paciente");
    }

    @Test
    void arquivoQueNaoEApac() {
        assertThatThrownBy(() -> LeituraTxt.ler("isto não é um TXT APAC\r\nlinha qualquer\r\n"))
                .isInstanceOf(LeituraTxt.TxtInvalidoException.class);
    }

    // ------------------------------------------------------------------ o que o Java imita do Python de propósito

    @Test
    void checksumComoOIntDoPython() {
        String corpo = " ".repeat(516);
        assertThat(Cabecalho.checksum(List.of("14202606  -0000000012" + corpo))).isEqualTo(String.valueOf(-12 + 1111 * 2));
        assertThat(Cabecalho.checksum(List.of("14202606 +00000000_99" + corpo))).isEqualTo(String.valueOf(99 + 1111));
        assertThatThrownBy(() -> Cabecalho.checksum(List.of("14202606ABC0000000017" + corpo)))
                .isInstanceOf(NumberFormatException.class);
        assertThat(Cabecalho.checksum(List.of("14202606123"))).isEqualTo("1234"); // linha curta: só o que há
        assertThatThrownBy(() -> Cabecalho.checksum(List.of("14202606"))).isInstanceOf(NumberFormatException.class);
    }

    @Test
    void cpfComDigitosAMaisAlargaOCorpo() {
        String corpo = CorpoApac.deLinha(com(linhaReferencia(), "Cpf_Paciente", "123456789090001"), EXEMPLO)
                .renderizar();
        assertThat(corpo).hasSize(Constantes.LARGURA_CORPO + 4);
    }

    @Test
    void numeroDaApacComHifenDaListaOficialSaiSoComDigitos() {
        assertThat(Derivados.numeroApac(Map.of("Numero_Apac", "332670000003-3"))).isEqualTo("3326700000033");
        assertThat(Derivados.numeroApac(Map.of("Numero_Apac", "3326700000033"))).isEqualTo("3326700000033");
        assertThat(Derivados.numeroApac(Map.of("Numero_Apac", ""))).isEqualTo("0000000000000");
    }
}
