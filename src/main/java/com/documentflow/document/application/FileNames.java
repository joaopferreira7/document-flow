package com.documentflow.document.application;

import com.documentflow.shared.error.ApiException;
import java.util.Locale;
import org.springframework.http.HttpStatus;

/**
 * O nome original é só um metadado para mostrar e sugerir no download: ele nunca vira caminho no
 * disco. Mesmo assim, um nome com diretório, quebra de linha ou caractere que esconde a extensão real
 * não vem de um envio normal, e o arquivo é recusado.
 */
public final class FileNames {

    private static final int MAX_LENGTH = 255;

    private FileNames() {
    }

    public static String validate(String original) {
        String name = original == null ? "" : original.strip();
        if (name.isEmpty() || name.equals(".") || name.equals("..") || name.length() > MAX_LENGTH
                || name.codePoints().anyMatch(FileNames::isForbidden)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Nome de arquivo inválido: use até 255 caracteres, sem barras nem caracteres de controle.");
        }
        return name;
    }

    /** Extensão em minúsculas, sem o ponto; vazia se não houver nome antes do ponto. */
    public static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }

    private static boolean isForbidden(int c) {
        return c == '/' || c == '\\' || Character.isISOControl(c)
                // marcas de direção: "nota\u202Efdp.exe" aparece na tela como "notaexe.pdf"
                || c == 0x061C || c == 0x200E || c == 0x200F
                || (c >= 0x202A && c <= 0x202E) || (c >= 0x2066 && c <= 0x2069);
    }
}
