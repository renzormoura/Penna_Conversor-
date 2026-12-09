package br.com.penna.web.servicos;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Texto;
import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.FormulaError;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;

/**
 * Importa a aba "BANCO DE DADOS" do Excel da Secretaria (o cadastro antigo de pacientes) para o banco
 * ({@code ficha/servicos/importador_banco.py}).
 *
 * <p>Diferente do Excel de histórico do Conversor ({@link Importador}), aqui o nascimento vem em três colunas (DIA, MÊS,
 * ANO), {@code LOGRADOURO} é o tipo de via (081 = rua) e {@code ENDEREÇO} é o nome da rua. Linhas <b>sem CPF entram</b>
 * (por decisão do responsável): a pessoa é reconhecida pelo CPF, depois pelo CNS e, por fim, por nome + mãe + nascimento
 * (iguais), então a importação pode ser repetida sem duplicar ninguém. Há uma <b>prévia</b> que só conta, sem gravar. O
 * relatório traz só números.
 */
public final class ImportadorBanco {

    static final String ABA = "BANCO DE DADOS";
    static final String ABA_MUNICIPIOS = "CEP IBGE CIDADE";
    private static final int LOTE = 500;

    /** Campo do banco, cabeçalhos aceitos (já sem acento e em maiúsculas). */
    private static final Map<String, String[]> COLUNAS = new LinkedHashMap<>();
    private static final String[] OBRIGATORIAS = {"nome", "cns", "dia", "mes", "ano"};

    static {
        COLUNAS.put("cns", new String[] {"CNS"});
        COLUNAS.put("nome", new String[] {"NOME DO PACIENTE", "NOME"});
        COLUNAS.put("mae", new String[] {"NOME DA MAE", "MAE"});
        COLUNAS.put("dia", new String[] {"DIA"});
        COLUNAS.put("mes", new String[] {"MES"});
        COLUNAS.put("ano", new String[] {"ANO"});
        COLUNAS.put("sexo", new String[] {"SEXO"});
        COLUNAS.put("raca", new String[] {"COR", "RACA", "RACA/COR"});
        COLUNAS.put("prontuario", new String[] {"PRONTUARIO"});
        COLUNAS.put("cpf", new String[] {"CPF"});
        COLUNAS.put("cod_logradouro", new String[] {"LOGRADOURO"});
        COLUNAS.put("logradouro", new String[] {"ENDERECO", "RUA"});
        COLUNAS.put("numero", new String[] {"NUMERO"});
        COLUNAS.put("bairro", new String[] {"BAIRRO"});
        COLUNAS.put("municipio_nome", new String[] {"CIDADE", "MUNICIPIO"});
        COLUNAS.put("cep", new String[] {"CEP"});
        COLUNAS.put("telefone", new String[] {"TELEFONE", "FONE"});
    }

    /** Só números: o que entraria ou entrou e a qualidade dos dados. */
    public static final class Relatorio {
        public final boolean banco = true;
        public final boolean previa;
        public int linhas;
        public int pacientesNovos;
        public int pacientesAtualizados;
        public int repetidosUnidos;
        public int comCpf;
        public int semCpf;
        public int semCpfNemCns;
        public int cpfInvalido;
        public int cnsInvalidoRemovido;
        public int dataInvalida;
        public int cepInvalidoRemovido;
        public int semMae;
        public int semMunicipioIbge;
        /** Linhas do Excel sem CPF e sem CNS (cabeçalho = linha 1). */
        public final List<Integer> linhasAtencao = new ArrayList<>();

        Relatorio(boolean previa) {
            this.previa = previa;
        }

        /** {@code como_dict}: os contadores, as 200 primeiras linhas de atenção e o total delas. */
        public Map<String, Object> comoMapa() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("banco", banco);
            m.put("previa", previa);
            m.put("linhas", linhas);
            m.put("pacientes_novos", pacientesNovos);
            m.put("pacientes_atualizados", pacientesAtualizados);
            m.put("repetidos_unidos", repetidosUnidos);
            m.put("com_cpf", comCpf);
            m.put("sem_cpf", semCpf);
            m.put("sem_cpf_nem_cns", semCpfNemCns);
            m.put("cpf_invalido", cpfInvalido);
            m.put("cns_invalido_removido", cnsInvalidoRemovido);
            m.put("data_invalida", dataInvalida);
            m.put("cep_invalido_removido", cepInvalidoRemovido);
            m.put("sem_mae", semMae);
            m.put("sem_municipio_ibge", semMunicipioIbge);
            m.put("linhas_atencao", new ArrayList<>(linhasAtencao.subList(0, Math.min(200, linhasAtencao.size()))));
            m.put("total_atencao", linhasAtencao.size());
            return m;
        }
    }

    private final Escrita escrita;
    private final Pacientes pacientes;
    private final Supplier<LocalDateTime> relogio;

    public ImportadorBanco(Escrita escrita, Pacientes pacientes, Supplier<LocalDateTime> relogio) {
        this.escrita = escrita;
        this.pacientes = pacientes;
        this.relogio = relogio;
    }

    // ------------------------------------------------------------------ leitura do Excel (compartilhada)

    /** {@code _chave_coluna}: o cabeçalho sem acento, em maiúsculas e com espaços únicos. */
    static String chaveColuna(Object titulo) {
        String s = titulo == null ? "" : Texto.comoPython(titulo);
        return espacosUnicos(Normalizacao.semAcento(s).toUpperCase(Locale.ROOT));
    }

    /** O {@code " ".join(s.split())} do Python. */
    private static String espacosUnicos(String s) {
        StringBuilder sb = new StringBuilder();
        boolean pendente = false;
        for (int c : s.codePoints().toArray()) {
            if (Texto.espacoPython(c)) {
                pendente = sb.length() > 0;
            } else {
                if (pendente) {
                    sb.append(' ');
                    pendente = false;
                }
                sb.appendCodePoint(c);
            }
        }
        return sb.toString();
    }

    /** {@code _texto}: a célula como texto limpo (tira tabulação e quebra de linha que vêm de colagens). */
    static String texto(Object valor) {
        if (valor == null) {
            return "";
        }
        Object v = valor;
        if (v instanceof Double d && !d.isNaN() && !d.isInfinite() && d == Math.rint(d)) {
            v = new BigDecimal(d).toBigInteger();
        }
        return espacosUnicos(Texto.comoPython(v));
    }

    /** O valor da célula como o {@code openpyxl} com {@code data_only=True}: número inteiro vira inteiro. */
    static Object valor(Cell celula) {
        if (celula == null) {
            return null;
        }
        CellType tipo = celula.getCellType() == CellType.FORMULA ? celula.getCachedFormulaResultType()
                : celula.getCellType();
        return switch (tipo) {
            case NUMERIC -> {
                if (DateUtil.isCellDateFormatted(celula)) {
                    yield celula.getLocalDateTimeCellValue();
                }
                double d = celula.getNumericCellValue();
                yield d == Math.rint(d) && Math.abs(d) < 1e15 ? (Object) (long) d : (Object) d;
            }
            case STRING -> celula.getStringCellValue();
            case BOOLEAN -> celula.getBooleanCellValue();
            case ERROR -> FormulaError.forInt(celula.getErrorCellValue()).getString();
            default -> null;
        };
    }

    /** A célula de índice {@code i} (0 = coluna A) da linha, ou {@code null} se não existir. */
    static Object celula(Row linha, int i) {
        return linha == null || i < 0 ? null : valor(linha.getCell(i));
    }

    /** Os valores da linha de índice {@code i} (0 = primeira), até a última célula preenchida. */
    static List<Object> valoresDaLinha(Sheet aba, int i) {
        Row linha = aba.getRow(i);
        List<Object> r = new ArrayList<>();
        if (linha != null) {
            for (int c = 0; c < linha.getLastCellNum(); c++) {
                r.add(valor(linha.getCell(c)));
            }
        }
        return r;
    }

    /** {@code _abrir_aba}: a pasta de trabalho só para leitura. */
    static Workbook abrirPasta(Path caminho) throws IOException {
        return WorkbookFactory.create(caminho.toFile(), null, true);
    }

    /** A aba cujo nome (sem acento, maiúsculo) é o pedido, ou {@code null}. */
    static Sheet acharAba(Workbook pasta, String nome) {
        String chave = chaveColuna(nome);
        for (Sheet aba : pasta) {
            if (chaveColuna(aba.getSheetName()).equals(chave)) {
                return aba;
            }
        }
        return null;
    }

    /** Tem a aba "BANCO DE DADOS" com as colunas esperadas? */
    public static boolean ehBancoDeDados(Path caminho) {
        try (Workbook pasta = abrirPasta(caminho)) {
            Sheet aba = acharAba(pasta, ABA);
            if (aba == null) {
                return false;
            }
            Set<String> titulos = new HashSet<>();
            valoresDaLinha(aba, 0).forEach(c -> titulos.add(chaveColuna(c)));
            for (String campo : OBRIGATORIAS) {
                boolean achou = false;
                for (String n : COLUNAS.get(campo)) {
                    achou |= titulos.contains(n);
                }
                if (!achou) {
                    return false;
                }
            }
            return true;
        } catch (IOException | RuntimeException e) {  // permitido: IllegalCatch - arquivo ilegível: o erro aparece na importação
            return false;
        }
    }

    private record Linha(int numero, Map<String, String> dados) {
    }

    private static List<Linha> lerLinhas(Sheet aba) {
        List<String> cab = valoresDaLinha(aba, 0).stream().map(ImportadorBanco::chaveColuna).toList();
        Map<String, Integer> indice = new LinkedHashMap<>();
        COLUNAS.forEach((campo, nomes) -> {
            int achado = -1;
            for (String n : nomes) {
                if (cab.contains(n)) {
                    achado = cab.indexOf(n);
                    break;
                }
            }
            indice.put(campo, achado);
        });
        List<Linha> saida = new ArrayList<>();
        for (int i = 1; i <= aba.getLastRowNum(); i++) {
            Row linha = aba.getRow(i);
            boolean vazia = true;
            if (linha != null) {
                for (int c = 0; c < linha.getLastCellNum() && vazia; c++) {
                    vazia = texto(celula(linha, c)).isEmpty();
                }
            }
            if (vazia) {
                continue;
            }
            Map<String, String> dados = new LinkedHashMap<>();
            indice.forEach((campo, c) -> dados.put(campo, texto(celula(linha, c))));
            saida.add(new Linha(i + 1, dados));
        }
        return saida;
    }

    /** Nome do município, código IBGE de 6 dígitos, da aba de referência da própria planilha (vazio se não houver). */
    private static Map<String, String> tabelaMunicipios(Workbook pasta) {
        Sheet aba = acharAba(pasta, ABA_MUNICIPIOS);
        if (aba == null) {
            return Map.of();
        }
        List<String> cab = valoresDaLinha(aba, 0).stream().map(ImportadorBanco::chaveColuna).toList();
        int iNome = cab.indexOf("MUNICIPIO");
        if (iNome < 0) {
            return Map.of();
        }
        int iCod = -1;
        for (int i = iNome + 1; i < cab.size(); i++) {
            if (cab.get(i).startsWith("COD")) {
                iCod = i;
                break;
            }
        }
        if (iCod < 0) {
            return Map.of();
        }
        Map<String, List<String>> achados = new LinkedHashMap<>();
        for (int i = 1; i <= aba.getLastRowNum(); i++) {
            Row linha = aba.getRow(i);
            String nome = Normalizacao.normalizarNome(celula(linha, iNome));
            String cod = Normalizacao.soDigitos(celula(linha, iCod));
            if (!nome.isEmpty() && cod.codePointCount(0, cod.length()) >= 6) {
                achados.computeIfAbsent(nome, k -> new ArrayList<>()).add(cod.substring(0, cod.offsetByCodePoints(0, 6)));
            }
        }
        // nome repetido em vários estados: vale o do Rio de Janeiro (33), a região da Secretaria
        Map<String, String> r = new LinkedHashMap<>();
        achados.forEach((n, cods) -> r.put(n, cods.stream().filter(c -> c.startsWith("33")).findFirst()
                .orElse(cods.get(0))));
        return r;
    }

    // ------------------------------------------------------------------ conversão

    private static String nomeMunicipio(String texto) {
        String nome = ComoPython.upper(texto);
        for (String sufixo : new String[] {" - RJ", "-RJ", " / RJ", "/RJ"}) {
            if (nome.endsWith(sufixo)) {
                nome = nome.substring(0, nome.length() - sufixo.length());
            }
        }
        return espacosUnicos(nome);
    }

    private static String numero(String texto) {
        if (ComoPython.soDigitos(texto)) {
            String sem = ComoPython.tirarEsquerda(texto, '0');
            return sem.isEmpty() ? "S/N" : sem;
        }
        return texto;
    }

    private static String telefone(String texto) {
        return Normalizacao.soDigitos(texto.replace("\\", "/").split("/", -1)[0]);
    }

    private static String primeiro(String s) {
        return s.isEmpty() ? s : s.substring(0, s.offsetByCodePoints(0, 1));
    }

    private static String zfillSeHouver(String digitos, int largura) {
        return digitos.isEmpty() ? "" : ComoPython.zfill(digitos, largura);
    }

    /** Uma linha da aba no formato do cadastro, contando o que foi limpo. */
    private static Map<String, String> converter(Map<String, String> bruto, Relatorio relatorio,
            Map<String, String> municipios) {
        Map<String, String> d = new LinkedHashMap<>();
        Pacientes.CAMPOS.forEach(c -> d.put(c, ""));
        String cpf = Normalizacao.normalizarCpf(bruto.get("cpf"));
        if (!cpf.isEmpty() && !Normalizacao.cpfValido(cpf)) {
            relatorio.cpfInvalido++;
            cpf = "";
        }
        String cns = Normalizacao.normalizarCns(bruto.get("cns"));
        if (!cns.isEmpty() && !Normalizacao.cnsValido(cns)) {
            relatorio.cnsInvalidoRemovido++;
            cns = "";
        }
        String nascimento = "";
        if (!bruto.get("dia").isEmpty() || !bruto.get("mes").isEmpty() || !bruto.get("ano").isEmpty()) {
            String ano = Normalizacao.soDigitos(bruto.get("ano"));
            if (ano.codePointCount(0, ano.length()) == 4) {
                nascimento = Normalizacao.normalizarData(ano + ComoPython.zfill(Normalizacao.soDigitos(bruto.get("mes")), 2)
                        + ComoPython.zfill(Normalizacao.soDigitos(bruto.get("dia")), 2));
            }
            if (nascimento.isEmpty()) {
                relatorio.dataInvalida++;
            }
        }
        String cep = Normalizacao.normalizarCep(bruto.get("cep"));
        if (!cep.isEmpty() && !Normalizacao.cepValido(cep)) {
            relatorio.cepInvalidoRemovido++;
            cep = "";
        }
        String sexo = primeiro(ComoPython.upper(bruto.get("sexo")));
        String raca = zfillSeHouver(Normalizacao.soDigitos(bruto.get("raca")), 2);
        String municipio = nomeMunicipio(bruto.get("municipio_nome"));
        String nome = ComoPython.upper(bruto.get("nome"));
        d.put("cpf", cpf);
        d.put("cns", cns);
        d.put("nome", nome.isEmpty() ? "SEM NOME" : nome);
        d.put("mae", ComoPython.upper(bruto.get("mae")));
        d.put("nascimento", nascimento);
        d.put("sexo", sexo.equals("M") || sexo.equals("F") ? sexo : "");
        d.put("raca", raca);
        d.put("prontuario", bruto.get("prontuario"));
        d.put("cod_logradouro", zfillSeHouver(Normalizacao.soDigitos(bruto.get("cod_logradouro")), 3));
        d.put("logradouro", ComoPython.upper(bruto.get("logradouro")));
        d.put("numero", numero(bruto.get("numero")));
        d.put("bairro", ComoPython.upper(bruto.get("bairro")));
        d.put("municipio_nome", municipio);
        d.put("cep", cep);
        d.put("telefone", telefone(bruto.get("telefone")));
        d.put("municipio_ibge", municipios.getOrDefault(Normalizacao.normalizarNome(municipio), ""));
        if (d.get("mae").isEmpty()) {
            relatorio.semMae++;
        }
        return d;
    }

    /** A chave de quem é a pessoa: CPF, senão CNS, senão nome + mãe + nascimento. */
    private static List<String> chave(Map<String, String> d) {
        if (!d.get("cpf").isEmpty()) {
            return List.of("cpf", d.get("cpf"));
        }
        if (!d.get("cns").isEmpty()) {
            return List.of("cns", d.get("cns"));
        }
        return List.of("nome", Normalizacao.normalizarNome(d.get("nome")), Normalizacao.normalizarNome(d.get("mae")),
                d.get("nascimento"));
    }

    /** A linha mais abaixo vale, mas não apaga o que a de cima tinha preenchido. */
    private static Map<String, String> juntar(Map<String, String> antigo, Map<String, String> novo) {
        Map<String, String> r = new LinkedHashMap<>();
        novo.forEach((c, v) -> r.put(c, v.isEmpty() ? antigo.get(c) : v));
        return r;
    }

    private Optional<Map<String, Object>> existente(Map<String, String> d) {
        if (!d.get("cpf").isEmpty()) {
            Optional<Map<String, Object>> achado = pacientes.porCpf(d.get("cpf"));
            if (achado.isPresent()) {
                return achado;
            }
            if (!d.get("cns").isEmpty()) {     // a pessoa pode já estar cadastrada só com o CNS
                return idDe(escrita.jdbc().sql("SELECT id FROM paciente WHERE cns = ? AND cpf IS NULL ORDER BY id LIMIT 1")
                        .param(d.get("cns")).query().listOfRows());
            }
            return Optional.empty();
        }
        if (!d.get("cns").isEmpty()) {
            return pacientes.porCns(d.get("cns"));
        }
        return idDe(escrita.jdbc().sql("SELECT id FROM paciente WHERE nome_norm = ? AND mae_norm = ? AND nascimento = ? "
                + "AND cpf IS NULL ORDER BY id LIMIT 1").params(Normalizacao.normalizarNome(d.get("nome")),
                Normalizacao.normalizarNome(d.get("mae")), d.get("nascimento")).query().listOfRows());
    }

    private Optional<Map<String, Object>> idDe(List<Map<String, Object>> linhas) {
        return linhas.isEmpty() ? Optional.empty() : pacientes.obter((Integer) linhas.get(0).get("id"));
    }

    // ------------------------------------------------------------------ importação

    /**
     * Lê a aba e grava os pacientes (ou só conta, com {@code soPrevia}). Pode ser repetido: quem já existe é só
     * atualizado.
     */
    public Relatorio importar(Path caminho, String usuario, BiConsumer<String, String> progresso, boolean soPrevia)
            throws IOException {
        BiConsumer<String, String> avisar = progresso == null ? (titulo, detalhe) -> { } : progresso;
        String nomeArquivo = caminho.getFileName().toString();
        avisar.accept("Lendo o Excel…", nomeArquivo);
        Relatorio relatorio = new Relatorio(soPrevia);
        List<Linha> linhas;
        Map<String, String> municipios;
        try (Workbook pasta = abrirPasta(caminho)) {
            Sheet aba = acharAba(pasta, ABA);
            if (aba == null) {
                throw new IllegalArgumentException("Não achei a aba " + ABA + ".");
            }
            municipios = tabelaMunicipios(pasta);
            linhas = lerLinhas(aba);
        }
        relatorio.linhas = linhas.size();
        List<Map.Entry<Integer, Map<String, String>>> convertidas = new ArrayList<>();
        for (Linha l : linhas) {
            convertidas.add(Map.entry(l.numero(), converter(l.dados(), relatorio, municipios)));
        }
        // o mesmo CNS com e sem CPF em linhas diferentes é a mesma pessoa
        Map<String, List<String>> cnsDeQuemTemCpf = new LinkedHashMap<>();
        for (Map.Entry<Integer, Map<String, String>> e : convertidas) {
            Map<String, String> d = e.getValue();
            if (!d.get("cpf").isEmpty() && !d.get("cns").isEmpty()) {
                cnsDeQuemTemCpf.putIfAbsent(d.get("cns"), List.of("cpf", d.get("cpf")));
            }
        }
        Map<List<String>, Map<String, String>> escolhidos = new LinkedHashMap<>();
        for (Map.Entry<Integer, Map<String, String>> e : convertidas) {
            Map<String, String> d = e.getValue();
            List<String> chave = chave(d);
            if (chave.get(0).equals("cns") && cnsDeQuemTemCpf.containsKey(chave.get(1))) {
                chave = cnsDeQuemTemCpf.get(chave.get(1));
            }
            if (d.get("cpf").isEmpty() && d.get("cns").isEmpty()) {
                relatorio.semCpfNemCns++;
                relatorio.linhasAtencao.add(e.getKey());
            }
            if (escolhidos.containsKey(chave)) {
                relatorio.repetidosUnidos++;
                escolhidos.put(chave, juntar(escolhidos.get(chave), d));
            } else {
                escolhidos.put(chave, d);
            }
        }
        List<Map<String, String>> itens = new ArrayList<>(escolhidos.values());
        for (Map<String, String> d : itens) {
            relatorio.comCpf += d.get("cpf").isEmpty() ? 0 : 1;
            relatorio.semCpf += d.get("cpf").isEmpty() ? 1 : 0;
            relatorio.semMunicipioIbge += d.get("municipio_ibge").isEmpty() ? 1 : 0;
        }
        int total = itens.size();
        for (int inicio = 0; inicio < total; inicio += LOTE) {
            int fim = Math.min(inicio + LOTE, total);
            avisar.accept(soPrevia ? "Conferindo os pacientes…" : "Gravando os pacientes…", fim + "/" + total);
            List<Map<String, String>> lote = itens.subList(inicio, fim);
            escrita.rodar(jdbc -> {
                for (Map<String, String> original : lote) {
                    Optional<Map<String, Object>> existente = existente(original);
                    if (soPrevia) {
                        relatorio.pacientesAtualizados += existente.isPresent() ? 1 : 0;
                        relatorio.pacientesNovos += existente.isPresent() ? 0 : 1;
                        continue;
                    }
                    Map<String, String> d = original;
                    if (existente.isPresent()) {     // não apaga o que já está no cadastro
                        Map<String, String> completo = new LinkedHashMap<>();
                        for (Map.Entry<String, String> c : original.entrySet()) {
                            Object noBanco = existente.get().get(c.getKey());
                            completo.put(c.getKey(), c.getValue().isEmpty() ? (noBanco == null ? "" : noBanco.toString())
                                    : c.getValue());
                        }
                        d = completo;
                    }
                    Pacientes.Salvo salvo = pacientes.salvar(d, usuario, "importacao", false, false,
                            existente.map(e -> (Integer) e.get("id")).orElse(null));
                    if (salvo.criado()) {
                        relatorio.pacientesNovos++;
                    } else {
                        relatorio.pacientesAtualizados++;
                    }
                }
            });
        }
        if (!soPrevia) {
            escrita.rodar(jdbc -> Auditoria.registrar(jdbc, relogio.get(), usuario, "importacao", nomeArquivo,
                    "importar_banco", null, relatorio.comoMapa()));
        }
        return relatorio;
    }
}
