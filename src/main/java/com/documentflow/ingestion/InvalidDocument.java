package com.documentflow.ingestion;

import com.documentflow.document.DocumentIssue;
import com.documentflow.processing.PermanentJobFailure;
import java.util.List;

/** O conteúdo do documento não serve. Leva todos os problemas; a mensagem é o resumo deles. */
class InvalidDocument extends PermanentJobFailure {

    private final transient List<DocumentIssue> issues;

    InvalidDocument(List<DocumentIssue> issues) {
        super(issues.getFirst().code(), summary(issues));
        this.issues = issues;
    }

    InvalidDocument(String code, String field, String message) {
        this(List.of(new DocumentIssue(code, field, null, message)));
    }

    List<DocumentIssue> issues() {
        return issues;
    }

    private static String summary(List<DocumentIssue> issues) {
        String first = issues.getFirst().message();
        int others = issues.size() - 1;
        return switch (others) {
            case 0 -> first;
            case 1 -> first + " Há mais 1 problema.";
            default -> first + " Há mais " + others + " problemas.";
        };
    }
}
