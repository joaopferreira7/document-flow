package com.documentflow.ingestion.parser.pdf;

import static com.documentflow.support.PdfFiles.grouped;
import static org.assertj.core.api.Assertions.assertThat;

import com.documentflow.document.DocumentIssue;
import com.documentflow.document.DocumentType;
import com.documentflow.ingestion.parser.ParseResult;
import com.documentflow.support.PdfFiles;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

class DanfePdfParserTest {

    private static final String KEY = "35260912345678000195550010000010421202609103";
    private static final String SECOND = "35260912345678000195550010000010431202609100";
    private static final String CONSUMER = "35260912345678000195650010000010421202609106";

    private final DanfePdfParser parser = new DanfePdfParser(Duration.ofSeconds(30));

    @Test
    void readsTheAccessKeyOfADanfe() {
        assertThat(parser.type()).isEqualTo(DocumentType.DANFE_PDF);
        assertThat(parse(PdfFiles.danfe(KEY))).isInstanceOfSatisfying(ParseResult.Danfe.class,
                danfe -> assertThat(danfe.accessKey().value()).isEqualTo(KEY));
    }

    @Test
    void theKeyMayBeOnAnyPageUpToTheFiftieth() {
        assertThat(parse(withKeyOnTheLastOf(50))).isInstanceOf(ParseResult.Danfe.class);
    }

    @Test
    void moreThanFiftyPagesIsRejected() {
        assertRejected(parse(withKeyOnTheLastOf(51)), "PDF_TOO_MANY_PAGES");
    }

    @Test
    void aScannedPdfHasNoTextAndSaysSo() {
        assertRejected(parse(PdfFiles.pages(List.of())), "DANFE_NO_TEXT");
    }

    @Test
    void aPdfWithoutAKeyIsRejected() {
        assertRejected(parse(PdfFiles.pages(List.of("Boleto bancário", "Vencimento 10/10/2026"))),
                "DANFE_NO_ACCESS_KEY");
    }

    @Test
    void twoDifferentKeysAreNotGuessed() {
        assertRejected(parse(PdfFiles.pages(List.of(grouped(KEY)), List.of(grouped(SECOND)))),
                "DANFE_MULTIPLE_ACCESS_KEYS");
    }

    @Test
    void aConsumerInvoiceIsNotAccepted() {
        assertRejected(parse(PdfFiles.danfe(CONSUMER)), "DANFE_WRONG_MODEL");
    }

    @Test
    void aConsumerKeyNextToTheInvoiceKeyDoesNotMatter() {
        assertThat(parse(PdfFiles.pages(List.of(grouped(KEY), grouped(CONSUMER)))))
                .isInstanceOf(ParseResult.Danfe.class);
    }

    @Test
    void aPdfProtectedByPasswordIsRejected() {
        assertRejected(parse(PdfFiles.protectedByPassword(KEY)), "PDF_PROTECTED");
    }

    @Test
    void aBrokenPdfIsRejected() {
        assertRejected(parse("%PDF-1.7\nisto não é um PDF".getBytes(StandardCharsets.UTF_8)), "PDF_UNREADABLE");
        assertRejected(parse("%PDF-1.4\n%%EOF\n".getBytes(StandardCharsets.UTF_8)), "PDF_UNREADABLE");
    }

    @Test
    void readingLongerThanTheTimeLimitIsRejected() {
        DanfePdfParser impatient = new DanfePdfParser(Duration.ZERO);

        assertRejected(impatient.parse(new ByteArrayInputStream(PdfFiles.danfe(KEY))), "PDF_TIMEOUT");
    }

    @Test
    void theMessagesNeverRepeatTheKey() {
        ParseResult result = parse(PdfFiles.pages(List.of(grouped(KEY), grouped(SECOND))));

        assertThat(((ParseResult.Rejected) result).issues()).extracting(DocumentIssue::message)
                .noneMatch(m -> m.contains("3526"));
    }

    private ParseResult parse(byte[] content) {
        return parser.parse(new ByteArrayInputStream(content));
    }

    private static void assertRejected(ParseResult result, String code) {
        assertThat(result).isInstanceOfSatisfying(ParseResult.Rejected.class,
                rejected -> assertThat(rejected.issues()).extracting(DocumentIssue::code).containsExactly(code));
    }

    @SuppressWarnings("unchecked")
    private static byte[] withKeyOnTheLastOf(int pages) {
        List<List<String>> all = new ArrayList<>(Collections.nCopies(pages - 1, List.of("folha")));
        all.add(List.of(grouped(KEY)));
        return PdfFiles.pages(all.toArray(List[]::new));
    }
}
