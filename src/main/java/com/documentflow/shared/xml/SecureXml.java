package com.documentflow.shared.xml;

import java.io.InputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Única porta de entrada para XML enviado por usuário: sem DTD e sem entidade externa, o que fecha
 * XXE e "billion laughs". Um DOCTYPE ainda aparece como evento; quem lê deve recusar o arquivo.
 */
public final class SecureXml {

    private SecureXml() {
    }

    public static XMLStreamReader open(InputStream content) throws XMLStreamException {
        // o parser do próprio JDK, e não o que estiver no classpath; uma fábrica por leitura, porque
        // nada garante que ela possa ser dividida entre threads
        XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        return factory.createXMLStreamReader(content);
    }
}
