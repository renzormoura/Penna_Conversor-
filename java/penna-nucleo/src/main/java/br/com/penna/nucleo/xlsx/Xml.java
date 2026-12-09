package br.com.penna.nucleo.xlsx;

import java.io.InputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/** O leitor de XML das partes do {@code .xlsx}: sem DTD nem entidades externas (o arquivo vem do usuário). */
public final class Xml {

    private static final XMLInputFactory FABRICA = XMLInputFactory.newFactory();

    static {
        FABRICA.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        FABRICA.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        FABRICA.setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, true);
        FABRICA.setProperty(XMLInputFactory.IS_COALESCING, true);
    }

    private Xml() {
    }

    public static XMLStreamReader leitor(InputStream in) throws XMLStreamException {
        return FABRICA.createXMLStreamReader(in);
    }

    /** Lê até o fim do elemento em que o leitor está. */
    public static void pular(XMLStreamReader x) throws XMLStreamException {
        int nivel = 1;
        while (nivel > 0 && x.hasNext()) {
            int ev = x.next();
            if (ev == XMLStreamConstants.START_ELEMENT) {
                nivel++;
            } else if (ev == XMLStreamConstants.END_ELEMENT) {
                nivel--;
            }
        }
    }
}
