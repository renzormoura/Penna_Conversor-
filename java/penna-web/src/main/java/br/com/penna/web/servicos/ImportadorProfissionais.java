package br.com.penna.web.servicos;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;

/**
 * Importa os profissionais de uma planilha do Conversor, a aba {@code base} ou qualquer aba com as mesmas colunas
 * ({@code ficha/servicos/importador_profissionais.py}).
 *
 * <p>Lê o profissional que executa ({@code Nome_Profissional}, {@code Cns_Executante}, {@code Cbo},
 * {@code Cnes_Executante}, {@code Equipe}, {@code Equipe_Area}; o CPF vem de {@code Medico_Cpf} quando o médico é a mesma
 * pessoa). Quem aparece em várias linhas vira um só. A pessoa é reconhecida pelo CNS, depois pelo CPF e por fim por nome
 * + CBO, então a importação pode ser repetida sem duplicar. O CBO é obrigatório (vai em cada linha do TXT): sem ele a
 * linha não entra e é contada. Há uma prévia que só conta. O relatório traz só números.
 */
public final class ImportadorProfissionais {

    private static final Map<String, String[]> COLUNAS = new LinkedHashMap<>();
    private static final String[] OBRIGATORIAS = {"nome", "cns", "cbo"};

    static {
        COLUNAS.put("nome", new String[] {"NOME_PROFISSIONAL"});
        COLUNAS.put("cns", new String[] {"CNS_EXECUTANTE"});
        COLUNAS.put("cbo", new String[] {"CBO"});
        COLUNAS.put("cnes", new String[] {"CNES_EXECUTANTE"});
        COLUNAS.put("equipe", new String[] {"EQUIPE"});
        COLUNAS.put("area", new String[] {"EQUIPE_AREA"});
        COLUNAS.put("med_nome", new String[] {"MEDICO_NOME"});
        COLUNAS.put("med_cns", new String[] {"MEDICO_CNS"});
        COLUNAS.put("med_cpf", new String[] {"MEDICO_CPF"});
    }

    /** Só números: o que entraria ou entrou e o que ficou de fora. */
    public static final class Relatorio {
        public final boolean profissionais = true;
        public final boolean previa;
        public int linhas;
        public int novos;
        public int atualizados;
        public int repetidosUnidos;
        public int semNome;
        public int semCbo;
        public int cnsInvalidoRemovido;
        public int cpfInvalidoRemovido;
        /** Médico solicitante que não é o executante: a planilha não traz o CBO dele. */
        public int solicitantesDiferentes;

        Relatorio(boolean previa) {
            this.previa = previa;
        }

        /** {@code como_dict}. */
        public Map<String, Object> comoMapa() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("profissionais", profissionais);
            m.put("previa", previa);
            m.put("linhas", linhas);
            m.put("novos", novos);
            m.put("atualizados", atualizados);
            m.put("repetidos_unidos", repetidosUnidos);
            m.put("sem_nome", semNome);
            m.put("sem_cbo", semCbo);
            m.put("cns_invalido_removido", cnsInvalidoRemovido);
            m.put("cpf_invalido_removido", cpfInvalidoRemovido);
            m.put("solicitantes_diferentes", solicitantesDiferentes);
            return m;
        }
    }

    /** A aba com as colunas esperadas e o índice de cada campo. */
    private record Achada(Sheet aba, Map<String, Integer> indice) {
    }

    private final Escrita escrita;
    private final Profissionais profissionais;
    private final Supplier<LocalDateTime> relogio;

    public ImportadorProfissionais(Escrita escrita, Profissionais profissionais, Supplier<LocalDateTime> relogio) {
        this.escrita = escrita;
        this.profissionais = profissionais;
        this.relogio = relogio;
    }

    /** {@code _localizar}: a primeira aba com as colunas esperadas ({@code base} primeiro), ou vazio. */
    private static Optional<Achada> localizar(Workbook pasta) {
        List<Sheet> abas = new ArrayList<>();
        pasta.forEach(abas::add);
        abas.sort(Comparator.comparing(a -> !ImportadorBanco.chaveColuna(a.getSheetName()).equals("BASE")));
        for (Sheet aba : abas) {
            List<String> titulos = ImportadorBanco.valoresDaLinha(aba, 0).stream().map(ImportadorBanco::chaveColuna)
                    .toList();
            Map<String, Integer> indice = new LinkedHashMap<>();
            COLUNAS.forEach((campo, nomes) -> {
                int achado = -1;
                for (String n : nomes) {
                    if (titulos.contains(n)) {
                        achado = titulos.indexOf(n);
                        break;
                    }
                }
                indice.put(campo, achado);
            });
            boolean todas = true;
            for (String c : OBRIGATORIAS) {
                todas &= indice.get(c) >= 0;
            }
            if (todas) {
                return Optional.of(new Achada(aba, indice));
            }
        }
        return Optional.empty();
    }

    /** A planilha tem as colunas dos profissionais? */
    public static boolean temProfissionais(Path caminho) {
        try (Workbook pasta = ImportadorBanco.abrirPasta(caminho)) {
            return localizar(pasta).isPresent();
        } catch (IOException | RuntimeException e) {  // permitido: IllegalCatch - arquivo ilegível: o erro aparece na importação
            return false;
        }
    }

    private Optional<Map<String, Object>> existente(Map<String, String> d) {
        for (String coluna : new String[] {"cns", "cpf"}) {
            if (!d.get(coluna).isEmpty()) {
                List<Map<String, Object>> linha = escrita.jdbc()
                        .sql("SELECT * FROM profissional WHERE " + coluna + " = ? ORDER BY id LIMIT 1")
                        .param(d.get(coluna)).query().listOfRows();
                if (!linha.isEmpty()) {
                    return Optional.of(linha.get(0));
                }
            }
        }
        List<Map<String, Object>> linha = escrita.jdbc()
                .sql("SELECT * FROM profissional WHERE nome = ? AND cbo = ? ORDER BY id LIMIT 1")
                .params(d.get("nome"), d.get("cbo")).query().listOfRows();
        return linha.isEmpty() ? Optional.empty() : Optional.of(linha.get(0));
    }

    private static String valorDe(Row linha, Map<String, Integer> indice, String campo) {
        return ImportadorBanco.texto(ImportadorBanco.celula(linha, indice.get(campo)));
    }

    /**
     * Lê a planilha e grava os profissionais (ou só conta, com {@code soPrevia}). Pode ser repetido.
     *
     * @throws ErroProfissional se nenhuma aba tem as colunas dos profissionais
     */
    public Relatorio importar(Path caminho, String usuario, BiConsumer<String, String> progresso, boolean soPrevia)
            throws IOException {
        BiConsumer<String, String> avisar = progresso == null ? (titulo, detalhe) -> { } : progresso;
        String nomeArquivo = caminho.getFileName().toString();
        avisar.accept("Lendo o Excel…", nomeArquivo);
        Relatorio relatorio = new Relatorio(soPrevia);
        Map<List<String>, Map<String, String>> escolhidos = new LinkedHashMap<>();
        try (Workbook pasta = ImportadorBanco.abrirPasta(caminho)) {
            Achada achada = localizar(pasta).orElseThrow(() -> new ErroProfissional(
                    "Não achei as colunas dos profissionais (Nome_Profissional, Cns_Executante e Cbo)."));
            Sheet aba = achada.aba();
            Map<String, Integer> indice = achada.indice();
            for (int i = 1; i <= aba.getLastRowNum(); i++) {
                Row linha = aba.getRow(i);
                boolean vazia = true;
                if (linha != null) {
                    for (int c = 0; c < linha.getLastCellNum() && vazia; c++) {
                        vazia = ImportadorBanco.texto(ImportadorBanco.celula(linha, c)).isEmpty();
                    }
                }
                if (vazia) {
                    continue;
                }
                relatorio.linhas++;
                lerLinha(linha, indice, relatorio, escolhidos);
            }
        }
        escrita.rodar(jdbc -> {
            for (Map<String, String> original : escolhidos.values()) {
                Optional<Map<String, Object>> existente = existente(original);
                if (soPrevia) {
                    relatorio.atualizados += existente.isPresent() ? 1 : 0;
                    relatorio.novos += existente.isPresent() ? 0 : 1;
                    continue;
                }
                Map<String, Object> d = new LinkedHashMap<>();
                for (Map.Entry<String, String> c : original.entrySet()) {
                    Object noBanco = existente.map(e -> e.get(c.getKey())).orElse(null);
                    d.put(c.getKey(), !c.getValue().isEmpty() ? c.getValue() : noBanco == null ? "" : noBanco.toString());
                }
                profissionais.salvar(d, usuario, existente.map(e -> (Integer) e.get("id")).orElse(null));
                if (existente.isPresent()) {
                    relatorio.atualizados++;
                } else {
                    relatorio.novos++;
                }
            }
        });
        if (!soPrevia) {
            escrita.rodar(jdbc -> Auditoria.registrar(jdbc, relogio.get(), usuario, "importacao", nomeArquivo,
                    "importar_profissionais", null, relatorio.comoMapa()));
        }
        return relatorio;
    }

    /** Uma linha da planilha: conta o que ficou de fora e guarda (unindo as repetidas) o que entra. */
    private static void lerLinha(Row linha, Map<String, Integer> indice, Relatorio relatorio,
            Map<List<String>, Map<String, String>> escolhidos) {
        Map<String, String> v = new LinkedHashMap<>();
        for (String campo : COLUNAS.keySet()) {
            v.put(campo, valorDe(linha, indice, campo));
        }
        String nome = ComoPython.upper(v.get("nome"));
        if (nome.isEmpty()) {
            relatorio.semNome++;
            return;
        }
        String cbo = Normalizacao.soDigitos(v.get("cbo"));
        if (cbo.codePointCount(0, cbo.length()) != 6) {
            relatorio.semCbo++;
            return;
        }
        String cns = Normalizacao.normalizarCns(v.get("cns"));
        if (!cns.isEmpty() && !Normalizacao.cnsValido(cns)) {
            relatorio.cnsInvalidoRemovido++;
            cns = "";
        }
        boolean mesmoMedico = Normalizacao.normalizarNome(v.get("med_nome")).equals(Normalizacao.normalizarNome(nome))
                || !cns.isEmpty() && Normalizacao.normalizarCns(v.get("med_cns")).equals(cns);
        String cpf = mesmoMedico ? Normalizacao.normalizarCpf(v.get("med_cpf")) : "";
        if (!cpf.isEmpty() && !Normalizacao.cpfValido(cpf)) {
            relatorio.cpfInvalidoRemovido++;
            cpf = "";
        }
        if (!v.get("med_nome").isEmpty() && !mesmoMedico) {
            relatorio.solicitantesDiferentes++;
        }
        Map<String, String> d = new LinkedHashMap<>();
        d.put("nome", nome);
        d.put("cns", cns);
        d.put("cpf", cpf);
        d.put("cbo", cbo);
        d.put("cnes", Normalizacao.soDigitos(v.get("cnes")));
        d.put("equipe", v.get("equipe"));
        d.put("area", v.get("area"));
        List<String> chave = !cns.isEmpty() ? List.of("cns", cns)
                : !cpf.isEmpty() ? List.of("cpf", cpf) : List.of("nome", nome, cbo);
        Map<String, String> anterior = escolhidos.get(chave);
        if (anterior != null) {
            relatorio.repetidosUnidos++;
            Map<String, String> unido = new LinkedHashMap<>();
            d.forEach((c, valor) -> unido.put(c, valor.isEmpty() ? anterior.get(c) : valor));
            d = unido;
        }
        escolhidos.put(chave, d);
    }
}
