package com.documentflow.ingestion.parser.pdf;

import com.documentflow.document.DocumentType;
import com.documentflow.ingestion.parser.DocumentParser;
import com.documentflow.ingestion.parser.Issues;
import com.documentflow.ingestion.parser.ParseResult;
import com.documentflow.shared.taxid.AccessKey;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSObjectKey;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Lê a chave de acesso de um DANFE com camada de texto. Só a chave: o documento fiscal é o XML, e o
 * DANFE é a representação impressa dele. O PDF é entrada hostil: tem limite de páginas e de tempo, e
 * tudo o que dá errado vira rejeição com motivo, sem repetir tentativas.
 */
@Component
public class DanfePdfParser implements DocumentParser {

    static final int MAX_PAGES = 50;
    /** Teto do que os fluxos comprimidos podem ocupar; um DANFE usa uma fração disto. */
    static final long MAX_INFLATED_BYTES = 100L * 1024 * 1024;
    /** Filtros que esconderiam o tamanho real da conta de {@link InflatedSize}. */
    private static final Set<COSName> REFUSED_FILTERS = Set.of(COSName.LZW_DECODE, COSName.RUN_LENGTH_DECODE);
    /** Duas importações ao mesmo tempo, e folga para leituras que travaram e não soltaram a thread. */
    private static final int THREADS = 4;

    private final Duration timeout;
    private final TimeLimit limit = new TimeLimit(THREADS);

    DanfePdfParser(@Value("${documentflow.ingestion.pdf-timeout:20s}") Duration timeout) {
        this.timeout = timeout;
    }

    @Override
    public DocumentType type() {
        return DocumentType.DANFE_PDF;
    }

    @Override
    public String version() {
        return "danfe-2";
    }

    @Override
    public ParseResult parse(InputStream content) {
        byte[] bytes;
        try {
            bytes = content.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        long started = System.nanoTime();
        try {
            return limit.call(() -> read(bytes, started), timeout);
        } catch (TimeoutException e) {
            return tooSlow();
        } catch (ExecutionException e) {
            return failed(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Leitura do PDF interrompida", e);
        }
    }

    private ParseResult read(byte[] bytes, long started) throws IOException {
        checkDeadline(started);
        // cifrado, o conteúdo não pode ser conferido antes de o PDFBox abrir o arquivo
        if (new String(bytes, StandardCharsets.ISO_8859_1).contains("/Encrypt")) {
            return protectedFile();
        }
        if (InflatedSize.exceeds(bytes, MAX_INFLATED_BYTES)) {
            return rejected("PDF_TOO_LARGE", "O conteúdo do PDF, descomprimido, passa do limite de "
                    + MAX_INFLATED_BYTES / (1024 * 1024) + " MB.");
        }
        try (PDDocument pdf = Loader.loadPDF(bytes)) {
            if (hasRefusedFilter(pdf)) {
                return rejected("PDF_UNSUPPORTED_FILTER", "O PDF usa um tipo de compressão que não é aceito.");
            }
            if (pdf.getNumberOfPages() > MAX_PAGES) {
                return rejected("PDF_TOO_MANY_PAGES", "O PDF passa do limite de " + MAX_PAGES + " páginas.");
            }
            return accessKey(new DeadlineStripper(started).getText(pdf));
        }
    }

    private static boolean hasRefusedFilter(PDDocument pdf) throws IOException {
        for (COSObjectKey key : pdf.getDocument().getXrefTable().keySet()) {
            COSObject object = pdf.getDocument().getObjectFromPool(key);
            if (object.getObject() instanceof COSStream stream && refused(stream.getFilters())) {
                return true;
            }
        }
        return false;
    }

    /** LZW e RunLength sempre; Flate só quando é o primeiro filtro, o único que dá para conferir. */
    private static boolean refused(COSBase filters) {
        if (filters instanceof COSArray chain) {
            for (int i = 0; i < chain.size(); i++) {
                if (REFUSED_FILTERS.contains(chain.getObject(i))
                        || i > 0 && COSName.FLATE_DECODE.equals(chain.getObject(i))
                                && !COSName.FLATE_DECODE.equals(chain.getObject(i - 1))) {
                    return true;
                }
            }
            return false;
        }
        return filters != null && REFUSED_FILTERS.contains(filters);
    }

    private static ParseResult protectedFile() {
        return rejected("PDF_PROTECTED", "O PDF é protegido por senha ou tem restrições. Envie o arquivo sem a"
                + " proteção.");
    }

    private static ParseResult accessKey(String text) {
        if (text.isBlank()) {
            return rejected("DANFE_NO_TEXT", "O PDF não tem texto, como um DANFE digitalizado. Só são lidos"
                    + " PDFs com camada de texto.");
        }
        List<AccessKey> keys = AccessKeyFinder.find(text);
        List<AccessKey> invoices = keys.stream().filter(k -> k.model().equals(AccessKey.MODEL_NFE)).toList();
        if (invoices.size() == 1) {
            return new ParseResult.Danfe(invoices.getFirst());
        }
        if (invoices.size() > 1) {
            return rejected("DANFE_MULTIPLE_ACCESS_KEYS", "O PDF traz chaves de acesso de mais de uma nota."
                    + " Envie o DANFE de uma nota por arquivo.");
        }
        return keys.isEmpty()
                ? rejected("DANFE_NO_ACCESS_KEY", "Nenhuma chave de acesso de NF-e foi encontrada no PDF.")
                : rejected("DANFE_WRONG_MODEL", "A chave do PDF não é de NF-e (modelo 55). Nota de consumidor"
                        + " não é aceita.");
    }

    /** O que interrompeu a leitura. Fora a falta de tempo, a culpa é do conteúdo. */
    private static ParseResult failed(Throwable cause) {
        return switch (cause) {
            case DeadlineExceeded e -> tooSlow();
            case InvalidPasswordException e -> protectedFile();
            // estouro de pilha e de memória vêm de estruturas aninhadas ou comprimidas demais
            case IOException e -> unreadable();
            case RuntimeException e -> unreadable();
            case StackOverflowError e -> unreadable();
            case OutOfMemoryError e -> unreadable();
            case Error e -> throw e;
            default -> throw new IllegalStateException(cause);
        };
    }

    private static ParseResult tooSlow() {
        return rejected("PDF_TIMEOUT", "A leitura do PDF passou do tempo limite.");
    }

    private static ParseResult unreadable() {
        return rejected("PDF_UNREADABLE", "O arquivo não pode ser lido: está danificado ou não é um PDF válido.");
    }

    private static ParseResult rejected(String code, String message) {
        Issues issues = new Issues();
        issues.add(code, null, null, message);
        return issues.rejected();
    }

    private void checkDeadline(long started) {
        // a interrupção vem de quem desistiu de esperar
        if (System.nanoTime() - started >= timeout.toNanos() || Thread.currentThread().isInterrupted()) {
            throw new DeadlineExceeded();
        }
    }

    private static final class DeadlineExceeded extends RuntimeException {
    }

    /**
     * O PDFBox ignora a interrupção da thread. Conferir o prazo a cada página e a cada operador faz a
     * leitura parar de verdade, em vez de só deixar de ser esperada.
     */
    private final class DeadlineStripper extends PDFTextStripper {

        private final long started;

        private DeadlineStripper(long started) {
            this.started = started;
        }

        @Override
        protected void startPage(PDPage page) throws IOException {
            checkDeadline(started);
            super.startPage(page);
        }

        @Override
        protected void processOperator(Operator operator, List<COSBase> operands) throws IOException {
            checkDeadline(started);
            super.processOperator(operator, operands);
        }
    }
}
