package com.documentflow.reconciliation.rules;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DanfeRuleTest {

    private static final String KEY = "35260912345678000195550010000010421202609103";

    private final World world = new World();

    @Test
    void aDanfeWhoseXmlNeverArrivedIsFlaggedFromTheDayAfter() {
        UUID document = world.danfe(KEY, 1);

        List<FindingCandidate> found = world.find(RuleCode.DANFE_WITHOUT_XML);

        assertThat(found).singleElement().satisfies(f -> {
            assertThat(f.severity()).isEqualTo(Severity.LOW);
            assertThat(f.documentId()).isEqualTo(document);
            assertThat(f.companyId()).isNull();
            assertThat(f.invoiceId()).isNull();
            assertThat(f.expected()).isEqualTo("XML da nota");
            assertThat(f.actual()).isEqualTo("só o DANFE");
            assertThat(f.details()).containsExactly(Map.entry("accessKey", KEY));
        });
    }

    @Test
    void theDayItArrivesIsStillOnTime() {
        world.danfe(KEY, 0);

        assertThat(world.find(RuleCode.DANFE_WITHOUT_XML)).isEmpty();
    }

    @Test
    void theGraceDaysPostponeTheFinding() {
        RuleSettings threeDays = new RuleSettings(true, Severity.LOW,
                Map.of(Parameter.GRACE_DAYS, new BigDecimal("3")));
        world.danfe(KEY, 3);

        assertThat(world.find(RuleCode.DANFE_WITHOUT_XML, threeDays)).isEmpty();

        World later = new World();
        later.danfe(KEY, 4);
        assertThat(later.find(RuleCode.DANFE_WITHOUT_XML, threeDays)).hasSize(1);
    }

    @Test
    void aDanfeWithTheInvoiceXmlIsFineEvenIfTheInvoiceWasCancelled() {
        var active = world.invoice().add();
        var cancelled = world.invoice().cancelled().add();
        world.danfe(active.accessKey(), 10);
        world.danfe(cancelled.accessKey(), 10);

        assertThat(world.find(RuleCode.DANFE_WITHOUT_XML)).isEmpty();
    }

    @Test
    void twoPdfsOfTheSameNoteAreOneFindingAboutTheOldest() {
        world.danfe(KEY, 2);
        UUID oldest = world.danfe(KEY, 5);

        assertThat(world.find(RuleCode.DANFE_WITHOUT_XML)).singleElement()
                .satisfies(f -> assertThat(f.documentId()).isEqualTo(oldest));
    }

    @Test
    void theFindingIsTheSameWhicheverFileBroughtTheKey() {
        world.danfe(KEY, 2);
        World other = new World();
        other.danfe(KEY, 9);

        assertThat(world.find(RuleCode.DANFE_WITHOUT_XML).getFirst().fingerprint())
                .isEqualTo(other.find(RuleCode.DANFE_WITHOUT_XML).getFirst().fingerprint());
    }
}
