package br.com.penna.nucleo.remessa;

import static br.com.penna.nucleo.core.ComoPython.fatia;
import static br.com.penna.nucleo.core.ComoPython.ljust;
import static br.com.penna.nucleo.core.ComoPython.rjust;
import static br.com.penna.nucleo.core.ComoPython.upper;
import static br.com.penna.nucleo.core.ComoPython.zfill;
import static br.com.penna.nucleo.core.Texto.digitos;
import static br.com.penna.nucleo.core.Texto.texto;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.layout.Blocos;
import br.com.penna.nucleo.layout.Cabecalho;
import br.com.penna.nucleo.layout.Constantes;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Demonstrativo por APAC no estilo do relatório R0201 do programa original ({@code statement.py}).
 *
 * <p>Os valores são lidos da linha sem a tolerância de nomes de coluna do gerador do TXT (o {@code serie.get} do
 * Python): a planilha já chega com as colunas certas.
 */
public final class Demonstrativo {

    private static final String TRACO = " ------------------------------------------------------------------";

    private Demonstrativo() {
    }

    /** (código, CBO, quantidade). */
    private record Procedimento(String codigo, String cbo, String quantidade) {
    }

    private static List<Procedimento> procedimentos(Map<String, ?> l) {
        List<Procedimento> itens = new ArrayList<>();
        itens.add(new Procedimento(digitos(l.get("Cod_Procedimento")), digitos(l.get("Cbo")),
                digitos(l.get("Quantidade"))));
        for (int i = 1; i <= Constantes.MAX_PROCEDIMENTOS_SECUNDARIOS; i++) {
            String codigo = digitos(l.get("Sec" + i + "_Cod_Procedimento"));
            if (!codigo.isEmpty()) {
                itens.add(new Procedimento(codigo, digitos(l.get("Sec" + i + "_Cbo")),
                        digitos(l.get("Sec" + i + "_Quantidade"))));
            }
        }
        return itens;
    }

    private static List<String> cabecalho(String apac, int pagina) {
        return List.of(
                Comprovante.ESTRELAS,
                " MS/SAS/DATASUS      SISTEMA DE INFORMACOES AMBULATORIAIS            DATA COMP.",
                "               DEMONSTRATIVO DE APAC MAGNETICO (PENNA)               ",
                Comprovante.ESTRELAS,
                " NUMERO DO APAC: " + Formatacao.comDv(apac, 12) + "                                       PAG.: "
                        + rjust(Integer.toString(pagina), 4),
                "");
    }

    private static List<String> unidade(Map<String, ?> l, Estabelecimento est, String principal) {
        String cnes = fatia(zfill(Formatacao.digitos(l.get("Cnes_Executante"),
                est.cnes().isEmpty() ? "0" : est.cnes()), 7), 0, 7);
        return List.of(
                " IDENTIFICACAO DA UPS/APAC",
                " -------------------------",
                "",
                " CODIGO DA UNIDADE:             " + Formatacao.comDv(cnes, 6),
                " NOME/RAZAO SOCIAL UPS:         " + est.nome(),
                " INICIO DA VALIDADE DA APAC:    " + Formatacao.data(l.get("Inicio_Validade")),
                " FIM DA VALIDADE DO APAC:       " + Formatacao.data(l.get("Fim_Validade")),
                " PROCEDIMENTO PRINCIPAL:        " + Formatacao.comDv(principal, 9),
                " CNS DO PROFISSIONAL EXECUTANTE :" + digitos(l.get("Cns_Executante")) + "     EQUIPE INE: "
                        + texto(l.get("INE")),
                "");
    }

    private static List<String> paciente(Map<String, ?> l) {
        String sexo = Formatacao.SEXO.getOrDefault(fatia(upper(ComoPython.strip(texto(l.get("Sexo")))), 0, 1), "");
        String raca = fatia(zfill(digitos(l.get("Raca")), 2), 0, 2);
        String telefone = digitos(l.get("Telefone"));
        String logradouro = digitos(l.get("Codigo_Logradouro"));
        if (logradouro.isEmpty()) {
            logradouro = digitos(l.get("Logradouro"));
        }
        String rua = upper(texto(l.get("Rua")));
        String situacaoDeRua = fatia(upper(texto(l.get("Situacao_De_Rua"))), 0, 1);
        return List.of(
                " IDENTIFICACAO DO PACIENTE",
                " -------------------------",
                "",
                " CPF: " + Formatacao.cpf(digitos(l.get("Cpf_Paciente"))) + "   PRONTUARIO: "
                        + texto(l.get("No_Prontuario")),
                " NOME:               " + ljust(maiusculas30(l.get("Nome_Paciente")), 30) + " ",
                " LOGRADOURO:         " + rjust(logradouro, 3) + "-" + ljust(rua, 10),
                " ENDERECO:           " + ljust(fatia(rua, 0, 30), 30),
                " NUMERO:             " + ljust(texto(l.get("Numero_Endereco")), 5)
                        + "             COMPLEMENTO: " + fatia(texto(l.get("Complemento")), 0, 10),
                " CEP:                " + Formatacao.cep(digitos(l.get("Cep"))) + "                  BAIRRO: "
                        + maiusculas30(l.get("Bairro")),
                " MUNICIPIO:          " + ljust(digitos(l.get("Codigo_Municipio")), 6) + " TEL.: ("
                        + rjust(fatia(telefone, 0, 2), 2) + ")" + fatia(telefone, 2),
                " DATA DE NASCIMENTO: " + Formatacao.data(l.get("Data_Nascimento")) + "                   SEXO: "
                        + sexo,
                " UF DE NASCIMENTO OU NACIONALIDADE: " + ljust(texto(l.get("Uf_Nascimento")), 3) + "       RACA: "
                        + raca + " " + Formatacao.RACA.getOrDefault(raca, ""),
                " NOME DA MAE: " + maiusculas30(l.get("Nome_Da_Mae")),
                " NOME DO RES: " + maiusculas30(Formatacao.ou(l.get("Nome_Do_Responsavel"), l.get("Nome_Paciente"))),
                " SITUACAO DE RUA: " + (situacaoDeRua.isEmpty() ? "N" : situacaoDeRua),
                " E-MAIL: " + texto(l.get("Email")),
                TRACO,
                " C.I.D. PRINCIPAL         " + fatia(upper(texto(l.get("Cid_Princ"))), 0, 4) + " ",
                "        SECUNDARIO            " + fatia(upper(texto(l.get("Cid_Secun"))), 0, 4) + " ",
                TRACO,
                " MEDICO SOLICITANTE:",
                " CPF: " + Formatacao.cpf(digitos(l.get("Medico_Cpf"))) + "            NOME:   "
                        + maiusculas30(l.get("Nome_Profissional")),
                " CNS: " + digitos(l.get("Medico_Cns")),
                "");
    }

    /** {@code text(valor).upper()[:30]}. */
    private static String maiusculas30(Object valor) {
        return fatia(upper(texto(valor)), 0, 30);
    }

    private static List<String> realizados(List<Procedimento> procedimentos, Referencias ref) {
        List<String> linhas = new ArrayList<>(List.of(
                " PROCEDIMENTOS REALIZADOS:",
                " -------------------------",
                " CODIGO            PROCEDIMENTO        CBO.    QTD."));
        for (Procedimento p : procedimentos) {
            String descricao = fatia(ref.descricoes().getOrDefault(fatia(digitos(p.codigo()), 0, 9), ""), 0, 24);
            String qtd = p.quantidade().isEmpty() ? "0000000" : zfill(p.quantidade(), 7);
            linhas.add(" " + ljust(Formatacao.comDv(p.codigo(), 9), 12) + ljust(descricao, 24) + ljust(p.cbo(), 8)
                    + qtd);
        }
        return linhas;
    }

    private static List<String> desfecho(Map<String, ?> l, String principal, Referencias ref) {
        List<String> linhas = new ArrayList<>();
        for (String regra : ref.regrasDo(fatia(digitos(principal), 0, 9))) {
            String descricao = Formatacao.DESCRICOES_REGRAS.getOrDefault(regra, "");
            linhas.add(" ATENCAO : REGRA CONDICIONADA " + regra + (descricao.isEmpty() ? "" : ": " + descricao));
        }
        String motivo = fatia(zfill(Formatacao.digitos(l.get("Motivo_Saida"), "11"), 2), 0, 2);
        linhas.addAll(List.of(
                " MOTIVO DE SAIDA   : " + motivo + " / " + ljust(Formatacao.MOTIVO_SAIDA.getOrDefault(motivo, ""), 20),
                "",
                " DATA DA OCORRENCIA: " + Formatacao.data(l.get("Data_Alta_Obito")),
                "",
                " AUTORIZADOR: " + Formatacao.cpf(digitos(l.get("Autorizador_Cpf"))) + "       "
                        + maiusculas30(l.get("Autorizador_Nome")),
                " CNS: " + digitos(l.get("Autorizador_Cns")) + "  COD.ORGAO EMISS.: " + texto(l.get("Cod_Orgao_Emiss")),
                ""));
        return linhas;
    }

    /** {@code secao_apac}: uma página do demonstrativo, a APAC de uma linha da planilha (linhas unidas por CRLF). */
    public static String secao(Map<String, ?> linha, int pagina, Estabelecimento est, Referencias ref) {
        String apac = fatia(zfill(digitos(linha.get("Numero_Apac")), 13), 0, 13);
        List<Procedimento> procedimentos = procedimentos(linha);
        String principal = procedimentos.get(0).codigo();
        List<String> partes = new ArrayList<>(cabecalho(apac, pagina));
        partes.addAll(unidade(linha, est, principal));
        partes.addAll(paciente(linha));
        partes.addAll(realizados(procedimentos, ref));
        partes.addAll(desfecho(linha, principal, ref));
        return String.join("\r\n", partes);
    }

    /** O arquivo inteiro: uma seção por linha (páginas a partir de 1), CRLF no fim, cp1252 ({@code ?} no que não couber). */
    public static byte[] bytes(List<? extends Map<String, ?>> planilha, Estabelecimento est, Referencias ref) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < planilha.size(); i++) {
            if (i > 0) {
                sb.append("\r\n");
            }
            sb.append(secao(planilha.get(i), i + 1, est, ref));
        }
        return Formatacao.cp1252Tolerante(sb.append("\r\n").toString());
    }

    /**
     * Onde o {@code gerar_demonstrativo} grava sem destino: {@code <base>/<competência>/demonstrativo/}
     * {@code Demonstrativo_<APAC da primeira linha>.TXT}.
     */
    public static Path destinoPadrao(List<? extends Map<String, ?>> planilha, Configuracao config, Path base) {
        List<String> linhas = new ArrayList<>();
        for (Map<String, ?> l : planilha) {
            linhas.addAll(Blocos.daApac(l, config));
        }
        String competencia = Cabecalho.competencia(linhas);
        Object primeira = planilha.isEmpty() ? null : planilha.get(0).get("Numero_Apac");
        return base.resolve(competencia.isEmpty() ? Historico.SEM_COMPETENCIA : competencia)
                .resolve("demonstrativo")
                .resolve("Demonstrativo_" + fatia(Formatacao.digitos(primeira, "APAC"), 0, 13) + ".TXT");
    }

    /** {@code gerar_demonstrativo}: grava o demonstrativo em {@code destino} (criando a pasta) e devolve o caminho. */
    public static Path gravar(List<? extends Map<String, ?>> planilha, Estabelecimento est, Referencias ref,
            Path destino) throws IOException {
        Path pai = destino.toAbsolutePath().getParent();
        if (pai != null) {
            Files.createDirectories(pai);
        }
        Files.write(destino, bytes(planilha, est, ref));
        return destino;
    }
}
