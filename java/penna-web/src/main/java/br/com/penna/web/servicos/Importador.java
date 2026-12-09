package br.com.penna.web.servicos;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Competencia;
import br.com.penna.nucleo.core.Linhas;
import br.com.penna.nucleo.layout.PlanilhaExcel;
import br.com.penna.web.dados.Auditoria;
import br.com.penna.web.dados.Escrita;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * Importa o Excel gigante (histórico de pacientes do Conversor) para o banco ({@code ficha/servicos/importador.py};
 * D-20, R-07).
 *
 * <p>Devolve só <b>contagens</b> (nenhum dado de pessoa vai para o relatório). O Excel não é alterado. Quando a mesma
 * pessoa aparece várias vezes, vale a linha <b>mais recente</b> (pela competência; empate: a última da planilha). Sem
 * CPF não existe paciente (D-25): essas linhas são contadas e puladas. A gravação é em lotes de {@value #LOTE}, uma
 * transação por lote.
 */
public final class Importador {

    private static final int LOTE = 500;

    /** Coluna do banco, nomes aceitos na planilha (o primeiro é o do Conversor). */
    private static final Map<String, String[]> COLUNAS = new LinkedHashMap<>();

    static {
        COLUNAS.put("cpf", new String[] {"Cpf_Paciente", "CPF", "Cpf"});
        COLUNAS.put("cns", new String[] {"Cns_Paciente", "CNS", "Cns"});
        COLUNAS.put("nome", new String[] {"Nome_Paciente", "Nome", "Paciente"});
        COLUNAS.put("mae", new String[] {"Nome_Da_Mae", "Nome_Mae", "Mae"});
        COLUNAS.put("nascimento", new String[] {"Data_Nascimento", "Nascimento"});
        COLUNAS.put("sexo", new String[] {"Sexo"});
        COLUNAS.put("raca", new String[] {"Raca", "Raça"});
        COLUNAS.put("etnia", new String[] {"Etnia"});
        COLUNAS.put("nacionalidade", new String[] {"Nacionalidade"});
        COLUNAS.put("situacao_rua", new String[] {"Situacao_De_Rua"});
        COLUNAS.put("cep", new String[] {"Cep", "CEP"});
        COLUNAS.put("logradouro", new String[] {"Rua", "Endereco", "Endereço"});
        COLUNAS.put("cod_logradouro", new String[] {"Codigo_Logradouro", "Logradouro"});
        COLUNAS.put("numero", new String[] {"Numero_Endereco", "Numero"});
        COLUNAS.put("complemento", new String[] {"Complemento"});
        COLUNAS.put("bairro", new String[] {"Bairro"});
        COLUNAS.put("municipio_ibge", new String[] {"Codigo_Municipio", "IBGE"});
        COLUNAS.put("municipio_nome", new String[] {"Nome_Municipio", "Municipio", "Município"});
        COLUNAS.put("telefone", new String[] {"Telefone", "Fone"});
        COLUNAS.put("email", new String[] {"Email", "E-mail"});
        COLUNAS.put("prontuario", new String[] {"No_Prontuario", "Prontuario"});
        COLUNAS.put("responsavel", new String[] {"Nome_Do_Responsavel", "Responsavel"});
    }

    /** Só números: o que entrou, o que foi pulado e a qualidade dos dados. */
    public static final class Relatorio {
        public int linhas;
        public int pacientesNovos;
        public int pacientesAtualizados;
        public int semCpf;
        public int cpfInvalido;
        public int repetidosUnidos;
        public int cnsInvalidoRemovido;
        public int dataInvalida;
        public int cepInvalidoRemovido;
        public int semMae;
        /** Números de linha do Excel (para o usuário corrigir lá). */
        public final List<Integer> linhasPuladas = new ArrayList<>();

        /** {@code como_dict}: os contadores, as 200 primeiras linhas puladas e o total delas. */
        public Map<String, Object> comoMapa() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("linhas", linhas);
            m.put("pacientes_novos", pacientesNovos);
            m.put("pacientes_atualizados", pacientesAtualizados);
            m.put("sem_cpf", semCpf);
            m.put("cpf_invalido", cpfInvalido);
            m.put("repetidos_unidos", repetidosUnidos);
            m.put("cns_invalido_removido", cnsInvalidoRemovido);
            m.put("data_invalida", dataInvalida);
            m.put("cep_invalido_removido", cepInvalidoRemovido);
            m.put("sem_mae", semMae);
            m.put("linhas_puladas", new ArrayList<>(linhasPuladas.subList(0, Math.min(200, linhasPuladas.size()))));
            m.put("total_puladas", linhasPuladas.size());
            return m;
        }
    }

    private record Escolhido(String competencia, int ordem, Map<String, String> dados) {
    }

    private final Escrita escrita;
    private final Pacientes pacientes;
    private final Supplier<LocalDateTime> relogio;

    public Importador(Escrita escrita, Pacientes pacientes, Supplier<LocalDateTime> relogio) {
        this.escrita = escrita;
        this.pacientes = pacientes;
        this.relogio = relogio;
    }

    private static Map<String, String> deLinha(Map<String, String> linha) {
        Map<String, String> dados = new LinkedHashMap<>();
        COLUNAS.forEach((campo, nomes) -> dados.put(campo, Linhas.valor(linha, nomes)));
        return dados;
    }

    /** Lê o Excel e grava os pacientes. Pode ser repetido: quem já existe é só atualizado. */
    public Relatorio importar(Path caminho, String usuario, BiConsumer<String, String> progresso) throws IOException {
        BiConsumer<String, String> avisar = progresso == null ? (titulo, detalhe) -> { } : progresso;
        String nomeArquivo = caminho.getFileName().toString();
        avisar.accept("Lendo o Excel…", nomeArquivo);
        PlanilhaExcel.Carregada df = PlanilhaExcel.carregar(caminho);
        Relatorio relatorio = new Relatorio();
        relatorio.linhas = df.linhas().size();

        Map<String, Escolhido> escolhidos = new LinkedHashMap<>();   // cpf -> (competência, ordem, dados)
        for (int ordem = 0; ordem < df.linhas().size(); ordem++) {
            Map<String, String> linha = df.linhas().get(ordem);
            Map<String, String> dados = deLinha(linha);
            String cpf = Normalizacao.normalizarCpf(dados.get("cpf"));
            int linhaExcel = df.linhasExcel().get(ordem);
            if (cpf.isEmpty()) {
                relatorio.semCpf++;
                relatorio.linhasPuladas.add(linhaExcel);
                continue;
            }
            if (!Normalizacao.cpfValido(cpf)) {
                relatorio.cpfInvalido++;
                relatorio.linhasPuladas.add(linhaExcel);
                continue;
            }
            dados.put("cpf", cpf);
            String competencia = Competencia.doFormulario(linha);
            Escolhido anterior = escolhidos.get(cpf);
            if (anterior != null) {
                relatorio.repetidosUnidos++;
                int c = ComoPython.comparar(competencia, anterior.competencia());
                if (c < 0 || c == 0 && ordem < anterior.ordem()) {
                    continue;
                }
            }
            escolhidos.put(cpf, new Escolhido(competencia, ordem, dados));
        }

        List<Escolhido> itens = new ArrayList<>(escolhidos.values());
        int total = itens.size();
        for (int inicio = 0; inicio < total; inicio += LOTE) {
            int fim = Math.min(inicio + LOTE, total);
            avisar.accept("Gravando os pacientes…", fim + "/" + total);
            List<Escolhido> lote = itens.subList(inicio, fim);
            escrita.rodar(jdbc -> {
                for (Escolhido e : lote) {
                    limparQualidade(e.dados(), relatorio);
                    Pacientes.Salvo salvo = pacientes.salvar(e.dados(), usuario, "importacao", false, false, null);
                    if (salvo.criado()) {
                        relatorio.pacientesNovos++;
                    } else {
                        relatorio.pacientesAtualizados++;
                    }
                }
            });
        }
        escrita.rodar(jdbc -> Auditoria.registrar(jdbc, relogio.get(), usuario, "importacao", nomeArquivo, "importar",
                null, relatorio.comoMapa()));
        return relatorio;
    }

    /** Tira o que está claramente errado (e conta), para o cadastro não nascer sujo. */
    private static void limparQualidade(Map<String, String> dados, Relatorio relatorio) {
        if (!dados.get("cns").isEmpty() && !Normalizacao.cnsValido(Normalizacao.normalizarCns(dados.get("cns")))) {
            dados.put("cns", "");
            relatorio.cnsInvalidoRemovido++;
        }
        String nascimento = Normalizacao.normalizarData(dados.get("nascimento"));
        if (!dados.get("nascimento").isEmpty() && nascimento.isEmpty()) {
            relatorio.dataInvalida++;
        }
        dados.put("nascimento", nascimento);
        if (!dados.get("cep").isEmpty() && !Normalizacao.cepValido(Normalizacao.normalizarCep(dados.get("cep")))) {
            dados.put("cep", "");
            relatorio.cepInvalidoRemovido++;
        }
        if (dados.get("mae").isEmpty()) {
            relatorio.semMae++;
        }
        if (dados.get("nome").isEmpty()) {
            dados.put("nome", "SEM NOME");
        }
    }
}
