package com.documentflow.ingestion.parser.pdf;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Quanto os fluxos comprimidos de um PDF ocupam depois de descomprimidos. Alguns poucos KB podem virar
 * gigabytes, e o PDFBox descomprime cada fluxo inteiro na memória, parte deles já na abertura do
 * arquivo. Por isso a conta é feita nos bytes, antes de o PDFBox ver o arquivo, e sem guardar o que sai.
 */
final class InflatedSize {

    private static final byte[] MARKER = "stream".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] END = "end".getBytes(StandardCharsets.US_ASCII);
    /** Quanto da saída é guardado para conferir a camada de compressão de baixo. */
    private static final int NEXT_LAYER_INPUT = 16 * 1024 * 1024;
    /** Um PDF legítimo não comprime o mesmo fluxo tantas vezes; o que passa disto conta como grande demais. */
    private static final int MAX_LAYERS = 4;

    private InflatedSize() {
    }

    /** Se a soma dos fluxos descomprimidos passa de {@code limit} bytes. */
    static boolean exceeds(byte[] pdf, long limit) {
        long total = 0;
        for (int at = 0; (at = indexOf(pdf, MARKER, at)) >= 0; at += MARKER.length) {
            if (matches(pdf, at - END.length, END)) {
                continue;
            }
            total += inflated(pdf, dataStart(pdf, at + MARKER.length), limit - total, 1);
            if (total > limit) {
                return true;
            }
        }
        return false;
    }

    /** O fim de linha depois de {@code stream}, com a mesma tolerância do PDFBox. */
    private static int dataStart(byte[] pdf, int at) {
        while (at < pdf.length && pdf[at] == ' ') {
            at++;
        }
        if (at < pdf.length && pdf[at] == '\r') {
            at++;
        }
        if (at < pdf.length && pdf[at] == '\n') {
            at++;
        }
        return at;
    }

    /**
     * Bytes que saem do fluxo, contando até passar de {@code room}. Os dois bytes de cabeçalho são
     * pulados sem conferir, como faz o PDFBox. O que não é deflate dá erro logo e conta pouco.
     */
    private static long inflated(byte[] data, int start, long room, int layer) {
        if (data.length - start <= 2) {
            return 0;
        }
        Inflater inflater = new Inflater(true);
        ByteArrayOutputStream kept = new ByteArrayOutputStream();
        byte[] buffer = new byte[64 * 1024];
        long size = 0;
        try {
            inflater.setInput(data, start + 2, data.length - start - 2);
            while (!inflater.finished() && size <= room) {
                int read = inflater.inflate(buffer);
                if (read == 0) {
                    break;
                }
                size += read;
                if (layer <= MAX_LAYERS && kept.size() < NEXT_LAYER_INPUT) {
                    kept.write(buffer, 0, read);
                }
            }
        } catch (DataFormatException e) {
            // não é um fluxo deflate, ou está cortado: conta o que saiu até aqui
        } finally {
            inflater.end();
        }
        if (layer > MAX_LAYERS && size > 0) {
            return room + 1;
        }
        if (size <= room && kept.size() > 2) {
            size += inflated(kept.toByteArray(), 0, room - size, layer + 1);
        }
        return size;
    }

    private static int indexOf(byte[] data, byte[] part, int from) {
        for (int i = from; i <= data.length - part.length; i++) {
            if (matches(data, i, part)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean matches(byte[] data, int at, byte[] part) {
        if (at < 0 || at + part.length > data.length) {
            return false;
        }
        for (int i = 0; i < part.length; i++) {
            if (data[at + i] != part[i]) {
                return false;
            }
        }
        return true;
    }
}
