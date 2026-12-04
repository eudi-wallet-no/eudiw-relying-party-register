package no.idporten.eudiw.rp.admin.web.resource;

import no.idporten.eudiw.rp.admin.integrations.registerservice.ServiceStatus;

import java.util.List;
import java.util.UUID;

public record RegistrationSearchResult(
    UUID partyId,
    UUID serviceId,
    String orgno,
    String orgName,
    String tradeName,
    List<RelyingPartyEntitlementResource> roles,
    ServiceStatus status,
    boolean partyRevoked
) {

    public boolean revoked() {
        return status == ServiceStatus.REVOKED || partyRevoked;
    }

    public boolean suspended() {
        return status == ServiceStatus.SUSPENDED;
    }
}
