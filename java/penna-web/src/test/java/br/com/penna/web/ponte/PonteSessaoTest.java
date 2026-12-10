package br.com.penna.web.ponte;

import static org.assertj.core.api.Assertions.assertThat;

import br.com.penna.web.dados.PostgresDeTeste;
import br.com.penna.web.dados.Escrita;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Sessão, lista branca e respostas da ponte ({@code TestSessao} de {@code tests_ficha/test_ponte_e_pagina.py} e o
 * {@code chamar} de {@code ficha/web/ponte_web.py}). Dados inventados.
 */
class PonteSessaoTest extends BasePonte {

    // ---------------------------------------------------------------- lista branca e forma da chamada

    @Test
    void listaBrancaTemOsNomesQueATelaChama() {
        assertThat(PonteWeb.METODOS).contains("estado", "entrar", "sair", "criar_administrador", "numeros_escolher",
                "importar_profissionais", "conversor_gerar", "conversor_prontuarios", "backup", "resumo_master")
                .doesNotContain("chamar", "receber", "arquivo_gerado", "encerrar", "entrou", "_db", "escolher")
                .hasSize(59);
        assertThat(PonteWeb.METODOS).containsAll(Ponte.MASTER_PODE).containsAll(PonteWeb.CHAMADAS_DO_PROGRAMA);
        assertThat(PonteWeb.METODOS).isEqualTo(ARIDADE.keySet());
    }

    /** {@code nome → {obrigatórios, total}}: tirado do {@code inspect.signature} da {@code PonteWeb} do Python. */
    static final Map<String, int[]> ARIDADE = aridade("ativar_profissional 2 2", "ativar_usuario 2 2",
            "auditoria 0 1", "backup 0 0", "buscar_paciente 1 1", "conferir_ficha 1 2", "conferir_lote 2 2",
            "configuracao 0 0", "confirmar_paciente 1 1", "conversor_conferir 0 0", "conversor_estado 0 0",
            "conversor_gerar 0 2", "conversor_limpar 0 0", "conversor_numeros_adicionar 1 1",
            "conversor_numeros_baixar 1 1", "conversor_numeros_remover 0 0", "conversor_planilha 1 1",
            "conversor_prontuarios 0 1", "conversor_sigtap 1 1", "conversor_sigtap_baixar 1 1",
            "criar_administrador 4 4", "criar_usuario 5 5", "definir_competencia 1 1", "definir_tema 1 1",
            "descartar_ficha 1 1", "endereco_do_cep 1 1", "entrar 2 2", "enviar_resumo_master 0 1", "estado 0 0",
            "exportar_pacientes_excel 0 0", "gerar_arquivos 2 4", "historico_ficha 1 1", "importar_excel 0 2",
            "importar_profissionais 0 2", "listar_fichas 0 4", "lotes 0 0", "mudar_estado_ficha 2 2",
            "numeros_baixar 2 2", "numeros_escolher 0 0", "numeros_importar 1 1", "numeros_previa 1 1",
            "numeros_resumo 0 1", "obter_ficha 1 1", "obter_paciente 1 1", "pacote 1 1", "painel 0 0",
            "procedimentos 0 1", "profissionais 0 1", "reabrir_ficha 1 1", "redefinir_senha 2 2",
            "resumo_master 0 1", "sair 0 0", "salvar_configuracao 1 1", "salvar_ficha 1 3", "salvar_paciente 1 1",
            "salvar_profissional 1 2", "setores 0 0", "trocar_minha_senha 3 3", "usuarios 0 0");

    private static Map<String, int[]> aridade(String... linhas) {
        Map<String, int[]> m = new java.util.TreeMap<>();
        for (String l : linhas) {
            String[] p = l.split(" ");
            m.put(p[0], new int[] {Integer.parseInt(p[1]), Integer.parseInt(p[2])});
        }
        return m;
    }

    /** Argumentos que não convertem: se a aridade passar, a resposta nunca é "Pedido inválido.". */
    private static List<Object> nulos(int n) {
        List<Object> r = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            r.add(null);
        }
        return r;
    }

    @Test
    void aridadeIgualAoBindDoPython() {
        PonteWeb p = novaPonte("aridade", false);
        ARIDADE.forEach((nome, a) -> {
            if (a[0] > 0) {
                assertThat(p.chamar(nome, nulos(a[0] - 1))).as(nome).containsEntry("erro", "Pedido inválido.");
            }
            assertThat(p.chamar(nome, nulos(a[1] + 1))).as(nome).containsEntry("erro", "Pedido inválido.");
            for (int n = a[0]; n <= a[1]; n++) {
                assertThat(p.chamar(nome, nulos(n))).as(nome + " com " + n).doesNotContainEntry("erro",
                        "Pedido inválido.");
            }
        });
    }

    @Test
    void metodoForaDaListaENumeroDeArgumentosErrado() {
        PonteWeb p = novaPonte("a", false);
        assertThat(chamar(p, "escolher", "pasta", "", "", "")).containsEntry("ok", false)
                .containsEntry("erro", "Chamada desconhecida.");
        assertThat(p.chamar(null, List.of())).containsEntry("ok", false);
        assertThat(chamar(p, "entrar", "adm")).containsEntry("erro", "Pedido inválido.");
        assertThat(chamar(p, "entrar", "adm", SENHA, "demais")).containsEntry("erro", "Pedido inválido.");
        assertThat(chamar(p, "estado", 1)).containsEntry("erro", "Pedido inválido.");
        assertThat(chamar(p, "listar_fichas", "", "", "", "", "")).containsEntry("erro", "Pedido inválido.");
        assertThat(p.chamar("estado", null)).containsEntry("ok", true);
    }

    @Test
    void argumentosOpcionaisAceitamDeZeroAoMaximo() {
        PonteWeb p = entrar("ana");
        assertThat(chamar(p, "listar_fichas")).containsEntry("ok", true);
        assertThat(chamar(p, "listar_fichas", "pronta", COMPETENCIA, "", "")).containsEntry("ok", true);
        assertThat(chamar(p, "procedimentos")).containsEntry("ok", true);
        assertThat(chamar(p, "procedimentos", "estrabismo")).containsEntry("ok", true);
    }

    @Test
    void argumentoDoTipoErradoViraErroInesperadoSemStackTrace() {
        PonteWeb p = entrar("ana");
        Map<String, Object> r = chamar(p, "obter_ficha", "abc");
        assertThat(r).containsEntry("ok", false);
        assertThat((String) r.get("erro")).startsWith("Erro inesperado: ").doesNotContain("at br.com");
        assertThat(chamar(p, "salvar_paciente", "não é objeto")).containsEntry("ok", false);
        assertThat(chamar(p, "obter_ficha", "  7 ")).containsEntry("ok", false)
                .containsEntry("erro", "Ficha não encontrada.");
    }

    @Test
    void erroInesperadoViraMensagemGenerica() {
        PonteWeb p = entrar("ana");
        ServicosDaPonte quebrado = new ServicosDaPonte(servicos.escrita(), servicos.relogio(), servicos.usuarios(),
                servicos.pacientes(), servicos.profissionais(), servicos.estoque(), servicos.fichas(),
                servicos.exportacao(), servicos.importador(), servicos.importadorBanco(),
                servicos.importadorProfissionais(), servicos.painel(), servicos.resumoMaster(),
                servicos.configuracao(), servicos.cids(), c -> {
                    throw new IllegalStateException("tabela quebrada");
                }, servicos.ambiente(), servicos.baixarSigtap(), servicos.limparSigtap(), servicos.modeloProntuario());
        PonteWeb outra = new PonteWeb(quebrado, temp.resolve("q"), errosDeLogin, false);
        assertThat(chamar(outra, "entrar", "ana", SENHA)).containsEntry("ok", true);
        assertThat(chamar(outra, "procedimentos", "")).containsEntry("ok", false)
                .containsEntry("erro", "Erro inesperado: tabela quebrada");
        assertThat(chamar(p, "procedimentos", "")).containsEntry("ok", true);
    }

    // ---------------------------------------------------------------- primeiro acesso

    @Test
    void primeiroAcessoCriaOAdministradorUmaVez() {
        servicos = semUsuarios();
        PonteWeb p = new PonteWeb(servicos, temp.resolve("p1"), errosDeLogin, true);
        assertThat(chamar(p, "estado")).containsEntry("tem_usuarios", false);
        assertThat(chamar(p, "criar_administrador", "adm", "Adm", SENHA, "outra-coisa-22"))
                .containsEntry("erro", "As senhas não conferem.");
        Map<String, Object> r = chamar(p, "criar_administrador", "adm", "Administrador", SENHA, SENHA);
        assertThat(r).containsEntry("ok", true);
        assertThat(this.<Map<String, Object>>pegar(r, "usuario")).containsEntry("administra", true);
        assertThat(p.entrou()).isTrue();
        PonteWeb outra = new PonteWeb(servicos, temp.resolve("p2"), errosDeLogin, true);
        assertThat(chamar(outra, "criar_administrador", "outro", "Outro", SENHA, SENHA)).containsEntry("ok", false)
                .containsEntry("erro", "O sistema já tem usuários. Entre com o seu login.");
    }

    @Test
    void semPrimeiroAcessoLiberadoATelaDeCriarNaoAparece() {
        servicos = semUsuarios();
        PonteWeb p = new PonteWeb(servicos, temp.resolve("p1"), errosDeLogin, false);
        assertThat(chamar(p, "estado")).containsEntry("ok", true).containsEntry("tem_usuarios", true);
        Map<String, Object> r = chamar(p, "criar_administrador", "adm", "Adm", SENHA, SENHA);
        assertThat(r).containsEntry("ok", false);
        assertThat((String) r.get("erro")).startsWith("O primeiro administrador é criado no servidor");
        assertThat(servicos.usuarios().existeAlgum()).isFalse();
    }

    private ServicosDaPonte semUsuarios() {
        Escrita vazia = new Escrita(PostgresDeTeste.novoBanco());
        br.com.penna.web.servicos.Usuarios usuarios = new br.com.penna.web.servicos.Usuarios(vazia, () -> AGORA);
        return new ServicosDaPonte(vazia, servicos.relogio(), usuarios, servicos.pacientes(), servicos.profissionais(),
                servicos.estoque(), servicos.fichas(), servicos.exportacao(), servicos.importador(),
                servicos.importadorBanco(), servicos.importadorProfissionais(), servicos.painel(),
                servicos.resumoMaster(), new br.com.penna.web.servicos.Configuracao(vazia, () -> AGORA),
                servicos.cids(), servicos.catalogo(), servicos.ambiente(), servicos.baixarSigtap(),
                servicos.limparSigtap(), servicos.modeloProntuario());
    }

    // ---------------------------------------------------------------- entrar e sair

    @Test
    void entrarSairEExigirLogin() {
        PonteWeb p = novaPonte("s", false);
        assertThat(p.entrou()).isFalse();
        assertThat(chamar(p, "buscar_paciente", "x")).containsEntry("erro", "Entre com o seu login primeiro.");
        assertThat(chamar(p, "entrar", "adm", "errada")).containsEntry("ok", false)
                .containsEntry("erro", "Login ou senha incorretos.");
        Map<String, Object> r = chamar(p, "entrar", "  ADM ", SENHA);
        assertThat(r).containsEntry("ok", true);
        Map<String, Object> estado = chamar(p, "estado");
        assertThat(this.<Map<String, Object>>pegar(estado, "usuario")).containsEntry("login", "adm")
                .containsEntry("perfil", "administrador").containsEntry("ve_todos", true)
                .containsEntry("reabre", true).containsEntry("master", false);
        assertThat(estado).containsEntry("versao", Ponte.VERSAO).containsEntry("tema", "escuro")
                .containsEntry("racas", Ponte.RACAS).containsKeys("competencia", "municipio_padrao");
        assertThat(chamar(p, "sair")).containsEntry("ok", true);
        assertThat(p.entrou()).isFalse();
        assertThat(chamar(p, "estado")).containsEntry("usuario", null);
    }

    @Test
    void excessoDeSenhasErradasBloqueiaPorTrintaSegundos() {
        PonteWeb p = novaPonte("t", false);
        for (int i = 0; i < 5; i++) {
            assertThat(chamar(p, "entrar", "adm", "errada")).containsEntry("erro", "Login ou senha incorretos.");
        }
        assertThat(chamar(p, "entrar", "adm", SENHA)).containsEntry("ok", false)
                .containsEntry("erro", "Muitas tentativas erradas. Aguarde 30 segundos.");
        assertThat(chamar(p, "entrar", "ana", SENHA)).containsEntry("ok", true);   // a trava é por login
        relogioMonotonico[0] += 29.9;
        assertThat(chamar(p, "entrar", " Adm", SENHA)).containsEntry("ok", false);
        relogioMonotonico[0] += 0.2;
        assertThat(chamar(p, "entrar", "adm", SENHA)).containsEntry("ok", true);
        assertThat(errosDeLogin).doesNotContainKey("adm");
    }

    @Test
    void aTravaValeParaTodasAsSessoes() {
        for (int i = 0; i < 5; i++) {
            chamar(novaPonte("s" + i, false), "entrar", "ceci", "errada-" + i);
        }
        assertThat(errosDeLogin.get("ceci")).hasSize(5);
        Map<String, Object> r = chamar(novaPonte("outra", false), "entrar", "CECI", SENHA);
        assertThat((String) r.get("erro")).contains("Aguarde");
    }

    @Test
    void acertoZeraOsErrosDoLogin() {
        PonteWeb p = novaPonte("z", false);
        for (int i = 0; i < 4; i++) {
            chamar(p, "entrar", "adm", "errada");
        }
        assertThat(chamar(p, "entrar", "adm", SENHA)).containsEntry("ok", true);
        for (int i = 0; i < 4; i++) {
            chamar(p, "entrar", "adm", "errada");
        }
        assertThat(chamar(p, "entrar", "adm", SENHA)).containsEntry("ok", true);
    }

    @Test
    void trocarAPropriaSenha() {
        PonteWeb p = entrar("ana");
        assertThat(chamar(p, "trocar_minha_senha", SENHA, "senha-nova-22", "outra")).containsEntry("erro",
                "As senhas não conferem.");
        assertThat(chamar(p, "trocar_minha_senha", "errada", "senha-nova-22", "senha-nova-22"))
                .containsEntry("ok", false);
        assertThat(chamar(p, "trocar_minha_senha", SENHA, "senha-nova-22", "senha-nova-22")).containsEntry("ok", true);
        assertThat(chamar(novaPonte("n", false), "entrar", "ana", "senha-nova-22")).containsEntry("ok", true);
    }

    // ---------------------------------------------------------------- competência e tema

    @Test
    void competenciaDeTrabalho() {
        PonteWeb p = entrar("adm");
        assertThat(chamar(entrar("ana"), "definir_competencia", "202607")).containsEntry("ok", false);
        assertThat(chamar(p, "estado")).containsEntry("competencia", COMPETENCIA);
        for (String ruim : List.of("202613", "202600", "2026", "abcdef", "2026071")) {
            assertThat(chamar(p, "definir_competencia", ruim)).containsEntry("erro",
                    "Competência inválida (use AAAAMM).");
        }
        assertThat(chamar(p, "definir_competencia", "202607")).containsEntry("ok", true)
                .containsEntry("competencia", "202607");
        assertThat(chamar(p, "estado")).containsEntry("competencia", "202607");
        assertThat(chamar(novaPonte("x", false), "definir_competencia", "202607")).containsEntry("ok", false);
    }

    @Test
    void temaSoAceitaClaroOuEscuro() {
        assertThat(chamar(novaPonte("tema-sem-login", false), "definir_tema", "claro")).containsEntry("ok", false);
        assertThat(chamar(entrar("ana"), "definir_tema", "claro")).containsEntry("ok", false);
        PonteWeb p = entrar("adm");
        assertThat(chamar(p, "definir_tema", "rosa")).containsEntry("ok", true);
        assertThat(chamar(p, "estado")).containsEntry("tema", "escuro");
        assertThat(chamar(p, "definir_tema", "claro")).containsEntry("ok", true);
        assertThat(chamar(p, "estado")).containsEntry("tema", "claro");
    }

    @Test
    void cadaSessaoTemOSeuUsuario() {
        PonteWeb a = entrar("ana");
        PonteWeb b = novaPonte("b", false);
        assertThat(a.entrou()).isTrue();
        assertThat(b.entrou()).isFalse();
        assertThat(chamar(b, "listar_fichas")).containsEntry("ok", false);
        assertThat(new ArrayList<>(PonteWeb.METODOS)).isNotEmpty();
    }
}
