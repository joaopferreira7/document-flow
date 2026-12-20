package com.documentflow.reconciliation.rules;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/** Uma regra a partir do código e do que ela faz. */
final class AbstractRule implements ValidationRule {

    @FunctionalInterface
    interface Body {
        void evaluate(ReconciliationContext context, RuleSettings settings, Findings found);
    }

    /** Onde a regra anota o que achou; a gravidade sai do catálogo e da configuração. */
    static final class Findings {

        private final RuleCode code;
        private final RuleSettings settings;
        private final List<FindingCandidate> all = new ArrayList<>();

        private Findings(RuleCode code, RuleSettings settings) {
            this.code = code;
            this.settings = settings;
        }

        /** O caso principal da regra, com a gravidade configurada. */
        FindingBuilder add() {
            return new FindingBuilder(code, settings.severity(), all::add);
        }

        /** O caso mais leve, com a gravidade do catálogo. */
        FindingBuilder addMinor(Severity severity) {
            return new FindingBuilder(code, severity, all::add);
        }
    }

    private final RuleCode code;
    private final Body body;

    private AbstractRule(RuleCode code, Body body) {
        this.code = code;
        this.body = body;
    }

    static ValidationRule rule(RuleCode code, Body body) {
        return new AbstractRule(code, body);
    }

    /** Uma regra sem ajustes: só o contexto importa. */
    static ValidationRule simple(RuleCode code, BiConsumer<ReconciliationContext, Findings> body) {
        return new AbstractRule(code, (context, settings, found) -> body.accept(context, found));
    }

    @Override
    public RuleCode code() {
        return code;
    }

    @Override
    public List<FindingCandidate> evaluate(ReconciliationContext context, RuleSettings settings) {
        Findings found = new Findings(code, settings);
        body.evaluate(context, settings, found);
        return found.all;
    }
}
