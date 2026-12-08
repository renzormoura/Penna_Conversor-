package br.com.penna.nucleo.layout;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Linhas;
import br.com.penna.nucleo.core.Texto;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Blocos 06 (CID principal) e 13 (procedimentos) e as linhas de uma APAC ({@code penna/layout/blocks.py}). */
public final class Blocos {

    private Blocos() {
    }

    /**
     * {@code build_cid_block}: bloco 06, {@code 06} + competência + nº da APAC (13) + CID. O sistema antigo grava o CID
     * como digitado ({@code H40} = 3 caracteres, sem completar). Vazio quando a linha não tem CID principal.
     */
    public static String cid(Map<String, ?> linha) {
        String cid = Texto.cortar(Texto.maiusculas(Linhas.valorOuPadrao(linha, "Cid_Princ", ""))
                .replaceAll("[^A-Z0-9]", ""), 4);
        if (cid.isEmpty()) {
            return "";
        }
        return "06" + Derivados.competencia(linha) + Derivados.numeroApac(linha) + cid;
    }

    /**
     * {@code build_action_block}: bloco 13, {@code 13} + competência + nº da APAC (13) + procedimento (10) + CBO (6) +
     * quantidade (7), completado com espaços até 97 caracteres.
     */
    public static String procedimento(Map<String, ?> linha, String campoCodigo, String campoCbo, String campoQuantidade) {
        String codigo = Texto.alinharDireita(Linhas.valorOuPadrao(linha, campoCodigo, ""), 10, '0');
        String cbo = Texto.alinharDireita(Linhas.valorOuPadrao(linha, campoCbo, ""), 6, '0');
        String quantidade = Texto.alinharDireita(Linhas.valorOuPadrao(linha, campoQuantidade, ""), 7, '0');
        String bloco = "13" + Derivados.competencia(linha) + Derivados.numeroApac(linha) + codigo + cbo + quantidade;
        return CorpoApac.completar(bloco, Constantes.LARGURA_PROCEDIMENTO);
    }

    /** {@code build_secondary_block}: bloco 13 do procedimento secundário {@code SecN}; vazio se a linha não o tem. */
    public static String secundario(Map<String, ?> linha, int indice) {
        String campoCodigo = "Sec" + indice + "_Cod_Procedimento";
        if (Linhas.valorOuPadrao(linha, campoCodigo, "").isEmpty()) {
            return "";
        }
        return procedimento(linha, campoCodigo, "Sec" + indice + "_Cbo", "Sec" + indice + "_Quantidade");
    }

    /** {@code build_patient_lines}: as linhas de uma APAC: corpo (14), CID (06), principal (13) e secundários (13). */
    public static List<String> daApac(Map<String, ?> linha, Configuracao config) {
        List<String> linhas = new ArrayList<>();
        linhas.add(CorpoApac.deLinha(linha, config).renderizar());
        linhas.add(cid(linha));
        linhas.add(procedimento(linha, "Cod_Procedimento", "Cbo", "Quantidade"));
        for (int i = 1; i <= Constantes.MAX_PROCEDIMENTOS_SECUNDARIOS; i++) {
            linhas.add(secundario(linha, i));
        }
        linhas.removeIf(l -> ComoPython.strip(l).isEmpty());
        return linhas;
    }
}
