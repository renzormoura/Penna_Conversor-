package br.com.penna.nucleo.layout;

import br.com.penna.nucleo.config.Configuracao;
import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Competencia;
import br.com.penna.nucleo.core.Linhas;
import br.com.penna.nucleo.core.Texto;
import java.util.Map;

/** Valores derivados da linha da planilha usados por mais de um bloco do TXT ({@code penna/layout/derived.py}). */
public final class Derivados {

    private Derivados() {
    }

    /**
     * {@code competence_from_row}: competência {@code AAAAMM} do formulário, ou {@code 000000} se nenhum mês é
     * identificável (o {@code 000000} preserva a largura fixa do layout).
     */
    public static String competencia(Map<String, ?> linha) {
        String c = Competencia.doFormulario(linha);
        return c.isEmpty() ? Constantes.COMPETENCIA_INDEFINIDA : c;
    }

    /** {@code uf_from_row}: código da UF (2 caracteres): coluna própria, senão órgão emissor, senão nº da APAC. */
    public static String uf(Map<String, ?> linha, String numeroApac) {
        String valor = Linhas.valor(linha, "Codigo_UF", "Código_UF", "UF", "AP_CODUF");
        if (valor.isEmpty()) {
            valor = ComoPython.fatia(ComoPython.digitos(Linhas.valor(linha, "Cod_Orgao_Emiss")), 0, 2);
        }
        if (valor.isEmpty()) {
            valor = ComoPython.fatia(ComoPython.digitos(numeroApac), 0, 2);
        }
        return ComoPython.zfill(ComoPython.fatia(valor, -2), 2);
    }

    /**
     * {@code ibge_code}: código IBGE do município, 6 dígitos + espaço (sem o dígito verificador), como no arquivo real.
     * Sem valor na linha, usa o padrão do config; sem nenhum, 7 espaços.
     */
    public static String ibge(Map<String, ?> linha, Configuracao config) {
        String d = Texto.digitos(Linhas.valorOuPadrao(linha, "Codigo_Municipio",
                Linhas.valorOuPadrao(linha, "IBGE", "")));
        if (Texto.tamanho(d) < 6) {
            d = Texto.digitos(config.padroes().get("Codigo_Municipio"));
        }
        return Texto.tamanho(d) >= 6 ? Texto.cortar(d, 6) + " " : " ".repeat(7);
    }

    /**
     * {@code numeric_field}: zeros à esquerda se há dígitos, brancos se não há. Não corta: dígitos a mais alargam o
     * campo, como no Python. Texto não numérico ({@code AMB}) é descartado, como no sistema original.
     */
    public static String campoNumerico(Object valor, int largura) {
        String d = Texto.digitos(valor);
        return d.isEmpty() ? " ".repeat(largura) : ComoPython.zfill(d, largura);
    }

    /** {@code apac_number}: o nº da APAC nos blocos 06 e 13, 13 caracteres (confirmado no arquivo real). */
    public static String numeroApac(Map<String, ?> linha) {
        // o número copiado da lista oficial vem com hífen antes do dígito verificador (123456789012-3)
        String numero = Linhas.valorOuPadrao(linha, "Numero_Apac", "0");
        if (numero.matches("[0-9]{12}-[0-9]")) {
            numero = numero.substring(0, 12) + numero.substring(13);
        }
        return Texto.alinharDireita(numero, 13, '0');
    }
}
