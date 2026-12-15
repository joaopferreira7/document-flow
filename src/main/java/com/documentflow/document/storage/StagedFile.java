package com.documentflow.document.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Arquivo temporário; fechar apaga o que não foi movido para o lugar definitivo. */
public record StagedFile(Path path, long size, String sha256) implements AutoCloseable {

    @Override
    public void close() throws IOException {
        Files.deleteIfExists(path);
    }
}
