package br.com.penna.nucleo.layout;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Colunas canônicas da planilha de entrada: o contrato do conversor ({@code penna/layout/columns.py}). */
public final class Colunas {

    /** Na ordem do Python: as colunas que a leitura da planilha garante (vazias se faltarem). */
    public static final List<String> PLANILHA;

    static {
        List<String> c = new ArrayList<>(List.of(
                "Numero_Apac", "Numero_Apac_Anterior", "Cnes_Solicitante", "Cnes_Executante",
                "Inicio_Validade", "Fim_Validade", "Tipo_Apac", "Nacionalidade", "No_Prontuario",
                "Cpf_Paciente", "Cns_Paciente", "Situacao_De_Rua", "Nome_Paciente", "Nome_Da_Mae",
                "Nome_Do_Responsavel", "Nome_Profissional", "Cep", "Logradouro", "Rua", "Numero_Endereco",
                "Codigo_Logradouro", "Complemento", "Bairro", "Telefone", "Email", "Codigo_Municipio", "IBGE",
                "Nome_Municipio", "Raca", "Data_Nascimento", "Sexo", "Etnia", "Cod_Procedimento",
                "Cbo", "Quantidade", "Cns_Executante", "Equipe", "Equipe_Area", "Cnes_Terceiro", "Servico",
                "Classif", "Cid_Princ", "Cid_Secun", "Cid_Causas_Assoc", "Cnpj_Fornecedor",
                "Num_Nota_Fiscal", "Data_Identificacao"));
        for (int i = 1; i <= 8; i++) {
            for (String campo : List.of("Cod_Procedimento", "Cbo", "Quantidade")) {
                c.add("Sec" + i + "_" + campo);
            }
        }
        c.addAll(List.of(
                "Motivo_Saida", "Data_Alta_Obito", "Carater_Atend", "Medico_Cns", "Medico_Cpf", "Medico_Nome",
                "Data_Solicitacao", "Autorizador_Cns", "Autorizador_Cpf", "Autorizador_Nome",
                "Data_Autorizacao", "Cod_Orgao_Emiss"));
        PLANILHA = Collections.unmodifiableList(c);
    }

    private Colunas() {
    }
}
