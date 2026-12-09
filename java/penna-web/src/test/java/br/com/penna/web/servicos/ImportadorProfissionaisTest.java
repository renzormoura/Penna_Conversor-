package br.com.penna.web.servicos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import br.com.penna.web.dados.PostgresDeTeste;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Importação dos profissionais (os testes de {@code tests_ficha/test_importador_profissionais.py}); tudo inventado. */
class ImportadorProfissionaisTest {

    private static final LocalDateTime AGORA = LocalDateTime.of(2026, 12, 9, 10, 0, 0);
    private static final List<String> CABECALHO = List.of("Cnes_Executante", "Nome_Profissional", "Cbo", "Cns_Executante",
            "Equipe", "Equipe_Area", "Medico_Cns", "Medico_Cpf", "Medico_Nome");

    @TempDir
    Path pasta;
    Escrita escrita;
    Profissionais profissionais;
    ImportadorProfissionais importador;
    String cnsA;
    String cnsB;
    String cpfA;

    @BeforeEach
    void abrir() {
        escrita = new Escrita(PostgresDeTeste.novoBanco());
        profissionais = new Profissionais(escrita, () -> AGORA);
        importador = new ImportadorProfissionais(escrita, profissionais, () -> AGORA);
        cnsA = Amostras.cnsProvisorio(String.format("7%013d", 10));
        cnsB = Amostras.cnsProvisorio(String.format("7%013d", 20));
        cpfA = Amostras.cpfComDigitos("111111112");
    }

    /** Uma linha da planilha; {@code mudancas} em pares chave/valor (o médico solicitante é, por padrão, o executante). */
    private static List<Object> linha(String... mudancas) {
        Map<String, String> v = new HashMap<>(Map.of("nome", "DRA FICTICIA UM", "cbo", "225265", "cns", "",
                "cnes", "1234567", "equipe", "", "area", "", "med_cpf", ""));
        for (int i = 0; i < mudancas.length; i += 2) {
            v.put(mudancas[i], mudancas[i + 1]);
        }
        return List.of(v.get("cnes"), v.get("nome"), v.get("cbo"), v.get("cns"), v.get("equipe"), v.get("area"),
                v.getOrDefault("med_cns", v.get("cns")), v.get("med_cpf"), v.getOrDefault("med_nome", v.get("nome")));
    }

    private static void escrever(Sheet aba, int numero, List<String> valores) {
        Row r = aba.createRow(numero);
        for (int c = 0; c < valores.size(); c++) {
            r.createCell(c).setCellValue(valores.get(c));
        }
    }

    private Path excel(List<List<Object>> linhas, String aba, List<String> cabecalho, String nome) throws IOException {
        Path caminho = pasta.resolve(nome);
        try (XSSFWorkbook wb = new XSSFWorkbook(); OutputStream saida = Files.newOutputStream(caminho)) {
            escrever(wb.createSheet("outra"), 0, List.of("X", "Y"));
            Sheet ws = wb.createSheet(aba);
            escrever(ws, 0, cabecalho);
            for (int i = 0; i < linhas.size(); i++) {
                escrever(ws, i + 1, linhas.get(i).stream().map(Object::toString).toList());
            }
            wb.write(saida);
        }
        return caminho;
    }

    @SafeVarargs
    private Path excel(List<Object>... linhas) throws IOException {
        return excel(List.of(linhas), "base", CABECALHO, "planilha.xlsx");
    }

    private ImportadorProfissionais.Relatorio importar(Path caminho) throws IOException {
        return importador.importar(caminho, "importacao", null, false);
    }

    @Test
    void reconheceAPlanilha() throws IOException {
        assertThat(ImportadorProfissionais.temProfissionais(excel(linha()))).isTrue();
        assertThat(ImportadorProfissionais.temProfissionais(excel(List.of(linha()), "base",
                Collections.nCopies(9, "A"), "b.xlsx"))).isFalse();
        assertThat(ImportadorProfissionais.temProfissionais(Files.writeString(pasta.resolve("lixo.xlsx"), "nada")))
                .isFalse();
    }

    @Test
    void importaEUneAsLinhasRepetidas() throws IOException {
        ImportadorProfissionais.Relatorio r = importar(excel(
                linha("cns", cnsA, "equipe", "0001234567", "area", "1234"), linha("cns", cnsA),
                linha("nome", "DR FICTICIO DOIS", "cbo", "225125", "cns", cnsB)));
        assertThat(new int[] {r.linhas, r.novos, r.repetidosUnidos}).containsExactly(3, 2, 1);
        List<Map<String, Object>> lista = profissionais.listar(true);
        assertThat(lista).extracting(p -> p.get("nome")).containsExactly("DR FICTICIO DOIS", "DRA FICTICIA UM");
        assertThat(lista.get(1)).containsEntry("cbo", "225265").containsEntry("cns", cnsA)
                .containsEntry("cnes", "1234567").containsEntry("equipe", "0001234567").containsEntry("area", "1234")
                .containsEntry("ativo", 1);
    }

    @Test
    void cpfSoVemDoProprioMedico() throws IOException {
        importar(excel(linha("cns", cnsA, "med_cpf", cpfA)));
        assertThat(profissionais.listar(true).get(0)).containsEntry("cpf", cpfA);
    }

    @Test
    void semCboOuSemNomeNaoEntra() throws IOException {
        ImportadorProfissionais.Relatorio r = importar(excel(linha("cbo", ""), linha("cbo", "2252"),
                linha("nome", "", "cns", cnsA)));
        assertThat(new int[] {r.novos, r.semCbo, r.semNome}).containsExactly(0, 2, 1);
        assertThat(profissionais.listar(false)).isEmpty();
    }

    @Test
    void cnsECpfInvalidosSaoRemovidosEContados() throws IOException {
        ImportadorProfissionais.Relatorio r = importar(excel(linha("cns", "123456789012345", "med_cns", "123456789012345",
                "med_cpf", "12345678900")));
        assertThat(new int[] {r.novos, r.cnsInvalidoRemovido}).containsExactly(1, 1);
        assertThat(profissionais.listar(true).get(0)).containsEntry("cns", "");
    }

    @Test
    void cpfInvalidoDoProprioMedicoEContado() throws IOException {
        ImportadorProfissionais.Relatorio r = importar(excel(linha("cns", cnsA, "med_cpf", "12345678900")));
        assertThat(new int[] {r.novos, r.cpfInvalidoRemovido}).containsExactly(1, 1);
        assertThat(profissionais.listar(true).get(0)).containsEntry("cpf", "");
    }

    @Test
    void medicoSolicitanteDiferenteEContadoENaoEntra() throws IOException {
        ImportadorProfissionais.Relatorio r = importar(excel(linha("cns", cnsA, "med_cns", cnsB, "med_nome",
                "OUTRO MEDICO")));
        assertThat(new int[] {r.novos, r.solicitantesDiferentes}).containsExactly(1, 1);
        assertThat(profissionais.listar(true)).hasSize(1);
    }

    @Test
    void repetirNaoDuplicaENaoApagaNemReativa() throws IOException {
        Path caminho = excel(linha("cns", cnsA), linha("nome", "SEM CNS", "cbo", "225125"));
        importar(caminho);
        Map<String, Object> primeiro = profissionais.listar(true).get(0);
        int id = (Integer) primeiro.get("id");
        profissionais.definirAtivo(id, false, "adm");
        escrita.jdbc().sql("UPDATE profissional SET equipe = 'MANUAL' WHERE id = ?").param(id).update();
        ImportadorProfissionais.Relatorio r = importar(caminho);
        assertThat(new int[] {r.novos, r.atualizados}).containsExactly(0, 2);
        List<Map<String, Object>> todos = profissionais.listar(false);
        assertThat(todos).hasSize(2);
        Map<String, Object> igual = todos.stream().filter(p -> p.get("id").equals(id)).findFirst().orElseThrow();
        assertThat(igual).containsEntry("ativo", 0).containsEntry("equipe", "MANUAL");
    }

    @Test
    void previaNaoGrava() throws IOException {
        Path caminho = excel(linha("cns", cnsA));
        ImportadorProfissionais.Relatorio previa = importador.importar(caminho, "importacao", null, true);
        assertThat(previa.previa).isTrue();
        assertThat(previa.novos).isEqualTo(1);
        assertThat(profissionais.listar(false)).isEmpty();
        assertThat(escrita.jdbc().sql("SELECT COUNT(*) FROM auditoria WHERE acao = 'importar_profissionais'")
                .query(Long.class).single()).isZero();
        importar(caminho);
        assertThat(importador.importar(caminho, "importacao", null, true).atualizados).isEqualTo(1);
    }

    @Test
    void abaComOutroNome() throws IOException {
        ImportadorProfissionais.Relatorio r = importar(excel(List.of(linha("cns", cnsA)), "Janeiro", CABECALHO,
                "janeiro.xlsx"));
        assertThat(r.novos).isEqualTo(1);
    }

    @Test
    void planilhaSemAsColunasDaErroClaro() throws IOException {
        Path sem = excel(List.of(linha()), "base", Collections.nCopies(9, "A"), "sem.xlsx");
        assertThatThrownBy(() -> importar(sem)).isInstanceOf(ErroProfissional.class).hasMessageContaining("colunas");
    }

    @Test
    void relatorioDaAuditoriaSoTemNumeros() throws IOException {
        importar(excel(linha("cns", cnsA)));
        Map<String, Object> ultimo = Auditoria.ultimos(escrita.jdbc(), 1, "importacao").get(0);
        assertThat(ultimo).containsEntry("acao", "importar_profissionais");
        assertThat(ultimo.toString()).doesNotContain("FICTICIA");
    }
}
