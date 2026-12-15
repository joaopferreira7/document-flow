package com.documentflow.document;

import static com.documentflow.document.domain.DocumentStatus.FAILED;
import static com.documentflow.document.domain.DocumentStatus.PROCESSED;
import static com.documentflow.document.domain.DocumentStatus.PROCESSING;
import static com.documentflow.document.domain.DocumentStatus.QUEUED;
import static com.documentflow.document.domain.DocumentStatus.REJECTED;
import static org.assertj.core.api.Assertions.assertThat;

import com.documentflow.document.domain.DocumentStatus;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Tabela de transições do diagrama em docs/ARCHITECTURE.md, seção 7. */
class DocumentStatusTest {

    private static final Map<DocumentStatus, Set<DocumentStatus>> ALLOWED = new EnumMap<>(Map.of(
            QUEUED, EnumSet.of(PROCESSING),
            PROCESSING, EnumSet.of(PROCESSED, QUEUED, REJECTED, FAILED),
            PROCESSED, EnumSet.of(QUEUED),
            REJECTED, EnumSet.of(QUEUED),
            FAILED, EnumSet.of(QUEUED)));

    @Test
    void everyTransitionMatchesTheDiagramAndNothingElseIsAllowed() {
        for (DocumentStatus from : DocumentStatus.values()) {
            for (DocumentStatus to : DocumentStatus.values()) {
                assertThat(from.canMoveTo(to)).as("%s -> %s", from, to).isEqualTo(ALLOWED.get(from).contains(to));
            }
        }
    }
}
