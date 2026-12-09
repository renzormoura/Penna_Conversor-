package br.com.penna.nucleo.prontuarios;

import br.com.penna.nucleo.core.ComoPython;
import br.com.penna.nucleo.core.Texto;
import br.com.penna.nucleo.fichas.TextoFicha;
import br.com.penna.nucleo.xlsx.No;
import br.com.penna.nucleo.xlsx.XlsxSomenteLeitura;
import br.com.penna.nucleo.xlsx.Xml;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Leitura da aba LISTAGEM ({@code penna.prontuarios.leitura}): reconhece o Excel de prontuário e devolve só as linhas
 * visíveis (as que o filtro do Excel deixou).
 */
public final class Leitura {

    public static final String ABA = "LISTAGEM";
    public static final List<String> COLUNAS = List.of("CNS", "NOME DO PACIENTE", "NOME DA MAE", "DIA", "MES", "ANO",
            "SEXO", "COR", "PRONTUARIO", "CPF", "LOGRADOURO", "ENDERECO", "NUMERO", "BAIRRO", "CIDADE", "CEP",
            "TELEFONE");
    static final List<String> OBRIGATORIAS = List.of("CNS", "NOME DO PACIENTE");

    private Leitura() {
    }

    /** Cabeçalho sem acento, maiúsculo e sem espaços sobrando ({@code "MÊS "} vira {@code "MES"}). */
    public static String chave(Object texto) {
        String base = Normalizer.normalize(TextoFicha.valorTexto(texto), Normalizer.Form.NFD);
        StringBuilder sem = new StringBuilder();
        base.codePoints().filter(c -> !combinante(c)).forEach(sem::appendCodePoint);
        StringBuilder junto = new StringBuilder();
        boolean emEspaco = false;
        for (int i = 0; i < sem.length(); ) {
            int c = sem.codePointAt(i);
            if (Texto.espacoPython(c)) {
                if (!emEspaco) {
                    junto.append(' ');
                }
                emEspaco = true;
            } else {
                junto.appendCodePoint(c);
                emEspaco = false;
            }
            i += Character.charCount(c);
        }
        return ComoPython.upper(ComoPython.strip(junto.toString()));
    }

    /**
     * {@code unicodedata.combining(c) != 0}: classe canônica de combinação diferente de zero. O Java não expõe essa
     * classe; a reordenação canônica do NFD a revela: uma marca de classe entre 1 e 239 troca de lugar com o
     * U+0345 (classe 240) que vem antes dela, e o próprio U+0345 troca com o U+0334 (classe 1).
     */
    static boolean combinante(int c) {
        if (c == 0x0345) {
            return true;
        }
        String iota = Character.toString(0x0345);  // classe 240, a maior entre as marcas comuns
        String s = Normalizer.normalize(iota + Character.toString(c), Normalizer.Form.NFD);
        return !s.startsWith(iota);
    }

    /** {@code True} se o Excel tem a aba LISTAGEM com as colunas CNS e NOME DO PACIENTE. */
    public static boolean ehArquivoDeProntuario(Path caminho) {
        String nome = caminho.getFileName() == null ? "" : caminho.getFileName().toString();
        String ext = XlsxSomenteLeitura.extensao(nome);
        if (!ext.equals(".xlsx") && !ext.equals(".xlsm")) {
            return false;
        }
        try {
            try (ZipFile zip = new ZipFile(caminho.toFile())) {
                if (caminhoDaAba(zip) == null) {
                    return false;
                }
            }
            try (XlsxSomenteLeitura x = XlsxSomenteLeitura.abrir(caminho)) {
                XlsxSomenteLeitura.Aba aba = aba(x);
                List<Object> primeira = new ArrayList<>();
                x.linhas(aba, 1, linha -> {
                    primeira.addAll(linha);
                    return false;
                });
                Map<String, Integer> cab = cabecalho(primeira);
                return OBRIGATORIAS.stream().allMatch(cab::containsKey);
            }
        } catch (IOException | RuntimeException e) {  // permitido: IllegalCatch - arquivo que não abre não é prontuário
            return false;
        }
    }

    /**
     * Lê a LISTAGEM e devolve os pacientes visíveis.
     *
     * @throws IllegalArgumentException sem a aba ou sem as colunas obrigatórias (mensagem para o usuário), ou célula
     *     que o openpyxl não lê
     * @throws IOException arquivo que não existe, não é zip ou tem XML quebrado
     */
    public static Listagem lerListagem(Path caminho) throws IOException {
        Set<Integer> ocultas;
        try (ZipFile zip = new ZipFile(caminho.toFile())) {
            String arquivoAba = caminhoDaAba(zip);
            if (arquivoAba == null) {
                throw new IllegalArgumentException("O arquivo não tem a aba " + ABA + ".");
            }
            ocultas = linhasOcultas(zip, arquivoAba);
        }
        try (XlsxSomenteLeitura x = XlsxSomenteLeitura.abrir(caminho)) {
            XlsxSomenteLeitura.Aba aba = aba(x);
            List<Map<String, Integer>> indices = new ArrayList<>(Collections.nCopies(1, null));
            List<Map<String, String>> pacientes = new ArrayList<>();
            int[] total = {0};
            int[] numero = {1};
            x.linhas(aba, null, linha -> {
                if (indices.get(0) == null) {
                    indices.set(0, cabecalho(linha));
                    List<String> faltam = OBRIGATORIAS.stream().filter(c -> !indices.get(0).containsKey(c)).toList();
                    if (!faltam.isEmpty()) {
                        throw new IllegalArgumentException(
                                "A aba " + ABA + " não tem a coluna " + String.join(" e ", faltam) + ".");
                    }
                    return true;
                }
                numero[0]++;
                Map<String, String> paciente = new LinkedHashMap<>();
                for (String c : COLUNAS) {
                    Integer i = indices.get(0).get(c);
                    paciente.put(c, i != null && i < linha.size() ? TextoFicha.valorTexto(linha.get(i)) : "");
                }
                if (paciente.get("CNS").isEmpty() && paciente.get("NOME DO PACIENTE").isEmpty()) {
                    return true;
                }
                total[0]++;
                if (!ocultas.contains(numero[0])) {
                    pacientes.add(paciente);
                }
                return true;
            });
            if (indices.get(0) == null) {  // nenhuma linha: o cabeçalho é a tupla vazia
                throw new IllegalArgumentException(
                        "A aba " + ABA + " não tem a coluna " + String.join(" e ", OBRIGATORIAS) + ".");
            }
            return new Listagem(pacientes, total[0]);
        }
    }

    private static XlsxSomenteLeitura.Aba aba(XlsxSomenteLeitura x) {
        for (XlsxSomenteLeitura.Aba a : x.abas()) {
            if (chave(a.nome()).equals(ABA)) {
                return a;
            }
        }
        throw new IllegalStateException("a aba " + ABA + " não foi carregada");  // o StopIteration/KeyError do Python
    }

    private static Map<String, Integer> cabecalho(List<Object> linha) {
        Map<String, Integer> m = new HashMap<>();
        for (int i = 0; i < linha.size(); i++) {
            Object v = linha.get(i);
            if (v != null && !"".equals(v)) {
                m.put(chave(v), i);
            }
        }
        return m;
    }

    /** O arquivo XML da aba LISTAGEM no zip ({@code null} se não houver). */
    static String caminhoDaAba(ZipFile zip) throws IOException {
        No pasta = arvore(zip, "xl/workbook.xml");
        String alvo = null;
        for (No folhas : pasta.filhosEmQualquerNivel(XlsxSomenteLeitura.MAIN, "sheets")) {
            for (No s : folhas.filhos) {
                if (alvo == null && s.ns.equals(XlsxSomenteLeitura.MAIN) && s.local.equals("sheet")
                        && s.atributo("name") != null && chave(s.atributo("name")).equals(ABA)) {
                    alvo = s.atributo(XlsxSomenteLeitura.REL, "id");
                    if (alvo == null) {
                        return null;
                    }
                }
            }
        }
        if (alvo == null) {
            return null;
        }
        for (No rel : arvore(zip, "xl/_rels/workbook.xml.rels").filhos) {
            if (alvo.equals(rel.atributo("Id"))) {
                String destino = rel.atributo("Target") == null ? "" : rel.atributo("Target");
                return destino.startsWith("/") ? ComoPython.tirarEsquerda(destino, '/') : "xl/" + destino;
            }
        }
        return null;
    }

    /** Números das linhas escondidas (o filtro do Excel grava {@code hidden="1"} em cada linha que tirou da vista). */
    static Set<Integer> linhasOcultas(ZipFile zip, String caminho) throws IOException {
        Set<Integer> ocultas = new HashSet<>();
        ZipEntry e = zip.getEntry(caminho);
        if (e == null) {
            throw new XlsxSomenteLeitura.ParteAusenteException(caminho);
        }
        try (InputStream in = zip.getInputStream(e)) {
            XMLStreamReader x = Xml.leitor(in);
            try {
                while (x.hasNext()) {
                    if (x.next() == XMLStreamConstants.START_ELEMENT && x.getNamespaceURI() != null
                            && !x.getNamespaceURI().isEmpty() && x.getLocalName().equals("row")) {
                        String oculta = x.getAttributeValue(null, "hidden");
                        if ("1".equals(oculta) || "true".equals(oculta)) {
                            String r = x.getAttributeValue(null, "r");
                            ocultas.add(ComoPython.paraInt(r == null ? "0" : r).intValueExact());
                        }
                    }
                }
            } finally {
                x.close();
            }
        } catch (XMLStreamException ex) {
            throw new XlsxSomenteLeitura.XmlInvalidoException(caminho, ex);
        }
        return ocultas;
    }

    private static No arvore(ZipFile zip, String nome) throws IOException {
        ZipEntry e = zip.getEntry(nome);
        if (e == null) {
            throw new XlsxSomenteLeitura.ParteAusenteException(nome);
        }
        try (InputStream in = zip.getInputStream(e)) {
            XMLStreamReader x = Xml.leitor(in);
            try {
                while (x.hasNext()) {
                    if (x.next() == XMLStreamConstants.START_ELEMENT) {
                        No raiz = No.ler(x);
                        while (x.hasNext()) {
                            x.next();  // o fromstring do Python lê o documento inteiro
                        }
                        return raiz;
                    }
                }
                throw new XlsxSomenteLeitura.XmlInvalidoException(nome, null);
            } finally {
                x.close();
            }
        } catch (XMLStreamException ex) {
            throw new XlsxSomenteLeitura.XmlInvalidoException(nome, ex);
        }
    }
}
