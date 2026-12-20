package com.documentflow.reconciliation.rules;

import org.springframework.modulith.NamedInterface;

/** Da mais para a menos grave (RF-033). */
@NamedInterface("model")
public enum Severity {
    CRITICAL, HIGH, MEDIUM, LOW
}
