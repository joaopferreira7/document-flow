package com.documentflow.ingestion.parser;

import com.documentflow.document.DocumentIssue;
import java.util.ArrayList;
import java.util.List;

/** Junta os problemas de um documento, para o usuário ver todos de uma vez (RF-026). */
public final class Issues {

    /** Um arquivo hostil pode ter milhares de campos errados; ninguém lê mais do que isto. */
    static final int MAX = 500;

    private final List<DocumentIssue> found = new ArrayList<>();
    private int beyondLimit;

    public void add(String code, String field, Integer lineNumber, String message) {
        if (found.size() < MAX) {
            found.add(new DocumentIssue(code, field, lineNumber, message));
        } else {
            beyondLimit++;
        }
    }

    public boolean isEmpty() {
        return found.isEmpty();
    }

    public ParseResult.Rejected rejected() {
        List<DocumentIssue> all = new ArrayList<>(found);
        if (beyondLimit > 0) {
            all.add(new DocumentIssue("MORE_ISSUES", null, null,
                    "Há mais " + beyondLimit + " problemas além dos listados."));
        }
        return new ParseResult.Rejected(List.copyOf(all));
    }
}
