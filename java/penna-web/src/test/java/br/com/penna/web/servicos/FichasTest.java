package br.com.penna.web.servicos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.referencia.Tabelas;
import br.com.penna.nucleo.validacao.Contexto;
import br.com.penna.web.atendimento.dados.ApacRepo;
import br.com.penna.web.atendimento.dados.Escopo;
import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.dados.PostgresDeTeste;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A ficha ({@code tests_ficha/test_fichas_e_lote.py}): salvar, conferir, permissões por perfil, estados, número do
 * estoque e auditoria. Valida com as regras do Conversor sem as tabelas SIGTAP (bases vazias): as regras que dependem
 * delas ficam desativadas (só o CEP de exemplo existe), as que não dependem rodam. Dados inventados.
 */
class FichasTest {

    private static final String COMPETENCIA = "202606";
    private static final LocalDateTime AGORA = LocalDateTime.of(2026, 6, 20, 10, 0, 0);

    @TempDir
    Path pasta;

    Escrita escrita;
    Usuarios usuarios;
    Pacientes pacientes;
    Estoque estoque;
    Fichas fichas;
    Usuario ana;
    Usuario bia;
    Usuario ceci;
    int profissionalId;

    @BeforeEach
    void abrir() throws IOException {
        escrita = new Escrita(PostgresDeTeste.novoBanco());
        usuarios = new Usuarios(escrita, () -> AGORA);
        pacientes = new Pacientes(escrita, () -> AGORA);
        estoque = new Estoque(escrita, () -> AGORA);
        Profissionais profissionais = new Profissionais(escrita, () -> AGORA);
        Configuracao config = Configuracao.ler(raiz().resolve("penna_config.example.json"));
        Contexto.Bases vazias = new Contexto.Bases(Set.of("26700000"), Map.of(), Map.of(), Map.of(), Set.of(), null, List.of(),
                Map.of(), Set.of());
        Contexto.Fontes fontes = new Contexto.Fontes(Tabelas.naPasta(pasta), null, pasta, pasta, Set::of);
        Validacao validacao = new Validacao(sigtap -> new Contexto.Opcoes(vazias, fontes, config, true, false),
                Set::of);
        fichas = new Fichas(escrita, () -> AGORA, pacientes, profissionais, new br.com.penna.web.servicos.Configuracao(
                escrita, () -> AGORA), estoque, validacao);
        usuarios.criar("adm", "Administrador", "senha-segura-1", "administrador", "", "sistema");
        ana = usuarios.criar("ana", "Ana", "senha-segura-1", "digitador", "FATURAMENTO", "adm");
        bia = usuarios.criar("bia", "Bia", "senha-segura-1", "digitador", "SAMU", "adm");
        ceci = usuarios.criar("ceci", "Ceci", "senha-segura-1", "analista", "", "adm");
        importar("7", 1, 100, COMPETENCIA);
        Map<String, Object> prof = new HashMap<>();
        prof.put("nome", "Dr Teste");
        prof.put("cbo", "225265");
        prof.put("cnes", "1234567");
        profissionalId = profissionais.salvar(prof, "adm", null);
    }

    private static Path raiz() {
        Path r = Path.of("").toAbsolutePath();
        while (!Files.isDirectory(r.resolve("paridade"))) {
            r = r.getParent();
        }
        return r;
    }

    private void importar(String quinto, int de, int ate, String mes) throws IOException {
        List<String> numeros = new ArrayList<>();
        for (int s = de; s <= ate; s++) {
            numeros.add(EstoqueTest.numero(quinto, s, mes));
        }
        Path arquivo = pasta.resolve("APAC OCI - " + mes + ".txt");
        Files.writeString(arquivo, EstoqueTest.textoDaSecretaria("APAC OCI", mes, numeros), StandardCharsets.UTF_8);
        estoque.importar("adm", List.of(Map.of("caminho", arquivo.toString())));
    }

    private String num(int sequencia) {
        return EstoqueTest.numero("7", sequencia, COMPETENCIA);
    }

    private int paciente(String... mudancas) {
        Map<String, Object> d = Amostras.paciente("nascimento", "19800101", "sexo", "F");
        for (int i = 0; i < mudancas.length; i += 2) {
            d.put(mudancas[i], mudancas[i + 1]);
        }
        return pacientes.salvar(d, "ana").id();
    }

    private Map<String, Object> entrada(int pacienteId, Object... mudancas) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("paciente_id", pacienteId);
        e.put("procedimento", "0905010035");
        e.put("data", "20260610");
        e.put("competencia", COMPETENCIA);
        e.put("profissional_id", profissionalId);
        List<Object> sec = new ArrayList<>();
        for (String c : List.of("0301010072", "0211060020", "0211060029")) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("codigo", c);
            s.put("quantidade", 1);
            s.put("marcado", true);
            sec.add(s);
        }
        e.put("secundarios", sec);
        for (int i = 0; i < mudancas.length; i += 2) {
            e.put((String) mudancas[i], mudancas[i + 1]);
        }
        return e;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> ficha(Map<String, Object> r) {
        return (Map<String, Object>) r.get("ficha");
    }

    private Map<String, Object> salvar(Usuario u, Map<String, Object> e) {
        return fichas.salvar(u, e, null, true);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> contagem(Map<String, Object> r) {
        return (Map<String, Object>) r.get("contagem");
    }

    private void marcarEnviada(int id) {
        escrita.jdbc().sql("UPDATE ficha SET estado = 'enviada' WHERE id = ?").param(id).update();
        escrita.jdbc().sql("UPDATE numero SET estado = 'enviado' WHERE ficha_id = ?").param(id).update();
    }

    @Test
    void numeracaoEntregueAUmSetorSoEleUsaEUsaPrimeiro() {
        Usuario caio = usuarios.criar("caio", "Caio", "senha-segura-1", "digitador", "CEOF", "adm");
        String a = EstoqueTest.numero("7", 200, COMPETENCIA);
        String b = EstoqueTest.numero("7", 201, COMPETENCIA);
        Estoque.Entrega e = estoque.entregar("adm", "ceof", COMPETENCIA, a + "\n\n  " + b + "  \n" + a + "\n");
        assertThat(e.novos()).isEqualTo(2);
        assertThat(estoque.entregar("adm", "CEOF", COMPETENCIA, a).novos()).isZero();
        assertThat(estoque.livres(COMPETENCIA, "oci", "CEOF")).isEqualTo(102);
        assertThat(estoque.livres(COMPETENCIA, "oci", "SAMU")).isEqualTo(100);

        assertThat(ficha(salvar(caio, entrada(paciente()))).get("numero_apac")).isEqualTo(a);
        assertThat(ficha(salvar(bia, entrada(paciente()))).get("numero_apac")).isEqualTo(num(1));
        assertThat(estoque.quadro()).anySatisfy(q -> assertThat(q.setor()).isEqualTo("CEOF"));
    }

    @Test
    void numeracaoComLinhaErradaNaoGravaNada() {
        String boa = EstoqueTest.numero("7", 300, COMPETENCIA);
        assertThatThrownBy(() -> estoque.entregar("adm", "CEOF", COMPETENCIA, boa + "\n123\n" + boa.substring(0, 12) + "9"))
                .hasMessageContaining("linha 2").hasMessageContaining("Nada foi gravado");
        assertThatThrownBy(() -> estoque.entregar("adm", "CEOF", "2026", boa)).hasMessageContaining("mês");
        assertThatThrownBy(() -> estoque.entregar("adm", "", COMPETENCIA, boa)).hasMessageContaining("setor");
        assertThat(estoque.livres(COMPETENCIA, "oci", "CEOF")).isEqualTo(100);
    }

    // ---- o número é o mesmo do "Atendido" do CEOF ----

    /** Um atendimento do CEOF, já "Atendido", do paciente do Penna; {@code numero} vazio = ainda sem número. */
    private int atendimentoCeof(int pacienteId, String numero) {
        int setor = escrita.jdbc().sql("SELECT id FROM atendimento.setor WHERE slug = 'ceof'").query(Integer.class)
                .single();
        int tipo = escrita.jdbc().sql("INSERT INTO atendimento.tipo_tratamento (setor_id, nome, numero_apac) "
                + "VALUES (?, 'Oncologia', 'oci') ON CONFLICT (setor_id, nome) DO UPDATE SET ativo = TRUE "
                + "RETURNING id").param(setor).query(Integer.class).single();
        int paciente = escrita.jdbc().sql("INSERT INTO atendimento.paciente (setor_id, nome, nome_norm, cpf) "
                + "SELECT ?, 'Inventado', 'INVENTADO', cpf FROM paciente WHERE id = ? RETURNING id")
                .params(setor, pacienteId).query(Integer.class).single();
        int encaminhamento = escrita.jdbc().sql("INSERT INTO atendimento.encaminhamento (paciente_id) VALUES (?) "
                + "RETURNING id").param(paciente).query(Integer.class).single();
        int tratamento = escrita.jdbc().sql("INSERT INTO atendimento.tratamento (encaminhamento_id, tipo_id) "
                + "VALUES (?, ?) RETURNING id").params(encaminhamento, tipo).query(Integer.class).single();
        return escrita.jdbc().sql("INSERT INTO atendimento.atendimento (tratamento_id, inicio, resultado, numero_apac) "
                + "VALUES (?, TIMESTAMP '2026-06-10 08:00', 'ATENDIDO', ?) RETURNING id").params(tratamento, numero)
                .query(Integer.class).single();
    }

    private void reservadoNoAtendimento(String numero) {
        escrita.jdbc().sql("UPDATE numero SET estado = 'reservado', setor = 'CEOF' WHERE numero = ?").param(numero)
                .update();
    }

    private String estadoDe(String numero) {
        return escrita.jdbc().sql("SELECT estado FROM numero WHERE numero = ?").param(numero).query(String.class)
                .single();
    }

    @Test
    void fichaDoCeofUsaONumeroDoAtendimento() {
        Usuario caio = usuarios.criar("caio", "Caio", "senha-segura-1", "digitador", "CEOF", "adm");
        int id = paciente();
        reservadoNoAtendimento(num(5));
        atendimentoCeof(id, num(5));

        Map<String, Object> primeira = ficha(salvar(caio, entrada(id)));
        assertThat(primeira).containsEntry("numero_apac", num(5));
        // um atendimento, um número: a segunda ficha do mês pega outro
        assertThat(ficha(salvar(caio, entrada(id)))).containsEntry("numero_apac", num(1));

        // descartar a ficha não tira o número do atendimento, e a próxima ficha volta a usá-lo
        fichas.descartar(caio, (Integer) primeira.get("id"));
        assertThat(estadoDe(num(5))).isEqualTo("reservado");
        assertThat(ficha(salvar(caio, entrada(id)))).containsEntry("numero_apac", num(5));
    }

    @Test
    void outroPacienteOuOutroSetorNaoUsaONumeroDoAtendimento() {
        Usuario caio = usuarios.criar("caio", "Caio", "senha-segura-1", "digitador", "CEOF", "adm");
        int atendido = paciente();
        reservadoNoAtendimento(num(5));
        atendimentoCeof(atendido, num(5));

        assertThat(ficha(salvar(caio, entrada(paciente())))).containsEntry("numero_apac", num(1));
        assertThat(ficha(salvar(ana, entrada(atendido)))).containsEntry("numero_apac", num(2));
    }

    @Test
    void atendimentoDepoisDaFichaUsaONumeroDela() {
        Usuario caio = usuarios.criar("caio", "Caio", "senha-segura-1", "digitador", "CEOF", "adm");
        int id = paciente();
        String numero = (String) ficha(salvar(caio, entrada(id))).get("numero_apac");
        int atendimento = atendimentoCeof(id, "");
        ApacRepo apac = new ApacRepo(escrita.jdbc());

        assertThat(apac.numeroDeFicha(Escopo.todos(), atendimento, COMPETENCIA, "oci")).contains(numero);
        apac.gravarNumero(Escopo.todos(), atendimento, numero);
        // já casado com um atendimento, não serve a outro; e desfazer o "Atendido" não solta o número da ficha
        assertThat(apac.numeroDeFicha(Escopo.todos(), atendimentoCeof2(id), COMPETENCIA, "oci")).isEmpty();
        apac.gravarNumero(Escopo.todos(), atendimento, "");
        estoque.liberarDoAtendimento(numero, "caio");
        assertThat(estadoDe(numero)).isEqualTo("reservado");
    }

    /** Segundo horário do mesmo tratamento. */
    private int atendimentoCeof2(int pacienteId) {
        return escrita.jdbc().sql("INSERT INTO atendimento.atendimento (tratamento_id, inicio, resultado) "
                + "SELECT tratamento_id, TIMESTAMP '2026-06-12 08:00', 'ATENDIDO' FROM atendimento.atendimento "
                + "ORDER BY id DESC LIMIT 1 RETURNING id").query(Integer.class).single();
    }

    // ---- salvar ----

    @Test
    void fichaValidaFicaProntaComNumeroDaFaixa() {
        Map<String, Object> r = salvar(ana, entrada(paciente()));
        assertThat(ficha(r)).containsEntry("estado", "pronta").containsEntry("numero_apac", num(1))
                .containsEntry("setor", "FATURAMENTO");
        assertThat(contagem(r)).containsEntry("erros", 0);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aLinhaGuardadaTemAsColunasDoConversor() {
        Map<String, Object> r = salvar(ana, entrada(paciente("nome", "MARIA TESTE")));
        Map<String, Object> linha = (Map<String, Object>) ficha(r).get("linha");
        assertThat(linha).containsEntry("Nome_Paciente", "MARIA TESTE").containsEntry("Competencia", COMPETENCIA)
                .containsEntry("Cod_Procedimento", "0905010035").containsEntry("Cbo", "225265")
                .containsEntry("Inicio_Validade", "20260601").containsEntry("Fim_Validade", "20260831")
                .containsEntry("Sec1_Cod_Procedimento", "0301010072").containsEntry("Sec1_Cbo", "225265")
                .containsEntry("Sec3_Cod_Procedimento", "0211060029").doesNotContainKey("Sec9_Cod_Procedimento")
                .doesNotContainKey("Sec4_Cod_Procedimento");
    }

    @Test
    @SuppressWarnings("unchecked")
    void secundarioDesmarcadoNaoEntra() {
        Map<String, Object> e = entrada(paciente());
        ((Map<String, Object>) ((List<Object>) e.get("secundarios")).get(0)).put("marcado", false);
        Map<String, Object> linha = (Map<String, Object>) ficha(salvar(ana, e)).get("linha");
        assertThat(linha.values()).doesNotContain("0301010072");
        assertThat(linha.keySet().stream().filter(k -> k.startsWith("Sec") && k.endsWith("_Cod_Procedimento")).count())
                .isEqualTo(2);
    }

    @Test
    @SuppressWarnings("unchecked")
    void erroDeRegraDeixaRascunhoENaoGastaNumero() {
        Map<String, Object> r = salvar(ana, entrada(paciente("cep", "26710000")));
        assertThat(ficha(r)).containsEntry("estado", "rascunho").containsEntry("numero_apac", "");
        assertThat((Integer) contagem(r).get("erros")).isGreaterThanOrEqualTo(1);
        assertThat(((List<Map<String, Object>>) r.get("ocorrencias")).get(0)).containsEntry("codigo", "010022")
                .containsEntry("bloqueia", true);
        assertThat(estoque.resumoDoMes(COMPETENCIA)).containsEntry("livres", 100L);
    }

    @Test
    void corrigirORascunhoViraPronta() {
        Map<String, Object> rascunho = ficha(salvar(ana, entrada(paciente("cep", "26710000"))));
        int pid = (Integer) rascunho.get("paciente_id");
        Map<String, Object> dados = new HashMap<>(pacientes.obter(pid).orElseThrow());
        dados.put("cep", "26700000");
        pacientes.salvar(dados, "ana");
        Map<String, Object> corrigida = ficha(fichas.salvar(ana, entrada(pid), (Integer) rascunho.get("id"), true));
        assertThat(corrigida).containsEntry("id", rascunho.get("id")).containsEntry("estado", "pronta")
                .containsEntry("numero_apac", num(1));
    }

    @Test
    void soRascunhoSemPedirParaConferir() {
        Map<String, Object> r = fichas.salvar(ana, entrada(paciente()), null, false);
        assertThat(ficha(r)).containsEntry("estado", "rascunho").containsEntry("numero_apac", "");
        assertThat(estoque.resumoDoMes(COMPETENCIA)).containsEntry("livres", 100L);
    }

    @Test
    void editarFichaProntaMantemOMesmoNumero() {
        Map<String, Object> pronta = ficha(salvar(ana, entrada(paciente())));
        Map<String, Object> editada = ficha(fichas.salvar(ana, entrada((Integer) pronta.get("paciente_id"), "cid",
                "h40"), (Integer) pronta.get("id"), true));
        assertThat(editada).containsEntry("numero_apac", pronta.get("numero_apac"));
        @SuppressWarnings("unchecked")
        Map<String, Object> linha = (Map<String, Object>) editada.get("linha");
        assertThat(linha).containsEntry("Cid_Princ", "H40");
        assertThat(estoque.resumoDoMes(COMPETENCIA)).containsEntry("livres", 99L);
    }

    @Test
    void camposObrigatoriosDaEntrada() {
        Map<String, Object> e = new HashMap<>();
        e.put("paciente_id", paciente());
        e.put("procedimento", "123");
        e.put("data", "");
        e.put("secundarios", List.of());
        assertThatThrownBy(() -> salvar(ana, e)).isInstanceOfSatisfying(ErroFicha.class, x -> {
            String texto = String.join(" ", x.problemas());
            assertThat(texto).contains("procedimento", "data do atendimento", "profissional");
        });
    }

    @Test
    void pacienteInexistenteEProfissionalInexistente() {
        assertThatThrownBy(() -> salvar(ana, entrada(99999))).isInstanceOf(ErroFicha.class)
                .hasMessage("Escolha o paciente.");
        assertThatThrownBy(() -> salvar(ana, entrada(paciente(), "profissional_id", 99999)))
                .hasMessage("Profissional não encontrado.");
    }

    @Test
    void validadeEmMeses() {
        assertThat(Fichas.datasDeValidade("202611", 3)).containsExactly("20261101", "20270131");
        assertThat(Fichas.datasDeValidade("202606", 1)).containsExactly("20260601", "20260630");
        assertThat(Fichas.datasDeValidade("202601", 2)).containsExactly("20260101", "20260228");
        assertThat(Fichas.datasDeValidade("202601", 0)).containsExactly("20260101", "20260131");
    }

    @Test
    void tempoDeDigitacaoFicaRegistrado() {
        Map<String, Object> r = salvar(ana, entrada(paciente(), "segundos", 95));
        assertThat(ficha(r)).containsEntry("segundos", 95);
        Map<String, Object> mais = fichas.salvar(ana, entrada(paciente(), "segundos", 5), (Integer) ficha(r).get("id"),
                true);
        assertThat(mais).isNotNull();
    }

    // ---- permissões e estados ----

    @Test
    void digitadorNaoVeNemMexeEmOutroSetor() {
        Map<String, Object> f = ficha(salvar(ana, entrada(paciente())));
        int id = (Integer) f.get("id");
        assertThat(fichas.listar(bia, "", "", "", "", 500)).isEmpty();
        assertThatThrownBy(() -> fichas.obter(bia, id)).isInstanceOf(SemPermissao.class);
        assertThatThrownBy(() -> fichas.salvar(bia, entrada((Integer) f.get("paciente_id")), id, true))
                .isInstanceOf(SemPermissao.class);
        assertThatThrownBy(() -> fichas.descartar(bia, id)).isInstanceOf(SemPermissao.class);
    }

    @Test
    void analistaVeTodosOsSetores() {
        salvar(ana, entrada(paciente()));
        salvar(bia, entrada(paciente()));
        assertThat(fichas.listar(ceci, "", "", "", "", 500).stream().map(f -> f.get("setor"))
                .collect(Collectors.toSet())).containsExactlyInAnyOrder("FATURAMENTO", "SAMU");
        assertThat(fichas.listar(ceci, "", "", "samu", "", 500).stream().map(f -> f.get("setor"))
                .collect(Collectors.toSet())).containsExactly("SAMU");
    }

    @Test
    @SuppressWarnings("unchecked")
    void osSetoresTiramDoMesmoEstoqueNaOrdem() {
        Map<String, Object> a = ficha(salvar(ana, entrada(paciente())));
        Map<String, Object> b = ficha(salvar(bia, entrada(paciente())));
        assertThat(a.get("numero_apac")).isEqualTo(num(1));
        assertThat(b.get("numero_apac")).isEqualTo(num(2));
        List<Map<String, Object>> setores = (List<Map<String, Object>>) estoque.situacao(COMPETENCIA).get("setores");
        assertThat(setores.stream().collect(Collectors.toMap(s -> s.get("setor"), s -> s.get("reservados"))))
                .isEqualTo(Map.of("FATURAMENTO", 1L, "SAMU", 1L));
    }

    @Test
    void soUsaNumeroDoMesDaFicha() throws IOException {
        importar("7", 500, 510, "202607");
        Map<String, Object> r = salvar(ana, entrada(paciente(), "competencia", "202607", "data", "20260710"));
        assertThat(ficha(r)).containsEntry("numero_apac", EstoqueTest.numero("7", 500, "202607"));
        r = salvar(ana, entrada(paciente(), "competencia", "202608", "data", "20260810"));
        assertThat(ficha(r)).containsEntry("estado", "rascunho").containsEntry("numero_apac", "");
        assertThat((String) r.get("aviso_numeracao")).contains("08/2026");
    }

    @Test
    void semNumeroDoTipoAFichaFicaRascunhoComAviso() {
        escrita.jdbc().sql("UPDATE numero SET estado = 'enviado' WHERE competencia = ?").param(COMPETENCIA).update();
        Map<String, Object> r = salvar(ana, entrada(paciente()));
        assertThat(ficha(r)).containsEntry("estado", "rascunho").containsEntry("numero_apac", "");
        assertThat((String) r.get("aviso_numeracao")).contains("Faltam números de OCI");
        assertThat(Auditoria.historico(escrita.jdbc(), "ficha", ficha(r).get("id"), 5)).hasSize(1);
    }

    @Test
    void procedimentoQueDependeDoFaturamentoNaoRecebeNumeroSozinho() {
        Map<String, Object> r = salvar(ana, entrada(paciente(), "procedimento", "0205010032"));
        assertThat(ficha(r)).containsEntry("estado", "rascunho").containsEntry("numero_apac", "");
        assertThat((String) r.get("aviso_numeracao")).contains("programa de pagamento");
    }

    @Test
    void descartarDevolveONumero() {
        Map<String, Object> f = ficha(salvar(ana, entrada(paciente())));
        fichas.descartar(ana, (Integer) f.get("id"));
        assertThat(fichas.listar(ana, "", "", "", "", 500)).isEmpty();
        Map<String, Object> nova = ficha(salvar(ana, entrada(paciente())));
        assertThat(nova.get("numero_apac")).isEqualTo(f.get("numero_apac"));
        assertThat(fichas.listar(ana, "descartada", "", "", "", 500)).hasSize(1);
    }

    @Test
    void buscaPorNomeNumeroEFiltros() {
        Map<String, Object> f = ficha(salvar(ana, entrada(paciente("nome", "ROBERTA ESPECIAL"))));
        assertThat(fichas.listar(ana, "", "", "", "ROBERTA", 500)).extracting(x -> x.get("id"))
                .containsExactly(f.get("id"));
        assertThat(fichas.listar(ana, "", "", "", (String) f.get("numero_apac"), 500)).extracting(x -> x.get("id"))
                .containsExactly(f.get("id"));
        assertThat(fichas.listar(ana, "enviada", "", "", "", 500)).isEmpty();
        assertThat(fichas.contagemPorEstado(ana, "")).containsEntry("pronta", 1L).containsEntry("enviada", 0L)
                .doesNotContainKey("descartada");
        assertThat(fichas.procedimentosRecentes(ana, 5)).containsExactly("0905010035");
        assertThat(fichas.procedimentosRecentes(bia, 5)).isEmpty();
    }

    @Test
    void reabrirSoOAnalista() {
        Map<String, Object> f = ficha(salvar(ana, entrada(paciente())));
        int id = (Integer) f.get("id");
        marcarEnviada(id);
        assertThat(fichas.obter(ana, id)).containsEntry("estado", "enviada");
        assertThatThrownBy(() -> fichas.reabrir(ana, id)).isInstanceOf(SemPermissao.class);
        assertThatThrownBy(() -> fichas.salvar(ana, entrada((Integer) f.get("paciente_id")), id, true))
                .isInstanceOf(ErroFicha.class);
        fichas.reabrir(ceci, id);
        Map<String, Object> editada = ficha(fichas.salvar(ana, entrada((Integer) f.get("paciente_id"), "cid", "H40"),
                id, true));
        assertThat(editada).containsEntry("estado", "pronta").containsEntry("numero_apac", f.get("numero_apac"));
        assertThat(estoque.estadoDoNumero((String) f.get("numero_apac"))).hasValue("enviado");
        assertThatThrownBy(() -> fichas.reabrir(ceci, id)).hasMessage("Esta ficha não está enviada.");
    }

    @Test
    void enviadaNaoPodeSerDescartada() {
        Map<String, Object> f = ficha(salvar(ana, entrada(paciente())));
        marcarEnviada((Integer) f.get("id"));
        assertThatThrownBy(() -> fichas.descartar(ana, (Integer) f.get("id"))).isInstanceOf(ErroFicha.class)
                .hasMessage("Só rascunho e ficha pronta podem ser descartados.");
    }

    @Test
    void passosDoAnalista() {
        Map<String, Object> f = ficha(salvar(ana, entrada(paciente())));
        int id = (Integer) f.get("id");
        marcarEnviada(id);
        assertThatThrownBy(() -> fichas.mudarEstado(ceci, id, "fechada")).isInstanceOf(ErroFicha.class)
                .hasMessage("Não dá para ir de “Enviada” para “Fechada”.");
        assertThatThrownBy(() -> fichas.mudarEstado(ana, id, "em_conferencia")).isInstanceOf(SemPermissao.class);
        fichas.mudarEstado(ceci, id, "em_conferencia");
        fichas.mudarEstado(ceci, id, "fechada");
        assertThat(fichas.obter(ceci, id)).containsEntry("estado", "fechada");
    }

    @Test
    void tudoVaiParaAAuditoria() {
        Map<String, Object> f = ficha(salvar(ana, entrada(paciente())));
        fichas.descartar(ana, (Integer) f.get("id"));
        assertThat(Auditoria.historico(escrita.jdbc(), "ficha", f.get("id"), 200)).extracting(h -> h.get("acao"))
                .containsExactly("descartar", "criar");
        assertThat(Auditoria.historico(escrita.jdbc(), "ficha", f.get("id"), 200).get(1))
                .containsEntry("depois", "{\"estado\": \"pronta\", \"numero\": \"" + num(1)
                        + "\", \"setor\": \"FATURAMENTO\"}");
    }

    @Test
    void conferirNaoGravaNada() {
        Map<String, Object> incompleta = fichas.conferirEntrada(ana, new HashMap<>(Map.of("paciente_id", paciente())),
                null);
        assertThat(incompleta).containsEntry("incompleta", true);
        Map<String, Object> ok = fichas.conferirEntrada(ana, entrada(paciente()), null);
        assertThat(ok).containsEntry("incompleta", false).containsKey("avisos_numeracao");
        assertThat(fichas.listar(ceci, "", "", "", "", 500)).isEmpty();
        assertThat(estoque.resumoDoMes(COMPETENCIA)).containsEntry("livres", 100L);
        assertThat(fichas.conferirEntrada(ana, entrada(99999), null)).containsEntry("incompleta", true);
    }

    @Test
    void trocarOMesDevolveONumeroAntigo() throws IOException {
        importar("7", 500, 510, "202607");
        Map<String, Object> f = ficha(salvar(ana, entrada(paciente())));
        assertThat(f).containsEntry("numero_apac", num(1));
        Map<String, Object> mudada = ficha(fichas.salvar(ana, entrada((Integer) f.get("paciente_id"), "competencia",
                "202607", "data", "20260710"), (Integer) f.get("id"), true));
        assertThat(mudada).containsEntry("numero_apac", EstoqueTest.numero("7", 500, "202607"));
        assertThat(estoque.estadoDoNumero(num(1))).hasValue("livre");
    }
}
