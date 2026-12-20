package com.documentflow.support;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

/** PDFs sintéticos, gerados na hora. */
public final class PdfFiles {

    private PdfFiles() {
    }

    /** Uma página por lista, uma linha de texto por item. Página sem linhas fica em branco. */
    @SafeVarargs
    public static byte[] pages(List<String>... pages) {
        return save(document(Arrays.asList(pages)));
    }

    /** Um DANFE de brincadeira: só o rótulo e a chave, em grupos de quatro, como o impresso. */
    public static byte[] danfe(String accessKey) {
        return pages(List.of("DANFE - Documento Auxiliar da Nota Fiscal Eletrônica", "CHAVE DE ACESSO",
                grouped(accessKey)));
    }

    public static String grouped(String accessKey) {
        return accessKey.replaceAll("(.{4})(?!$)", "$1 ");
    }

    /** Protegido por senha: ninguém abre sem ela. */
    public static byte[] protectedByPassword(String accessKey) {
        PDDocument document = document(List.of(List.of(grouped(accessKey))));
        try {
            StandardProtectionPolicy policy = new StandardProtectionPolicy("dono", "senha", new AccessPermission());
            policy.setEncryptionKeyLength(128);
            document.protect(policy);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return save(document);
    }

    private static PDDocument document(List<List<String>> pages) {
        try {
            PDDocument document = new PDDocument();
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (List<String> lines : pages) {
                PDPage page = new PDPage();
                document.addPage(page);
                if (lines.isEmpty()) {
                    continue;
                }
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    content.beginText();
                    content.setFont(font, 9);
                    content.newLineAtOffset(36, 750);
                    for (String line : lines) {
                        content.showText(line);
                        content.newLineAtOffset(0, -12);
                    }
                    content.endText();
                }
            }
            return document;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] save(PDDocument document) {
        try (document; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
