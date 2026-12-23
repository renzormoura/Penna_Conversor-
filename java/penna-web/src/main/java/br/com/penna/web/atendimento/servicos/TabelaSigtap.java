package br.com.penna.web.atendimento.servicos;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * O que a tabela do SUS (SIGTAP) de uma competência diz de cada procedimento, para conferir o BPA. É daqui que vêm as
 * regras: quando o Ministério muda a tabela, basta a competência nova; o programa não muda.
 */
public final class TabelaSigtap {

    public static final String BPA_CONSOLIDADO = "01";
    public static final String BPA_INDIVIDUALIZADO = "02";
    public static final String EXIGE_IDADE_NO_CONSOLIDADO = "012";
    public static final String NAO_EXIGE_CBO = "021";
    public static final String NAO_EXIGE_DOCUMENTO = "034";
    public static final String EXIGE_AUTORIZACAO = "036";
    public static final String EXIGE_CNPJ = "037";
    public static final String EXIGE_SERVICO = "038";
    public static final String SO_NO_SISCAN = "040";
    public static final String EXIGE_CID = "048";
    public static final String EXIGE_CPF = "058";
    /** Odontologia para pessoa com deficiência: o único que pode ser consolidado e individualizado no mesmo mês. */
    private static final String REGRA_CEO = "0001";
    private static final Charset CP1252 = Charset.forName("windows-1252");
    private static final int SEM_LIMITE = 9999;

    /** Um procedimento. Idades em meses; conjuntos vazios = a tabela não restringe. */
    public static final class Procedimento {
        private final String nome;
        private final String sexo;
        private final int maximo;
        private final int idadeMinima;
        private final int idadeMaxima;
        private final String complexidade;
        private final String financiamento;
        private final long centavos;
        private final Set<String> regras = new HashSet<>();
        private final Set<String> registros = new HashSet<>();
        private final Set<String> cids = new HashSet<>();
        private final Set<String> ocupacoes = new HashSet<>();
        private final Set<String> servicos = new HashSet<>();
        private final Set<String> detalhes = new HashSet<>();

        Procedimento(String nome, String sexo, int maximo, int idadeMinima, int idadeMaxima, String complexidade,
                String financiamento, long centavos) {
            this.complexidade = complexidade;
            this.financiamento = financiamento;
            this.centavos = centavos;
            this.nome = nome;
            this.sexo = sexo;
            this.maximo = maximo;
            this.idadeMinima = idadeMinima;
            this.idadeMaxima = idadeMaxima;
        }

        public String nome() {
            return nome;
        }

        public boolean aceitaBpaIndividualizado() {
            return registros.contains(BPA_INDIVIDUALIZADO);
        }

        public boolean aceitaBpaConsolidado() {
            return registros.contains(BPA_CONSOLIDADO);
        }

        public boolean aceitaOsDoisJuntos() {
            return regras.contains(REGRA_CEO);
        }

        public String complexidade() {
            return complexidade;
        }

        public String financiamento() {
            return financiamento;
        }

        /** O valor ambulatorial (SA) da tabela, em centavos: só uma prévia do que o SIA vai pagar. */
        public long centavos() {
            return centavos;
        }

        /** Vai no arquivo "PAB" quando o BPA é separado por financiamento: atenção básica e vigilância em saúde. */
        public boolean pab() {
            return "1".equals(complexidade) || "01".equals(financiamento) || "07".equals(financiamento);
        }

        public boolean tem(String detalhe) {
            return detalhes.contains(detalhe);
        }

        public String sexo() {
            return sexo;
        }

        /** Em meses; zero = sem limite. */
        public int idadeMinima() {
            return idadeMinima >= SEM_LIMITE ? 0 : idadeMinima;
        }

        public int idadeMaxima() {
            return idadeMaxima >= SEM_LIMITE ? 0 : idadeMaxima;
        }

        public Set<String> registros() {
            return new TreeSet<>(registros);
        }

        public Set<String> cids() {
            return new TreeSet<>(cids);
        }

        public Set<String> ocupacoes() {
            return new TreeSet<>(ocupacoes);
        }

        /** Serviço (3) e classificação (3) juntos. */
        public Set<String> servicos() {
            return new TreeSet<>(servicos);
        }

        public Set<String> detalhes() {
            return new TreeSet<>(detalhes);
        }

        public boolean aceitaSexo(String s) {
            return !(sexo.equals("M") || sexo.equals("F")) || sexo.equals(s) || "I".equals(s);
        }

        public boolean aceitaIdade(long meses) {
            return (idadeMinima >= SEM_LIMITE || meses >= idadeMinima) && (idadeMaxima >= SEM_LIMITE || meses <= idadeMaxima);
        }

        /** Quantos por paciente na competência; zero = sem limite. */
        public int maximo() {
            return maximo >= SEM_LIMITE ? 0 : maximo;
        }

        public boolean pedeCid() {
            return !cids.isEmpty() || detalhes.contains(EXIGE_CID);
        }

        public boolean aceitaCid(String cid) {
            return cids.isEmpty() || cids.contains(cid);
        }

        public boolean aceitaOcupacao(String cbo) {
            return ocupacoes.isEmpty() || ocupacoes.contains(cbo);
        }

        public boolean pedeServico() {
            return !servicos.isEmpty() || detalhes.contains(EXIGE_SERVICO);
        }

        public boolean aceitaServico(String servico, String classificacao) {
            return servicos.isEmpty() ? !servico.isEmpty() && !classificacao.isEmpty() : servicos.contains(servico + classificacao);
        }

        public boolean exigeCpf() {
            return detalhes.contains(EXIGE_CPF);
        }
    }

    private final String competencia;
    private final Map<String, Procedimento> procedimentos;

    /** As listas com nome: cbo, cid, servico (3), classificacao (6), financiamento, registro, detalhe. */
    private final Map<String, Map<String, String>> nomes;

    private TabelaSigtap(String competencia, Map<String, Procedimento> procedimentos, Map<String, Map<String, String>> nomes) {
        this.nomes = nomes;
        this.competencia = competencia;
        this.procedimentos = procedimentos;
    }

    public String competencia() {
        return competencia;
    }

    public Optional<Procedimento> procedimento(String codigo) {
        return Optional.ofNullable(procedimentos.get(codigo));
    }

    public Map<String, Procedimento> procedimentos() {
        return Collections.unmodifiableMap(procedimentos);
    }

    public Map<String, String> lista(String nome) {
        return nomes.getOrDefault(nome, Map.of());
    }

    private static String fatia(String linha, int de, int ate) {
        return linha.length() <= de ? "" : linha.substring(de, Math.min(ate, linha.length())).strip();
    }

    private static int inteiro(String valor) {
        return valor.matches("\\d{1,6}") ? Integer.parseInt(valor) : SEM_LIMITE;
    }

    private static void linhas(ZipFile zip, String nome, Consumer<String> cada) throws IOException {
        ZipEntry entrada = zip.getEntry(nome);
        if (entrada == null) {
            throw new IOException("A tabela do SUS está incompleta: falta " + nome + ".");
        }
        try (var leitor = new BufferedReader(new InputStreamReader(zip.getInputStream(entrada), CP1252))) {
            for (String l = leitor.readLine(); l != null; l = leitor.readLine()) {
                cada.accept(l);
            }
        }
    }

    /** Lê o {@code TabelaUnificada_AAAAMM.zip}. Arquivo incompleto é erro: conferir com meia tabela aprovaria o que não deve. */
    public static TabelaSigtap ler(Path zip, String competencia) {
        Map<String, Procedimento> m = new TreeMap<>();
        Map<String, Map<String, String>> nomes = new HashMap<>();
        try (ZipFile z = new ZipFile(zip.toFile())) {
            linhas(z, "tb_procedimento.txt", l -> {
                String codigo = fatia(l, 0, 10);
                if (codigo.length() == 10) {
                    m.put(codigo, new Procedimento(fatia(l, 10, 260), fatia(l, 261, 262), inteiro(fatia(l, 262, 266)),
                            inteiro(fatia(l, 274, 278)), inteiro(fatia(l, 278, 282)), fatia(l, 260, 261),
                            fatia(l, 318, 320), centavos(fatia(l, 294, 306))));
                }
            });
            relacao(z, "rl_procedimento_registro.txt", 12, m, (p, v) -> p.registros.add(v));
            relacao(z, "rl_procedimento_cid.txt", 14, m, (p, v) -> p.cids.add(v));
            relacao(z, "rl_procedimento_ocupacao.txt", 16, m, (p, v) -> p.ocupacoes.add(v));
            relacao(z, "rl_procedimento_servico.txt", 16, m, (p, v) -> p.servicos.add(v));
            relacao(z, "rl_procedimento_detalhe.txt", 13, m, (p, v) -> p.detalhes.add(v));
            relacao(z, "rl_procedimento_regra_cond.txt", 14, m, (p, v) -> p.regras.add(v));
            nomes.put("cbo", nomes(z, "tb_ocupacao.txt", 6, 156));
            nomes.put("cid", nomes(z, "tb_cid.txt", 4, 104));
            nomes.put("servico", nomes(z, "tb_servico.txt", 3, 123));
            nomes.put("classificacao", nomes(z, "tb_servico_classificacao.txt", 6, 156));
            nomes.put("financiamento", nomes(z, "tb_financiamento.txt", 2, 102));
            nomes.put("registro", nomes(z, "tb_registro.txt", 2, 52));
            nomes.put("detalhe", nomes(z, "tb_detalhe.txt", 3, 103));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new TabelaSigtap(competencia, m, nomes);
    }

    private static long centavos(String valor) {
        return valor.matches("\\d{1,12}") ? Long.parseLong(valor) : 0;
    }

    /** Código e nome de uma lista; se ela não vier no ZIP, fica vazia (só serve para consulta). */
    private static Map<String, String> nomes(ZipFile z, String arquivo, int codigo, int fim) throws IOException {
        Map<String, String> m = new TreeMap<>();
        if (z.getEntry(arquivo) != null) {
            linhas(z, arquivo, l -> m.put(fatia(l, 0, codigo), fatia(l, codigo, fim)));
        }
        return m;
    }

    private static void relacao(ZipFile z, String nome, int fim, Map<String, Procedimento> m,
            java.util.function.BiConsumer<Procedimento, String> juntar) throws IOException {
        linhas(z, nome, l -> {
            Procedimento p = m.get(fatia(l, 0, 10));
            if (p != null) {
                juntar.accept(p, fatia(l, 10, fim));
            }
        });
    }
}
