package com.documentflow.document.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Disco local, fora de qualquer diretório servido pela web. */
@Component
class LocalFileStorage implements FileStorage {

    private final Path root;
    private final Path staging;

    LocalFileStorage(@Value("${documentflow.storage.root}") String root) throws IOException {
        this.root = Path.of(root).toAbsolutePath().normalize();
        this.staging = this.root.resolve(".staging");
        Files.createDirectories(staging);
    }

    @Override
    public StagedFile stage(InputStream content, long maxBytes) throws IOException {
        Path temp = Files.createTempFile(staging, "upload-", ".tmp");
        boolean complete = false;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            long size = 0;
            try (OutputStream out = new DigestOutputStream(Files.newOutputStream(temp), digest)) {
                byte[] buffer = new byte[16 * 1024];
                for (int read = content.read(buffer); read != -1; read = content.read(buffer)) {
                    size += read;
                    if (size > maxBytes) {
                        throw new FileTooLargeException();
                    }
                    out.write(buffer, 0, read);
                }
            }
            complete = true;
            return new StagedFile(temp, size, HexFormat.of().formatHex(digest.digest()));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        } finally {
            if (!complete) {
                Files.deleteIfExists(temp);
            }
        }
    }

    @Override
    public void commit(StagedFile file, String key) throws IOException {
        Path target = resolve(key);
        Files.createDirectories(target.getParent());
        // sem REPLACE_EXISTING: uma chave ocupada é erro, nunca sobrescrita
        Files.move(file.path(), target);
    }

    @Override
    public InputStream open(String key) throws IOException {
        return Files.newInputStream(resolve(key));
    }

    @Override
    public void delete(String key) throws IOException {
        Files.deleteIfExists(resolve(key));
    }

    @Override
    public List<String> keysModifiedBefore(Instant limit) throws IOException {
        try (Stream<Path> paths = Files.walk(root)) {
            return paths.filter(path -> !path.startsWith(staging) && isOldFile(path, limit))
                    .map(path -> root.relativize(path).toString().replace('\\', '/'))
                    .toList();
        }
    }

    @Override
    public int purgeStaging(Instant limit) throws IOException {
        int removed = 0;
        try (Stream<Path> paths = Files.list(staging)) {
            for (Path path : paths.filter(path -> isOldFile(path, limit)).toList()) {
                if (Files.deleteIfExists(path)) {
                    removed++;
                }
            }
        }
        return removed;
    }

    private static boolean isOldFile(Path path, Instant limit) {
        try {
            return Files.isRegularFile(path) && Files.getLastModifiedTime(path).toInstant().isBefore(limit);
        } catch (IOException e) {
            // apagado ou movido enquanto era listado
            return false;
        }
    }

    /** As chaves são geradas pela aplicação; a conferência é uma segunda barreira. */
    private Path resolve(String key) {
        Path path = root.resolve(key).normalize();
        if (!path.startsWith(root)) {
            throw new IllegalArgumentException("Chave de armazenamento fora da raiz");
        }
        return path;
    }
}
