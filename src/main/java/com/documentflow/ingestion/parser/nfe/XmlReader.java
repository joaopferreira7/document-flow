package com.documentflow.ingestion.parser.nfe;

import com.documentflow.shared.xml.SecureXml;
import java.io.InputStream;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/** Percorre o XML uma única vez, guardando só o que o {@link XmlShape} pede. */
final class XmlReader {

    private static final String NFE_NAMESPACE = "http://www.portalfiscal.inf.br/nfe";

    private final XMLStreamReader xml;

    private XmlReader(XMLStreamReader xml) {
        this.xml = xml;
    }

    static XmlGroup read(InputStream content, String root, XmlShape shape) throws UnreadableXml {
        try {
            return new XmlReader(SecureXml.open(content)).document(root, shape);
        } catch (XMLStreamException e) {
            throw new UnreadableXml("MALFORMED_XML", null, "O arquivo não é um XML bem formado.");
        }
    }

    /** Vai até o fim do arquivo: um XML truncado ou com lixo depois da raiz não serve. */
    private XmlGroup document(String root, XmlShape shape) throws XMLStreamException, UnreadableXml {
        XmlGroup document = new XmlGroup();
        while (xml.hasNext()) {
            if (next() == XMLStreamConstants.START_ELEMENT) {
                if (foreign() || !xml.getLocalName().equals(root)) {
                    throw new UnreadableXml("UNEXPECTED_ROOT", null, "O XML não começa pelo elemento " + root + ".");
                }
                element(shape, "", document);
            }
        }
        return document;
    }

    /** O cursor está na abertura do elemento de caminho {@code path}; volta no fechamento dele. */
    private void element(XmlShape shape, String path, XmlGroup into) throws XMLStreamException, UnreadableXml {
        for (int i = 0; i < xml.getAttributeCount(); i++) {
            String attribute = join(path, "@" + xml.getAttributeLocalName(i));
            if (isEmpty(xml.getAttributeNamespace(i)) && shape.isField(attribute)) {
                put(into, shape, attribute, xml.getAttributeValue(i));
            }
        }
        StringBuilder text = shape.isField(path) ? new StringBuilder() : null;
        while (true) {
            switch (next()) {
                case XMLStreamConstants.START_ELEMENT -> child(shape, path, into);
                case XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA, XMLStreamConstants.SPACE -> {
                    if (text != null) {
                        text.append(xml.getText());
                    }
                }
                case XMLStreamConstants.END_ELEMENT -> {
                    if (text != null) {
                        put(into, shape, path, text.toString());
                    }
                    return;
                }
                default -> {
                    // comentário ou instrução de processamento
                }
            }
        }
    }

    private void child(XmlShape shape, String parent, XmlGroup into) throws XMLStreamException, UnreadableXml {
        String path = join(parent, xml.getLocalName());
        XmlShape repeated = shape.group(path);
        if (foreign()) {
            skip();
        } else if (repeated != null) {
            if (into.groups(path).size() == repeated.max()) {
                throw new UnreadableXml("TOO_MANY_ENTRIES", join(shape.path(), path), "O elemento " + xml.getLocalName()
                        + " aparece mais vezes do que o leiaute da NF-e permite (" + repeated.max() + ").");
            }
            element(repeated, "", into.newGroup(path));
        } else if (shape.leadsSomewhere(path)) {
            element(shape, path, into);
        } else {
            skip();
        }
    }

    private void skip() throws XMLStreamException, UnreadableXml {
        int open = 1;
        while (open > 0) {
            int event = next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                open++;
            } else if (event == XMLStreamConstants.END_ELEMENT) {
                open--;
            }
        }
    }

    /** Único lugar que avança o cursor, para o DOCTYPE e as entidades serem recusados em qualquer ponto. */
    private int next() throws XMLStreamException, UnreadableXml {
        int event = xml.next();
        if (event == XMLStreamConstants.DTD || event == XMLStreamConstants.ENTITY_REFERENCE) {
            throw new UnreadableXml("DOCTYPE_NOT_ALLOWED", null, "XML com DOCTYPE ou entidades não é aceito.");
        }
        return event;
    }

    /** Dois valores para o mesmo campo: escolher um seria adivinhar. */
    private static void put(XmlGroup into, XmlShape shape, String path, String value) throws UnreadableXml {
        if (!into.put(path, value)) {
            throw new UnreadableXml("REPEATED_FIELD", join(shape.path(), path),
                    "O XML traz mais de um valor para o mesmo campo.");
        }
    }

    /** A assinatura, por exemplo. Sem namespace é aceito: alguns emissores montam o nfeProc assim. */
    private boolean foreign() {
        String namespace = xml.getNamespaceURI();
        return !isEmpty(namespace) && !namespace.equals(NFE_NAMESPACE);
    }

    private static boolean isEmpty(String value) {
        return value == null || value.isEmpty();
    }

    private static String join(String parent, String name) {
        return parent.isEmpty() ? name : parent + "/" + name;
    }
}
