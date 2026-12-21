package com.documentflow.document.application;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Confere um arquivo no clamd pelo comando {@code INSTREAM}: o conteúdo vai pela conexão, sem o
 * antivírus precisar enxergar o disco da aplicação. Desligado por padrão; a produção liga.
 */
@Component
class ClamAvScanner {

    private final boolean enabled;
    private final String host;
    private final int port;
    private final Duration timeout;

    ClamAvScanner(@Value("${documentflow.antivirus.enabled:false}") boolean enabled,
            @Value("${documentflow.antivirus.host:localhost}") String host,
            @Value("${documentflow.antivirus.port:3310}") int port,
            @Value("${documentflow.antivirus.timeout:30s}") Duration timeout) {
        this.enabled = enabled;
        this.host = host;
        this.port = port;
        this.timeout = timeout;
    }

    /** @return o nome do que foi encontrado, ou vazio se o arquivo está limpo ou o antivírus desligado */
    Optional<String> findSignature(Path file) {
        if (!enabled) {
            return Optional.empty();
        }
        String answer;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), Math.toIntExact(timeout.toMillis()));
            socket.setSoTimeout(Math.toIntExact(timeout.toMillis()));
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            out.write("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII));
            try (InputStream content = Files.newInputStream(file)) {
                byte[] block = new byte[64 * 1024];
                for (int read = content.read(block); read >= 0; read = content.read(block)) {
                    if (read > 0) {
                        out.writeInt(read);
                        out.write(block, 0, read);
                    }
                }
            }
            out.writeInt(0);
            out.flush();
            answer = new String(socket.getInputStream().readAllBytes(), StandardCharsets.US_ASCII)
                    .replace("\0", "").strip();
        } catch (IOException e) {
            throw new AntivirusUnavailableException("Antivírus sem resposta", e);
        }
        if (answer.endsWith(" FOUND")) {
            return Optional.of(answer.substring(answer.indexOf(':') + 1, answer.length() - " FOUND".length()).strip());
        }
        if (answer.endsWith(" OK")) {
            return Optional.empty();
        }
        throw new AntivirusUnavailableException("Resposta inesperada do antivírus: " + answer, null);
    }
}
