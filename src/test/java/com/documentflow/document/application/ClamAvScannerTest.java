package com.documentflow.document.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.documentflow.support.FakeClamd;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ClamAvScannerTest {

    @TempDir
    Path folder;

    @Test
    void namesWhatWasFoundAndLetsCleanFilesThrough() throws IOException {
        try (FakeClamd clamd = new FakeClamd()) {
            ClamAvScanner scanner = scanner(true, clamd.port());

            assertThat(scanner.findSignature(file("limpo"))).isEmpty();
            // maior que um bloco do protocolo
            assertThat(scanner.findSignature(file("x".repeat(200_000) + FakeClamd.VIRUS)))
                    .contains("Teste-Signature");
        }
    }

    @Test
    void anUnreachableScannerStopsTheUpload() throws IOException {
        int closed;
        try (FakeClamd clamd = new FakeClamd()) {
            closed = clamd.port();
        }
        Path file = file("limpo");

        assertThatThrownBy(() -> scanner(true, closed).findSignature(file))
                .isInstanceOf(AntivirusUnavailableException.class);
    }

    @Test
    void turnedOffItDoesNotCallAnything() throws IOException {
        assertThat(scanner(false, 1).findSignature(file(FakeClamd.VIRUS))).isEmpty();
    }

    private static ClamAvScanner scanner(boolean enabled, int port) {
        return new ClamAvScanner(enabled, "localhost", port, Duration.ofSeconds(10));
    }

    private Path file(String content) throws IOException {
        return Files.writeString(Files.createTempFile(folder, "arquivo", ".txt"), content);
    }
}
