package com.documentflow.iam.persistence;

import com.documentflow.iam.domain.Invitation;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InvitationRepository extends JpaRepository<Invitation, UUID> {

    /** Escopo de sistema: o convite é aceito por quem ainda não tem token. */
    Optional<Invitation> findByTokenHash(String tokenHash);

    Page<Invitation> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
