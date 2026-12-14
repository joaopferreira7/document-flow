package com.documentflow.iam.domain;

import com.documentflow.shared.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

@Entity
@Table(name = "organization")
public class Organization extends BaseEntity {

    public enum Status { ACTIVE, SUSPENDED }

    @Column(nullable = false, length = 120)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status;

    protected Organization() {
    }

    public Organization(String name) {
        this.name = name;
        this.status = Status.ACTIVE;
    }

    public String getName() {
        return name;
    }

    public boolean isActive() {
        return status == Status.ACTIVE;
    }
}
