package no.eudiw.rp.register.repository;

import no.eudiw.rp.register.domain.WalletRelyingPartyService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Repository
public interface WalletRelyingPartyServiceRepository
    extends JpaRepository<WalletRelyingPartyService, UUID> {

    @Query("""
        SELECT DISTINCT service
        FROM WalletRelyingPartyService service
        JOIN FETCH service.walletRelyingParty party
        LEFT JOIN party.legalPerson legalPerson
        WHERE (:partyId IS NULL OR party.id = :partyId)
          AND (:orgno IS NULL OR party.orgno = :orgno)
          AND (:searchTerm = '' OR party.orgno LIKE CONCAT('%', :searchTerm, '%')
              OR party.tradeName ILIKE CONCAT('%', :searchTerm, '%')
              OR service.serviceTradeName ILIKE CONCAT('%', :searchTerm, '%')
              OR cast(function('json_value', legalPerson.legalName, '$[0]') AS String)
                    ILIKE CONCAT('%', :searchTerm, '%'))
          AND (:includeInactive = TRUE OR (service.status = 'active' AND party.revokedAt IS NULL))
          AND (:hideSyntheticOrgnos = FALSE OR party.orgno LIKE '8%' OR party.orgno LIKE '9%')
          AND (
            (SELECT COUNT(DISTINCT role.entitlement)
             FROM ServiceEntitlement role
             WHERE role.walletRelyingPartyService = service
               AND role.entitlement IN :requiredEntitlements
            ) = :numRequiredEntitlements
          )
        """)
    Page<WalletRelyingPartyService> searchRelyingPartyServices(
        @Param("partyId") UUID partyId,
        @Param("orgno") String orgno,
        @Param("searchTerm") String searchTerm,
        @Param("includeInactive") boolean includeInactive,
        @Param("hideSyntheticOrgnos") boolean hideSyntheticOrgnos,
        @Param("requiredEntitlements") Set<String> requiredEntitlements,
        @Param("numRequiredEntitlements") int numRequiredEntitlements,
        Pageable pageable
    );

    @Query("""
        SELECT service FROM WalletRelyingPartyService service
        WHERE service.id = :id
          AND service.status = 'active'
          AND service.walletRelyingParty.revokedAt IS NULL
        """)
    Optional<WalletRelyingPartyService> findActiveById(@Param("id") UUID id);
}
