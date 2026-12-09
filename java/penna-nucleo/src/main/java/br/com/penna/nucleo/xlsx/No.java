package br.com.penna.nucleo.xlsx;

import java.util.ArrayList;
import java.util.List;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Um elemento XML lido inteiro, como o {@code Element} do lxml: nome, atributos, filhos e o {@code .text} (o texto
 * antes do primeiro filho; {@code null} se não houver).
 */
public final class No {

    public final String ns;
    public final String local;
    public final List<String[]> atributos = new ArrayList<>();
    public final List<No> filhos = new ArrayList<>();
    public String texto;

    private No(String ns, String local) {
        this.ns = ns == null ? "" : ns;
        this.local = local;
    }

    /** Lê o elemento em que o leitor está ({@code START_ELEMENT}) até o fim dele. */
    public static No ler(XMLStreamReader x) throws XMLStreamException {
        No no = new No(x.getNamespaceURI(), x.getLocalName());
        for (int i = 0; i < x.getAttributeCount(); i++) {
            String ns = x.getAttributeNamespace(i);
            no.atributos.add(new String[] {ns == null ? "" : ns, x.getAttributeLocalName(i), x.getAttributeValue(i)});
        }
        StringBuilder antes = new StringBuilder();
        boolean temTexto = false;
        while (x.hasNext()) {
            int ev = x.next();
            if (ev == XMLStreamConstants.START_ELEMENT) {
                no.filhos.add(ler(x));
            } else if (ev == XMLStreamConstants.END_ELEMENT) {
                break;
            } else if ((ev == XMLStreamConstants.CHARACTERS || ev == XMLStreamConstants.CDATA
                    || ev == XMLStreamConstants.SPACE || ev == XMLStreamConstants.ENTITY_REFERENCE)
                    && no.filhos.isEmpty()) {
                antes.append(x.getText());
                temTexto = true;
            }
        }
        no.texto = temTexto && !antes.isEmpty() ? antes.toString() : null;
        return no;
    }

    /** O atributo sem namespace. */
    public String atributo(String nome) {
        return atributo("", nome);
    }

    public String atributo(String ns, String nome) {
        for (String[] a : atributos) {
            if (a[0].equals(ns) && a[1].equals(nome)) {
                return a[2];
            }
        }
        return null;
    }

    /** O primeiro filho direto com esse nome ({@code element.find("{ns}nome")}). */
    public No filho(String ns, String nome) {
        for (No f : filhos) {
            if (f.ns.equals(ns) && f.local.equals(nome)) {
                return f;
            }
        }
        return null;
    }

    /** Os descendentes com esse nome, na ordem do documento ({@code iterfind(".//ns:nome")}). */
    public List<No> filhosEmQualquerNivel(String ns, String nome) {
        List<No> saida = new ArrayList<>();
        for (No f : filhos) {
            if (f.ns.equals(ns) && f.local.equals(nome)) {
                saida.add(f);
            }
            saida.addAll(f.filhosEmQualquerNivel(ns, nome));
        }
        return saida;
    }

    /** Todos os elementos com esse nome local, em qualquer nível, na ordem em que terminam (o {@code iterparse}). */
    public List<No> todos(String nome) {
        List<No> saida = new ArrayList<>();
        juntar(nome, saida);
        return saida;
    }

    private void juntar(String nome, List<No> saida) {
        for (No f : filhos) {
            f.juntar(nome, saida);
        }
        if (local.equals(nome) && ns.equals(XlsxSomenteLeitura.MAIN)) {
            saida.add(this);
        }
    }
}
