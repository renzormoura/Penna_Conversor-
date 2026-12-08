package br.com.penna.nucleo.remessa;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.layout.Blocos;
import br.com.penna.nucleo.layout.Cabecalho;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Contagens oficiais do TXT, como o RELEXP ({@code calcular_resumo} de {@code history.py}).
 *
 * @param competencia a competência do cabeçalho ({@code 000000} se não houver)
 * @param qtdeApacs quantas APACs (linhas do bloco 14)
 * @param registros quantas linhas o TXT tem, com o cabeçalho
 * @param checksum o campo de controle do cabeçalho
 */
public record Resumo(String competencia, int qtdeApacs, int registros, String checksum) {

    /** Monta as linhas do TXT (sem o cabeçalho) e conta. */
    public static Resumo calcular(List<? extends Map<String, ?>> planilha, Configuracao config) {
        List<String> linhas = new ArrayList<>();
        for (Map<String, ?> linha : planilha) {
            linhas.addAll(Blocos.daApac(linha, config));
        }
        int apacs = (int) linhas.stream().filter(l -> l.startsWith("14")).count();
        return new Resumo(Cabecalho.competencia(linhas), apacs, linhas.size() + 1, Cabecalho.checksum(linhas));
    }
}
