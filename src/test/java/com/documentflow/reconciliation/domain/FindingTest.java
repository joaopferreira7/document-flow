package com.documentflow.reconciliation.domain;

import static com.documentflow.reconciliation.domain.FindingStatus.ACKNOWLEDGED;
import static com.documentflow.reconciliation.domain.FindingStatus.DISMISSED;
import static com.documentflow.reconciliation.domain.FindingStatus.OPEN;
import static com.documentflow.reconciliation.domain.FindingStatus.RESOLVED;
import static org.assertj.core.api.Assertions.assertThat;

import com.documentflow.reconciliation.rules.FindingCandidate;
import com.documentflow.reconciliation.rules.RuleCode;
import com.documentflow.reconciliation.rules.Severity;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** A vida de uma divergência (docs/ARCHITECTURE.md, seção 7). */
class FindingTest {

    private static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");

    private final UUID run = UUID.randomUUID();

    private static FindingCandidate candidate(String actual) {
        return candidate(actual, Severity.HIGH);
    }

    private static FindingCandidate candidate(String actual, Severity severity) {
        return new FindingCandidate(RuleCode.UNIT_PRICE_MISMATCH, severity, List.of("item"), null, null, null, null,
                null, "5.50", actual, Map.of());
    }

    private Finding open() {
        return new Finding(UUID.randomUUID(), candidate("6.00"), run);
    }

    @Test
    void aNewFindingIsOpen() {
        assertThat(open().getStatus()).isEqualTo(OPEN);
    }

    @Test
    void theSameValuesKeepWhateverTheUserDecided() {
        Finding acknowledged = open();
        acknowledged.acknowledge();
        Finding dismissed = open();
        dismissed.dismiss();

        assertThat(acknowledged.reproduce(candidate("6.00"), run)).isEmpty();
        assertThat(dismissed.reproduce(candidate("6.00"), run)).isEmpty();
        assertThat(acknowledged.getStatus()).isEqualTo(ACKNOWLEDGED);
        assertThat(dismissed.getStatus()).isEqualTo(DISMISSED);
    }

    @Test
    void newValuesReopenADecidedFindingAndUpdateAnOpenOne() {
        Finding dismissed = open();
        dismissed.dismiss();
        Finding stillOpen = open();

        assertThat(dismissed.reproduce(candidate("7.00"), run)).contains(FindingAction.REOPENED);
        assertThat(stillOpen.reproduce(candidate("7.00"), run)).contains(FindingAction.UPDATED);

        assertThat(dismissed.getStatus()).isEqualTo(OPEN);
        assertThat(dismissed.getActualValue()).isEqualTo("7.00");
        assertThat(stillOpen.getActualValue()).isEqualTo("7.00");
    }

    /** A consulta filtra por estas referências: elas seguem a última conferência, sem reabrir nada. */
    @Test
    void theReferencesFollowTheLatestConference() {
        Finding finding = open();
        UUID company = UUID.randomUUID();
        UUID order = UUID.randomUUID();
        UUID document = UUID.randomUUID();

        assertThat(finding.reproduce(new FindingCandidate(RuleCode.UNIT_PRICE_MISMATCH, Severity.HIGH,
                List.of("item"), company, null, order, null, document, "5.50", "6.00", Map.of()), run)).isEmpty();

        assertThat(finding.getCompanyId()).isEqualTo(company);
        assertThat(finding.getPurchaseOrderId()).isEqualTo(order);
        assertThat(finding.getDocumentId()).isEqualTo(document);
    }

    /** Mudar a gravidade na configuração não é um fato novo: quem descartou não é incomodado de novo. */
    @Test
    void aNewSeverityDoesNotReopen() {
        Finding dismissed = open();
        dismissed.dismiss();

        assertThat(dismissed.reproduce(candidate("6.00", Severity.LOW), run)).isEmpty();
        assertThat(dismissed.getStatus()).isEqualTo(DISMISSED);
        assertThat(dismissed.getSeverity()).isEqualTo(Severity.LOW);
    }

    @Test
    void whatIsNoLongerFoundIsResolvedExceptWhatTheUserDismissed() {
        Finding open = open();
        Finding acknowledged = open();
        acknowledged.acknowledge();
        Finding dismissed = open();
        dismissed.dismiss();

        assertThat(open.disappear(run, NOW)).contains(FindingAction.RESOLVED);
        assertThat(acknowledged.disappear(run, NOW)).contains(FindingAction.RESOLVED);
        assertThat(dismissed.disappear(run, NOW)).isEmpty();
        assertThat(open.getStatus()).isEqualTo(RESOLVED);
        assertThat(open.getResolvedAt()).isEqualTo(NOW);
        assertThat(open.disappear(run, NOW)).isEmpty();
        assertThat(dismissed.getStatus()).isEqualTo(DISMISSED);
    }

    /** O mesmo problema, com os mesmos valores, pode voltar depois de resolvido. */
    @Test
    void aResolvedFindingThatComesBackIsReopenedEvenWithTheSameValues() {
        Finding finding = open();
        finding.disappear(run, NOW);

        assertThat(finding.reproduce(candidate("6.00"), run)).contains(FindingAction.REOPENED);
        assertThat(finding.getStatus()).isEqualTo(OPEN);
        assertThat(finding.getResolvedAt()).isNull();
    }

    @Test
    void onlyWhatIsStillThereCanBeDecided() {
        Finding resolved = open();
        resolved.disappear(run, NOW);
        Finding dismissed = open();
        dismissed.dismiss();

        assertThat(resolved.acknowledge()).isFalse();
        assertThat(resolved.dismiss()).isFalse();
        assertThat(dismissed.dismiss()).isFalse();
        // reconhecer desfaz um descarte feito por engano
        assertThat(dismissed.acknowledge()).isTrue();
        assertThat(dismissed.getStatus()).isEqualTo(ACKNOWLEDGED);
        assertThat(dismissed.acknowledge()).isFalse();
    }
}
