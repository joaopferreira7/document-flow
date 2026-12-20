package com.documentflow.reconciliation.rules;

import java.util.List;
import java.util.stream.Stream;

/** Todas as regras do catálogo. */
public final class Rules {

    private Rules() {
    }

    public static List<ValidationRule> all() {
        return Stream.of(InvoiceRules.all(), ItemRules.all(), PaymentRules.all())
                .flatMap(List::stream)
                .toList();
    }
}
