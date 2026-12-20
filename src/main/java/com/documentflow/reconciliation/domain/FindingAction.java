package com.documentflow.reconciliation.domain;

/** O que aconteceu com uma divergência: as quatro primeiras são do sistema, as duas últimas de um usuário. */
public enum FindingAction {
    OPENED, UPDATED, REOPENED, RESOLVED, ACKNOWLEDGED, DISMISSED
}
