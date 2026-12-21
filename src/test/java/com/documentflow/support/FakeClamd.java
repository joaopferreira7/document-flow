package com.documentflow.support;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/** Um clamd de brincadeira: fala o INSTREAM e acusa o arquivo que contiver {@link #VIRUS}. */
public final class FakeClamd implements AutoCloseable {

    public static final String VIRUS = "VIRUS-DE-TESTE";

    private final ServerSocket server;

    public FakeClamd() {
        try {
            server = new ServerSocket(0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Thread thread = new Thread(this::serve, "clamd-de-teste");
        thread.setDaemon(true);
        thread.start();
    }

    public int port() {
        return server.getLocalPort();
    }

    private void serve() {
        while (!server.isClosed()) {
            try (Socket socket = server.accept()) {
                DataInputStream in = new DataInputStream(socket.getInputStream());
                while (in.readByte() != 0) {
                    // o comando zINSTREAM termina em zero
                }
                ByteArrayOutputStream content = new ByteArrayOutputStream();
                for (int size = in.readInt(); size > 0; size = in.readInt()) {
                    content.write(in.readNBytes(size));
                }
                String answer = content.toString(StandardCharsets.ISO_8859_1).contains(VIRUS)
                        ? "stream: Teste-Signature FOUND\0" : "stream: OK\0";
                socket.getOutputStream().write(answer.getBytes(StandardCharsets.US_ASCII));
            } catch (IOException e) {
                // servidor fechado no fim do teste
            }
        }
    }

    @Override
    public void close() {
        try {
            server.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
