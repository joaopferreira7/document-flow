package com.documentflow.ingestion.parser.nfe;

import com.documentflow.document.DocumentIssue;
import com.documentflow.ingestion.parser.ParseResult;
import java.util.List;

/** Nem dá para procurar os campos: o XML é malformado, hostil ou ambíguo. */
final class UnreadableXml extends Exception {

    private final transient DocumentIssue issue;

    UnreadableXml(String code, String field, String message) {
        super(code);
        this.issue = new DocumentIssue(code, field, null, message);
    }

    ParseResult.Rejected rejected() {
        return new ParseResult.Rejected(List.of(issue));
    }
}
