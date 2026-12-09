package br.com.penna.nucleo.fichas;

import br.com.penna.nucleo.core.ComoPython;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * O conteúdo da ficha ({@code penna.cards.content}): a linha da planilha vira o que se escreve sobre o modelo e o que
 * vai para a página final. Puro, sem PDF.
 *
 * <p>Comportamentos do Python mantidos de propósito: um valor {@code NaN} na linha para a cópia das colunas (as que
 * vêm depois dele ficam de fora); um infinito é {@link ArithmeticException}; o início da validade nos extras sem a
 * coluna do fim na linha é {@link IllegalArgumentException} (o {@code ValueError} do {@code list.index}).
 */
public final class Conteudo {

    private static final String S = Constantes.S;
    private static final Pattern CAIXA = Pattern.compile("\\(" + S + "*\\)");
    private static final Pattern TIPO_RUA = Pattern.compile("^((?:RUA|AV\\.?|AVENIDA|EST\\.?|ESTRADA|TRAVESSA|ALAMEDA)"
            + "(?:" + S + "+[A-Z]\\.)?)" + S + "+(.*)$",
            Pattern.UNIX_LINES | Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern SEPARA_CID = Pattern.compile("[,;/" + S.substring(1, S.length() - 1) + "]+");
    private static final Set<String> MOTIVOS_65 = Set.of("11", "12", "14", "15");

    private Conteudo() {
    }

    /** {@code _caixa}: marca o primeiro {@code (      )} do texto com um X, sem mudar o tamanho. */
    public static String caixa(String texto, boolean marcado) {
        if (!marcado) {
            return texto;
        }
        Matcher m = CAIXA.matcher(texto);
        if (!m.find()) {
            return texto;
        }
        int interno = texto.codePointCount(m.start(), m.end()) - 2;
        int meio = Math.max(interno / 2, 0);
        String dentro = " ".repeat(meio) + "X" + " ".repeat(Math.max(interno - meio - 1, 0));
        return texto.substring(0, m.start()) + "(" + dentro + ")" + texto.substring(m.end());
    }

    /** {@code _caixa_do_codigo}: marca a caixa que antecede o código (ex.: motivo de saída 11). */
    public static String caixaDoCodigo(String texto, String codigo) {
        if (codigo.isEmpty() || texto.isEmpty()) {
            return texto;
        }
        Matcher m = Pattern.compile("\\(" + S + "*\\)(" + S + "*)" + Pattern.quote(codigo) + "(?!" + Constantes.D + ")")
                .matcher(texto);
        if (!m.find()) {
            return texto;
        }
        return texto.substring(0, m.start()) + caixa(texto.substring(m.start(), m.end()), true)
                + texto.substring(m.end());
    }

    // ------------------------------------------------------------------ blocos

    private static String rotuloCelula(Modelo modelo, int linha, int coluna) {
        for (int c = coluna - 1; c > 0; c--) {
            int[] a = modelo.ancre(linha, c);
            Modelo.Celula info = modelo.celula(a[0], a[1]);
            if (info == null) {
                continue;
            }
            String texto = ComoPython.strip(info.valor());
            if (!texto.isEmpty()) {
                return texto.endsWith(":") ? texto : "";
            }
        }
        for (int l = linha - 1; l > Math.max(linha - 4, 0); l--) {
            int[] a = modelo.ancre(l, coluna);
            Modelo.Celula info = modelo.celula(a[0], a[1]);
            if (info == null) {
                continue;
            }
            String texto = ComoPython.strip(info.valor());
            if (!texto.isEmpty()) {
                return texto.endsWith(":") ? texto : "";
            }
        }
        return "";
    }

    private static List<Ficha.Bloco> montarBlocos(Modelo modelo, Map<String, String> sobre,
            Map<String, List<Ficha.Item>> adicionais) {
        List<Ficha.Bloco> blocos = new ArrayList<>();
        for (Modelo.Secao secao : modelo.secoes()) {
            List<Ficha.Item> itens = new ArrayList<>();
            for (int linha = secao.inicio(); linha <= secao.fim(); linha++) {
                for (int coluna = 1; coluna <= modelo.nColunas(); coluna++) {
                    Modelo.Celula info = modelo.celula(linha, coluna);
                    if (info == null) {
                        continue;
                    }
                    int[] faixa = modelo.mesclagem(linha, coluna);
                    if (faixa != null && (faixa[0] != linha || faixa[1] != coluna)) {
                        continue;                       // só a âncora da mesclagem
                    }
                    String ref = Constantes.ref(linha, coluna);
                    String valor = ComoPython.strip(sobre.getOrDefault(ref, info.valor()));
                    if (valor.isEmpty() || valor.codePoints().noneMatch(Constantes::alfanumerico)) {
                        continue;
                    }
                    if (valor.endsWith(":") && !sobre.containsKey(ref)) {
                        continue;                       // rótulo do próprio formulário
                    }
                    String rotulo = rotuloCelula(modelo, linha, coluna);
                    itens.add(new Ficha.Item(rotulo.isEmpty() ? ref : rotulo, valor, "texto"));
                }
            }
            itens.addAll(adicionais.getOrDefault(secao.titulo(), List.of()));
            if (!itens.isEmpty()) {
                blocos.add(new Ficha.Bloco(secao.titulo(), itens));
            }
        }
        return blocos;
    }

    private static Set<Integer> linhasEmBranco(Modelo modelo, Map<String, String> sobre, Set<Integer> ocultar) {
        Set<Integer> brancas = new HashSet<>();
        for (int linha = 1; linha <= modelo.linhasTotal(); linha++) {
            if (modelo.alturas().get(linha - 1) <= 0 || ocultar.contains(linha)) {
                continue;
            }
            boolean mesclada = false;
            for (int c = 1; c <= modelo.nColunas(); c++) {
                if (modelo.mesclagem(linha, c) != null) {
                    mesclada = true;
                    break;
                }
            }
            if (mesclada) {
                continue;
            }
            boolean temTinta = false;
            for (int coluna = 1; coluna <= modelo.nColunas(); coluna++) {
                Modelo.Celula info = modelo.celula(linha, coluna);
                if (info == null) {
                    continue;
                }
                String texto = sobre.getOrDefault(Constantes.ref(linha, coluna), info.valor());
                String fundo = ComoPython.upper(ComoPython.tirarEsquerda(info.fill() == null ? "" : info.fill(), '#'));
                if (!texto.isEmpty() && !ComoPython.strip(texto).isEmpty() || !info.bordas().isEmpty()
                        || !fundo.isEmpty() && !fundo.equals("FFFFFF")) {
                    temTinta = true;
                    break;
                }
            }
            if (!temTinta) {
                brancas.add(linha);
            }
        }
        return brancas;
    }

    // ------------------------------------------------------------------ montagem

    /** Estado da montagem de uma ficha (as funções aninhadas do Python). */
    private static final class Montagem {
        final Map<String, String> valores = new LinkedHashMap<>();
        final Set<String> cobertos = new LinkedHashSet<>();
        final Set<String> exibidos = new HashSet<>();
        final Map<String, String> sobre = new LinkedHashMap<>();

        String definir(String valor, String... coords) {
            String texto = TextoFicha.valorTexto(valor);
            for (String ref : coords) {
                sobre.put(ref, texto);
            }
            if (!texto.isEmpty()) {
                exibidos.add(texto);
            }
            return texto;
        }

        String get(String coluna) {
            return valores.getOrDefault(coluna, "");
        }

        /** Primeiro valor não vazio; vazio e vencedor ficam cobertos, o candidato com valor que perdeu não. */
        String pegar(String... colunas) {
            String vencedor = null;
            for (String coluna : colunas) {
                if (!get(coluna).isEmpty() && vencedor == null) {
                    vencedor = coluna;
                }
            }
            for (String coluna : colunas) {
                if (coluna.equals(vencedor) || get(coluna).isEmpty()) {
                    cobertos.add(coluna);
                }
            }
            return vencedor != null ? TextoFicha.formatar(vencedor, valores.get(vencedor)) : "";
        }
    }

    /**
     * {@code montar_ficha}: a linha da planilha no preenchimento do modelo.
     *
     * @param linha a linha ({@code {coluna: valor}}; chaves e valores passam por {@link TextoFicha#valorTexto})
     * @param estabelecimento o nome do estabelecimento ({@link TextoFicha#nomeEstabelecimento})
     * @param descricoes {@code {9 dígitos: descrição}} da S_PA ({@link TextoFicha#descricoes})
     */
    public static Ficha montar(Modelo modelo, Map<?, ?> linha, String estabelecimento,
            Map<String, String> descricoes) {
        Montagem f = new Montagem();
        if (linha != null) {
            for (Map.Entry<?, ?> e : linha.entrySet()) {
                String chave;
                String valor;
                try {
                    chave = TextoFicha.valorTexto(e.getKey());
                    valor = TextoFicha.valorTexto(e.getValue());
                } catch (IllegalArgumentException nan) {
                    break;      // o ValueError do Python interrompe a cópia; o que já foi copiado fica
                }
                f.valores.put(chave, valor);
            }
        }
        Map<String, String> sobre = f.sobre;
        Set<Integer> ocultar = new HashSet<>();
        Set<List<Integer>> suprimir = new HashSet<>();

        // cabeçalho
        String estab = estabelecimento == null ? "" : estabelecimento;
        String cnesExec = f.pegar("Cnes_Executante");
        f.definir(ComoPython.strip(cnesExec + " " + estab), "I2", "I70");
        f.definir(f.pegar("Numero_Apac"), "J3", "J71");
        f.definir(f.pegar("Cod_Orgao_Emiss"), "U3", "U71");
        String procBruto = f.pegar("Cod_Procedimento");
        String modeloProc = ou(modelo.valorOriginal("C5"));
        if (modeloProc.isEmpty()) {
            modeloProc = ou(modelo.valorOriginal("C36"));
        }
        if (modeloProc.isEmpty()) {
            for (int r = 36; r < 46; r++) {
                String v = ou(modelo.valorOriginal("C" + r));
                if (v.isEmpty()) {
                    v = modelo.valor(r, 4);
                }
                if (!v.isEmpty()) {
                    modeloProc = v;
                    break;
                }
            }
        }
        if (modeloProc.isEmpty()) {
            modeloProc = ou(modelo.valorOriginal("D36"));
        }
        f.definir(TextoFicha.procedimentoCompleto(procBruto, modeloProc, descricoes), "C5", "C73");

        // dados do paciente
        f.definir(f.pegar("Cns_Paciente"), "C9");
        f.definir(f.pegar("Cpf_Paciente"), "K9");
        f.definir(f.pegar("Telefone"), "S9");
        f.definir(f.pegar("Nome_Paciente"), "G10");

        String sexoBruto = f.get("Sexo");
        f.cobertos.add("Sexo");
        if (!sexoBruto.isEmpty()) {
            String letra = ComoPython.upper(ComoPython.fatia(sexoBruto, 0, 1));
            f.definir(letra, "C12");
            f.definir(Constantes.SEXOS.getOrDefault(letra, ""), "D12");
        }
        f.definir(f.pegar("Data_Nascimento"), "K12");

        String racaBruta = f.get("Raca");
        f.cobertos.add("Raca");
        if (!racaBruta.isEmpty()) {
            f.definir(racaBruta, "U12");
            f.definir(Constantes.RACAS.getOrDefault(racaBruta, ""), "V12");
        }
        f.definir(f.pegar("Nome_Da_Mae"), "F13");

        f.cobertos.add("Cep");
        f.definir(TextoFicha.formatarCep(f.get("Cep")), "C15");

        // logradouro: código da via (J15), tipo (K15) e nome (L15)
        String codVia = f.get("Codigo_Logradouro");
        if (codVia.isEmpty()) {
            codVia = ComoPython.digitos(f.get("Logradouro"));
        }
        String rua = f.get("Rua");
        if (rua.isEmpty() && !f.get("Logradouro").isEmpty() && codVia.isEmpty()) {
            rua = f.get("Logradouro");
        }
        f.cobertos.add("Codigo_Logradouro");
        f.cobertos.add("Logradouro");
        f.cobertos.add("Rua");
        String tipo = Constantes.TIPOS_LOGRADOURO.getOrDefault(codVia, "");
        if (tipo.isEmpty() && !rua.isEmpty()) {
            Matcher m = TIPO_RUA.matcher(rua);
            if (m.find()) {
                tipo = ComoPython.upper(m.group(1));
                rua = m.group(2);
            } else {
                tipo = "";
            }
        } else if (!tipo.isEmpty()) {
            String semPonto = tirarDireita(tipo, ".");
            if (ComoPython.upper(rua).startsWith(semPonto)) {
                rua = tirar(ComoPython.fatia(rua, semPonto.codePointCount(0, semPonto.length())), " .-");
            }
        }
        f.definir(codVia, "J15");
        f.definir(tipo, "K15");
        f.definir(rua, "L15");
        f.definir(f.pegar("Numero_Endereco"), "X15");
        f.definir(f.pegar("Complemento"), "F16");
        f.definir(f.pegar("Bairro"), "J16");
        f.definir(f.pegar("Nome_Municipio", "Codigo_Municipio", "IBGE"), "U16");

        // dados do solicitante
        f.definir(f.pegar("Cnes_Solicitante"), "C21");
        f.definir(estab, "K21");
        f.definir(f.pegar("Nome_Profissional", "Medico_Nome", "Autorizador_Nome"), "K22");
        f.definir(f.pegar("Medico_Cns", "Autorizador_Cns"), "J23");
        String cbo = f.pegar("Cbo");
        f.definir(cbo, "Q23");
        f.definir(f.pegar("Data_Solicitacao"), "H24");

        // emissor da OCI
        f.definir(f.pegar("Medico_Nome", "Autorizador_Nome", "Nome_Profissional"), "G29");
        f.definir(f.pegar("Data_Emissao", "Data_Autorizacao"), "V29");
        f.definir(f.pegar("Medico_Cns", "Autorizador_Cns"), "F30");
        f.definir(cbo, "N30");
        String cnesTerceiro = f.get("Cnes_Terceiro");
        f.cobertos.add("Cnes_Terceiro");
        f.definir(cnesTerceiro.isEmpty() ? "PROPRIO" : cnesTerceiro, "N35");
        f.definir(cbo, "T35");

        // procedimentos: código -> {quantidade, colunas}
        Map<String, String[]> entradas = new HashMap<>();
        registrar(f, entradas, "Cod_Procedimento", "Cbo", "Quantidade");
        for (int i = 1; i < 9; i++) {
            registrar(f, entradas, "Sec" + i + "_Cod_Procedimento", "Sec" + i + "_Cbo", "Sec" + i + "_Quantidade");
        }
        for (Modelo.LinhaCodigo lc : modelo.procLinhas()) {
            if (!entradas.containsKey(lc.codigo())) {
                ocultar.add(lc.linha());        // procedimento que o paciente não fez
                continue;
            }
            String original = modelo.valor(lc.linha(), 2);
            f.definir(caixa(original.isEmpty() ? "(       )" : original, true), "B" + lc.linha());
            String qtd = cobrirTrio(f, entradas, lc.codigo());
            if (!qtd.isEmpty()) {
                f.definir(qtd, "W" + lc.linha());
            }
        }
        for (Modelo.LinhaCodigo lc : modelo.geralLinhas()) {
            if (!entradas.containsKey(lc.codigo())) {
                ocultar.add(lc.linha());        // consulta/procedimento não realizado
                continue;
            }
            f.definir(caixa(modelo.valor(lc.linha(), 2), true), "B" + lc.linha());
            f.definir(cbo, "R" + lc.linha());
            String qtd = cobrirTrio(f, entradas, lc.codigo());
            if (!qtd.isEmpty()) {
                f.definir(qtd, "V" + lc.linha());
            }
        }
        if (!modelo.geralLinhas().isEmpty()
                && modelo.geralLinhas().stream().allMatch(lc -> ocultar.contains(lc.linha()))) {
            for (int r = Constantes.CONSULTAS_INI; r <= Constantes.CONSULTAS_FIM; r++) {
                ocultar.add(r);
            }
        }
        ocultar.addAll(linhasEmBranco(modelo, sobre, ocultar));

        // diagnósticos
        Set<String> catalogo = new HashSet<>();
        modelo.cidEsq().forEach(lc -> catalogo.add(lc.codigo()));
        modelo.cidDir().forEach(lc -> catalogo.add(lc.codigo()));
        Set<String> cidsMarcados = new HashSet<>();
        for (String coluna : List.of("Cid_Princ", "Cid_Secun", "Cid_Causas_Assoc")) {
            List<String> cods = new ArrayList<>();
            for (String c : SEPARA_CID.split(f.get(coluna), -1)) {
                if (!c.isEmpty()) {
                    cods.add(ComoPython.upper(c));
                }
            }
            if (cods.isEmpty()) {
                f.cobertos.add(coluna);
                continue;
            }
            if (catalogo.containsAll(cods)) {
                cidsMarcados.addAll(cods);
                f.cobertos.add(coluna);
            }
        }
        Map<Integer, String> cidEsq = new HashMap<>();
        Map<Integer, String> cidDir = new HashMap<>();
        modelo.cidEsq().forEach(lc -> cidEsq.put(lc.linha(), lc.codigo()));
        modelo.cidDir().forEach(lc -> cidDir.put(lc.linha(), lc.codigo()));
        TreeSet<Integer> linhasCid = new TreeSet<>(cidEsq.keySet());
        linhasCid.addAll(cidDir.keySet());
        for (int l : linhasCid) {
            String codEsq = cidEsq.getOrDefault(l, "");
            String codDir = cidDir.getOrDefault(l, "");
            boolean marcadoEsq = !codEsq.isEmpty() && cidsMarcados.contains(codEsq);
            boolean marcadoDir = !codDir.isEmpty() && cidsMarcados.contains(codDir);
            if (!(marcadoEsq || marcadoDir)) {
                ocultar.add(l);
                continue;
            }
            if (marcadoEsq) {
                String original = modelo.valor(l, 2);
                f.definir(caixa(original.isEmpty() ? "(      )" : original, true), "B" + l);
            } else {
                for (int col = 2; col < Constantes.CID_COL_DIR; col++) {
                    suprimir.add(List.of(l, col));
                }
            }
            if (marcadoDir) {
                String original = modelo.valor(l, 13);
                f.definir(caixa(original.isEmpty() ? "(      )" : original, true), "M" + l);
            } else {
                for (int col = Constantes.CID_COL_DIR; col <= modelo.nColunas(); col++) {
                    suprimir.add(List.of(l, col));
                }
            }
        }

        // encerramento
        f.definir(f.pegar("Medico_Nome", "Autorizador_Nome", "Nome_Profissional"), "J59");
        f.definir(cbo, "W59");
        f.definir(f.pegar("Medico_Cns", "Autorizador_Cns"), "F60");
        f.definir(f.pegar("Data_Alta_Obito"), "V60");

        String motivo = f.get("Motivo_Saida");
        f.cobertos.add("Motivo_Saida");
        if (!motivo.isEmpty()) {
            if (MOTIVOS_65.contains(motivo)) {
                f.definir(caixaDoCodigo(modelo.valor(65, 2), motivo), "B65");
            } else if (motivo.equals("18")) {
                f.definir(caixaDoCodigo(modelo.valor(66, 2), motivo), "B66");
            } else {
                f.cobertos.remove("Motivo_Saida");     // sem campo no formulário
            }
        }

        // assinatura do autorizador
        f.definir(f.pegar("Autorizador_Cns", "Medico_Cns"), "I110");
        f.definir(f.pegar("Data_Autorizacao"), "H111");

        // colunas cujo valor já está visível
        for (Map.Entry<String, String> e : f.valores.entrySet()) {
            if (!e.getValue().isEmpty() && f.exibidos.contains(TextoFicha.formatar(e.getKey(), e.getValue()))) {
                f.cobertos.add(e.getKey());
            }
        }

        List<String> ordem = new ArrayList<>(f.valores.keySet());
        List<String> extrasCols = new ArrayList<>();
        for (String coluna : ordem) {
            if (!f.cobertos.contains(coluna)) {
                extrasCols.add(coluna);
            }
        }
        // validade: o formulário não tem o par; se um vai para os extras, os dois vão juntos
        if (extrasCols.contains("Inicio_Validade") || extrasCols.contains("Fim_Validade")) {
            for (String coluna : List.of("Inicio_Validade", "Fim_Validade")) {
                if (!extrasCols.contains(coluna)) {
                    extrasCols.add(coluna);
                }
            }
        }
        for (String coluna : extrasCols) {
            if (!ordem.contains(coluna)) {
                throw new IllegalArgumentException("'" + coluna + "' is not in list");   // o list.index do Python
            }
        }
        extrasCols.sort((a, b) -> Integer.compare(ordem.indexOf(a), ordem.indexOf(b)));
        List<Ficha.Item> extras = new ArrayList<>();
        for (String coluna : extrasCols) {
            String valor = ComoPython.strip(TextoFicha.formatar(coluna, f.get(coluna)));
            if (!valor.isEmpty()) {
                extras.add(new Ficha.Item(TextoFicha.rotuloColuna(coluna) + ":", valor, "curto"));
            }
        }

        // sexo/raça: código e descrição juntos, como se lê na ficha
        List<Ficha.Item> pares = new ArrayList<>();
        String[][] duplas = {{"SEXO", "C12", "D12"}, {"RAÇA/COR", "U12", "V12"}};
        for (String[] d : duplas) {
            List<String> partes = new ArrayList<>();
            for (String ref : new String[] {d[1], d[2]}) {
                String p = sobre.getOrDefault(ref, "");
                if (!p.isEmpty()) {
                    partes.add(p);
                }
            }
            if (!partes.isEmpty()) {
                pares.add(new Ficha.Item(d[0], String.join(" - ", partes), "texto"));
            }
        }
        List<Ficha.Bloco> blocos = montarBlocos(modelo, sobre, Map.of("DADOS DO PACIENTE", pares));
        if (!extras.isEmpty()) {
            blocos.add(new Ficha.Bloco("OUTROS DADOS DA LINHA", extras));
        }
        if (blocos.isEmpty() && f.valores.isEmpty()) {
            blocos.add(new Ficha.Bloco("OUTROS DADOS DA LINHA", List.of()));
        }
        return new Ficha(sobre, f.cobertos, extras, blocos, ocultar, suprimir);
    }

    private static void registrar(Montagem f, Map<String, String[]> entradas, String colCod, String colCbo,
            String colQtd) {
        String cod9 = ComoPython.fatia(ComoPython.digitos(f.get(colCod)), 0, 9);
        if (cod9.isEmpty()) {
            return;
        }
        entradas.put(cod9, new String[] {f.get(colQtd), colCod, colCbo, colQtd});
    }

    private static String cobrirTrio(Montagem f, Map<String, String[]> entradas, String cod9) {
        String[] entrada = entradas.get(cod9);
        if (entrada == null) {
            return "";
        }
        for (int i = 1; i < entrada.length; i++) {
            f.cobertos.add(entrada[i]);
        }
        return entrada[0];
    }

    private static String ou(String s) {
        return s == null ? "" : s;
    }

    private static String tirarDireita(String s, String caracteres) {
        int fim = s.length();
        while (fim > 0 && caracteres.indexOf(s.charAt(fim - 1)) >= 0) {
            fim--;
        }
        return s.substring(0, fim);
    }

    private static String tirar(String s, String caracteres) {
        int ini = 0;
        while (ini < s.length() && caracteres.indexOf(s.charAt(ini)) >= 0) {
            ini++;
        }
        return tirarDireita(s.substring(ini), caracteres);
    }
}
