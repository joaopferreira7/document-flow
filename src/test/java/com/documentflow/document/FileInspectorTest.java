package com.documentflow.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.documentflow.document.application.FileInspector;
import com.documentflow.document.domain.DocumentType;
import com.documentflow.shared.error.ApiException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;

class FileInspectorTest {

    private static final String NFE = "<nfeProc versao=\"4.00\" xmlns=\"http://www.portalfiscal.inf.br/nfe\"><NFe/></nfeProc>";
    private static final String CANCEL = "<procEventoNFe versao=\"1.00\" xmlns=\"http://www.portalfiscal.inf.br/nfe\"/>";

    private final FileInspector inspector = new FileInspector();

    @TempDir
    Path dir;

    @Test
    void acceptsPdf() throws Exception {
        assertThat(inspect("%PDF-1.7\n1 0 obj\n", "danfe.pdf", null).type()).isEqualTo(DocumentType.DANFE_PDF);
    }

    @ParameterizedTest
    @ValueSource(strings = {"<?xml version=\"1.0\" encoding=\"UTF-8\"?>", "", "\uFEFF<?xml version=\"1.0\"?>", "\uFEFF"})
    void acceptsNfeXmlWithOrWithoutProlog(String prolog) throws Exception {
        assertThat(inspect(prolog + NFE, "nota.xml", null).type()).isEqualTo(DocumentType.NFE);
    }

    @Test
    void acceptsUppercaseExtensionAndTheCancellationEvent() throws Exception {
        var result = inspect(CANCEL, "CANCELA.XML", null);
        assertThat(result.type()).isEqualTo(DocumentType.NFE_CANCELLATION);
        assertThat(result.contentType()).isEqualTo("application/xml");
    }

    @Test
    void acceptsCsvWhenTheClientSaysWhichKind() throws Exception {
        String csv = "numero;fornecedor;valor\n4471;Alfa Ltda;10,50\n";
        assertThat(inspect(csv, "pedidos.csv", DocumentType.PURCHASE_ORDER_CSV).type())
                .isEqualTo(DocumentType.PURCHASE_ORDER_CSV);
    }

    /** O Excel no Brasil costuma exportar em Windows-1252; a codificação é assunto do parser. */
    @Test
    void acceptsCsvInWindows1252() throws Exception {
        byte[] csv = "numero;descrição\n1;Peça de reposição\n".getBytes(Charset.forName("windows-1252"));
        assertThat(inspect(csv, "pedidos.csv", DocumentType.PAYMENT_CSV).type()).isEqualTo(DocumentType.PAYMENT_CSV);
    }

    @Test
    void refusesContentThatDoesNotMatchTheExtension() {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 'I', 'H', 'D', 'R', 0, 0, 0, 1};
        byte[] zip = {'P', 'K', 3, 4, 20, 0, 0, 0, 8, 0, 0, 0, 0, 0, 0, 0};
        byte[] exe = {'M', 'Z', (byte) 0x90, 0, 3, 0, 0, 0, 4, 0, 0, 0, (byte) 0xFF, (byte) 0xFF, 0, 0};
        refuses(png, "nota.pdf", null);
        refuses(zip, "planilha.csv", DocumentType.PURCHASE_ORDER_CSV);
        refuses(exe, "pagamentos.csv", DocumentType.PAYMENT_CSV);
        refuses("<html><body>oi</body></html>".getBytes(StandardCharsets.UTF_8), "nota.xml", null);
        refuses("%PDF-1.7\n".getBytes(StandardCharsets.UTF_8), "nota.xml", null);
        refuses("%PDF-1.7\n".getBytes(StandardCharsets.UTF_8), "pedidos.csv", DocumentType.PAYMENT_CSV);
        refuses("texto solto".getBytes(StandardCharsets.UTF_8), "nota.pdf", null);
    }

    @ParameterizedTest
    @ValueSource(strings = {"nota", "nota.txt", "nota.exe", "nota.xml.exe", ".xml"})
    void refusesUnknownOrMissingExtension(String name) {
        refuses(NFE.getBytes(StandardCharsets.UTF_8), name, null);
    }

    @Test
    void refusesEmptyFile() {
        refuses(new byte[0], "nota.xml", null);
    }

    @Test
    void refusesUnknownXmlRoot() {
        refuses("<?xml version=\"1.0\"?><pedido/>".getBytes(StandardCharsets.UTF_8), "nota.xml", null);
    }

    @Test
    void refusesDoctypeAndExternalEntities() {
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE nfeProc [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><nfeProc>&x;</nfeProc>";
        assertThatThrownBy(() -> inspect(xxe, "nota.xml", null))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(e.getMessage()).contains("DOCTYPE");
                });
    }

    @Test
    void csvKindIsRequiredForCsvAndRefusedForOtherFiles() {
        assertThatThrownBy(() -> inspect("a;b\n1;2\n", "pedidos.csv", null))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> inspect("a;b\n1;2\n", "pedidos.csv", DocumentType.NFE))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST));
        assertThatThrownBy(() -> inspect(NFE, "nota.xml", DocumentType.PAYMENT_CSV))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void xmlAboveTwoMegabytesIsTooLarge() throws Exception {
        String big = "<nfeProc><x>" + "a".repeat(2 * 1024 * 1024) + "</x></nfeProc>";
        assertThatThrownBy(() -> inspect(big, "nota.xml", null))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE));
    }

    @Test
    void csvAboveTenThousandRowsIsTooLarge() throws Exception {
        String atLimit = "a;b\n" + "1;2\n".repeat(10_000);
        assertThat(inspect(atLimit, "pedidos.csv", DocumentType.PAYMENT_CSV)).isNotNull();
        assertThatThrownBy(() -> inspect(atLimit + "1;2\n", "pedidos.csv", DocumentType.PAYMENT_CSV))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.status()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE));
    }

    private void refuses(byte[] content, String name, DocumentType csvKind) {
        assertThatThrownBy(() -> inspect(content, name, csvKind))
                .as("%s", name)
                .isInstanceOfSatisfying(ApiException.class,
                        e -> assertThat(e.status()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE));
    }

    private FileInspector.Inspection inspect(String content, String name, DocumentType csvKind) throws IOException {
        return inspect(content.getBytes(StandardCharsets.UTF_8), name, csvKind);
    }

    private FileInspector.Inspection inspect(byte[] content, String name, DocumentType csvKind) throws IOException {
        Path file = Files.createTempFile(dir, "up", ".bin");
        Files.copy(new ByteArrayInputStream(content), file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return inspector.inspect(file, name, csvKind);
    }
}
