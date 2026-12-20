package com.documentflow.reconciliation.domain;

import org.springframework.modulith.NamedInterface;

@NamedInterface("model")
public enum FindingStatus {
    OPEN, ACKNOWLEDGED, DISMISSED, RESOLVED
}
