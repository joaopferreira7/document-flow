package com.documentflow.iam.persistence;

import com.documentflow.iam.domain.AccountStatus;
import com.documentflow.iam.domain.Role;
import java.util.UUID;

public record MemberView(UUID id, UUID userId, String email, String fullName, Role role, AccountStatus status) {
}
