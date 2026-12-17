package br.com.penna.web.atendimento.migracao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.web.dados.Escrita;
import br.com.penna.web.dados.PostgresDeTeste;
import br.com.penna.web.servicos.Usuarios;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A migração do FisioViewer: copia tudo, confere setor por setor, cria contas com senha provisória e é desfeita se algo falha. */
class MigracaoFisioViewerTest {

    private static final String EXPORTACAO = """
        {"formato":"fisioviewer-1",
         "setor":[{"id":1,"nome":"Fisioterapia","slug":"fisioterapia","ativo":1},{"id":2,"nome":"CI","slug":"centro-integrado","ativo":1}],
         "usuario":[
           {"id":1,"username":"Coord.Fisio","first_name":"Ana","last_name":"Souza","is_active":1,"is_superuser":0,"perfil":"COORDENADOR","setor_id":1,"deve_trocar_senha":0},
           {"id":2,"username":"func.fisio","first_name":"Bia","last_name":"","is_active":0,"is_superuser":0,"perfil":"FUNCIONARIO","setor_id":1,"deve_trocar_senha":1},
           {"id":3,"username":"func.ci","first_name":"Cris","last_name":"","is_active":1,"is_superuser":0,"perfil":"FUNCIONARIO","setor_id":2,"deve_trocar_senha":0},
           {"id":4,"username":"admin.antigo","first_name":"","last_name":"","is_active":1,"is_superuser":1,"perfil":"ADMIN","setor_id":null,"deve_trocar_senha":0}],
         "agendas_ocultas":[{"from_usuario_id":2,"to_usuario_id":1}],
         "bairro":[{"id":1,"nome":"Centro","ativo":1}],
         "unidade_origem":[{"id":1,"setor_id":1,"nome":"UBS Central","ativo":true}],
         "diagnostico":[{"id":1,"setor_id":1,"nome":"Lombalgia","ativo":1},{"id":2,"setor_id":2,"nome":"Autismo","ativo":1}],
         "motivo_saida":[{"id":1,"setor_id":1,"nome":"Mudou de cidade","ativo":1}],
         "tipo_tratamento":[{"id":1,"setor_id":1,"nome":"Ortopedia","cor":"#0f766e","ordem":0,"ativo":1},
                            {"id":2,"setor_id":2,"nome":"Terapia ocupacional","cor":"#2563eb","ordem":0,"ativo":1}],
         "paciente":[
           {"id":1,"setor_id":1,"nome":"José Ação da Silva","nome_social":"","data_nascimento":"1960-05-01","sexo":"M","cpf":"52998224725","cns":null,
            "nome_mae":"","telefone":"22999990000","telefone_recado":"","endereco":"","ponto_referencia":"","responsavel_nome":"",
            "responsavel_telefone":"","observacoes":"","importado":0,"arquivado":0,"bairro_id":1,
            "criado_em":"2026-12-10T15:29:00","atualizado_em":"2026-12-10T15:29:00","criado_por_id":1,"atualizado_por_id":4},
           {"id":2,"setor_id":2,"nome":"Pedro Menor","nome_social":"","data_nascimento":null,"sexo":"","cpf":"52998224725","cns":null,
            "nome_mae":"","telefone":"","telefone_recado":"","endereco":"","ponto_referencia":"","responsavel_nome":"",
            "responsavel_telefone":"","observacoes":"","importado":1,"arquivado":0,"bairro_id":null,
            "criado_em":"2026-12-10T15:29:00","atualizado_em":"2026-12-10T15:29:00","criado_por_id":null,"atualizado_por_id":null}],
         "encaminhamento":[
           {"id":1,"paciente_id":1,"data_entrega":"2026-01-05","data_pedido":null,"unidade_origem_id":1,"medico_solicitante":"Dr. X",
            "diagnostico_id":1,"origem_importacao":"","complemento":"","regiao":"LOMBAR","lado":"","prioridade":"URGENTE","arquivo":"encaminhamentos/2026/12/guia.pdf",
            "observacao":"","criado_em":"2026-12-10T15:29:00","criado_por_id":1},
           {"id":2,"paciente_id":2,"data_entrega":"2026-02-01","data_pedido":null,"unidade_origem_id":null,"medico_solicitante":"",
            "diagnostico_id":2,"origem_importacao":"planilha","complemento":"","regiao":"","lado":"","prioridade":"NORMAL","arquivo":"../fora.pdf",
            "observacao":"","criado_em":"2026-12-10T15:29:00","criado_por_id":null}],
         "tratamento":[
           {"id":1,"encaminhamento_id":1,"tipo_id":1,"situacao":"AGENDADO","data_entrada_fila":"2026-01-05","data_primeiro_atendimento":null,
            "data_saida":null,"motivo_saida_id":null,"profissional_id":1},
           {"id":2,"encaminhamento_id":2,"tipo_id":2,"situacao":"SAIU","data_entrada_fila":"2026-02-01","data_primeiro_atendimento":null,
            "data_saida":"2026-03-01","motivo_saida_id":null,"profissional_id":null}],
         "evento":[
           {"id":1,"paciente_id":1,"encaminhamento_id":1,"tratamento_id":1,"tipo":"AGENDADO","descricao":"Agendado para 11/12","data":"2026-12-10",
            "registrado_em":"2026-12-10T15:30:00","usuario_id":1},
           {"id":2,"paciente_id":2,"encaminhamento_id":null,"tratamento_id":null,"tipo":"CADASTRO","descricao":"Cadastro","data":null,
            "registrado_em":"2026-12-10T15:31:00","usuario_id":null}],
         "retrato_fila":[{"id":1,"data":"2026-12-10","tipo_id":1,"quantidade":3}],
         "atendimento":[{"id":1,"tratamento_id":1,"inicio":"2026-12-11T10:00:00","duracao_min":30,"tipo":"AVALIACAO","profissional_id":1,
            "resultado":"AGENDADO","observacao":"","criado_em":"2026-12-10T15:32:00","atualizado_em":"2026-12-10T15:32:00","criado_por_id":1}]}
        """;

    @TempDir
    Path pasta;

    private Escrita escrita;
    private Usuarios usuarios;
    private Path arquivo;

    @BeforeEach
    void preparar() throws IOException {
        escrita = new Escrita(PostgresDeTeste.novoBanco());
        usuarios = new Usuarios(escrita, LocalDateTime::now);
        arquivo = pasta.resolve("fv.json");
        Files.writeString(arquivo, EXPORTACAO, StandardCharsets.UTF_8);
    }

    private int contar(String tabela) {
        return escrita.jdbc().sql("SELECT count(*)::int FROM " + tabela).query(Integer.class).single();
    }

    @Test
    void ensaioMostraORelatorioENaoGravaNada() {
        MigracaoFisioViewer.Resultado r = new MigracaoFisioViewer(escrita, usuarios).migrar(arquivo, true);
        assertThat(r.gravou()).isFalse();
        assertThat(r.relatorio()).anyMatch(l -> l.startsWith("Conferência"));
        assertThat(r.senhas()).containsOnlyKeys("coord.fisio", "func.fisio", "func.ci");
        assertThat(contar("atendimento.paciente")).isZero();
        assertThat(contar("public.usuario")).isZero();
        assertThat(contar("atendimento.diagnostico")).isZero();
    }

    @Test
    void migracaoCopiaTudoPorSetorECriaContasComSenhaProvisoria() {
        MigracaoFisioViewer.Resultado r = new MigracaoFisioViewer(escrita, usuarios).migrar(arquivo, false);
        assertThat(r.gravou()).isTrue();
        assertThat(contar("atendimento.paciente")).isEqualTo(2);
        assertThat(contar("atendimento.encaminhamento")).isEqualTo(2);
        assertThat(contar("atendimento.tratamento")).isEqualTo(2);
        assertThat(contar("atendimento.evento")).isEqualTo(2);
        assertThat(contar("atendimento.atendimento")).isEqualTo(1);
        assertThat(contar("atendimento.retrato_fila")).isEqualTo(1);
        // o mesmo CPF em setores diferentes continua valendo; cada paciente no setor certo
        assertThat(escrita.jdbc().sql("SELECT s.slug FROM atendimento.paciente p JOIN atendimento.setor s ON s.id = p.setor_id "
                + "WHERE p.nome = 'Pedro Menor'").query(String.class).single()).isEqualTo("ci");
        // horário da agenda não se desloca; datas e acentos preservados
        assertThat(escrita.jdbc().sql("SELECT inicio::text FROM atendimento.atendimento").query(String.class).single())
                .isEqualTo("2026-12-11 10:00:00");
        assertThat(escrita.jdbc().sql("SELECT nome_norm FROM atendimento.paciente WHERE importado = FALSE").query(String.class)
                .single()).doesNotContain("Ç").doesNotContain("Ã").contains("JOSE");
        // autor do administrador antigo (sem conta) fica vazio; o da coordenação é a conta nova
        assertThat(escrita.jdbc().sql("SELECT atualizado_por_id IS NULL FROM atendimento.paciente WHERE importado = FALSE")
                .query(Boolean.class).single()).isTrue();
        assertThat(escrita.jdbc().sql("SELECT criado_por_id IS NOT NULL FROM atendimento.paciente WHERE importado = FALSE")
                .query(Boolean.class).single()).isTrue();
        // contas: login em minúsculas, senha provisória que entra, troca obrigatória, perfil e setor, inativo respeitado
        assertThat(usuarios.entrar("coord.fisio", r.senhas().get("coord.fisio")).nome()).isEqualTo("Ana Souza");
        assertThat(escrita.jdbc().sql("SELECT p.perfil || '/' || s.slug || '/' || p.deve_trocar_senha FROM atendimento.perfil_usuario p "
                + "JOIN public.usuario u ON u.id = p.usuario_id JOIN atendimento.setor s ON s.id = p.setor_id WHERE u.login = 'coord.fisio'")
                .query(String.class).single()).isEqualTo("COORDENACAO/fisioterapia/true");
        assertThat(escrita.jdbc().sql("SELECT ativo FROM public.usuario WHERE login = 'func.fisio'").query(Integer.class).single())
                .isZero();
        assertThat(contar("atendimento.agenda_oculta")).isEqualTo(1);
        assertThat(contar("public.usuario")).isEqualTo(3); // o administrador antigo não vira conta
    }

    @Test
    void bancoQueJaTemPacientesRecusaERepetirNaoDuplica() {
        new MigracaoFisioViewer(escrita, usuarios).migrar(arquivo, false);
        assertThatThrownBy(() -> new MigracaoFisioViewer(escrita, usuarios).migrar(arquivo, false))
                .isInstanceOf(MigracaoFisioViewer.Recusa.class).hasMessageContaining("banco vazio");
        assertThat(contar("atendimento.paciente")).isEqualTo(2);
    }

    @Test
    void loginQueJaExisteNoPennaDesfazTudo() {
        usuarios.criar("func.ci", "Outra Pessoa", "senha-qualquer-1", "digitador", "APAC", "teste");
        assertThatThrownBy(() -> new MigracaoFisioViewer(escrita, usuarios).migrar(arquivo, false))
                .isInstanceOf(MigracaoFisioViewer.Recusa.class).hasMessageContaining("func.ci");
        assertThat(contar("atendimento.paciente")).isZero();
        assertThat(contar("atendimento.tipo_tratamento")).isZero();
        assertThat(contar("public.usuario")).isEqualTo(1);
    }

    @Test
    void migracaoCopiaOsAnexosValidosEAvisaDosOutros() throws IOException {
        Path media = pasta.resolve("media");
        Files.createDirectories(media.resolve("encaminhamentos/2026/12"));
        Files.writeString(media.resolve("encaminhamentos/2026/12/guia.pdf"), "%PDF-1.4 teste", StandardCharsets.UTF_8);
        Files.writeString(pasta.resolve("fora.pdf"), "%PDF-1.4 de fora da pasta", StandardCharsets.UTF_8);
        Path destino = pasta.resolve("anexos");
        MigracaoFisioViewer.Resultado ensaio = new MigracaoFisioViewer(escrita, usuarios).comAnexos(media, destino).migrar(arquivo, true);
        assertThat(ensaio.relatorio()).anyMatch(l -> l.startsWith("Anexos: 1 de 2 estão prontos"));
        assertThat(destino).doesNotExist();
        MigracaoFisioViewer.Resultado r = new MigracaoFisioViewer(escrita, usuarios).comAnexos(media, destino).migrar(arquivo, false);
        assertThat(r.relatorio()).anyMatch(l -> l.startsWith("Anexos: 1 de 2 copiados.") && l.contains("../fora.pdf"));
        assertThat(escrita.jdbc().sql("SELECT arquivo FROM atendimento.encaminhamento WHERE arquivo <> ''").query(String.class).list())
                .singleElement().asString().endsWith(".pdf");
        try (var copiados = Files.list(destino)) {
            assertThat(copiados.count()).isEqualTo(1);
        }
    }

    @Test
    void arquivoQueNaoEDoFisioViewerERecusado() throws IOException {
        Files.writeString(arquivo, "{\"formato\":\"outro\"}", StandardCharsets.UTF_8);
        assertThatThrownBy(() -> new MigracaoFisioViewer(escrita, usuarios).migrar(arquivo, true))
                .isInstanceOf(MigracaoFisioViewer.Recusa.class).hasMessageContaining("fisioviewer-1");
    }
}
