package com.documentflow.iam.persistence;

import com.documentflow.iam.domain.Role;
import java.util.UUID;

public record UserOrganization(UUID organizationId, String name, Role role) {
}
