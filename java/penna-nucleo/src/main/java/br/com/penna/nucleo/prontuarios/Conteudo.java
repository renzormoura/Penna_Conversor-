package br.com.penna.nucleo.prontuarios;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Identificadores;
import br.com.penna.nucleo.fichas.Constantes;
import br.com.penna.nucleo.fichas.TextoFicha;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Conteúdo do prontuário: paciente vira células do modelo ({@code penna.prontuarios.conteudo}, puro, sem PDF). */
public final class Conteudo {

    private Conteudo() {
    }

    /** Só os dígitos, com zeros à esquerda até {@code tamanho} (o Excel guarda CPF e CNS como número e perde os zeros). */
    static String digitos(String valor, int tamanho) {
        String d = ComoPython.digitos(valor);
        int n = d.codePointCount(0, d.length());
        return !d.isEmpty() && n < tamanho ? ComoPython.zfill(d, tamanho) : d;
    }

    static String nascimento(String dia, String mes, String ano) {
        if (dia.isEmpty() || mes.isEmpty() || ano.isEmpty()) {
            return "";
        }
        return ComoPython.zfill(dia, 2) + "/" + ComoPython.zfill(mes, 2) + "/" + ano;
    }

    /** Sigla do tipo da via (RUA, AV., EST.); código que o programa não conhece fica como veio na LISTAGEM. */
    static String tipoDaVia(String codigo) {
        String semZeros = ComoPython.tirarEsquerda(codigo, '0');
        return Constantes.TIPOS_LOGRADOURO.getOrDefault(semZeros, codigo);
    }

    /** {@code RUA NOME, 123 - BAIRRO - CIDADE}: uma linha de texto que o bloco do modelo quebra se for longa. */
    static String endereco(String logradouro, String rua, String numero, String bairro, String cidade) {
        List<String> partesVia = new ArrayList<>();
        for (String p : new String[] {tipoDaVia(logradouro), rua}) {
            if (!p.isEmpty()) {
                partesVia.add(p);
            }
        }
        String via = String.join(" ", partesVia);
        String primeira = !via.isEmpty() && !numero.isEmpty() ? via + ", " + numero : !via.isEmpty() ? via : numero;
        List<String> partes = new ArrayList<>();
        for (String p : new String[] {primeira, bairro, cidade}) {
            if (!p.isEmpty()) {
                partes.add(p);
            }
        }
        return String.join(" - ", partes);
    }

    /** As células do modelo preenchidas com os dados do paciente (só as que têm valor); o resto fica em branco. */
    public static Map<String, String> montarProntuario(Map<?, ?> paciente) {
        java.util.function.Function<String, String> p = c -> TextoFicha.valorTexto(paciente.get(c));
        String cpf = digitos(p.apply("CPF"), 11);
        String sexo = ComoPython.upper(p.apply("SEXO"));
        String cor = p.apply("COR");
        Map<String, String> celulas = new LinkedHashMap<>();
        celulas.put("A6", digitos(p.apply("CNS"), 15));
        celulas.put("E6", nascimento(p.apply("DIA"), p.apply("MES"), p.apply("ANO")));
        celulas.put("A9", cpf.codePointCount(0, cpf.length()) == 11 ? Identificadores.formatarCpf(cpf) : cpf);
        celulas.put("E9", Constantes.SEXOS.getOrDefault(sexo, sexo));
        celulas.put("A12", p.apply("NOME DO PACIENTE"));
        celulas.put("E12", Constantes.RACAS.getOrDefault(cor,
                Constantes.RACAS.getOrDefault(ComoPython.tirarEsquerda(cor, '0'), cor)));
        celulas.put("A15", p.apply("NOME DA MAE"));
        celulas.put("E15", p.apply("TELEFONE"));
        celulas.put("A18", endereco(p.apply("LOGRADOURO"), p.apply("ENDERECO"), p.apply("NUMERO"),
                p.apply("BAIRRO"), p.apply("CIDADE")));
        celulas.put("E18", p.apply("PRONTUARIO"));
        celulas.values().removeIf(String::isEmpty);
        return celulas;
    }
}
