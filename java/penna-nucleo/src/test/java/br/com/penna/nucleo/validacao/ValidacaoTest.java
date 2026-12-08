package br.com.penna.nucleo.validacao;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.referencia.Tabelas;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Os testes do validador no Python ({@code tests/test_validador_exportacao.py}, {@code test_validador_sigtap.py},
 * {@code test_validador_regras.py}, {@code test_validador_texto_txt.py} e {@code test_motor_regras.py}), com bases
 * sintéticas: nada lê tabela real. A paridade fina (cada regra com entradas difíceis, quatro cenários de bases e o
 * corpus inteiro) está em {@code ValidacaoParidadeTest}.
 */
class ValidacaoTest {

    @TempDir
    Path vazia;

    private static Path raiz() {
        for (Path p = Path.of("").toAbsolutePath(); p != null; p = p.getParent()) {
            if (Files.exists(p.resolve("penna_config.example.json"))) {
                return p;
            }
        }
        throw new IllegalStateException("raiz do projeto não encontrada");
    }

    private static final Configuracao EXEMPLO = Configuracao.ler(raiz().resolve("penna_config.example.json"));

    /** Linha válida (competência 202606, APAC OCI oftalmológica). */
    private static Map<String, Object> linhaBase(String... substituicoes) {
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("Competencia", "202606");
        l.put("Numero_Apac", "3326700000033");
        l.put("Cnes_Executante", "1234567");
        l.put("Data_Nascimento", "19550615");
        l.put("Cep", "01001000");
        l.put("Raca", "01");
        l.put("Logradouro", "081");
        l.put("Cod_Procedimento", "0905010035");
        l.put("Quantidade", "1");
        l.put("Cbo", "225265");
        l.put("Sexo", "F");
        l.put("Fim_Validade", "20260630");
        l.put("Data_Alta_Obito", "20260602");
        l.put("Data_Solicitacao", "20260601");
        for (int i = 0; i < substituicoes.length; i += 2) {
            l.put(substituicoes[i], substituicoes[i + 1]);
        }
        return l;
    }

    /** As bases injetadas de um teste; o padrão é o do {@code validar} hermético do Python. */
    private static final class Injetar {
        Set<String> ceps = Set.of("01001000");
        Map<String, Map<String, String>> pa = Map.of();
        Map<String, Map<String, String>> pares;
        Map<String, Set<String>> exigidas;
        Set<String> doCnes;
        Set<String> cidsValidos;
        List<Map<String, String>> cidsRegistros;
        Map<String, Set<String>> regras;
        Set<String> historico;
        boolean sigtap;
    }

    private ResultadoValidacao validar(List<Map<String, Object>> linhas, Consumer<Injetar> ajuste) {
        Injetar i = new Injetar();
        ajuste.accept(i);
        Contexto.Bases bases = new Contexto.Bases(i.ceps, i.pa, i.pares, i.exigidas, i.doCnes, i.cidsValidos,
                i.cidsRegistros, i.regras, i.historico);
        Contexto.Fontes fontes = new Contexto.Fontes(Tabelas.naPasta(vazia), null, vazia, vazia.resolve("nada"),
                () -> {
                    throw new AssertionError("o histórico não devia ser lido");
                });
        return Validador.validar(linhas, new Contexto.Opcoes(bases, fontes, EXEMPLO, i.sigtap, false));
    }

    private ResultadoValidacao validar(Map<String, Object> linha, Consumer<Injetar> ajuste) {
        return validar(List.of(linha), ajuste);
    }

    private ResultadoValidacao validar(Map<String, Object> linha) {
        return validar(linha, i -> { });
    }

    private static List<Ocorrencia> achados(ResultadoValidacao r, String cod) {
        return r.ocorrencias().stream().filter(o -> o.cod().equals(cod)).toList();
    }

    private static List<String> codigos(ResultadoValidacao r) {
        return r.ocorrencias().stream().map(Ocorrencia::cod).toList();
    }

    // ------------------------------------------------------------------ formato RCONSIST

    @Test
    void formatoDaLinhaIgualAoRconsist() {
        Ocorrencia o = new Ocorrencia("202511", "3325700000066", "ERR", "000001", "000024",
                "PROC.(0905010035) DE APAC PMAE, NAO É PERMITIDO QTD.(     0) ZERO PROC.PRINC. OU SECUNDARIO.");
        assertThat(o.linhaRconsist()).isEqualTo(" 202511 3325700000066 ERR  000001 000024 PROC.(0905010035) DE APAC "
                + "PMAE, NAO É PERMITIDO QTD.(     0) ZERO PROC.PRINC. OU SECUNDARIO.");
    }

    @Test
    void seqReiniciaPorApacERotuloNaoConsomeNumero() {
        Coletor c = new Coletor();
        c.adicionar("202606", "3326700000033", "ERR", "", "000016", "X");
        c.adicionar("202606", "3326700000033", "ERR", "CORPO", "010025", "Y");
        c.adicionar("202606", "3326700000033", "ERR", "", "000016", "Z");
        c.adicionar("202606", "3326700000044", "ERR", "", "000016", "W");
        c.adicionar("202606", "3326700000044", "AVS", "HABILI", "030008", "V");
        c.adicionar("202606", "3326700000044", "AVS", "CNES", "030001", "U");
        assertThat(c.itens()).extracting(Ocorrencia::seq)
                .containsExactly("000001", "CORPO", "000002", "000001", "HABILI", "CNES");
    }

    @Test
    void soErrBloqueiaEOResumoConta() {
        ResultadoValidacao r = new ResultadoValidacao(List.of(
                new Ocorrencia("202606", "1", "ERR", "CORPO", "010025", "a"),
                new Ocorrencia("202606", "1", "AVS", "HABILI", "030008", "b"),
                new Ocorrencia("202606", "1", "AVS", "CNES", "030001", "c")), List.of());
        assertThat(r.ocorrencias().get(0).bloqueia()).isTrue();
        assertThat(r.ocorrencias().get(1).bloqueia()).isFalse();
        assertThat(r.temErros()).isTrue();
        assertThat(r.resumo()).isEqualTo(new ResultadoValidacao.Resumo(1, 2));
        assertThat(new ResultadoValidacao(r.ocorrencias().subList(1, 3), List.of()).temErros()).isFalse();
    }

    // ------------------------------------------------------------------ regras de corpo

    @Test
    void linhaValidaNaoGeraOcorrencia() {
        assertThat(validar(linhaBase()).ocorrencias()).isEmpty();
    }

    @Test
    void codigo000024ComAMensagemExataDoRconsist() {
        List<Ocorrencia> alvo = achados(validar(linhaBase("Quantidade", "0")), "000024");
        assertThat(alvo).hasSize(1);
        Ocorrencia o = alvo.get(0);
        assertThat(o.tipo()).isEqualTo("ERR");
        assertThat(o.cmpt()).isEqualTo("202606");
        assertThat(o.numApac()).isEqualTo("3326700000033");
        assertThat(o.seq()).isEqualTo("000001");
        assertThat(o.descricao()).isEqualTo(
                "PROC.(0905010035) DE APAC PMAE, NAO É PERMITIDO QTD.(     0) ZERO PROC.PRINC. OU SECUNDARIO.");

        alvo = achados(validar(linhaBase("Sec1_Cod_Procedimento", "0211060232", "Sec1_Quantidade", "0")), "000024");
        assertThat(alvo).singleElement().satisfies(x -> assertThat(x.descricao()).contains("PROC.(0211060232)"));
    }

    @Test
    void regrasDeCorpoComAsMensagensDoOriginal() {
        assertThat(achados(validar(linhaBase("Data_Nascimento", "19559999")), "010025")).singleElement()
                .isEqualTo(new Ocorrencia("202606", "3326700000033", "ERR", "CORPO", "010025",
                        "DATA DE NASCIMENTO INVALIDA"));
        assertThat(achados(validar(linhaBase("Cep", "02770000")), "010022")).extracting(Ocorrencia::descricao)
                .containsExactly("CEP (02770000) NAO ENCONTRADO");
        assertThat(achados(validar(linhaBase("Raca", "88")), "010027")).extracting(Ocorrencia::descricao)
                .containsExactly("RACA (88) INVALIDA");
        assertThat(achados(validar(linhaBase("Raca", "")), "010027")).isEmpty();
        assertThat(achados(validar(linhaBase("Logradouro", "RUA")), "010032")).extracting(Ocorrencia::descricao)
                .containsExactly("LOGRADOURO (RUA) INVALIDO");
        assertThat(achados(validar(linhaBase("Data_Solicitacao", "19550101")), "010042"))
                .extracting(Ocorrencia::descricao)
                .containsExactly("DATA DE SOLICITACAO (01/01/1955) ANTERIOR A DATA DE NASCIMENTO(15/06/1955)");
        assertThat(achados(validar(linhaBase("Data_Alta_Obito", "20260701")), "010083"))
                .extracting(Ocorrencia::descricao)
                .containsExactly("DATA DE ENCERRAMENTO (01/07/2026) MAIOR QUE DATA DE FIM (30/06/2026)");
    }

    @Test
    void apacVaziaOuZeradaEFatal() {
        for (String apac : List.of("", "0000000000000")) {
            ResultadoValidacao r = validar(linhaBase("Numero_Apac", apac, "Raca", "88"));
            assertThat(achados(r, "000005")).as(apac).singleElement()
                    .satisfies(o -> assertThat(o.tipo()).isEqualTo("ERR"));
            assertThat(achados(r, "010027")).as("as demais regras não rodam").isEmpty();
        }
    }

    @Test
    void competenciaDivergenteBloqueiaEPlanilhaVaziaTambem() {
        ResultadoValidacao r = validar(List.of(linhaBase(),
                linhaBase("Numero_Apac", "3326700000044", "Competencia", "202605")), i -> { });
        assertThat(achados(r, "000005")).singleElement().satisfies(o -> {
            assertThat(o.tipo()).isEqualTo("ERR");
            assertThat(o.descricao()).contains("COMPETENCIA (202605) DIFERENTE DA COMPETENCIA (202606)");
        });
        assertThat(validar(List.of(), i -> { }).temErros()).isTrue();
    }

    // ------------------------------------------------------------------ avisos, idade e SIGTAP

    @Test
    void habilitacaoECnesSaoAvisos() {
        ResultadoValidacao r = validar(linhaBase("Sec1_Cod_Procedimento", "0211060232", "Sec1_Quantidade", "1"));
        assertThat(achados(r, "030008")).singleElement().isEqualTo(new Ocorrencia("202606", "3326700000033", "AVS",
                "HABILI", "030008", "PROCED.(0211060232) EXIGE HABILITACAO NAO ENCONTRADA NO CNES(1234567)"));
        assertThat(r.temErros()).isFalse();

        assertThat(achados(validar(linhaBase("Cnes_Executante", "7654321")), "030001")).singleElement()
                .isEqualTo(new Ocorrencia("202606", "3326700000033", "AVS", "CNES", "030001",
                        "CNES EXECUTANTE(7654321) NAO ENCONTRADO"));
    }

    @Test
    void idadeMaximaEMinimaComCatalogo() {
        assertThat(achados(validar(linhaBase(), i -> i.pa = Map.of("090501003",
                Map.of("PA_IDADEMX", "70", "PA_IDADEMN", "9"))), "000016")).extracting(Ocorrencia::descricao)
                .containsExactly("PROC.(0905010035) NAO PERMITIDO PARA IDADE MAX.DO USUARIO : 70");
        assertThat(achados(validar(linhaBase("Data_Nascimento", "20250615"), i -> i.pa = Map.of("090501003",
                Map.of("PA_IDADEMX", "130", "PA_IDADEMN", "9"))), "000016")).extracting(Ocorrencia::descricao)
                .containsExactly("PROC.(0905010035) NAO PERMITIDO PARA IDADE MIN.DO USUARIO : 9");
        assertThat(achados(validar(linhaBase()), "000016")).as("sem catálogo, desativada").isEmpty();
    }

    @Test
    void hipotesesSoAvisam() {
        assertThat(Catalogo.SEVERIDADE_HIPOTESE).isEqualTo("AVS");
        Map<String, ResultadoValidacao> casos = new LinkedHashMap<>();
        casos.put("000006", validar(linhaBase(), i -> i.pa = Map.of("090501003", Map.of("PA_SECOBRI", "S"))));
        casos.put("000007", validar(linhaBase(), i -> i.pa = Map.of("090501003", Map.of("PA_SEXO", "M"))));
        casos.put("000008", validar(linhaBase("Quantidade", "3"),
                i -> i.pa = Map.of("090501003", Map.of("PA_QTDMAX", "1"))));
        casos.put("000009", validar(linhaBase("Sec1_Cod_Procedimento", "0702010098", "Sec1_Quantidade", "1"),
                i -> i.pares = Map.of("090501003", Map.of("021106001", "1"))));
        casos.put("010040", validar(linhaBase("Cid_Princ", "Z99"), i -> i.cidsValidos = Set.of("H26")));
        casos.put("010041", validar(linhaBase("Cid_Princ", "H40"), i -> {
            i.cidsValidos = Set.of("H40");
            i.cidsRegistros = List.of(Map.of("CD_COD", "H40", "RESTRSEXO", "1"));
        }));
        casos.forEach((cod, r) -> {
            assertThat(achados(r, cod)).as(cod).isNotEmpty().allSatisfy(o -> assertThat(o.tipo()).isEqualTo("AVS"));
            assertThat(r.temErros()).as(cod).isFalse();
        });
    }

    @Test
    void parPrincipalSecundario() {
        Map<String, Map<String, String>> pares = Map.of("090501003",
                Map.of("021106023", "9999", "021106012", "0001", "030101007", "0002"));
        assertThat(achados(validar(linhaBase("Sec1_Cod_Procedimento", "0702010098", "Sec1_Quantidade", "1"),
                i -> i.pares = pares), "000009")).extracting(Ocorrencia::descricao).containsExactly(
                        "PROC. SECUNDARIO (0702010098) NAO PERMITIDO PARA O PROC. PRINCIPAL (0905010035)");
        assertThat(codigos(validar(linhaBase("Sec1_Cod_Procedimento", "0211060232", "Sec1_Quantidade", "1"),
                i -> i.pares = pares))).doesNotContain("000009", "000008");
        assertThat(achados(validar(linhaBase("Sec1_Cod_Procedimento", "0301010072", "Sec1_Quantidade", "3"),
                i -> i.pares = pares), "000008")).extracting(Ocorrencia::descricao)
                .containsExactly("PROC.(0301010072) QTD. ACIMA DO MAXIMO PERMITIDO : 2");
        assertThat(achados(validar(linhaBase("Sec1_Cod_Procedimento", "0211060232", "Sec1_Quantidade", "2"),
                i -> i.pa = Map.of("021106023", Map.of("PA_QTDMAX", "1"))), "000008"))
                .extracting(Ocorrencia::descricao).containsExactly("PROC.(0211060232) QTD. ACIMA DO MAXIMO PERMITIDO : 1");
    }

    @Test
    void sexoDoProcedimento() {
        assertThat(achados(validar(linhaBase(), i -> i.pa = Map.of("090501003", Map.of("PA_SEXO", "M"))), "000007"))
                .extracting(Ocorrencia::descricao).containsExactly("PROC.(0905010035) NAO PERMITIDO PARA SEXO DO USUARIO");
        assertThat(codigos(validar(linhaBase(), i -> i.pa = Map.of("090501003", Map.of("PA_SEXO", "F")))))
                .doesNotContain("000007");
        assertThat(codigos(validar(linhaBase("Sexo", "M"), i -> i.pa = Map.of("090501003", Map.of("PA_SEXO", "A")))))
                .doesNotContain("000007");
    }

    @Test
    void habilitacaoComSPahaEXupshaOuListaFixa() {
        Map<String, Set<String>> exigidas = Map.of("090501003", Set.of("3801", "3802"));
        assertThat(codigos(validar(linhaBase(), i -> {
            i.exigidas = exigidas;
            i.doCnes = Set.of("3801");
        }))).doesNotContain("030008");
        assertThat(achados(validar(linhaBase(), i -> {
            i.exigidas = exigidas;
            i.doCnes = Set.of("0501");
        }), "030008")).extracting(Ocorrencia::descricao)
                .containsExactly("PROCED.(0905010035) EXIGE HABILITACAO NAO ENCONTRADA NO CNES(1234567)");
        assertThat(codigos(validar(linhaBase("Sec1_Cod_Procedimento", "0211060232", "Sec1_Quantidade", "1"))))
                .contains("030008");
    }

    @Test
    void cidInexistenteERestritoAoSexo() {
        assertThat(achados(validar(linhaBase("Cid_Princ", "Z99"), i -> i.cidsValidos = Set.of("H40", "H26")),
                "010040")).singleElement().isEqualTo(new Ocorrencia("202606", "3326700000033", "AVS", "CORPO",
                        "010040", "CID (Z99) NAO ENCONTRADO"));
        assertThat(codigos(validar(linhaBase("Cid_Princ", "H40"), i -> i.cidsValidos = Set.of("H40"))))
                .doesNotContain("010040");
        List<Map<String, String>> n80 = List.of(Map.of("CD_COD", "N80", "RESTRSEXO", "2"));
        assertThat(achados(validar(linhaBase("Cid_Princ", "N80", "Sexo", "M"), i -> {
            i.cidsValidos = Set.of("N80");
            i.cidsRegistros = n80;
        }), "010041")).extracting(Ocorrencia::descricao)
                .containsExactly("CID (N80) NAO PERMITIDO PARA O SEXO DO USUARIO");
        assertThat(codigos(validar(linhaBase("Cid_Princ", "N80"), i -> {
            i.cidsValidos = Set.of("N80");
            i.cidsRegistros = n80;
        }))).doesNotContain("010041");
    }

    @Test
    void regraCondicionada0009() {
        Map<String, Set<String>> regras = Map.of("090501003", Set.of("0009"));
        assertThat(achados(validar(linhaBase("Sec1_Cod_Procedimento", "0211060232", "Sec1_Quantidade", "1"),
                i -> i.regras = regras), "030009")).extracting(Ocorrencia::descricao)
                .containsExactly("REGRA CONDICIONADA 0009 : PROCEDIMENTO PRINCIPAL IMPEDE VALOR NOS SECUNDARIOS");
        assertThat(codigos(validar(linhaBase("Sec1_Cod_Procedimento", "0211060232", "Sec1_Quantidade", "0"),
                i -> i.regras = regras))).doesNotContain("030009");
    }

    @Test
    void historicoDeRemessaSoAvisa() {
        assertThat(achados(validar(linhaBase(), i -> i.historico = Set.of("3326700000033")), "010084"))
                .singleElement().isEqualTo(new Ocorrencia("202606", "3326700000033", "AVS", "CORPO", "010084",
                        "NUMERO APAC: ENCONTRADO NO HISTORICO DE APAC DO SITE"));
        assertThat(codigos(validar(linhaBase(), i -> i.historico = Set.of("1111111111111")))).doesNotContain("010084");
    }

    // ------------------------------------------------------------------ textos do TXT

    @Test
    void textoAcimaDaLarguraAvisaTruncamento() {
        ResultadoValidacao r = validar(linhaBase("Nome_Paciente", "A".repeat(31)));
        assertThat(achados(r, "010092")).extracting(Ocorrencia::descricao)
                .containsExactly("NOME_PACIENTE: TEXTO COM 31 CARACTERES, MAXIMO 30 (SERA TRUNCADO)");
        assertThat(r.temErros()).isFalse();
        Map<String, Integer> larguras = Map.of("Nome_Da_Mae", 30, "Rua", 30, "Numero_Endereco", 5, "Complemento", 10,
                "Nome_Profissional", 30, "Autorizador_Nome", 30, "Bairro", 30, "Email", 40, "Nome_Paciente", 30);
        larguras.forEach((campo, largura) -> {
            assertThat(achados(validar(linhaBase(campo, "B".repeat(largura))), "010092")).as(campo).isEmpty();
            assertThat(achados(validar(linhaBase(campo, "B".repeat(largura + 1))), "010092")).as(campo).hasSize(1);
        });
    }

    @Test
    void caractereForaDoCp1252OuDeControleBloqueia() {
        for (String texto : List.of("MARIA Ω", "JOÃO 😀", "ЖУК", "MARIA\nSOUZA", "MARIA\tSOUZA", "MARIA\rSOUZA")) {
            assertThat(achados(validar(linhaBase("Nome_Paciente", texto)), "010091")).as(texto).singleElement()
                    .satisfies(o -> {
                        assertThat(o.tipo()).isEqualTo("ERR");
                        assertThat(o.descricao()).startsWith("NOME_PACIENTE: CARACTERE NAO SUPORTADO NO TXT (");
                    });
        }
        assertThat(achados(validar(linhaBase("Nome_Paciente", "JOÃO ÇÃO ÁÉÍÓÚ âêô ü ñ")), "010091")).isEmpty();
        assertThat(RegrasDaLinha.caractereInvalidoNoTxt("A\nB")).isEqualTo("'\\n'");
        assertThat(RegrasDaLinha.caractereInvalidoNoTxt("A\u0001")).isEqualTo("'\\x01'");
        assertThat(RegrasDaLinha.caractereInvalidoNoTxt("ok Ω")).isEqualTo("Ω");
    }

    // ------------------------------------------------------------------ regras desativadas e registro de regras

    @Test
    void basesAusentesSaoListadasEInjetadasNao() {
        ResultadoValidacao r = validar(linhaBase(), i -> {
            i.ceps = null;
            i.pa = null;
            i.sigtap = true;
        });
        String nomes = String.join(" ", r.regrasDesativadas());
        for (String base : List.of("S_CEP", "S_PA", "S_PAPA", "S_PAHA", "S_CID", "S_PAREGR")) {
            assertThat(nomes).contains(base);
        }
        r = validar(linhaBase(), i -> {
            i.pa = Map.of("090501003", Map.of());
            i.pares = Map.of();
            i.cidsValidos = Set.of("H40");
        });
        nomes = String.join(" ", r.regrasDesativadas()) + " ";
        assertThat(nomes).doesNotContain("S_CEP").doesNotContain("S_PA ").doesNotContain("S_CID");
    }

    private static List<ComBase> todas() {
        return Stream.<ComBase>concat(Validador.DA_LINHA.stream(), RegrasDeProcedimento.DO_ITEM.stream()).toList();
    }

    private static List<String> codigosDeTodas() {
        List<String> c = new ArrayList<>();
        Validador.DA_LINHA.forEach(r -> c.addAll(r.codigos()));
        RegrasDeProcedimento.DO_ITEM.forEach(r -> c.addAll(r.codigos()));
        return c;
    }

    @Test
    void registroDeRegras() {
        List<String> nomes = new ArrayList<>();
        Validador.DA_LINHA.forEach(r -> nomes.add(r.nome()));
        RegrasDeProcedimento.DO_ITEM.forEach(r -> nomes.add(r.nome()));
        assertThat(new HashSet<>(nomes)).hasSameSizeAs(nomes);
        assertThat(Validador.DA_LINHA.get(0).nome()).isEqualTo("numero_apac");
        assertThat(new HashSet<>(codigosDeTodas())).isEqualTo(Catalogo.CODIGOS.keySet());
        assertThat(Catalogo.SEVERIDADE_PADRAO.keySet()).isEqualTo(Catalogo.CODIGOS.keySet());
        todas().stream().filter(r -> r.baseAusente() != null)
                .forEach(r -> assertThat(r.desativada()).isNotEmpty());
    }

    @Test
    void contextoVazioDesativaAsRegrasComBase() {
        Contexto vazio = new Contexto(null, null, null, null, null, null, null, null, Map.of(), null, EXEMPLO);
        List<ComBase> comSigtap = todas().stream().filter(r -> r.estaDesativada(vazio, true)).toList();
        List<ComBase> semSigtap = todas().stream().filter(r -> r.estaDesativada(vazio, false)).toList();
        assertThat(comSigtap).isNotEmpty();
        assertThat(semSigtap).allSatisfy(r -> assertThat(r.sigtap()).isFalse());
        assertThat(semSigtap.size()).isLessThan(comSigtap.size());
    }

    @Test
    void severidades() {
        assertThat(Catalogo.SEVERIDADE_PADRAO).containsEntry("010084", "AVS").containsEntry("000024", "ERR")
                .containsEntry("000007", Catalogo.SEVERIDADE_HIPOTESE).containsEntry("010091", "ERR")
                .containsEntry("010092", "AVS");
        assertThat(Catalogo.CODIGOS).containsKeys("000006", "000007", "000008", "000009", "010040", "010041",
                "010084", "030009");
    }

    // ------------------------------------------------------------------ catálogo da S_PA pela competência

    /** Um DBF III mínimo, todos os campos com 10 caracteres. */
    private static byte[] dbf(List<String> campos, List<List<String>> registros) {
        int hlen = 32 + 32 * campos.size() + 1;
        ByteBuffer cab = ByteBuffer.allocate(hlen).order(ByteOrder.LITTLE_ENDIAN);
        cab.put((byte) 3).put(new byte[] {0x1d, 7, 9}).putInt(registros.size()).putShort((short) hlen)
                .putShort((short) (1 + 10 * campos.size())).put(new byte[20]);
        for (String c : campos) {
            byte[] nome = Arrays.copyOf(c.getBytes(StandardCharsets.US_ASCII), 11);
            cab.put(nome).put((byte) 'C').put(new byte[4]).put((byte) 10).put(new byte[15]);
        }
        cab.put((byte) 0x0D);
        ByteArrayOutputStream saida = new ByteArrayOutputStream();
        saida.writeBytes(cab.array());
        for (List<String> r : registros) {
            saida.write(' ');
            r.forEach(v -> saida.writeBytes(String.format("%-10s", v).getBytes(StandardCharsets.US_ASCII)));
        }
        saida.write(0x1A);
        return saida.toByteArray();
    }

    @Test
    void catalogoUsaAVigenteNaCompetenciaENuncaUmaFutura() throws Exception {
        Path pasta = Files.createDirectories(vazia.resolve("spa"));
        Files.write(pasta.resolve("S_PA.DBF"), dbf(List.of("PA_CMP", "PA_ID", "PA_IDADEMX", "PA_IDADEMN"),
                List.of(List.of("202605", "090501003", "70", "0"), List.of("202606", "090501003", "80", "0"),
                        List.of("202607", "090501003", "90", "0"))));
        Tabelas t = Tabelas.naPasta(pasta);
        assertThat(Consultas.catalogoProcedimentos(t, "202606", null).get("090501003")).containsEntry("PA_IDADEMX", "80");
        assertThat(Consultas.catalogoProcedimentos(t, "202609", null).get("090501003")).containsEntry("PA_IDADEMX", "90");
        assertThat(Consultas.catalogoProcedimentos(t, "202605", null).get("090501003")).containsEntry("PA_IDADEMX", "70");
        assertThat(Consultas.catalogoProcedimentos(t, "", null).get("090501003")).containsEntry("PA_IDADEMX", "90");
        assertThat(Consultas.catalogoProcedimentos(t, "202501", null)).isNull();
    }
}
