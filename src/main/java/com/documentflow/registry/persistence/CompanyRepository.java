package com.documentflow.registry.persistence;

import com.documentflow.registry.domain.Company;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CompanyRepository extends JpaRepository<Company, UUID> {

    boolean existsByTaxId(String taxId);

    Optional<Company> findByTaxId(String taxId);

    Page<Company> findAllByOrderByLegalName(Pageable pageable);
}
