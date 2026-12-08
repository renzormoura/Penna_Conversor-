package br.com.penna.nucleo.layout;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Datas;
import br.com.penna.nucleo.core.Linhas;
import br.com.penna.nucleo.core.Texto;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Bloco 14: o corpo da APAC, 537 caracteres, o último é o indicador "sem CPF" ({@code penna/layout/body.py}).
 *
 * <p>A ordem de {@link #CAMPOS} <b>é</b> o layout posicional: {@link #renderizar()} concatena nessa ordem. Os nomes são
 * os do Python ({@code ApacBody}), para a paridade comparar campo a campo. Cada valor já tem a largura fixa (com uma
 * exceção herdada do Python: um CPF com mais de 11 dígitos alarga o campo).
 */
public final class CorpoApac {

    /** Os campos do bloco 14 na ordem exata do arquivo. */
    public static final List<String> CAMPOS = List.of(
            "competencia", "numero_apac", "uf", "cnes", "data_emissao", "inicio_validade", "fim_validade",
            "tipo_atendimento", "tipo_apac", "nome_paciente", "nome_mae", "endereco", "numero", "complemento", "cep",
            "ibge", "data_nascimento", "sexo", "nome_solicitante", "procedimento_principal", "motivo_saida",
            "data_alta_obito", "nome_autorizador", "cns_paciente", "cns_responsavel", "cns_autorizador", "cid_causa",
            "prontuario", "cnes_solicitante", "data_solicitacao", "data_autorizacao", "orgao_emissor",
            "carater_atendimento", "apac_anterior", "raca", "nome_responsavel", "uf_nascimento", "etnia",
            "codigo_logradouro", "bairro", "ddd", "telefone", "email", "cns_executante", "cpf_paciente", "ine",
            "situacao_rua", "fonte_orcamento", "emenda", "sem_cpf");

    private final Map<String, String> valores;

    private CorpoApac(Map<String, String> valores) {
        Map<String, String> ordenado = new LinkedHashMap<>();
        for (String campo : CAMPOS) {
            String v = valores.get(campo);
            if (v == null) {
                throw new IllegalStateException("campo do bloco 14 sem valor: " + campo);
            }
            ordenado.put(campo, v);
        }
        this.valores = Collections.unmodifiableMap(ordenado);
    }

    /** Os campos, na ordem do arquivo. */
    public Map<String, String> campos() {
        return valores;
    }

    /** O valor de um campo. */
    public String valor(String campo) {
        return valores.get(campo);
    }

    /** {@code render}: a linha do bloco 14, completada com espaços até 537 caracteres (nunca cortada). */
    public String renderizar() {
        return completar("14" + String.join("", valores.values()), Constantes.LARGURA_CORPO);
    }

    /** {@code str.ljust}: completa com espaços até a largura, sem cortar. */
    static String completar(String s, int largura) {
        int falta = largura - Texto.tamanho(s);
        return falta > 0 ? s + " ".repeat(falta) : s;
    }

    // ------------------------------------------------------------------ montagem a partir da linha da planilha

    /** {@code body_from_row}: o bloco 14 de uma linha da planilha, com os padrões do config. */
    public static CorpoApac deLinha(Map<String, ?> linha, Configuracao config) {
        Map<String, String> c = new HashMap<>();
        identificacao(linha, config, c);
        paciente(linha, c);
        endereco(linha, config, c);
        profissionais(linha, config, c);
        autorizacao(linha, c);
        atendimento(linha, config, c);
        return new CorpoApac(c);
    }

    /** O {@code dfl["campo"]} do Python: o padrão do config como texto (o Python quebra se faltar; o Java também). */
    private static String padrao(Configuracao config, String campo) {
        Map<String, Object> padroes = config.padroes();
        if (!padroes.containsKey(campo)) {
            throw new IllegalStateException("padrão ausente no config: " + campo);
        }
        return Texto.texto(padroes.get(campo));
    }

    private static String bloco(Map<String, ?> linha, String campo, String padrao) {
        return Linhas.valorOuPadrao(linha, campo, padrao);
    }

    private static String esquerda(Object valor, int largura) {
        return Texto.alinharEsquerda(valor, largura);
    }

    private static String direita(Object valor, int largura) {
        return Texto.alinharDireita(valor, largura, '0');
    }

    private static int largura(String coluna) {
        return Constantes.LARGURA_TEXTO.get(coluna);
    }

    private static String maiusculo(Map<String, ?> linha, String campo, int largura) {
        return esquerda(Texto.maiusculas(bloco(linha, campo, "")), largura);
    }

    private static String ouSenao(String valor, String senao) {
        return valor.isEmpty() ? senao : valor;
    }

    private static void identificacao(Map<String, ?> linha, Configuracao config, Map<String, String> c) {
        String numero = Derivados.numeroApac(linha);
        String cnes = direita(bloco(linha, "Cnes_Executante", padrao(config, "Cnes_Executante")), 7);
        String competencia = Derivados.competencia(linha);
        // Data de processamento: no programa antigo é o 1º dia da competência (202606 -> 20260601).
        String emissao = ouSenao(Linhas.valor(linha, "Data_Emissao"), ComoPython.fatia(competencia, 0, 6) + "01");
        c.put("competencia", competencia);
        c.put("numero_apac", numero);
        c.put("uf", Derivados.uf(linha, numero));
        c.put("cnes", cnes);
        c.put("data_emissao", Datas.dataParaTxt(emissao));
        c.put("inicio_validade", Datas.dataParaTxt(bloco(linha, "Inicio_Validade", "")));
        c.put("fim_validade", Datas.dataParaTxt(bloco(linha, "Fim_Validade", "")));
        c.put("tipo_atendimento", direita(ouSenao(Linhas.valor(linha, "Tipo_Atendimento", "Tip_Atendimento"), "00"), 2));
        c.put("tipo_apac", direita(bloco(linha, "Tipo_Apac", padrao(config, "Tipo_Apac")), 1));
        c.put("cnes_solicitante", direita(bloco(linha, "Cnes_Solicitante", cnes), 7));
        c.put("orgao_emissor", esquerda(bloco(linha, "Cod_Orgao_Emiss", padrao(config, "Cod_Orgao_Emiss")),
                largura("Cod_Orgao_Emiss")));
        c.put("carater_atendimento", direita(bloco(linha, "Carater_Atend", padrao(config, "Carater_Atend")), 2));
        c.put("apac_anterior", direita(ouSenao(Texto.digitos(
                bloco(linha, "Numero_Apac_Anterior", padrao(config, "Numero_Apac_Anterior"))), "0"), 13));
        c.put("fonte_orcamento", esquerda(bloco(linha, "Fonte_Orcamentaria", ""), 2));
        c.put("emenda", esquerda(bloco(linha, "Emenda_Parlamentar", ""), 1));
        // Pessoa sem CPF/Registro Civil (posição 537, válido desde 07/2026): nesta rede é sempre "N".
        c.put("sem_cpf", Constantes.SEM_CPF_PADRAO);
    }

    private static void paciente(Map<String, ?> linha, Map<String, String> c) {
        String cns = Texto.digitos(bloco(linha, "Cns_Paciente", ""));
        c.put("nome_paciente", maiusculo(linha, "Nome_Paciente", largura("Nome_Paciente")));
        c.put("nome_mae", maiusculo(linha, "Nome_Da_Mae", largura("Nome_Da_Mae")));
        c.put("data_nascimento", Datas.nascimentoParaTxt(bloco(linha, "Data_Nascimento", "")));
        // Largura 1: sem valor ocupa a posição com espaço para não deslocar o restante.
        c.put("sexo", ouSenao(Texto.cortar(Texto.maiusculas(bloco(linha, "Sexo", "")), 1), " "));
        // CNS do paciente ausente: brancos (confirmado no arquivo real).
        c.put("cns_paciente", cns.isEmpty() ? " ".repeat(15) : direita(cns, 15));
        c.put("raca", direita(ouSenao(bloco(linha, "Raca", ""), "99"), 2));
        // Responsável vazio: o antigo grava o nome do paciente (confirmado no arquivo real).
        c.put("nome_responsavel", esquerda(Texto.maiusculas(ouSenao(bloco(linha, "Nome_Do_Responsavel", ""),
                bloco(linha, "Nome_Paciente", ""))), largura("Nome_Do_Responsavel")));
        c.put("uf_nascimento", esquerda(ouSenao(Linhas.valor(linha, "Uf_Nascimento", "UF_Nascimento"), "010"), 3));
        c.put("etnia", esquerda(bloco(linha, "Etnia", ""), largura("Etnia")));
        c.put("cpf_paciente", Derivados.campoNumerico(bloco(linha, "Cpf_Paciente", ""), 11));
        c.put("situacao_rua", esquerda(Texto.maiusculas(ouSenao(bloco(linha, "Situacao_De_Rua", ""), "N")), 1));
        c.put("prontuario", esquerda(bloco(linha, "No_Prontuario", ""), largura("No_Prontuario")));
    }

    private static void endereco(Map<String, ?> linha, Configuracao config, Map<String, String> c) {
        // A planilha guarda o código da via em 'Logradouro' (081 = rua, 100 = travessa); Codigo_Logradouro prevalece.
        String codigoVia = ouSenao(Linhas.valor(linha, "Codigo_Logradouro", "Cod_Logradouro"),
                Texto.digitos(bloco(linha, "Logradouro", "")));
        String telefone = ComoPython.digitos(bloco(linha, "Telefone", ""));
        c.put("endereco", esquerda(Texto.maiusculas(bloco(linha, "Rua", bloco(linha, "Logradouro", ""))),
                largura("Rua")));
        // Número alinhado à ESQUERDA com espaços (arquivo real: '487  ').
        c.put("numero", esquerda(bloco(linha, "Numero_Endereco", ""), largura("Numero_Endereco")));
        c.put("complemento", esquerda(bloco(linha, "Complemento", ""), largura("Complemento")));
        c.put("cep", direita(bloco(linha, "Cep", ""), 8));
        c.put("ibge", Derivados.ibge(linha, config));
        c.put("codigo_logradouro", esquerda(codigoVia, 3));
        c.put("bairro", maiusculo(linha, "Bairro", largura("Bairro")));
        c.put("ddd", telefone.isEmpty() ? "  " : direita(ComoPython.fatia(telefone, 0, 2), 2));
        c.put("telefone", telefone.isEmpty() ? " ".repeat(9) : direita(ComoPython.fatia(telefone, -9), 9));
        c.put("email", esquerda(bloco(linha, "Email", ""), largura("Email")));
    }

    /** CNS de profissional: zeros quando ausente. */
    private static String cnsObrigatorio(String valor) {
        return direita(ouSenao(Texto.digitos(valor), "0"), 15);
    }

    private static void profissionais(Map<String, ?> linha, Configuracao config, Map<String, String> c) {
        // CNS do executante: cascata de alternativas para nunca exportar zerado sem necessidade.
        String cnsExec = ouSenao(Texto.digitos(bloco(linha, "Cns_Executante", "")),
                ouSenao(Texto.digitos(bloco(linha, "Medico_Cns", "")),
                        Texto.digitos(config.padroes().get("Cns_Executante"))));
        c.put("nome_solicitante", maiusculo(linha, "Nome_Profissional", largura("Nome_Profissional")));
        c.put("cns_responsavel", cnsObrigatorio(bloco(linha, "Medico_Cns", "")));
        c.put("cns_executante", cnsExec.isEmpty() ? "0".repeat(15) : direita(cnsExec, 15));
        c.put("ine", esquerda(bloco(linha, "INE", ""), largura("INE")));
    }

    private static void autorizacao(Map<String, ?> linha, Map<String, String> c) {
        c.put("nome_autorizador", maiusculo(linha, "Autorizador_Nome", largura("Autorizador_Nome")));
        c.put("cns_autorizador", cnsObrigatorio(bloco(linha, "Autorizador_Cns", "")));
        c.put("data_solicitacao", Datas.dataParaTxt(bloco(linha, "Data_Solicitacao", "")));
        c.put("data_autorizacao", Datas.dataParaTxt(bloco(linha, "Data_Autorizacao", "")));
    }

    private static void atendimento(Map<String, ?> linha, Configuracao config, Map<String, String> c) {
        c.put("procedimento_principal", direita(bloco(linha, "Cod_Procedimento", ""), 10));
        c.put("motivo_saida", direita(bloco(linha, "Motivo_Saida", padrao(config, "Motivo_Saida")), 2));
        c.put("data_alta_obito", Datas.dataParaTxt(bloco(linha, "Data_Alta_Obito", "")));
        c.put("cid_causa", maiusculo(linha, "Cid_Causas_Assoc", largura("Cid_Causas_Assoc")));
    }
}
