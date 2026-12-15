package com.documentflow.document;

import static org.assertj.core.api.Assertions.assertThat;

import com.documentflow.TestcontainersConfiguration;
import com.documentflow.document.application.OrphanCleanup;
import com.documentflow.support.ApiIntegrationTest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

class OrphanCleanupIT extends ApiIntegrationTest {

    @Autowired
    private OrphanCleanup cleanup;
    @Autowired
    private JdbcClient jdbc;

    @Test
    void onlyOldFilesThatNoDocumentPointsToAreRemoved() throws Exception {
        Session owner = register("Limpeza");
        String documentId = uploadOk(owner, nfeXml());
        Path referenced = TestcontainersConfiguration.STORAGE_ROOT.resolve(
                jdbc.sql("SELECT storage_key FROM document WHERE id = :id")
                        .param("id", UUID.fromString(documentId)).query(String.class).single());
        age(referenced);
        Path oldOrphan = age(write(owner.organizationId() + "/" + UUID.randomUUID()));
        Path recentOrphan = write(owner.organizationId() + "/" + UUID.randomUUID());
        Path oldTemporary = age(write(".staging/upload-velho.tmp"));
        Path recentTemporary = write(".staging/upload-novo.tmp");

        try {
            cleanup.run();

            assertThat(referenced).exists();
            assertThat(oldOrphan).doesNotExist();
            assertThat(oldTemporary).doesNotExist();
            assertThat(recentOrphan).as("pode ser um envio ainda em andamento").exists();
            assertThat(recentTemporary).exists();
        } finally {
            // a pasta é a mesma dos outros testes, e alguns exigem a área temporária vazia
            Files.deleteIfExists(recentOrphan);
            Files.deleteIfExists(recentTemporary);
        }
    }

    private static Path write(String key) throws IOException {
        Path path = TestcontainersConfiguration.STORAGE_ROOT.resolve(key);
        Files.createDirectories(path.getParent());
        return Files.writeString(path, "resto de um envio interrompido");
    }

    private static Path age(Path path) throws IOException {
        return Files.setLastModifiedTime(path, FileTime.from(Instant.now().minus(Duration.ofHours(2))));
    }
}
