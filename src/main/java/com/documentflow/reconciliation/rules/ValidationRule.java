package com.documentflow.reconciliation.rules;

import java.util.List;

/**
 * Uma regra de conferência: código puro, sem banco. Olha o contexto inteiro e devolve o que está errado
 * agora; criar, manter, reabrir ou encerrar a divergência é de quem a chama.
 */
public interface ValidationRule {

    RuleCode code();

    List<FindingCandidate> evaluate(ReconciliationContext context, RuleSettings settings);
}
