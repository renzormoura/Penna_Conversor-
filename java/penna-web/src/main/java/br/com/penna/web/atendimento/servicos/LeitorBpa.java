package br.com.penna.web.atendimento.servicos;

import br.com.penna.web.servicos.ErroUsuario;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lê uma remessa de BPA (do Penna, do BPA-Mag ou de outro sistema) nos mesmos campos da digitação. Os layouts antigos são
 * a mesma linha, só que mais curta: o que não existia fica vazio.
 */
public final class LeitorBpa {

    /** Uma linha, com a folha e a sequência que tinha no arquivo. */
    public record Linha(int folha, int sequencia, Map<String, String> campos) {
    }

    public record Lido(String apresentacao, String orgao, String destino, int folhas, int controle, List<Linha> linhas,
            List<String> avisos) {
    }

    private LeitorBpa() {
    }

    private static String fatia(String l, int de, int ate) {
        return l.length() < de ? "" : l.substring(de - 1, Math.min(ate, l.length())).strip();
    }

    /** Campo numérico: brancos e "tudo zero" são "não informado" (é como outros sistemas mandam CPF e CNS vazios). */
    private static String num(String l, int de, int ate) {
        String v = fatia(l, de, ate);
        return v.matches("0*") ? "" : v;
    }

    private static int inteiro(String v) {
        return v.matches("\\d{1,9}") ? Integer.parseInt(v) : 0;
    }

    private static String data(String l, int de, int ate) {
        String v = fatia(l, de, ate);
        return v.matches("\\d{8}") ? v.substring(0, 4) + "-" + v.substring(4, 6) + "-" + v.substring(6) : "";
    }

    private static String semZeros(String v) {
        return v.replaceFirst("^0+(?=\\d)", "");
    }

    public static Lido ler(byte[] arquivo) {
        // DOS (850) e Windows só diferem nos acentos, que o layout não usa
        String[] l = new String(arquivo, StandardCharsets.ISO_8859_1).replace("\u001A", "").split("\r?\n");
        if (!l[0].startsWith("01#BPA#")) {
            throw new ErroUsuario("Este arquivo não é uma remessa de BPA: a primeira linha devia começar com 01#BPA#.");
        }
        List<Linha> linhas = new ArrayList<>();
        List<String> avisos = new ArrayList<>();
        long soma = 0;
        for (int i = 1; i < l.length; i++) {
            if (l[i].isBlank()) {
                continue;
            }
            String tipo = fatia(l[i], 1, 2);
            if ("02".equals(tipo)) {
                linhas.add(consolidada(l[i]));
            } else if ("03".equals(tipo)) {
                linhas.add(individual(l[i]));
            } else {
                avisos.add("A linha " + (i + 1) + " não é de BPA e foi ignorada.");
                continue;
            }
            Map<String, String> c = linhas.get(linhas.size() - 1).campos();
            soma += (c.get("procedimento").matches("\\d{1,10}") ? Long.parseLong(c.get("procedimento")) : 0) + inteiro(c.get("quantidade"));
        }
        if (inteiro(fatia(l[0], 14, 19)) != linhas.size()) {
            avisos.add("O cabeçalho diz " + inteiro(fatia(l[0], 14, 19)) + " linha(s), mas o arquivo tem " + linhas.size() + ".");
        }
        int controle = inteiro(fatia(l[0], 26, 29));
        if (controle != soma % 1111 + 1111) {
            avisos.add("O campo de controle não confere: o arquivo pode ter sido alterado depois de gerado.");
        }
        return new Lido(fatia(l[0], 8, 13), fatia(l[0], 30, 59), fatia(l[0], 80, 119), inteiro(fatia(l[0], 20, 25)), controle,
                linhas, avisos);
    }

    private static Linha consolidada(String l) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("instrumento", "C");
        m.put("cnes", fatia(l, 3, 9));
        m.put("competencia", fatia(l, 10, 15));
        m.put("cbo", num(l, 16, 21));
        m.put("procedimento", fatia(l, 27, 36));
        m.put("idade", num(l, 37, 39).isEmpty() ? "" : semZeros(fatia(l, 37, 39)));
        m.put("quantidade", semZeros(fatia(l, 40, 45)));
        return new Linha(inteiro(fatia(l, 22, 24)), inteiro(fatia(l, 25, 26)), m);
    }

    private static Linha individual(String l) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("instrumento", "I");
        m.put("cnes", fatia(l, 3, 9));
        m.put("competencia", fatia(l, 10, 15));
        m.put("prof_cns", num(l, 16, 30));
        m.put("cbo", num(l, 31, 36));
        m.put("dia", data(l, 37, 44));
        m.put("procedimento", fatia(l, 50, 59));
        m.put("cns", num(l, 60, 74));
        m.put("sexo", fatia(l, 75, 75));
        m.put("municipio_ibge", num(l, 76, 81));
        m.put("cid", fatia(l, 82, 85));
        m.put("quantidade", semZeros(fatia(l, 89, 94)));
        m.put("carater", num(l, 95, 96));
        m.put("autorizacao", num(l, 97, 109));
        m.put("nome", fatia(l, 113, 142));
        m.put("nascimento", data(l, 143, 150));
        m.put("raca", num(l, 151, 152));
        m.put("etnia", num(l, 153, 156));
        m.put("nacionalidade", num(l, 157, 159));
        m.put("servico", num(l, 160, 162));
        m.put("classificacao", num(l, 163, 165));
        m.put("cnpj", num(l, 178, 191));
        m.put("cep", num(l, 192, 199));
        m.put("cod_logradouro", num(l, 200, 202));
        m.put("endereco", fatia(l, 203, 232));
        m.put("complemento", fatia(l, 233, 242));
        m.put("numero", fatia(l, 243, 247));
        m.put("bairro", fatia(l, 248, 277));
        m.put("telefone", num(l, 278, 288));
        m.put("email", fatia(l, 289, 328));
        m.put("ine", num(l, 329, 338));
        m.put("cpf", num(l, 339, 349));
        m.put("situacao_rua", fatia(l, 350, 350));
        m.put("sem_cpf", fatia(l, 351, 351));
        return new Linha(inteiro(fatia(l, 45, 47)), inteiro(fatia(l, 48, 49)), m);
    }
}
