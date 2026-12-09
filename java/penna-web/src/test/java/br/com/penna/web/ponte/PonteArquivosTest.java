package br.com.penna.web.ponte;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.com.penna.web.servicos.AcessoRecusado;
import br.com.penna.web.servicos.ErroUsuario;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/**
 * Envio e download de arquivos da ponte do navegador ({@code ficha/web/ponte_web.py} e {@code test_web.py}): o
 * servidor só lê o que recebeu nesta sessão, só entrega o que gerou nesta sessão e nunca usa um caminho da página.
 * Dados inventados.
 */
class PonteArquivosTest extends BasePonte {

    private Path pastaDa(PonteWeb p) throws IOException {
        try (Stream<Path> s = Files.list(temp.resolve("sessoes"))) {
            return s.filter(d -> Files.isDirectory(d.resolve("enviados"))).findFirst().orElseThrow();
        }
    }

    // ---------------------------------------------------------------- nome seguro e código

    @Test
    void nomeSeguroComoOPython() {
        assertThat(PonteWeb.nomeSeguro("../../etc/passwd", "arquivo")).isEqualTo("passwd");
        assertThat(PonteWeb.nomeSeguro("..", "arquivo")).isEqualTo("arquivo");
        assertThat(PonteWeb.nomeSeguro("../..", "arquivo")).isEqualTo("arquivo");
        assertThat(PonteWeb.nomeSeguro("", "arquivo")).isEqualTo("arquivo");
        assertThat(PonteWeb.nomeSeguro(null, "arquivo.txt")).isEqualTo("arquivo.txt");
        assertThat(PonteWeb.nomeSeguro("pasta/", "arquivo")).isEqualTo("pasta");
        assertThat(PonteWeb.nomeSeguro("a/.", "arquivo")).isEqualTo("a");
        assertThat(PonteWeb.nomeSeguro("C:\\Users\\x\\planilha.xlsx", "arquivo")).isEqualTo("C_Users_x_planilha.xlsx");
        assertThat(PonteWeb.nomeSeguro(" .APAC OCI - 202606.txt. ", "arquivo")).isEqualTo("APAC OCI - 202606.txt");
        assertThat(PonteWeb.nomeSeguro("ação;rm -rf *|x<>.xlsx", "arquivo")).isEqualTo("ação_rm -rf _x_.xlsx");
        assertThat(PonteWeb.nomeSeguro("nul\u0000l.txt", "arquivo")).isEqualTo("nul_l.txt");
        assertThat(PonteWeb.nomeSeguro("x".repeat(300), "arquivo")).hasSize(120);
    }

    @Test
    void codigoAleatorioComoOTokenUrlsafe() {
        String a = PonteWeb.codigoAleatorio(12);
        assertThat(a).hasSize(16).matches("[A-Za-z0-9_-]+");
        assertThat(PonteWeb.codigoAleatorio(16)).hasSize(22);
        assertThat(PonteWeb.codigoAleatorio(12)).isNotEqualTo(a);
    }

    // ---------------------------------------------------------------- receber

    @Test
    void receberExigeLogin() {
        PonteWeb p = novaPonte("anonima", false);
        assertThatThrownBy(() -> p.receber("x.txt", new ByteArrayInputStream(new byte[] {1}), 10))
                .isInstanceOf(AcessoRecusado.class).hasMessage("Entre com o seu login primeiro.");
    }

    @Test
    void receberGuardaNaPastaDaSessaoComONomeSeguro() throws IOException {
        PonteWeb p = entrar("ceci");
        Map<String, Object> r = p.receber("../../segredo.txt", new ByteArrayInputStream("abc".getBytes(
                StandardCharsets.UTF_8)), 1024);
        assertThat(r).containsEntry("nome", "segredo.txt").containsEntry("tamanho", 3L);
        String codigo = (String) r.get("codigo");
        Path guardado = pastaDa(p).resolve("enviados").resolve(codigo).resolve("segredo.txt");
        assertThat(guardado).hasContent("abc");
    }

    @Test
    void arquivoGrandeDemaisEApagado() throws IOException {
        PonteWeb p = entrar("ceci");
        byte[] grande = new byte[3 * 1024 * 1024 + 10];
        InputStream origem = new ByteArrayInputStream(grande);
        assertThatThrownBy(() -> p.receber("grande.txt", origem, 2L * 1024 * 1024)).isInstanceOf(ErroUsuario.class)
                .hasMessage("Arquivo grande demais (o limite é 2 MB).");
        try (Stream<Path> s = Files.list(pastaDa(p).resolve("enviados"))) {
            assertThat(s).isEmpty();
        }
    }

    // ---------------------------------------------------------------- só os envios desta sessão

    private String listaDeNumeros(PonteWeb p, String mes, int de, int ate) throws IOException {
        List<String> numeros = new ArrayList<>();
        for (int s = de; s <= ate; s++) {
            numeros.add(numero("7", s, mes));
        }
        return enviar(p, "APAC OCI - " + mes + ".txt", textoDaSecretaria("APAC OCI", mes, numeros));
    }

    @Test
    void numerosPeloCodigoDoEnvio() throws IOException {
        PonteWeb p = entrar("ceci");
        String codigo = listaDeNumeros(p, "202607", 501, 510);
        List<Object> itens = List.of(Map.of("caminho", codigo));
        List<Map<String, Object>> previa = pegar(chamar(p, "numeros_previa", itens), "previa");
        assertThat(previa).singleElement().satisfies(a -> assertThat(a).containsEntry("novos", 10)
                .containsEntry("importavel", true));
        assertThat(chamar(p, "numeros_importar", itens)).containsEntry("ok", true);
        Map<String, Object> baixado = chamar(p, "numeros_baixar", "202607", "sobras");
        assertThat(baixado).containsEntry("ok", true).containsEntry("total", 10)
                .containsEntry("arquivo", "numeros_sobras_202607.txt");
        String url = (String) baixado.get("url");
        Path arquivo = p.arquivoGerado(url.split("/")[3]).orElseThrow();
        assertThat(Files.readAllLines(arquivo)).hasSize(10).startsWith(numero("7", 501, "202607"));
        assertThat(chamar(p, "numeros_baixar", "202607", "../x")).containsEntry("ok", false);
    }

    @Test
    void codigoInventadoOuDeOutraSessaoNaoEEncontrado() throws IOException {
        PonteWeb ceci = entrar("ceci");
        PonteWeb adm = entrar("adm");
        String codigoDaCeci = listaDeNumeros(ceci, "202607", 501, 505);
        for (Object codigo : new Object[] {"../../etc/passwd", codigoDaCeci, "", null, 7}) {
            List<Object> itens = new ArrayList<>();
            java.util.Map<String, Object> item = new java.util.HashMap<>();
            item.put("caminho", codigo);
            itens.add(item);
            assertThat(chamar(adm, "numeros_previa", itens)).as(String.valueOf(codigo)).containsEntry("erro",
                    "O arquivo não foi encontrado no servidor. Envie de novo.");
        }
        assertThat(chamar(adm, "importar_excel", "/etc/passwd")).containsEntry("erro",
                "O arquivo não foi encontrado no servidor. Envie de novo.");
        assertThat(chamar(adm, "conversor_planilha", Path.of(temp.toString(), "x.xlsx").toString()))
                .containsEntry("ok", false);
    }

    @Test
    void downloadSoDoQueFoiGeradoNaSessao() throws IOException {
        PonteWeb adm = entrar("adm");
        PonteWeb ceci = entrar("ceci");
        chamar(adm, "salvar_paciente", paciente("PESSOA EXPORTADA"));
        Map<String, Object> r = chamar(adm, "exportar_pacientes_excel");
        assertThat(r).containsEntry("ok", true).containsEntry("total", 1)
                .containsEntry("arquivo", "Pacientes_20260620_1000.xlsx");
        String codigo = ((String) r.get("url")).split("/")[3];
        Path arquivo = adm.arquivoGerado(codigo).orElseThrow();
        assertThat(ceci.arquivoGerado(codigo)).isEmpty();
        assertThat(adm.arquivoGerado("../../etc/passwd")).isEmpty();
        assertThat(adm.arquivoGerado(null)).isEmpty();
        try (InputStream in = Files.newInputStream(arquivo); Workbook livro = new XSSFWorkbook(in)) {
            Sheet folha = livro.getSheetAt(0);
            List<String> cabecalho = new ArrayList<>();
            folha.getRow(0).forEach(c -> cabecalho.add(c.getStringCellValue()));
            assertThat(cabecalho).contains("nome", "cpf").doesNotContain("nome_norm", "mae_norm");
            int coluna = cabecalho.indexOf("nome");
            assertThat(new DataFormatter().formatCellValue(folha.getRow(1).getCell(coluna)))
                    .isEqualTo("PESSOA EXPORTADA");
        }
        List<Map<String, Object>> eventos = pegar(chamar(adm, "auditoria"), "eventos");
        assertThat(eventos.get(0)).containsEntry("acao", "exportar").containsEntry("entidade_id", "todos");
    }

    @Test
    void encerrarApagaAPastaDaSessao() throws IOException {
        PonteWeb p = entrar("ceci");
        listaDeNumeros(p, "202607", 501, 502);
        Path pasta = pastaDa(p);
        assertThat(pasta).exists();
        p.encerrar();
        assertThat(pasta).doesNotExist();
        p.encerrar();
    }

    @Test
    void importarHistoricoEProfissionaisPeloEnvio() throws IOException {
        PonteWeb adm = entrar("adm");
        Path excel = temp.resolve("historico.xlsx");
        try (Workbook livro = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(excel)) {
            Sheet folha = livro.createSheet("Planilha");
            String[][] linhas = {{"Cpf_Paciente", "Nome_Paciente", "Nome_Da_Mae", "Data_Nascimento", "Sexo",
                "Competencia"}, {cpf("300000001"), "IMPORTADA TESTE", "MAE INVENTADA", "15031990", "F", "202601"}};
            for (int i = 0; i < linhas.length; i++) {
                Row row = folha.createRow(i);
                for (int c = 0; c < linhas[i].length; c++) {
                    row.createCell(c).setCellValue(linhas[i][c]);
                }
            }
            livro.write(out);
        }
        String codigo = enviar(adm, "historico.xlsx", Files.readAllBytes(excel));
        Map<String, Object> r = chamar(adm, "importar_excel", codigo);
        assertThat(r).containsEntry("ok", true).containsEntry("arquivo", "historico.xlsx");
        assertThat(this.<Map<String, Object>>pegar(r, "relatorio")).containsEntry("pacientes_novos", 1);
        assertThat(chamar(adm, "importar_profissionais", codigo, true)).containsEntry("ok", false).containsEntry("erro",
                "Não achei as colunas dos profissionais (Nome_Profissional, Cns_Executante e Cbo).");
    }

    @Test
    void oQueNaoExisteNoServidor() {
        PonteWeb adm = entrar("adm");
        assertThat(chamar(adm, "backup")).containsEntry("ok", false).containsEntry("erro",
                "No servidor, a cópia de segurança do banco é feita com o pg_dump (veja docs/PENNA_WEB.md).");
        assertThat(chamar(adm, "numeros_escolher")).containsEntry("ok", false).containsEntry("erro",
                "No navegador, escolha os arquivos pela própria página.");
    }
}
