package com.documentflow.ingestion.parser.pdf;

import static org.assertj.core.api.Assertions.assertThat;

import com.documentflow.document.DocumentIssue;
import com.documentflow.ingestion.parser.ParseResult;
import com.documentflow.support.PdfFiles;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.Arrays;
import java.util.zip.DeflaterOutputStream;
import org.junit.jupiter.api.Test;

/** PDF pequeno que se expande muito: tem de ser recusado antes de ocupar a memória. */
class PdfBombTest {

    private static final String KEY = "35260912345678000195550010000010421202609103";

    private final DanfePdfParser parser = new DanfePdfParser(Duration.ofSeconds(30));

    @Test
    void aStreamThatInflatesFarBeyondTheLimitIsRejected() {
        byte[] bomb = PdfFiles.withStream("/FlateDecode", deflate(spaces(200)));

        assertThat(bomb.length).isLessThan(1024 * 1024);
        assertRejected(parse(bomb), "PDF_TOO_LARGE");
    }

    @Test
    void theLimitCountsEveryStreamOfTheFile() {
        byte[] third = deflate(spaces(40));

        assertRejected(parse(PdfFiles.withStream("/FlateDecode", third, third, third)), "PDF_TOO_LARGE");
    }

    @Test
    void compressingTwiceDoesNotHideTheSize() {
        byte[] bomb = PdfFiles.withStream("[/FlateDecode /FlateDecode]", deflate(deflate(spaces(200))));

        assertRejected(parse(bomb), "PDF_TOO_LARGE");
    }

    @Test
    void noNumberOfLayersGetsPastTheLimit() {
        String three = "[/FlateDecode /FlateDecode /FlateDecode]";

        assertRejected(parse(PdfFiles.withStream(three, deflate(deflate(deflate(spaces(200)))))), "PDF_TOO_LARGE");
        // camadas demais para conferir contam como grandes demais, mesmo com pouco conteúdo
        byte[] nested = spaces(1);
        for (int layer = 0; layer < 8; layer++) {
            nested = deflate(nested);
        }
        assertRejected(parse(PdfFiles.withStream("/FlateDecode", nested)), "PDF_TOO_LARGE");
    }

    @Test
    void theZlibHeaderIsNotWhatDecides() {
        // o PDFBox ignora os dois primeiros bytes; um cabeçalho inválido não pode esconder o fluxo
        byte[] stream = deflate(spaces(200));
        stream[0] = 0;
        stream[1] = 0;

        assertRejected(parse(PdfFiles.withStream("/FlateDecode", stream)), "PDF_TOO_LARGE");
    }

    @Test
    void filtersThatHideTheContentAreNotAccepted() {
        assertRejected(parse(PdfFiles.withStream("/LZWDecode", new byte[] {1, 2, 3})), "PDF_UNSUPPORTED_FILTER");
        assertRejected(parse(PdfFiles.withStream("/RunLengthDecode", new byte[] {1, 2, 3})),
                "PDF_UNSUPPORTED_FILTER");
        assertRejected(parse(PdfFiles.withStream("[/ASCII85Decode /FlateDecode]", new byte[] {'~', '>'})),
                "PDF_UNSUPPORTED_FILTER");
    }

    @Test
    void aDanfeWithAnImageOfAFewMegabytesIsStillRead() {
        byte[] danfe = PdfFiles.withStream("/FlateDecode", KEY, deflate(spaces(12)));

        assertThat(parse(danfe)).isInstanceOf(ParseResult.Danfe.class);
    }

    @Test
    void anEncryptedFileIsRejectedEvenWhenItOpensWithoutAPassword() {
        assertRejected(parse(PdfFiles.restrictedByOwner(KEY)), "PDF_PROTECTED");
    }

    private ParseResult parse(byte[] content) {
        return parser.parse(new ByteArrayInputStream(content));
    }

    private static void assertRejected(ParseResult result, String code) {
        assertThat(result).isInstanceOfSatisfying(ParseResult.Rejected.class,
                rejected -> assertThat(rejected.issues()).extracting(DocumentIssue::code).containsExactly(code));
    }

    private static byte[] spaces(int megabytes) {
        byte[] content = new byte[megabytes * 1024 * 1024];
        Arrays.fill(content, (byte) ' ');
        return content;
    }

    private static byte[] deflate(byte[] content) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DeflaterOutputStream deflater = new DeflaterOutputStream(out)) {
            deflater.write(content);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }
}
