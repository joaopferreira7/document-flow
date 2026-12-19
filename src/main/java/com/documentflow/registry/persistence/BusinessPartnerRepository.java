package com.documentflow.registry.persistence;

import com.documentflow.registry.domain.BusinessPartner;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface BusinessPartnerRepository extends JpaRepository<BusinessPartner, UUID> {

    Optional<BusinessPartner> findByTaxId(String taxId);

    Page<BusinessPartner> findAllByOrderByLegalNameAscIdAsc(Pageable pageable);

    /**
     * Cria o fornecedor ou troca o nome, se este é de uma nota mais recente que a do nome guardado.
     * Numa instrução só, porque duas notas do mesmo fornecedor novo podem ser importadas ao mesmo
     * tempo. SQL nativo não passa pelo filtro do Hibernate: a organização é explícita.
     */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO business_partner (id, organization_id, tax_id, tax_id_type, legal_name, name_as_of,
                                          created_at, updated_at)
            VALUES (:id, :organizationId, :taxId, :taxIdType, :legalName, :nameAsOf, :now, :now)
            ON CONFLICT (organization_id, tax_id) DO UPDATE
               SET legal_name = excluded.legal_name, name_as_of = excluded.name_as_of,
                   updated_at = excluded.updated_at
             WHERE business_partner.name_as_of < excluded.name_as_of
            """)
    void createOrRename(UUID id, UUID organizationId, String taxId, String taxIdType, String legalName,
            Instant nameAsOf, Instant now);
}
