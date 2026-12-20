package com.documentflow.reconciliation.persistence;

import com.documentflow.reconciliation.domain.RuleSetting;
import com.documentflow.reconciliation.rules.RuleCode;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RuleSettingRepository extends JpaRepository<RuleSetting, UUID> {

    Optional<RuleSetting> findByRuleCode(RuleCode ruleCode);
}
