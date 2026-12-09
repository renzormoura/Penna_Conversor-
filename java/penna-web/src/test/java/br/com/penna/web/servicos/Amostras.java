package br.com.penna.web.servicos;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** Dados <b>fictícios</b> para os testes da ficha (nenhuma pessoa real; CPF e CNS gerados por fórmula). */
final class Amostras {

    private static final AtomicInteger CONTADOR = new AtomicInteger();
    private static final String[] NOMES = {"MARIA CLARA DE ALMEIDA", "JOAO PEDRO SANTOS", "ANA PAULA LIMA",
        "CARLOS EDUARDO SOUZA", "JULIA FERNANDES ROCHA"};

    private Amostras() {
    }

    /** CPF válido a partir de 9 dígitos (calcula os dois verificadores). */
    static String cpfComDigitos(String base9) {
        int[] d = new int[11];
        for (int i = 0; i < 9; i++) {
            d[i] = base9.charAt(i) - '0';
        }
        for (int tamanho = 9; tamanho <= 10; tamanho++) {
            int soma = 0;
            for (int i = 0; i < tamanho; i++) {
                soma += d[i] * (tamanho + 1 - i);
            }
            d[tamanho] = (soma * 10 % 11) % 10;
        }
        StringBuilder sb = new StringBuilder();
        for (int x : d) {
            sb.append(x);
        }
        return sb.toString();
    }

    /** CNS provisório válido (começa com 7, 8 ou 9): ajusta os últimos dígitos até a soma fechar em 0 módulo 11. */
    static String cnsProvisorio(String base14) {
        for (int ajuste = 0; ajuste < 10; ajuste++) {
            String base = base14.substring(0, 13) + (char) ('0' + (base14.charAt(13) - '0' + ajuste) % 10);
            for (int ultimo = 0; ultimo < 10; ultimo++) {
                String c = base + ultimo;
                int soma = 0;
                for (int i = 0; i < 15; i++) {
                    soma += (c.charAt(i) - '0') * (15 - i);
                }
                if (soma % 11 == 0) {
                    return c;
                }
            }
        }
        throw new IllegalArgumentException("sem dígito possível");
    }

    /** Paciente de mentira, com CPF único e válido a cada chamada; {@code mudancas} vem em pares chave/valor. */
    static Map<String, Object> paciente(String... mudancas) {
        int n = CONTADOR.incrementAndGet();
        Map<String, Object> d = new HashMap<>();
        d.put("cpf", cpfComDigitos(String.format("%09d", 100000000 + n)));
        d.put("cns", "");
        d.put("nome", NOMES[n % NOMES.length] + " " + n);
        d.put("mae", "JOANA DE ALMEIDA");
        d.put("nascimento", "19900315");
        d.put("sexo", "F");
        d.put("raca", "03");
        d.put("nacionalidade", "10");
        d.put("cep", "26700000");
        d.put("logradouro", "RUA DAS FLORES");
        d.put("cod_logradouro", "081");
        d.put("numero", "100");
        d.put("bairro", "CENTRO");
        d.put("municipio_ibge", "330280");
        d.put("municipio_nome", "MENDES");
        d.put("telefone", "24999990000");
        for (int i = 0; i < mudancas.length; i += 2) {
            d.put(mudancas[i], mudancas[i + 1]);
        }
        return d;
    }

    static Map<String, Object> com(Map<String, Object> base, String... mudancas) {
        Map<String, Object> d = new HashMap<>(base);
        for (int i = 0; i < mudancas.length; i += 2) {
            d.put(mudancas[i], mudancas[i + 1]);
        }
        return d;
    }
}
