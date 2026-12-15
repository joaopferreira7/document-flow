package com.documentflow.document.application;

import com.documentflow.document.domain.DocumentType;
import com.documentflow.shared.error.ApiException;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.apache.tika.Tika;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Decide o que o arquivo é olhando o conteúdo. A extensão precisa concordar com ele, e o
 * Content-Type mandado pelo cliente é ignorado. Também aplica os limites de cada tipo
 * (docs/ARCHITECTURE.md, seção 9.4). O conteúdo em si é validado no processamento.
 */
@Component
public class FileInspector {

    static final long MAX_XML_BYTES = 2L * 1024 * 1024;
    static final long MAX_BYTES = 10L * 1024 * 1024;
    static final int MAX_CSV_ROWS = 10_000;

    private static final String UNSUPPORTED = "Tipo de arquivo não aceito. Envie XML de NF-e, CSV ou PDF, "
            + "com a extensão correspondente ao conteúdo.";

    private final Tika tika = new Tika();
    private final XMLInputFactory xmlFactory = secureXmlFactory();

    public record Inspection(DocumentType type, String contentType) {
    }

    /**
     * @param csvKind obrigatório para CSV ({@code PURCHASE_ORDER_CSV} ou {@code PAYMENT_CSV}) e proibido
     *                para os demais, que o próprio conteúdo identifica.
     */
    public Inspection inspect(Path file, String filename, DocumentType csvKind) throws IOException {
        String extension = FileNames.extension(filename);
        long size = Files.size(file);
        if (size == 0) {
            throw unsupported();
        }
        if (size > MAX_BYTES) {
            throw tooLarge("O arquivo passa do limite de 10 MB.");
        }
        return switch (extension) {
            case "pdf" -> {
                refuseKind(csvKind);
                require(detect(file).equals("application/pdf"));
                yield new Inspection(DocumentType.DANFE_PDF, "application/pdf");
            }
            case "xml" -> {
                refuseKind(csvKind);
                if (size > MAX_XML_BYTES) {
                    throw tooLarge("XML passa do limite de 2 MB.");
                }
                yield new Inspection(xmlType(file), "application/xml");
            }
            case "csv" -> {
                if (csvKind == null || !csvKind.isCsv()) {
                    throw new ApiException(HttpStatus.BAD_REQUEST,
                            "Informe o tipo do CSV: type=PURCHASE_ORDER_CSV ou type=PAYMENT_CSV.");
                }
                checkCsv(file);
                yield new Inspection(csvKind, "text/csv");
            }
            default -> throw unsupported();
        };
    }

    private String detect(Path file) throws IOException {
        try (InputStream in = new BufferedInputStream(Files.newInputStream(file))) {
            // sem o nome do arquivo: a detecção não pode ser influenciada pela extensão
            return tika.detect(in);
        }
    }

    /** Lê só até a raiz. DOCTYPE é recusado antes de qualquer entidade ser expandida. */
    private DocumentType xmlType(Path file) throws IOException {
        try (InputStream in = new BufferedInputStream(Files.newInputStream(file))) {
            XMLStreamReader reader = xmlFactory.createXMLStreamReader(in);
            try {
                while (reader.hasNext()) {
                    int event = reader.next();
                    if (event == XMLStreamConstants.DTD) {
                        throw new ApiException(HttpStatus.BAD_REQUEST,
                                "XML com DOCTYPE não é aceito.");
                    }
                    if (event == XMLStreamConstants.START_ELEMENT) {
                        return switch (reader.getLocalName()) {
                            case "nfeProc" -> DocumentType.NFE;
                            case "procEventoNFe" -> DocumentType.NFE_CANCELLATION;
                            default -> throw unsupported();
                        };
                    }
                }
                throw unsupported();
            } finally {
                reader.close();
            }
        } catch (XMLStreamException e) {
            throw unsupported();
        }
    }

    /** CSV é texto em qualquer codificação: nada de byte nulo ou de controle. */
    private void checkCsv(Path file) throws IOException {
        require(!detect(file).equals("application/pdf"));
        long lines = 0;
        int last = '\n';
        try (InputStream in = new BufferedInputStream(Files.newInputStream(file))) {
            for (int b = in.read(); b != -1; b = in.read()) {
                require(b >= 0x20 || b == '\t' || b == '\r' || b == '\n');
                if (b == '\n') {
                    lines++;
                }
                last = b;
            }
        }
        if (last != '\n') {
            lines++;
        }
        if (lines > MAX_CSV_ROWS + 1) {
            throw tooLarge("CSV passa do limite de 10 mil linhas.");
        }
    }

    private static void refuseKind(DocumentType csvKind) {
        if (csvKind != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "O parâmetro type só vale para CSV.");
        }
    }

    private static void require(boolean condition) {
        if (!condition) {
            throw unsupported();
        }
    }

    private static ApiException unsupported() {
        return new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, UNSUPPORTED);
    }

    private static ApiException tooLarge(String message) {
        return new ApiException(HttpStatus.CONTENT_TOO_LARGE, message);
    }

    private static XMLInputFactory secureXmlFactory() {
        XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        return factory;
    }
}
